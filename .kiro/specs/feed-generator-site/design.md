# Design Document: Feed Generator Site

## Overview

This feature adds a public feed-generator landing page at rssfeedscreen.com, built almost entirely on existing backend capabilities:

- **Input_Resolver** (new, pure): classifies free-text Input into an Input_Kind and builds the Feed_URL for every kind except Website_URL/YouTube_Handle (which need autodiscovery) and Direct_Feed_URL (which is validated, not built).
- **Generator / Builder flow** (new controller + thin service methods): resolves an Input, then reuses `FeedService.findOrCreateVisitorFeed` and `MyFeedService`/`SubscriptionRepository` exactly as "My feeds" does today, so a generated feed is just a `Subscription` with a dedicated topic.
- **Public links, rules, preview, My feeds list**: zero new code — `TopicLinkService`/`PublicTopicController`, `FeedRulesForm`/`FeedRulesDto`, `MyFeedService.sections/articles`, and `ArticleCard` are reused unchanged.
- **Landing page, Catalog, Reader relocation**: frontend-only additions plus a static catalog resource, a router change (`/` → generator, `/reader` → today's home), and `SitemapController`/`robots.txt`/`SpaController` updates.

No new entity and no new table are introduced. "Generating a feed" is defined, by design, as exactly the same operation as adding a feed in My feeds (`POST /api/me/feeds`) preceded by a new resolution step that turns arbitrary Input into the `url` that endpoint already accepts. This is what keeps the feature small: Requirement 4 and 5 (generator/builder results) are UI and resolution work in front of a one-line call to existing, already-tested services.

## Architecture

```mermaid
flowchart LR
    subgraph Frontend
        LP[Landing Page "/"] --> GEN[Generator tab]
        LP --> BLD[Builder tab]
        LP --> CAT[Catalog]
        LP -. relocated .-> RDR["/reader" existing App]
    end

    subgraph Backend["New: com.rss.feed.generator / com.rss.controller"]
        GEN -->|POST /api/generate/resolve| RC[GenerateController]
        BLD -->|POST /api/generate/resolve ×N| RC
        RC --> IR[InputResolver<br/>pure: classify + build URL]
        IR -->|Direct/Subreddit/RedditUser/YouTubeChannel/Playlist/Keyword| SF[Safe_Fetcher<br/>FeedFetcher + UrlGuard]
        IR -->|Website_URL / YouTube_Handle| DET[FeedApiService.detect /<br/>FeedService.detectFeeds]
        RC -->|POST /api/generate/feeds| MFS[MyFeedService.add /<br/>FeedService.findOrCreateVisitorFeed]
    end

    MFS --> SUB[(Subscription)]
    SUB --> TLS[TopicLinkService]
    TLS --> PTC["/f/{token}.xml .atom .json"]
    SUB --> MFSEC[MyFeedService.sections/articles]
    MFSEC --> AC[ArticleCard preview]
    RC --> RL[ResolveLimiter<br/>RateLimiter]
```

### Why the resolver is a separate, pure component

`InputResolver` has no Spring dependency and performs no I/O: given an `Input` string (and an optional `SearchRegion`), it returns a `Resolution` (an `InputKind` plus either a ready `feedUrl` or a `detectUrl` to run autodiscovery on). This mirrors `TitleSimilarity`/`LinkCleaner`/`SourceCapSelector` from `feed-quality-filters`: pure logic is easy to property-test and keeps `GenerateController`/`GenerateService` thin orchestration that only calls existing fetch/detect/store methods. Classification never performs a network call — Requirement 3 only reaches the network after classification decides the strategy, which is also what keeps `UrlGuard`'s SSRF check as the single gate for every outgoing fetch this feature adds.

### Why "generate" reuses My feeds instead of a new entity

The rejected `custom-feed-builder` spec modeled a whole new `Custom_Feed`/`Custom_Feed_Source`/`Feed_Token` subsystem in parallel with `Subscription`/`TopicLink`. That is the right model for a long-term multi-tenant builder, but it duplicates storage, rendering, rate-limiting and privacy logic that `Subscription` + `TopicLinkService` already provide. For a first release, a Result_Feed or a Combined_Feed is simply:

- one `Feed` row (shared, fetched once — `findOrCreateVisitorFeed`),
- one or more `Subscription` rows under one topic (a Result_Topic has exactly one; a Combined_Feed has one per source),
- one `TopicLink` for that topic, created lazily the first time the visitor asks for the Public_Link (exactly as today).

This directly satisfies Requirement 4.7/4.8 and Requirement 5.4 without new tables, new tokens, or a new renderer.

### Topic uniqueness (Result_Topic / Builder name)

`MyFeedService.add` already stores whatever topic string it is given; this feature's only new rule is **how that topic string is chosen** so a Result_Topic is not shared with any pre-existing topic of the same Visitor (Requirement 4.2, 4.7) and a Builder name is unique among the Visitor's topics (Requirement 5.2). `GenerateService.uniqueTopic(visitor, desiredName)` appends " (2)", " (3)", … to `desiredName` until `SubscriptionRepository` reports no existing row for that Visitor with that exact topic. This is a tiny, pure-enough function (given the existing topic set) and is covered by a property.

### Routing change ("/" becomes the Landing Page)

`vite.config.js`'s `base` already controls the whole app's path prefix; the SPA itself gets a second top-level route. `router.js` adds a home-vs-reader split: paths that previously meant "home" (`BASE` itself) now render the Landing Page; the existing region-aware `App` content moves under `${BASE}reader` and its existing sub-routes (`topic/**`, `source/**`, `my/**`) are unchanged in shape — they are still reached through `/reader/topic/...` only via internal links; the literal paths `/topic/**`, `/source/**`, `/my/**` **at the site root** must keep resolving (Requirement 8.2), so `SpaController` keeps forwarding them to `index.html` and `router.js`'s existing top-level matching for those three prefixes is untouched. Only the bare home path (`BASE` with nothing after it) changes meaning, and `/reader` is added as a new top-level route rendering what `/` used to render.

## Components and Interfaces

### Backend

**`com.rss.feed.generator.InputResolver`** (new, pure, no Spring annotations):

```java
public final class InputResolver {
    public enum InputKind { DIRECT_FEED, WEBSITE, YOUTUBE_CHANNEL, YOUTUBE_PLAYLIST,
                             YOUTUBE_HANDLE, SUBREDDIT, REDDIT_USER, KEYWORD_SEARCH }

    public record SearchRegion(String country, String lang) {}

    // feedUrl is set for every kind except WEBSITE and YOUTUBE_HANDLE, which set detectUrl instead.
    public record Resolution(InputKind kind, String feedUrl, String detectUrl) {}

    public static Resolution classify(String input, SearchRegion defaultRegion);
}
```

Implementation notes (Requirement 1, 2):
- Trim and length-check first (1.10, 1.11).
- Try `URI.create` on the trimmed value; `IllegalArgumentException` or a missing/non-http(s) scheme means "not a URL" → Keyword_Search, unless it matches the bare `r/name`/`u/name` text patterns first (checked before URI parsing, since those are not URLs).
- If it is an http(s) URL: check host against YouTube domains (`youtube.com`, `youtu.be`, `m.youtube.com`) and Reddit domains (`reddit.com`, `www.reddit.com`, `old.reddit.com`) case-insensitively; apply the sub-patterns of Requirement 1.2–1.6 in that order; anything else on an http(s) URL is Website_URL (1.7).
- Direct_Feed_URL is not classified by content sniffing (that needs a fetch); it is resolved implicitly by Requirement 3.2's flow: every non-Website_URL, non-YouTube_Handle kind is loaded directly and a successful parse confirms it, while for a plain URL with no recognized pattern that fails typical Website_URL autodiscovery with "already a feed" short-circuit (`FeedApiService.detect` already tries parsing the URL itself first — see Requirement 3.2's note below). To keep the resolver pure and avoid a second definition of "is this a feed", `InputResolver` classifies a bare http(s) URL that is not YouTube/Reddit as Website_URL in all cases; `GenerateService` relies on `FeedApiService.detect`, which already attempts to parse the URL itself as a feed before falling back to HTML autodiscovery (see `FeedApiService.detect`: "The URL may already be a feed"). This means Direct_Feed_URL and Website_URL share one network path (`detect`), collapsing Requirement 3.3's "detect" step to cover both, which is simpler and already behaves correctly for a direct feed URL (detect returns it as the single result).
- Percent-encode dynamic segments with `URLEncoder`/`UriUtils` (1.12).

This narrows Requirement 3.2/3.3 at the service level: **every** Input_Kind except YouTube_Handle goes through one of two paths — (a) Subreddit, Reddit_User, YouTube_Channel, YouTube_Playlist, Keyword_Search have a fully-built Feed_URL and go straight to `FeedApiService.load` (fetch + parse, no HTML fallback — a 404/parse failure is a terminal error for these kinds); (b) Website_URL, YouTube_Handle and any Input that turned out to be a Direct_Feed_URL go through `FeedApiService.detect`, which tries parsing first and falls back to autodiscovery. This is reflected in the sequence diagram below and in `GenerateService`.

```mermaid
sequenceDiagram
    participant UI as Generator/Builder
    participant RC as GenerateController
    participant IR as InputResolver
    participant FA as FeedApiService
    participant FS as FeedService
    participant MF as MyFeedService

    UI->>RC: POST /api/generate/resolve {input, region?}
    RC->>RC: ResolveLimiter.tryAcquire(ip)
    RC->>IR: classify(input, defaultRegion)
    alt kind needs detection (WEBSITE, YOUTUBE_HANDLE)
        RC->>FA: detect(url)
        FA-->>RC: 0, 1, or N feeds
    else kind has a built Feed_URL
        RC->>FA: load(feedUrl)
        FA-->>RC: ParsedFeed or FeedException
    end
    RC-->>UI: ResolveResponse {status: ok/choose/none/error, feedUrl or choices}
    UI->>RC: POST /api/generate/feeds {feedUrl, topic}
    RC->>MF: checkAddAllowed(ip); add(visitor, feedUrl, title=null, topic)
    MF->>FS: findOrCreateVisitorFeed(feedUrl)
    MF-->>RC: MyFeedDto
    RC-->>UI: GeneratedFeedDto {feedId, topic}
```

**`com.rss.controller.GenerateController`** (new): `@RestController` under `/api/generate`.

- `POST /api/generate/resolve` — body `{ input, country?, lang? }`; applies `ResolveLimiter` per client IP (Requirement 9.1, 9.2), calls `InputResolver.classify`, then either `FeedApiService.detect` or `FeedApiService.load`, and returns one of:
  - `{ status: "resolved", feedUrl, title, kind }`
  - `{ status: "choose", choices: [{feedUrl, title, type}] }` (several feeds detected)
  - `{ status: "not_found" }` (Website_URL/YouTube_Handle, zero feeds detected)
  - a `FeedException` (mapped to 400 by the existing `ApiExceptionHandler`, Requirement 3.7)
- `GET /api/generate/preview?feedUrl=...` — loads and returns up to `rss.public.max-items` (or a dedicated, equally small `rss.generate.preview-items`) entries of the Feed_URL via `FeedApiService.load`, for the Generator/Builder preview before the visitor commits to saving (Requirement 9.3); rate-limited by the same `ResolveLimiter`.
- `POST /api/generate/feeds` — body `{ feedUrl, topic }`; calls `MyFeedService.checkAddAllowed` + a new `MyFeedService.addWithUniqueTopic(visitor, url, topic)` (thin wrapper described below) and returns the same `MyFeedDto` shape `/api/me/feeds` already returns, so the frontend can reuse existing My-feeds rendering.

No admin guard is needed: every `/api/generate/**` endpoint acts on behalf of the current (or newly created) Visitor, exactly like `/api/me/**`.

**`MyFeedService` addition** (small, additive):

```java
/** Like add(), but makes the topic unique for this visitor by appending " (2)", " (3)", ... */
public MyFeedDto addWithUniqueTopic(Visitor visitor, String url, String desiredTopic);
```

Implemented with the existing `subscriptionRepository.findByVisitorIdOrderByTopicAscCreatedAtAsc` (already loaded for `list()`) to compute the existing topic set, then delegates to the existing `add(visitor, url, null, uniqueTopic)`. No change to `add`'s signature or behavior; Requirement 4.3 (reuse existing Subscription if already followed) is already `add`'s behavior when the exact `(visitor, feedId)` pair exists — the uniqueness logic only affects the *topic name* chosen for a *new* Subscription, not whether one is created.

For the Builder (Requirement 5.2, 5.5), the frontend calls `addWithUniqueTopic` once (to mint the topic) and then calls the existing `POST /api/me/feeds` directly with the minted topic for every additional source — no new endpoint needed for "add another source to an existing Combined_Feed".

**`ResolveLimiter`**: a `RateLimiter` instance constructed in `GenerateController`, configured via `rss.generate.resolves-per-hour-per-ip` (default 30), mirroring `MyFeedService`'s `addLimiter` pattern exactly.

**Catalog**: `com.rss.service.Catalog` (new, pure data holder, analogous to `DefaultFeeds`):

```java
public final class Catalog {
    public record Entry(String name, List<String> categories, String feedUrl, String siteDomain) {}
    public static final List<Entry> ENTRIES = List.of( /* curated, verified sources */ );
    public static final List<String> CATEGORIES = List.of("News", "Business", "Technology", ...);
}
```

Served read-only by a new `GET /api/catalog` endpoint on `GenerateController` (or a small `CatalogController`) returning `{ categories, entries }` as a static, cacheable JSON response (`Cache-Control: public, max-age=3600`, same pattern as `SitemapController`). No persistence; entries are recompiled with the app, consistent with `DefaultFeeds`.

### Frontend

- **`pages/LandingPage.jsx`** (new): Hero, tabs (`Generator`, `Builder`), how-it-works, FAQ, `Catalog`, footer (reusing the existing footer markup/strings from `App.jsx`).
- **`components/Generator.jsx`** (new): the single-input flow — calls `generateService.resolve`, shows a "choose a feed" list when `status: "choose"`, then shows `ResultFeed` on success.
- **`components/Builder.jsx`** (new): a list of source rows, each going through the same resolve flow, plus a name field and a "Create combined feed" action; after creation, renders the same `MyFeedsManager`-style rows (reusing `FeedRulesForm` and the `TopicLinks` component already in `MyFeedsManager.jsx` — extracted into a shared component, see Testing Strategy/Error Handling notes) scoped to the new topic.
- **`components/ResultFeed.jsx`** (new): source name, `ArticleCard` grid from `/api/me/articles?topic=...`, the three Public_Link URLs with copy buttons (reusing the existing `LinkRow` pattern from `MyFeedsManager.jsx`, extracted into `components/LinkRow.jsx` for reuse), an "Add filters" button opening `FeedRulesForm`, and a static "Saved to My feeds" confirmation.
- **`components/Catalog.jsx`** (new): category sidebar + search box + card grid, each card either calling `onPickFeedUrl(entry.feedUrl)` or `onPickHelper(kind)` for the three helper cards.
- **`router.js` changes**: `homePath()` now points at the Landing Page; a new `readerPath()` returns `${BASE}reader`; `currentRoute()` recognizes `reader`, `reader/topic/...` etc. as the existing Reader_Area, and bare `BASE` as the new Landing Page route. `App.jsx`'s existing body becomes a `ReaderApp` component rendered for the `reader` route family; `main.jsx` chooses between `LandingPage` and `ReaderApp` based on `currentRoute()`.
- **`services/generateService.js`** (new, alongside `rssService.js`): `resolve(input, region)`, `preview(feedUrl)`, `createFeed(feedUrl, topic)`, `getCatalog()`.

## Data Models

No new tables or columns. This feature only adds request/response DTOs (Java `record`s, no persistence):

```java
// com.rss.dto.GenerateDtos
public record ResolveRequest(@NotBlank @Size(max = 500) String input, String country, String lang) {}
public record FeedChoice(String feedUrl, String title, String type) {}
public record ResolveResponse(String status, String feedUrl, String title, String kind, List<FeedChoice> choices) {}
public record CreateGeneratedFeedRequest(@NotBlank @Size(max = 500) String feedUrl, @NotBlank @Size(max = 100) String topic) {}
```

`InputResolver.Resolution` (described above) is an internal backend record, not exposed directly; `GenerateController` maps it into `ResolveResponse`.

The Catalog is a static, compiled-in list (`Catalog.Entry` records); no database representation.

## Correctness Properties

*A property is a characteristic or behavior that should hold true across all valid executions of a system — essentially, a formal statement about what the system should do. Properties serve as the bridge between human-readable specifications and machine-verifiable correctness guarantees.*

### Property 1: Classification is a total, deterministic function over accepted Inputs

For all non-blank Inputs of at most 500 characters, `InputResolver.classify` returns exactly one `InputKind`, and calling it twice with the same Input and the same default Search_Region returns an equal `Resolution`.

**Validates: Requirements 1.10, 1.11, 1.13**

### Property 2: Every http(s) Input is classified into exactly one of the seven URL-based kinds, and classification matches domain/path case-insensitively

For all Inputs that parse as an http or https URL, `InputResolver.classify` returns one of `YOUTUBE_CHANNEL`, `YOUTUBE_PLAYLIST`, `YOUTUBE_HANDLE`, `SUBREDDIT`, `REDDIT_USER`, `WEBSITE`, and the classification is unchanged when the Input's scheme, host, or recognized path/query segment is changed only in letter case.

**Validates: Requirements 1.2, 1.3, 1.4, 1.5, 1.6, 1.7, 1.9**

### Property 3: Non-URL, non-Reddit-pattern Inputs are always Keyword_Search

For all Inputs that do not parse as an http or https URL and do not match a `r/name`/`u/name` shape, `InputResolver.classify` returns `KEYWORD_SEARCH`.

**Validates: Requirements 1.8**

### Property 4: Built Feed_URLs are well-formed and host-correct

For all Inputs classified as `YOUTUBE_CHANNEL`, `YOUTUBE_PLAYLIST`, `SUBREDDIT`, `REDDIT_USER` or `KEYWORD_SEARCH`, the returned `feedUrl` parses as a valid URI with scheme `https` and host equal to `www.youtube.com`, `www.reddit.com` or `news.google.com` respectively, and for `KEYWORD_SEARCH` the `q`, `hl`, `gl` and `ceid` query parameters decode back to the original query and the expected country/language.

**Validates: Requirements 1.12, 1.14, 2.3, 2.4**

### Property 5: Dynamic segments are round-trip safe through percent-encoding

For all subreddit names, Reddit usernames, YouTube channel/playlist ids and keyword queries containing URL-reserved or non-ASCII characters, percent-decoding the corresponding segment of the built Feed_URL returns the original value unchanged.

**Validates: Requirements 1.12, 2.4**

### Property 6: Region defaulting and override are mutually exclusive and total

For all keyword queries, when no Search_Region is supplied the built Keyword_Search Feed_URL's `hl`/`gl`/`ceid` reflect the caller-supplied default region; when a Search_Region is supplied, they reflect exactly that region, regardless of what the default region was.

**Validates: Requirements 2.1, 2.2**

### Property 7: Topic uniqueness never collides and is stable when already unique

For all visitors with an arbitrary set of existing topic names and a desired topic name, `uniqueTopic` returns a name that is not a member of the existing set, and returns the desired name unchanged whenever it is already not a member of the existing set.

**Validates: Requirements 4.2, 4.7, 5.2**

## Error Handling

- **Classification rejects** (blank/too-long Input): `IllegalArgumentException` → existing `ApiExceptionHandler` → 400, same shape as other validation errors (`{ok:false, error:...}`).
- **Fetch/parse failure for a built Feed_URL** (Subreddit, Reddit_User, YouTube_Channel/Playlist, Keyword_Search): `FeedApiService.load` throws `FeedException` (e.g., 404 from Reddit for a nonexistent subreddit, or a private/blocked host from `UrlGuard`) → 400 via existing handler; `GenerateController` does not catch/rewrap it, preserving the existing error-shape contract and avoiding leaking a different message format (Requirement 3.7's "descriptive, no internal exception details" is already how `FeedException` messages are authored today).
- **Website_URL / YouTube_Handle with zero detected feeds**: not an exception — `ResolveResponse{status:"not_found"}`, HTTP 200, so the frontend can show "No feed found on that site" without treating it as a server error (Requirement 3.6).
- **Website_URL / YouTube_Handle with multiple feeds**: `ResolveResponse{status:"choose", choices}`, HTTP 200 (Requirement 3.5).
- **SSRF-guarded targets** (private/loopback/link-local/non-http(s)): `UrlGuard.validate` throws `FeedException` before any connection, for both the direct-load and the detect path, since both ultimately call `FeedFetcher.fetch` → `UrlGuard.validate` (Requirement 3.8, 3.9) — no new guard code needed, this is existing behavior exercised through the new entry points.
- **Rate limit exceeded** (`ResolveLimiter`, or `MyFeedService.checkAddAllowed`): existing `TooManyRequestsException` → existing handler → 429 with `Retry-After`, matching the pattern already used by `MyFeedController.add` and `PublicTopicController`.
- **Visitor feed limit reached** (`rss.visitor.max-feeds`) when creating a Generated_Feed or adding a Builder source: existing `IllegalStateException` → 409, unchanged.
- **Builder: duplicate source added twice**: existing `IllegalStateException("You already follow this feed")` from `MyFeedService.add`, surfaced as-is; the frontend treats it as "already added" rather than a hard failure.
- **Catalog entry whose feed later breaks**: out of band — Requirement 7.8 only requires the entry to have been verified at the time it was added; a later failure surfaces through the normal resolve-error path when a visitor picks it, with no special catalog-specific handling.

## Testing Strategy

**Unit and property tests (backend, JUnit + jqwik, following `feed-quality-filters`'s pattern):**

- `InputResolverTest` — example-based unit tests for each documented example in Requirement 1 (a `/channel/UC...` URL, a `?list=...` URL, an `@handle` URL, `r/name`, `/r/name`, a reddit.com URL, `u/name`, a bare keyword phrase, a direct `.xml` feed URL candidate treated as Website_URL per the design note) plus the five jqwik property tests below (Properties 1–6), tagged `// Feature: feed-generator-site, Property N: ...`, each run at least 100 iterations with generators for arbitrary printable-Unicode strings, constrained-length strings, and crafted URL shapes.
- `MyFeedServiceUniqueTopicTest` — unit tests for empty topic set, one collision, multiple collisions, case-sensitivity of comparison (topics are compared exactly, as `Subscription.topic` already is elsewhere), plus the jqwik property test for Property 7 using a generated `Set<String>` of existing topics and a generated desired name.
- `GenerateControllerTest` (`@WebMvcTest` or `@SpringBootTest` with mocked `FeedApiService`) — integration-style examples: resolve → ok/choose/not_found/error for each Input_Kind category, rate-limit 429, feed creation 201 with unique-topic behavior, SSRF-guarded host rejected end-to-end. These are examples, not properties, because they exercise mocked external behavior (Reddit/YouTube/Google News are external services) rather than pure logic — consistent with the "When NOT to use PBT" guidance for integration points.

**Frontend tests:** component smoke tests for `Generator`, `Builder`, `Catalog` and `ResultFeed` (render, basic interaction: typing an Input and clicking "Create feed" calls the service; selecting a catalog card populates the Hero input), plus a router test confirming `/`, `/reader`, `/reader/topic/...`, `/topic/...`, `/source/...`, `/my/...` all resolve to the expected route objects. These are example-based; there is no universal property to state about React rendering, consistent with the design-document guidance to skip PBT for UI rendering.

**Manual/operational checks (not automated tasks):** catalog entries are verified to load as real feeds once, at the time they are authored (Requirement 7.8); sitemap/robots.txt content is eyeballed against the production domain after deployment.

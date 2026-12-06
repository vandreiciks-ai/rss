# Design Document: Custom Feed Builder

## Overview

This feature adds a self-service, rss.app-style feed builder on top of the existing feed pipeline:

1. **Custom_Feed management** — a Visitor-owned entity (`CustomFeed`) with a name, a `Feed_Token`, change/access timestamps, a set of **sources** (`CustomFeedSource`, each pointing at a shared `Feed` row reused from `FeedService.findOrCreateVisitorFeed`) and its own **Custom_Rules**, stored in the existing, already-reusable `FeedRules` embeddable (`feed-quality-filters` Requirement 4.20/4.48).
2. **Read-time filtering** (`CustomFeedFilter`) — a pure pipeline that turns a Custom_Feed's stored `Article` rows into an ordered list of **Output_Items**, reusing `FeedRuleEngine`, `Deduplicator` and `SourceCapSelector` unchanged, plus one new per-article flag (`Article.dateFromFeed`) so "require date" has a real signal to test.
3. **Public output** (`PublicFeedController` / `FeedRenderer`) — unguessable per-feed URLs serving RSS 2.0, Atom 1.0 and JSON Feed 1.1, with caching, CORS, rate limiting and privacy headers, independent of the visitor cookie.
4. **"My feeds" integration** — Custom_Feeds appear as ordinary-looking sections/pages in the Visitor's private area, built from the same `CustomFeedFilter`, without touching the existing `/api/me/*` code path at all.
5. **The Builder** — a frontend panel generalizing the existing admin `FeedRulesForm` (`FeedManager.jsx`) into a shared component, plus Sources/Preview/Share UI.

The design keeps every existing read path untouched: `ArticleRepository`'s `MAIN_FEEDS`-scoped queries, `/api/me/*` (`MyFeedService`, `MyFeedController`), and the existing `feed-quality-filters` tests (`VisitorPrivacyRepositoryTest`, `VisitorPrivacyAndDefaultsTest`) are not modified. All new filtering happens in a new, independent Java pipeline over `Article` rows already fetched by new, dedicated repository methods — exactly the same pattern `feed-quality-filters` used for `ArticleService`.

Everything introduced is additive: new tables (`custom_feeds`, `custom_feed_sources`, plus the `FeedRules` collection tables reused via a second `@Embedded` group), one new nullable `Article` column, new config properties with safe defaults, and a brand-new URL space (`/f/**`, `/api/me/custom-feeds/**`) that cannot collide with anything existing.

## Architecture

```mermaid
flowchart TD
    subgraph "Builder (frontend)"
        UI[Builder panel] -->|CRUD, draft rules| CFC[CustomFeedController<br/>/api/me/custom-feeds]
        UI -->|debounced| PREV[Preview endpoint]
    end

    subgraph "Ownership & config (cookie-authenticated)"
        CFC --> CFS[CustomFeedService]
        CFS --> CF[(custom_feeds)]
        CFS --> CFSRC[(custom_feed_sources)]
        CFS -->|reuse| FS[FeedService.findOrCreateVisitorFeed]
        PREV --> CFF1[CustomFeedFilter]
    end

    subgraph "Public output (no cookie)"
        READER[Any feed reader] --> PFC[PublicFeedController<br/>/f/{token}.xml .atom .json]
        PFC -->|rate limit, ETag, cache| CFF2[CustomFeedFilter]
        CFF2 --> AR[(articles, via new paged repo queries)]
        PFC --> FR[FeedRenderer<br/>RSS / Atom / JSON Feed]
    end

    subgraph "Reused, unchanged pure logic"
        CFF1 --> RULE[FeedRuleEngine<br/>Hide posts / Whitelist-Blacklist / cleanTitle]
        CFF2 --> RULE
        RULE --> DEDUP[Deduplicator]
        DEDUP --> CAP[SourceCapSelector]
    end

    subgraph "My feeds (unchanged)"
        MYFC[MyFeedController /api/me/*] --> MYFS[MyFeedService]
        MYFS --> AR2[(articles, existing findByFeeds/findSectionByFeeds)]
    end

    subgraph "Write path (unchanged + one new flag)"
        FEED[FeedService.toArticle] --> DATEFLAG[Article.dateFromFeed]
    end
```

### Why a new filter pipeline instead of extending `ArticleService`

`ArticleService` is scoped to `MAIN_FEEDS` topic/source pages and already encodes topic/region semantics that do not apply to a Custom_Feed (which is a set of arbitrary `Feed` ids, not a topic). Reusing its *pure* building blocks (`FeedRuleEngine`, `Deduplicator`, `SourceCapSelector`) but driving them from a new, small `CustomFeedFilter` + new repository queries keeps `ArticleService` and the `MAIN_FEEDS` boundary completely unchanged, which is what keeps Requirement 10.9 and the existing `feed-quality-filters` privacy tests valid without modification.

### Why Custom_Rules reuse `FeedRules` as a second embedded group

`feed-quality-filters` Requirement 4.20/4.48 already designed `FeedRules` to be reusable for a "later phase" where a Visitor sets rules on their own feeds. Rather than inventing a parallel rules structure, `CustomFeed` gets its own `@Embedded FeedRules rules` field (new element-collection tables, e.g. `custom_feed_include_keywords`, parallel to `feed_include_keywords`). `hideDuplicateDescriptions` is accepted by the shared embeddable but is force-set to `false` on every Custom_Rules write (Requirement 3.3), since the per-feed "already stored descriptions of this feed" history that rule needs does not make sense across several merged sources at read time. All validation (`FeedRuleEngine.sanitizeList`, the 50/100 limits, the Keyword_Fields-required-when-Keywords-present rule) is the exact code `FeedService.updateRules` already calls — `CustomFeedService.updateRules` calls the same static helpers, not a copy.

### Why filtering happens at read time, not at write time

Custom_Feed rules, unlike admin `Feed_Rules`, must apply to articles that already exist (Requirement 4, "read time on stored articles... never affect other visitors or main feeds"). This is architecturally the same problem `feed-quality-filters` solved for cross-source duplicate removal and the per-source cap: a pure post-filter over an already-fetched `List<Article>`. `CustomFeedFilter` is that post-filter, generalized to also run the Hide_Posts_Group, Whitelist/Blacklist and title-cleanup steps (previously write-time-only in `FeedService`) at read time instead. Running `FeedRuleEngine`'s pure functions at read time is safe: they were already pure and side-effect-free; the only change is *when* they run, not *what* they compute.

### Ordering inside `CustomFeedFilter` (Requirement 4.1)

1. **Hide_Posts_Group** against the stored article (`requireImage`→`imageUrl != null`, `requireDescription`→`summary` non-blank, `requireSecureLink`→link scheme, `requireDate`→`dateFromFeed != Boolean.FALSE`). `hideDuplicateDescriptions` is always `false` for Custom_Rules so this clause never triggers.
2. **Whitelist/Blacklist**, matched against the stored (pre-title-cleanup) `title`, `summary`, `link`, `imageUrl` — the same four fields `Keyword_Field` already names, just read from `Article` instead of `RawEntry`.
3. **Title cleanup** (`FeedRuleEngine.cleanTitle`, using `article.getSourceName()` as the Source) — omit if blank.
4. **Duplicate removal** (`Deduplicator.removeNearDuplicates`, on the *cleaned* titles) — a new, tiny `Article`-copy-with-replaced-title step is needed because `Deduplicator` reads `Article.getTitle()` directly; see Components below.
5. **Per-source cap** (`SourceCapSelector.capPerSource`, unchanged, reused byte-for-byte).
6. **Item limit** (take first `N`).

## Components and Interfaces

### New entities (`com.rss.entity`)

```java
@Entity
@Table(name = "custom_feeds",
        uniqueConstraints = @UniqueConstraint(name = "uk_custom_feed_token", columnNames = "token"),
        indexes = @Index(name = "idx_custom_feed_visitor", columnList = "visitorId"))
class CustomFeed {
    Long id;
    Long visitorId;
    String name;            // length 100
    String token;            // 32 base64url chars, unique
    Instant createdAt;
    Instant updatedAt;       // bumped on rename, rules change, token regen
    Instant lastAccessedAt;  // bumped (<=1x/hour) by a public fetch; Requirement 11.1
    @Embedded FeedRules rules = new FeedRules(); // own @CollectionTable names, see below
}

@Entity
@Table(name = "custom_feed_sources",
        uniqueConstraints = @UniqueConstraint(name = "uk_custom_feed_source", columnNames = {"customFeedId", "feedId"}))
class CustomFeedSource {
    Long id;
    Long customFeedId;
    Long feedId;
    Instant createdAt;
}
```

`CustomFeed.rules` reuses the `FeedRules` class as-is but needs distinct `@CollectionTable` names from `Feed.rules`'s tables. Rather than annotating two different table sets on one `@Embeddable` (not possible with a single mapping), `FeedRules` gains `@AttributeOverride`-style overrides at the point of embedding using JPA's `@AssociationOverride`/`@CollectionTable` override via `@Embedded` + explicit `@AttributeOverrides` is not sufficient for collection tables, so the collections inside `FeedRules` are redeclared with `@CollectionTable(name = "...")` left as-is on `Feed`, and `CustomFeed` instead embeds a **new, separate but structurally identical** `@Embeddable` wrapper is avoided by using Hibernate's documented mechanism: `@AttributeOverride` cannot rename a `@CollectionTable`, but `@Embedded` + per-field `@CollectionTable` override **is** supported via `@AssociationOverride(name = "...", joinTable = @JoinTable(...))` for `@ElementCollection`s declared inside an `@Embeddable`. Concretely:

```java
@Embedded
@AssociationOverrides({
    @AssociationOverride(name = "includeKeywords", joinTable = @JoinTable(name = "custom_feed_include_keywords", joinColumns = @JoinColumn(name = "custom_feed_id"))),
    @AssociationOverride(name = "excludeKeywords", joinTable = @JoinTable(name = "custom_feed_exclude_keywords", joinColumns = @JoinColumn(name = "custom_feed_id"))),
    @AssociationOverride(name = "includeKeywordFields", joinTable = @JoinTable(name = "custom_feed_include_keyword_fields", joinColumns = @JoinColumn(name = "custom_feed_id"))),
    @AssociationOverride(name = "excludeKeywordFields", joinTable = @JoinTable(name = "custom_feed_exclude_keyword_fields", joinColumns = @JoinColumn(name = "custom_feed_id"))),
    @AssociationOverride(name = "cleanupPatterns", joinTable = @JoinTable(name = "custom_feed_cleanup_patterns", joinColumns = @JoinColumn(name = "custom_feed_id")))
})
private FeedRules rules = new FeedRules();
```

This keeps `FeedRules` itself (its fields, getters, `copy()`, defaulting of Keyword_Fields) completely unchanged — Requirement 3.10 — while giving `CustomFeed` its own backing tables. (If `@AssociationOverride` proves awkward for `@OrderColumn` lists in the implementation step, the fallback is a `CustomFeedRules` wrapper `@Embeddable` that *contains* a `FeedRules` via composition with its own collection tables and delegates every method to it; either approach is schema-compatible with the design above and does not change `FeedRules`'s public contract.)

### `Article` entity — one new column

```java
@Column // nullable, no default — Requirement 5.2
private Boolean dateFromFeed;
```

Set in `FeedService.toArticle` (one new line): `article.setDateFromFeed(entry.timestamp() != null);`. Nothing else in `FeedService`, `ArticleRepository`'s existing queries, or `uid`/`publishedAt` computation changes (Requirement 5.4).

### `CustomFeedRulesLoader` (new, `com.rss.service`, mirrors `FeedRulesLoader`)

```java
@Service
class CustomFeedRulesLoader {
    @Transactional(readOnly = true)
    Optional<CustomFeedSnapshot> load(Long customFeedId); // detached: id, visitorId, name, token, timestamps,
                                                           // rules.copy(), List<Long> sourceFeedIds
}
```

Loaded inside a transaction and copied to a plain record before being handed to code that runs without a session (the public controller thread, the preview endpoint after the HTTP boundary) — same rationale and same pattern as `FeedRulesLoader`/`FeedRules.copy()` (Requirement 10.10), which exists specifically because lazy element collections threw `LazyInitializationException` in production.

### `CustomFeedService` (new, `com.rss.service`)

```java
@Service
class CustomFeedService {
    CustomFeedSummary create(Visitor owner, String name);                     // 1.1, 1.3, 1.4
    CustomFeedSummary rename(Visitor owner, Long id, String name);            // 1.5
    void delete(Visitor owner, Long id);                                     // 1.6
    List<CustomFeedSummary> list(Visitor owner);                             // 1.8
    CustomFeedDetail get(Visitor owner, Long id);                            // 2.11, 10.3
    CustomFeedDetail addSource(Visitor owner, Long id, String url, String clientIp); // 2.1-2.6
    void removeSource(Visitor owner, Long id, Long feedId);                   // 2.7
    FeedRulesDto getRules(Visitor owner, Long id);
    FeedRulesDto updateRules(Visitor owner, Long id, FeedRulesDto dto);       // 3.1-3.9
    CustomFeedDetail regenerateToken(Visitor owner, Long id);                 // 9.1, 9.3
    List<ArticleDto> preview(Visitor owner, Long id, FeedRulesDto draftRules, int limit); // 13.6
}
```

- `create`/`rename` validate the name exactly like the Builder's form (trim, 1-100 chars) and reuse a small `CustomFeedService.sanitizeName` helper; `create` enforces `rss.custom.max-feeds-per-visitor` via `customFeedRepository.countByVisitorId`.
- `addSource` resolves the URL via the **existing, unmodified** `FeedService.findOrCreateVisitorFeed(url)` (Requirement 2.1), so a URL already known as a main feed or another visitor's feed is reused and not re-fetched; it then enforces, in order: the per-IP `RateLimiter` (reusing the same class `MyFeedService` uses, Requirement 2.6, checked **before** calling `findOrCreateVisitorFeed` so a blocked request never fetches a URL), the per-feed `rss.custom.max-sources-per-feed` count, the per-visitor aggregate `rss.custom.max-sources-per-visitor` count (sum across the owner's `CustomFeed`s, via a `count(*)` query joined on `visitorId`), and the duplicate-source check (`uk_custom_feed_source` unique constraint, caught as `DataIntegrityViolationException` and turned into the same message as `IllegalStateException`-style duplicate reporting, exactly like `FeedService.createFeed`'s existing duplicate-URL race handling).
- `updateRules` calls `FeedRuleEngine.sanitizeList` + the same two length/size checks and the same Keyword_Fields-required check already in `FeedService.updateRules`, factored out (see Error Handling) into a shared `FeedRulesValidation.validate(...)` static helper used by **both** `FeedService.updateRules` and `CustomFeedService.updateRules`, so admin behavior is provably unchanged (Requirement 14.5) and Custom_Rules validation is provably identical (Requirement 3.6). It force-clears `hideDuplicateDescriptions` to `false` before saving (Requirement 3.3) and leaves the stored rules untouched on any validation failure, since validation runs entirely before any field is mutated on the managed entity (Requirement 3.7).
- `regenerateToken` generates a new token with the same `SecureRandom`-based helper `VisitorService` uses for visitor tokens (24 raw bytes, `Base64.getUrlEncoder().withoutPadding()`), retrying on the (practically impossible) unique-constraint collision, and bumps `updatedAt`.
- `preview` applies `CustomFeedFilter` to the **draft** `FeedRulesDto` (not yet saved) over the feed's current sources, capped at the requested `limit` (≤20 per Requirement 13.6) and subject to `rss.custom.preview-per-minute-per-visitor` (Requirement 10.8).
- Every method first loads the `CustomFeed` filtered by `visitorId = owner.getId()`; a feed owned by someone else is indistinguishable from a non-existent one (`NoSuchElementException`, mapped to 404 by the existing `ApiExceptionHandler`) — Requirement 10.3.

### `CustomFeedFilter` (new, pure, `com.rss.service`)

```java
final class CustomFeedFilter {
    static List<Article> apply(List<Article> rankedArticles, FeedRules rules, double dedupThreshold, int maxPerSource);
}
```

Single composed pass, in the order described under Architecture:
1. `rankedArticles.stream().filter(a -> FeedRuleEngine.passesHidePostsGroup(rules, toRawEntry(a), Set.of()) && FeedRuleEngine.passesKeywordLists(rules, toRawEntry(a)))` — `toRawEntry(Article a)` is a tiny private mapper `new RawEntry(a.getTitle(), a.getSummary(), a.getLink(), a.getImageUrl(), a.dateFromFeed() == Boolean.FALSE ? null : Instant.EPOCH)`. Reusing `passesHidePostsGroup`'s `requireDate` clause (`publishedAt() == null` ⇒ reject) this way means: `dateFromFeed == FALSE` maps to "no date" (rejected when `requireDate` is on), and `dateFromFeed == TRUE` or `null` maps to "has a date" (any non-null `Instant`, value irrelevant) — exactly Requirement 4.6/5.3 without needing a second overload of `passesHidePostsGroup`. `existingNormalizedDescriptions` is always `Set.of()` since `hideDuplicateDescriptions` is always `false` for Custom_Rules.
2. For surviving articles, compute the cleaned title via `FeedRuleEngine.cleanTitle(rules, a.getSourceName(), a.getTitle())`; drop the article if blank; otherwise produce a lightweight **title-overridden view** — not a mutated `Article` (never persisted, never shared) — via a tiny copy constructor/record wrapper `TitledArticle` is avoided by instead giving `Article` a package-private, non-persistent `withDisplayTitle` is avoided too (keeps the entity simple); instead `CustomFeedFilter` keeps a `Map<Long, String> cleanedTitles` keyed by article id, and `Deduplicator.removeNearDuplicates` gets a tiny new overload:

```java
// in Deduplicator — additive overload, existing one-arg-list overload unchanged
public static List<Article> removeNearDuplicates(List<Article> rankedArticles, double threshold,
                                                  Function<Article, String> titleFn);
```

   The existing two-argument method becomes a one-line call to this new overload with `Article::getTitle`, so every existing caller and existing property/unit test for `Deduplicator` is unaffected; `CustomFeedFilter` calls the three-argument form with `a -> cleanedTitles.get(a.getId())`.
3. `SourceCapSelector.capPerSource(deduped, maxPerSource)` — unchanged, called as-is.
4. The caller (`CustomFeedReader`, below) applies the item limit after paging; `CustomFeedFilter.apply` itself returns the full filtered list for the rows it was given, so it composes correctly across pages (Requirement 4.20, 6.2).

The final title shown in an `Output_Item` is read back from `cleanedTitles` by the renderer/`ArticleDto` builder, not by mutating `Article`.

### `CustomFeedReader` (new, `com.rss.service`) — paging/backfill

```java
@Service
class CustomFeedReader {
    List<Article> page(List<Long> sourceFeedIds, FeedRules rules, int offset, int size); // Requirement 6
}
```

Mirrors `ArticleService.dedupPage`'s backfill loop almost exactly, generalized to also run `CustomFeedFilter` (not just `Deduplicator`) per chunk, and bounded by `Scan_Limit`:

```java
List<Article> all = new ArrayList<>();
int scanned = 0;
for (int p = 0; ; p++) {
    List<Article> chunk = articleRepository.findByFeedIdsPage(sourceFeedIds, PageRequest.of(p, CHUNK));
    all.addAll(chunk);
    scanned += chunk.size();
    List<Article> filtered = CustomFeedFilter.apply(all, rules, dedupThreshold, maxPerSource);
    if (filtered.size() >= offset + size || chunk.size() < CHUNK || scanned >= scanLimit) {
        return slice(filtered, offset, size); // Requirement 6.4, 6.5
    }
}
```

`findByFeedIdsPage` is a new `ArticleRepository` query (below), ordered `publishedAt desc, id desc` — deliberately **not** reusing `findByFeeds` (which exists for `/api/me` and stays untouched) even though the SQL shape is similar, to keep `/api/me`'s query method free of any new caller (Requirement 12.5/10.9 isolation by construction, not by convention). A `LinkedHashMap<Long, Article>` keyed by `id` dedupes any article row returned twice across chunk boundaries (Requirement 6.6) before it reaches `CustomFeedFilter`.

### New `ArticleRepository` query (additive)

```java
@Query("select a from Article a where a.feedId in :feedIds order by a.publishedAt desc, a.id desc")
List<Article> findByFeedIdsPage(@Param("feedIds") Collection<Long> feedIds, Pageable pageable);
```

(Same shape as the existing `findByFeeds`, intentionally duplicated rather than shared — see above. No change to `MAIN_FEEDS`, `findByFeeds`, or any existing query.)

### `PublicFeedController` (new, `com.rss.controller`) and `PublicFeedService` (new, `com.rss.service`)

```java
@RestController
class PublicFeedController {
    @GetMapping(value = "/f/{token}.xml")  ResponseEntity<String> rss(@PathVariable String token, WebRequest req, HttpServletRequest http);
    @GetMapping(value = "/f/{token}.atom") ResponseEntity<String> atom(...);
    @GetMapping(value = "/f/{token}.json") ResponseEntity<String> json(...);
}
```

Each handler:
1. Checks the per-IP `RateLimiter` (`rss.custom.public.requests-per-minute-per-ip`) **before** anything else (Requirement 7.16).
2. Validates the token shape with a regex (`^[A-Za-z0-9_-]{32}$`); on mismatch, returns 404 immediately — **no repository call** (Requirement 7.6).
3. Looks up the `CustomFeed` by token through `PublicFeedService`, which keeps a small in-process cache (`Caffeine`-free, a `ConcurrentHashMap<String, CachedFeed>` is enough given the existing codebase's style — see `RateLimiter`) keyed by token, valid for `rss.custom.cache-seconds`, storing the resolved `CustomFeed` snapshot and its already-computed `Output_Items`; invalidated by a version stamp (`updatedAt`) so a rename/rule-change/regenerate is reflected within one cache lifetime at most, and a regenerate additionally removes the **old** token's cache entry immediately (Requirement 9.2 — regeneration changes the map key, so the old key is simply gone, not merely stale).
4. On a cache miss, checks the per-token `RateLimiter` (`rss.custom.public.requests-per-minute-per-token`), then calls `CustomFeedReader.page(sourceFeedIds, rules, 0, maxItems)`, computes `ETag`/`Last-Modified`, and stores the triple (items, etag, lastModified) in the cache.
5. Evaluates `If-None-Match`/`If-Modified-Since` (Spring's `WebRequest.checkNotModified(etag, lastModified)` — the same idiom Spring MVC controllers use elsewhere) and returns 304 when unchanged.
6. Calls `FeedRenderer.rss/atom/json(feedName, baseUrl, documentSelfUrl, items)`.
7. Sets `Cache-Control`, `Access-Control-Allow-Origin: *`, `X-Robots-Tag: noindex, nofollow`, `X-Content-Type-Options: nosniff` on every response including 404/429 (404 gets `max-age=60`, Requirement 7.9).
8. Schedules the "record access" write (Requirement 11.1) through a tiny debouncer identical in spirit to `VisitorService.touch`: only writes `lastAccessedAt` when the stored value is more than an hour old.

`OPTIONS` is handled by Spring's default CORS support once `CorsConfig`'s mapping is extended (see below); `HEAD` is handled automatically by Spring MVC for any `@GetMapping`.

### `FeedRenderer` (new, pure-ish, `com.rss.feed`)

```java
final class FeedRenderer {
    static String rss(String title, String selfUrl, String siteUrl, List<RenderItem> items);
    static String atom(String title, String selfUrl, String siteUrl, List<RenderItem> items);
    static String json(String title, String selfUrl, String siteUrl, List<RenderItem> items);
    static String etag(List<RenderItem> items); // Requirement 7.7, 8.9
}
record RenderItem(String uid, String title, String link, String summary, String imageUrl,
                   String sourceName, String sourceDomain, Instant publishedAt) {}
```

`RenderItem` is the public-safe projection of `Output_Item` — deliberately excludes `feedId`, `id`, `topic`, and anything owner/token-related (Requirement 8.6). XML text/attribute escaping and XML-1.0-invalid-character stripping is one shared pure function (`XmlText.escape(String)`, next to `Html.java`/`LinkCleaner.java` in `com.rss.feed`), used by both `rss()` and `atom()`. `etag()` is `"\"" + sha256(items.stream().map(i -> i.uid()+"|"+i.title()+"|"+i.link()+"|"+i.publishedAt()).collect(joining("\n"))) + "\""`, reusing the same SHA-256 helper pattern already used in `FeedService`/`VisitorService`.

### `CustomFeedController` (new, `com.rss.controller`) — `/api/me/custom-feeds`

Mirrors `MyFeedController`'s cookie-only pattern (no `AdminGuard` involved anywhere in this feature):

```java
@RestController
@RequestMapping("/api/me/custom-feeds")
class CustomFeedController {
    GET    ""                          -> list()                         // current() only, empty list if no visitor
    POST   ""                          -> create(name)                   // currentOrCreate()
    PATCH  "/{id}"                     -> rename(name)
    DELETE "/{id}"                     -> delete()
    GET    "/{id}"                     -> get()                          // sources + rules + urls
    POST   "/{id}/sources"             -> addSource(url)                 // currentOrCreate() + checkAddAllowed(ip)
    DELETE "/{id}/sources/{feedId}"    -> removeSource()
    GET    "/{id}/rules"               -> getRules()
    PUT    "/{id}/rules"               -> updateRules(dto)
    POST   "/{id}/preview"             -> preview(dto, limit)            // draft rules in body
    POST   "/{id}/regenerate-token"    -> regenerateToken()
    GET    "/{id}/articles"            -> articles(page, size)           // Requirement 12.2, paged "my" view
}
```

Every response sets `Cache-Control: no-store` (Requirement 10.7) via a small `@ControllerAdvice`-free helper (`ResponseEntity.ok().cacheControl(CacheControl.noStore())...`), consistent with how `SitemapController` already sets cache headers explicitly rather than through a filter.

### Controllers touched (minimally)

- **`CorsConfig`**: add a second mapping, `registry.addMapping("/f/**").allowedOrigins("*").allowedMethods("GET", "HEAD", "OPTIONS")` — separate from the existing `/api/**` mapping (which keeps its specific `allowedOrigins` and stays credentialed-origin-based); `/f/**` is intentionally public/anonymous (Requirement 7.10).
- **`SitemapController.robots()`**: add one line, `"Disallow: " + context + "/f/\n"` (Requirement 7.12); `sitemap()` is not touched since it never lists `/my/` or `/f/` pages (Requirement 7.12, 12.4 fall out for free — the sitemap only ever enumerates `topics()`/sources).
- **`SpaController`**: add `"/my/custom/**"` to the existing `@GetMapping({"/topic/**", "/source/**", "/my/**"})` — actually already covered since `/my/**` is already in that list; no change needed (verified against the existing mapping above; `/my/custom/{id}` already forwards to `index.html`).
- **`VisitorCleanup`**: see Data Models/Error Handling — the orphan-feed query and the stale-visitor query both gain one clause.
- **`FeedService`**: `toArticle` gains the one-line `dateFromFeed` assignment; `deleteFeed` gains a second existence check (`customFeedSourceRepository.existsByFeedId(id)`) alongside the existing `subscriptionRepository.existsByFeedId(id)` so a main feed used by a Custom_Feed is demoted instead of deleted (Requirement 11.5), exactly mirroring the existing `Subscription` branch.

### Frontend

- **`FeedRulesForm`** (extracted from `FeedManager.jsx`) becomes a standalone, reusable component `components/FeedRulesForm.jsx` accepting `{ title, load, save, hiddenOptions, onClose }` props; `FeedManager.jsx`'s inline `FeedRulesForm` is replaced by an import with `hiddenOptions={[]}`, `load={() => rssService.getFeedRules(feed.id)}`, `save={(r) => rssService.updateFeedRules(feed.id, r)}` — pixel- and behavior-identical to today (Requirement 13.9).
- **`CustomFeedsManager.jsx`** (new), opened from a new "Custom feeds" header button next to "My feeds" (`App.jsx`, one more `togglePanel('custom')` button + one more conditional render, mirroring the existing `MyFeedsManager`/`FeedManager` wiring exactly):
  - A list of the Visitor's Custom_Feeds with create/rename/delete (confirmation dialog on delete).
  - Per-feed: **Sources** (URL input + Find feeds + table, copied from `MyFeedsManager`'s existing add/detect flow), **Filters** (`<FeedRulesForm hiddenOptions={['hideDuplicateDescriptions']} load={previewAwareLoad} save={...} />`), **Preview** (debounced 500 ms re-fetch of `POST /{id}/preview` on draft-rule changes, rendered with the existing `ArticleCard`), **Share** (three URLs + copy buttons + "Regenerate link" with a confirm dialog, Requirement 9.4).
- **`rssService.js`**: new methods `getCustomFeeds`, `addCustomFeed`, `renameCustomFeed`, `deleteCustomFeed`, `getCustomFeed`, `addCustomFeedSource`, `removeCustomFeedSource`, `getCustomFeedRules`, `updateCustomFeedRules`, `previewCustomFeed`, `regenerateCustomFeedToken`, `getCustomFeedArticles` — same `request(axios...)` wrapper as every existing method.
- **`App.jsx`**: Custom_Feed sections are fetched alongside `mySections` (one more `Promise.allSettled` branch calling a new `rssService.getMyCustomFeedSections()` → `GET /api/me/custom-feeds` enriched with a small items preview, or simply one call per feed capped at `rss.custom.max-feeds-per-visitor` ≤ 10) and rendered with the existing `TopicSection` component using `personal` styling (Requirement 12.1); each links to `/my/custom/{id}`.
- **`router.js`**: add `myCustomFeedPath = (id) => \`${BASE}my/custom/${id}\`` and extend the route regex's alternation with `my/custom`, mirroring `my/feed`; `TopicPage.jsx` gains a `kind === 'my-custom'` branch calling `rssService.getCustomFeedArticles(id, page, size)`, parallel to the existing `my-feed` branch.

## Data Models

### `custom_feeds` table

| column | type | notes |
|---|---|---|
| id | bigint PK | |
| visitor_id | bigint, not null, indexed | FK by convention only (no FK constraint, matching `Subscription.visitorId`/`feedId` style) |
| name | varchar(100) not null | |
| token | varchar(32) not null, unique | |
| created_at | timestamp not null | |
| updated_at | timestamp not null | |
| last_accessed_at | timestamp, nullable | null until first public fetch |
| (FeedRules columns) | five booleans + `autoCleanSourceName` | `@Embedded`, same column names as `Feed.rules`, different table (same entity type, different owning table — no collision) |

### `custom_feed_sources` table

| column | type | notes |
|---|---|---|
| id | bigint PK | |
| custom_feed_id | bigint not null, indexed | |
| feed_id | bigint not null | points at the shared `feeds` table |
| created_at | timestamp not null | |
| unique (custom_feed_id, feed_id) | | Requirement 2.3 enforced at the DB level too |

### New collection tables (via the `FeedRules` embedding, Requirement 3.1)

`custom_feed_include_keywords`, `custom_feed_exclude_keywords`, `custom_feed_include_keyword_fields`, `custom_feed_exclude_keyword_fields`, `custom_feed_cleanup_patterns` — same column shapes as their `feed_*` counterparts, keyed by `custom_feed_id`.

### `Article` — one new column

`date_from_feed` — `tinyint(1)`/boolean, **nullable**, **no column default** (Requirement 5.2: existing rows read back `null`, which `CustomFeedFilter`'s `requireDate` handling treats as "has a date", Requirement 5.3). No index needed: it is only read as part of already-loaded rows, never filtered at the SQL level.

### DTOs (new, `com.rss.dto`)

```java
record CustomFeedSummary(Long id, String name, int sourceCount, String rssUrl, String atomUrl, String jsonUrl,
                          Instant createdAt, Instant updatedAt);
record CustomFeedSourceDto(Long feedId, String url, String title, Instant lastFetchedAt, String lastError);
record CustomFeedDetail(Long id, String name, List<CustomFeedSourceDto> sources, FeedRulesDto rules,
                         String rssUrl, String atomUrl, String jsonUrl, Instant createdAt, Instant updatedAt);
record CreateCustomFeedRequest(@NotBlank @Size(max = 100) String name);
record AddCustomFeedSourceRequest(@NotBlank @Size(max = 500) String url);
```

`rssUrl`/`atomUrl`/`jsonUrl` are computed as `{baseUrl}/f/{token}.{ext}` using the same `rss.site.base-url`-or-request-derived base URL helper `SitemapController.baseUrl` already implements — extracted into a tiny shared `SiteUrls.baseUrl(HttpServletRequest, String configured)` static so both controllers call one implementation (no behavior change to `SitemapController`).

### Configuration (`application.properties`)

```properties
# Custom feed builder (Requirement 14.1)
# Maximum Custom_Feeds one visitor may own.
rss.custom.max-feeds-per-visitor=10
# Maximum sources in one Custom_Feed.
rss.custom.max-sources-per-feed=20
# Maximum sources across all of one visitor's Custom_Feeds combined.
rss.custom.max-sources-per-visitor=50
# Items returned in a public feed document.
rss.custom.feed-items=50
# Maximum items from one source inside a Custom_Feed (after duplicate removal).
rss.custom.max-per-source=10
# Maximum stored article rows scanned to build one Custom_Feed result.
rss.custom.max-scan-rows=2000
# How long a computed public feed result is reused before being recomputed.
rss.custom.cache-seconds=60
# Cache-Control max-age sent on public feed responses.
rss.custom.public.max-age-seconds=300
# Public feed request rate limit per client IP.
rss.custom.public.requests-per-minute-per-ip=120
# Public feed request rate limit per feed token.
rss.custom.public.requests-per-minute-per-token=240
# Preview/paged "my custom feed" requests allowed per visitor per minute.
rss.custom.preview-per-minute-per-visitor=30
```

## Correctness Properties

*A property is a characteristic or behavior that should hold true across all valid executions of a system — essentially, a formal statement about what the system should do. Properties serve as the bridge between human-readable specifications and machine-verifiable correctness guarantees.*

### Redundancy reflection

Several prework-testable criteria collapse into single properties, following the same style as `feed-quality-filters`:

- Requirements 1.1 and 1.3 are the accept/reject boundary of one name-validation function — one property (Property 1).
- Requirements 4.3, 4.4, 4.5 and 4.6 (and 5.3's null-handling) are five clauses of one boolean decision, directly analogous to `feed-quality-filters` Property 10 — one property (Property 4).
- Requirements 4.7, 4.8 and 4.9 are the Whitelist/Blacklist/exclude-dominates rule, analogous to `feed-quality-filters` Property 11 — one property (Property 5), reusing the already-proven `FeedRuleEngine.passesKeywordLists`.
- Requirements 6.3, 6.4 and 6.10 are all facets of the bounded-scan guarantee — one property (Property 11).
- Requirements 6.2 and 6.9 are the same backfill/no-duplicate-no-loss guarantee — one property (Property 10).
- Requirements 7.1 and 9.5 are the same token-format guarantee, checked at creation and at regeneration — one property (Property 14).
- Requirements 7.17 and 8.5 both state "the three formats agree on order and identity" — one property (Property 18, extending the round-trip property's comparison across formats).
- Requirements 8.1 and 8.8 are the same escaping/round-trip guarantee — one property (Property 16).
- Requirement 10.4 restates Requirement 8.6 (no configuration/ownership data leaks into public output) from the access-control angle — covered by Property 17, not duplicated.
- Requirements 11.2 and 11.8 are the same visitor-deletion decision rule — one property (Property 21).
- Requirements 1.2, 1.5-1.7, 1.9, 2.2, 2.6-2.9, 2.11, 3.8, 4.16, 5.2, 6.7, 6.8 (partly), 7.2-7.3, 7.5-7.6, 7.8-7.9, 7.13-7.16, 9.2, 9.4, 10.1-10.2, 10.5-10.8, 10.10, 11.1 (ordering/timing specifics), 11.3, 11.5-11.7, 12.2-12.6, 13.x, 14.x are lifecycle, HTTP-mechanics, configuration, UI or non-functional/documentation concerns verified by unit/integration tests or code review, not universal properties, following the same classification `feed-quality-filters` used for its own ordering/wiring/authorization criteria.

### Property 1: Custom_Feed name validation accepts exactly non-blank, ≤100-character names

For all candidate name strings (including empty, whitespace-only, exactly 100 characters, 101+ characters, and strings with leading/trailing whitespace), creating or renaming a Custom_Feed succeeds and stores the trimmed name if and only if the trimmed name is non-empty and at most 100 characters; otherwise the request is rejected and no Custom_Feed is created or changed.

**Validates: Requirements 1.1, 1.3**

### Property 2: A Custom_Feed cannot exceed the per-visitor feed limit

For all sequences of create-Custom_Feed calls by one visitor, the (N+1)-th call is rejected if and only if the visitor already owns `rss.custom.max-feeds-per-visitor` Custom_Feeds at the time of the call, and a rejected call creates no Custom_Feed.

**Validates: Requirements 1.4**

### Property 3: Listing Custom_Feeds returns exactly one owner's feeds

For all sets of Custom_Feeds distributed across several visitors, `CustomFeedService.list(owner)` returns exactly the subset owned by `owner` (same ids, same count), each with the fields listed in Requirement 1.8, and contains no Custom_Feed owned by another visitor.

**Validates: Requirements 1.8**

### Property 4: Hide_Posts_Group on stored articles accepts an article if and only if every enabled check passes

For all combinations of the four offered Hide_Posts_Group flags (require image, description, secure link, date) and an `Article` (image URL present/absent, summary blank/non-blank, link scheme http/https, `dateFromFeed` true/false/null), `CustomFeedFilter` keeps the article if and only if: `requireImage` is false or `imageUrl` is non-null, AND `requireDescription` is false or the summary is non-blank after trim, AND `requireSecureLink` is false or the link scheme is `https`, AND `requireDate` is false or `dateFromFeed` is `true` or `null`.

**Validates: Requirements 4.3, 4.4, 4.5, 4.6, 5.3**

### Property 5: Whitelist/Blacklist on stored articles follows the exclude-dominates, field-scoped rule

For all stored-article field combinations (title, summary, link, image URL) and all Whitelist/Blacklist Keyword and Keyword_Fields configurations, `CustomFeedFilter` keeps the article if and only if (the Whitelist is empty, or at least one Whitelist Keyword occurs in a field selected by the Whitelist's Keyword_Fields) and (no Blacklist Keyword occurs in a field selected by the Blacklist's Keyword_Fields).

**Validates: Requirements 4.7, 4.8, 4.9**

### Property 6: `hideDuplicateDescriptions` is always stored and returned as false for Custom_Rules

For all submitted Custom_Rules values (with `hideDuplicateDescriptions` true or false), saving and reading back the Custom_Rules of a Custom_Feed always yields `hideDuplicateDescriptions = false`.

**Validates: Requirements 3.3**

### Property 7: A rejected Custom_Rules update leaves the stored rules unchanged

For all Custom_Feeds with arbitrary stored Custom_Rules and all invalid update payloads (too many entries, an entry too long, or Keywords present with no Keyword_Field selected), the update is rejected and reading the Custom_Rules immediately afterward returns exactly the value stored before the attempted update.

**Validates: Requirements 3.7**

### Property 8: Custom_Rules persistence round-trips

For all valid Custom_Rules values (within the size/length limits, any combination of flags, keyword lists and Keyword_Fields sets), saving them on a Custom_Feed and reading them back yields an equivalent value: same flags (with `hideDuplicateDescriptions` forced false), same keyword lists as ordered lists of trimmed values, same Cleanup_Patterns, and the same two Keyword_Fields sets.

**Validates: Requirements 3.9**

### Property 9: Title cleanup composition on stored articles

For all stored titles, source names and Custom_Rules, `CustomFeedFilter` omits the article if and only if `FeedRuleEngine.cleanTitle(rules, sourceName, title)` is blank; otherwise the Output_Item's title equals that cleaned value, and every other field of the Output_Item (summary, link, image URL, source name, source domain, publication time) equals the stored article's corresponding field.

**Validates: Requirements 4.11, 4.12**

### Property 10: Custom_Feed paging has no duplicate and no loss across pages

For all article streams (within the Scan_Limit) for a Custom_Feed's sources and all page sizes N, the concatenation of successively requested pages of size N (page 0, page 1, …) equals a single request for the combined size: the same items in the same order, with no item repeated and none skipped.

**Validates: Requirements 6.2, 6.9**

### Property 11: Custom_Feed paging is bounded by the Scan_Limit

For all article streams and all Scan_Limit values, the result of building a Custom_Feed page equals the result of applying `CustomFeedFilter` to only the first `min(number of stored rows, Scan_Limit)` rows (ordered newest first) of the sources, and no more than Scan_Limit rows are ever read for one request; when the Scan_Limit is reached before the requested page is full, the call returns the items found so far without throwing.

**Validates: Requirements 6.3, 6.4, 6.10**

### Property 12: A repeated article row across chunk boundaries counts once

For all simulated row streams in which the same article id is returned by two consecutive fetched chunks, the paged result contains that article id exactly once, at its correct rank position.

**Validates: Requirements 6.6**

### Property 13: Page size and index validation

For all requested page sizes and page indices, a Custom_Feed paged-read endpoint accepts the request if and only if the size is between 1 and 100 and the index is between 0 and 1000; otherwise it is rejected with a validation error.

**Validates: Requirements 6.8**

### Property 14: Feed_Token format

For all tokens generated by creating or regenerating a Custom_Feed, the token is exactly 32 characters from the URL-safe base64 alphabet (`A-Za-z0-9_-`) and decodes to exactly 24 bytes.

**Validates: Requirements 7.1, 9.5**

### Property 15: A public feed document contains at most Max_Items, in order, truncated from the front

For all Custom_Feeds whose filtered Output_Items exceed Max_Items, the rendered document contains exactly the first Max_Items Output_Items in their filtered order; for all Custom_Feeds with Max_Items or fewer eligible Output_Items, the document contains all of them.

**Validates: Requirements 7.4**

### Property 16: XML rendering escapes text and strips invalid characters, round-trip-safe

For all strings used as a title, summary or link (including characters `&`, `<`, `>`, `"`, `'`, characters outside the XML 1.0 allowed range, and empty strings), `XmlText.escape` followed by standard XML parsing yields the original string with every XML-1.0-invalid character removed and no other character changed.

**Validates: Requirements 8.1, 8.8**

### Property 17: No owner, token or source configuration appears in a rendered document

For all Custom_Feeds with an arbitrary visitor id, Feed_Token, database id, source feed URLs and Custom_Rules, none of those values (as literal substrings) appears anywhere in the rendered RSS, Atom or JSON Feed document, regardless of the Output_Items rendered.

**Validates: Requirements 8.6, 10.4**

### Property 18: Rendering then parsing preserves items, order and cross-format identity

For all lists of Output_Items, rendering them as an RSS_Document, an Atom_Document and a JSON_Feed_Document and parsing each with a standard XML or JSON parser yields, in every format, the same number of items in the same order, with equal titles, links, descriptions and publication times (to the second); the item identifier derived from one article's uid (RSS `guid`, Atom `id`, JSON Feed `id`) is equal across all three formats and stable across repeated renders of the same items.

**Validates: Requirements 7.17, 8.2, 8.3, 8.4, 8.5, 8.7**

### Property 19: ETag reflects content

For all pairs of Output_Item lists, `FeedRenderer.etag` returns equal values for equal lists (same items, same order) and returns different values for two lists that differ in at least one item's title, link or publication time.

**Validates: Requirements 7.7, 8.9**

### Property 20: Regenerating a token changes only the token and the change time

For all Custom_Feeds with arbitrary name, sources and Custom_Rules, regenerating the token produces a token different from the previous one, updates the change time, and leaves the name, the set of source feed ids, and the Custom_Rules exactly as they were before.

**Validates: Requirements 9.1, 9.3**

### Property 21: A visitor is deleted if and only if it and every one of its Custom_Feeds have been inactive since the cutoff

For all combinations of a visitor's last-seen time and the access times of zero or more of its Custom_Feeds, relative to a cutoff, the Visitor_Cleanup selects the visitor for deletion if and only if the last-seen time is before the cutoff and no Custom_Feed access time is on or after the cutoff (a visitor with no Custom_Feeds is judged by last-seen time alone).

**Validates: Requirements 11.2, 11.8**

### Property 22: Custom_Feed output is a duplicate-free, cap-respecting subsequence consistent with the reference pipeline

For all lists of articles and all Custom_Rules, `CustomFeedFilter`'s output is a subsequence of the input (after title cleanup and rule filtering) in which no two items are Near_Duplicates of each other and no source contributes more than Custom_Max_Per_Source items; for Custom_Rules with every flag off, no keywords and no Cleanup_Patterns, the output equals `SourceCapSelector.capPerSource(Deduplicator.removeNearDuplicates(articles, threshold), maxPerSource)`.

**Validates: Requirements 4.18, 4.19**

### Property 23: Filtering a prefix of the input yields a prefix of filtering the whole input

For all lists of articles and all Custom_Rules, applying `CustomFeedFilter` to any prefix of the list yields a list that is itself a prefix of the list obtained by applying `CustomFeedFilter` to the entire list.

**Validates: Requirements 4.20**

### Property 24: The "My feeds" Custom_Feed section matches the public pipeline

For all Custom_Feeds, the first 8 items of the Custom_Feed's private "My feeds" section equal the first 8 Output_Items that the public feed endpoint would return for the same stored articles and Custom_Rules (same items, same order).

**Validates: Requirements 12.1**

### Property 25: Date_From_Feed is set from the presence of the entry's own Published_Date

For all parsed feed entries, with and without a timestamp, the stored article's `dateFromFeed` is `true` when the entry has a Published_Date and `false` when it does not.

**Validates: Requirements 5.1**

### Property 26: Not-found and not-owned Custom_Feeds are indistinguishable

For all requests addressing a Custom_Feed id that either does not exist or belongs to a different visitor than the requester, the response has the same status (404) and the same body shape in both cases.

**Validates: Requirements 10.3**

### Property 27: A duplicate source is rejected without changing the existing source list

For all Custom_Feeds and all `Feed` ids, adding a source whose resolved `Feed` id is already a source of that Custom_Feed is rejected, and the Custom_Feed's source list is unchanged by the rejected call.

**Validates: Requirements 2.3**

### Property 28: Source count limits are enforced per feed and per visitor

For all sequences of add-source calls, a call that would make one Custom_Feed exceed `rss.custom.max-sources-per-feed` sources is rejected, and a call that would make the sum of sources across one visitor's Custom_Feeds exceed `rss.custom.max-sources-per-visitor` is rejected; in both cases no Custom_Feed_Source is created by the rejected call.

**Validates: Requirements 2.4, 2.5**

## Error Handling

- **Invalid Custom_Feed name** (Requirement 1.3): `CustomFeedService.create`/`rename` throw `IllegalArgumentException`, already mapped to 400 by `ApiExceptionHandler.badRequest` — no new exception type.
- **Feed-count/source-count limits exceeded** (Requirement 1.4, 2.4, 2.5): `IllegalStateException`, mapped to 409 by the existing `ApiExceptionHandler.conflict`, matching how `MyFeedService.add`'s `rss.visitor.max-feeds` limit already behaves.
- **Duplicate source** (Requirement 2.3): caught as a unique-constraint `DataIntegrityViolationException` from the DB (defense in depth) and as a pre-check (`existsByCustomFeedIdAndFeedId`) in the common case; both paths throw `IllegalStateException` → 409, consistent with `FeedService.addFeed`'s own duplicate-URL handling style.
- **Invalid/unreachable source URL** (Requirement 2.2): `findOrCreateVisitorFeed` already throws `FeedException`/`IllegalArgumentException` for this; `CustomFeedService.addSource` lets them propagate unchanged so the message the Owner sees is identical to adding the same URL to My feeds.
- **Rate limit exceeded** (Requirement 2.6, 7.15, 10.8): `TooManyRequestsException`, already mapped to 429 by the existing handler; `PublicFeedController` additionally sets the `Retry-After` header itself (the existing handler does not set this header, so the controller sets it directly on the `ResponseEntity` before the exception would otherwise be thrown — i.e., the public endpoints check the limiter directly and build the 429 response rather than throwing, since `Retry-After` is response-specific).
- **Custom_Rules validation failure** (Requirement 3.6, 3.7): `IllegalArgumentException` from the shared `FeedRulesValidation.validate(...)` helper (factored out of `FeedService.updateRules`'s existing inline checks without changing its behavior) → 400, same message format as the admin endpoint.
- **Not found / not owned** (Requirement 10.3): every `CustomFeedService` lookup filters by `visitorId`, so a wrong-owner request and a missing-id request both produce `NoSuchElementException` → 404, with no distinguishing detail in the message.
- **No visitor cookie on a read endpoint** (Requirement 10.1, 10.2): list endpoints return `List.of()`; single-feed endpoints are simply unreachable without an id the caller can't have obtained, and fall through to the same `NoSuchElementException` → 404 path once an id is guessed, since `visitorId` cannot match a visitor the caller does not have.
- **Malformed or unknown public token** (Requirement 7.6): `PublicFeedController` returns 404 directly (not via an exception) before any repository call when the token fails the shape regex; an unknown but well-formed token falls through the normal `Optional`-based lookup to the same 404 response.
- **Public feed with no items** (Requirement 7.5): not an error — `FeedRenderer` renders a channel/feed with zero `item`/`entry` elements and an empty `items` array; status stays 200.
- **Token regeneration race with an in-flight public request** (Requirement 9.2): the cache is keyed by token string, so a regenerate simply stops the old key from ever being looked up again (the DB no longer has a `CustomFeed` with that token); no explicit invalidation of in-flight requests is needed because each request resolves the token fresh against the DB on a cache miss, and a cache hit for the *old* token is structurally impossible after regeneration since the entry was stored under a key that no longer resolves to anything once the next lookup (on expiry) fails — the design accepts that a request already served from a warm cache entry for the old token may succeed for up to `rss.custom.cache-seconds`, which is why Requirement 9.2 additionally requires an **explicit** cache-entry removal for the old token at regeneration time, not just relying on the timed expiry.
- **Orphaned main feed with a Custom_Feed_Source** (Requirement 11.5): `FeedService.deleteFeed` gains one additional `existsByFeedId` check (mirroring the existing `Subscription` one) before actually deleting; this is an additive `||` on an existing `if`, not a new branch.
- **Scan_Limit exhausted** (Requirement 6.4): not an error — `CustomFeedReader.page` returns whatever was accumulated; callers never see an exception for this case.

## Testing Strategy

**Property-based tests** (the 28 properties above) are implemented with jqwik, the same test-scope dependency `feed-quality-filters` already added (`net.jqwik:jqwik:1.9.x`). Each property:

- Runs with `@Property(tries = 100)` at minimum.
- Reuses jqwik `@Provide` generators analogous to `feed-quality-filters`' existing ones for `Article`, `FeedRules`, `RawEntry` and URL-like strings, extended with generators for `CustomFeed`/`CustomFeedSource` graphs (several visitors, several feeds each, overlapping/non-overlapping source sets) and for `Article.dateFromFeed` (`true`/`false`/`null`).
- Is tagged `// Feature: custom-feed-builder, Property N: <property text>`.
- Lives in new test classes next to the pure classes they exercise: `CustomFeedFilterPropertyTest`, `CustomFeedReaderPropertyTest` (drives `CustomFeedFilter` + a fake chunked row source, no Spring context needed for the pure backfill logic), `FeedTokenPropertyTest`, `FeedRendererPropertyTest` (round-trip, escaping, ETag), `CustomFeedServicePropertyTest` (`@DataJpaTest`, H2 — name validation, limits, round-trip, not-found-vs-not-owned, duplicate source, source-count limits), `VisitorCleanupPropertyTest` (the deletion-decision rule, Property 21).
- `Deduplicator`'s new three-argument overload is covered by the **existing** `DeduplicatorPropertyTest` from `feed-quality-filters` (its two property tests still pass unmodified against the retained two-argument method) plus one new property/example confirming the two-argument method's behavior equals the three-argument method called with `Article::getTitle`.

**Unit/example tests** cover the non-PBT acceptance criteria and integration points, using JUnit 5 + Mockito/`@DataJpaTest` (H2), `@WebMvcTest` and `MockMvc`, already available via `spring-boot-starter-test`:

- `CustomFeedServiceTest`: create-then-cookie-set flow (1.2); rename updates `updatedAt` (1.5); delete cascades to sources and rules (1.6); deleted feed's `/f/**` URLs 404 (1.7); two feeds sharing a name (1.9); add-source reuses an existing `Feed` row (2.1, via a spy/verify on `FeedService`); rate limiting checked before fetch (2.6, via a spy verifying `findOrCreateVisitorFeed` is never called once the limiter rejects); remove-source leaves `Feed`/articles untouched (2.7); no `Subscription` row created (2.8); `rules` save bumps `updatedAt` and is visible to a subsequent filtered read (3.8); config fallback for `rss.custom.max-per-source`/`rss.custom.max-scan-rows` below 1 logs a warning and uses the default (4.16, 6.7).
- `PublicFeedControllerTest` (`@WebMvcTest` or full `@SpringBootTest` with `MockMvc`): correct routing and no `Set-Cookie` header on all three extensions (7.2); content types (7.3); 404 with no visitor cookie and no repository call verified via a mocked repository for a malformed token (7.6); `ETag`/`Last-Modified` present and 304 on matching `If-None-Match`/not-older `If-Modified-Since` (7.8, extending 7.7's property test with concrete header fixtures); `Cache-Control` values on 200/304/404 (7.9); CORS headers present on `/f/**` (7.10); `X-Robots-Tag`/`X-Content-Type-Options` present (7.11); no cookie set and no `Visitor` row created (7.13); cache reuse within `cache-seconds` and invalidation on rule/name change and on regenerate (7.14, with a test-injected clock or a short configured cache window); 429 with `Retry-After` when a limiter is exceeded (7.15).
- `SitemapControllerTest` (extending the existing class): `robots.txt` contains `Disallow: {context}/f/` (7.12); `/my/custom/{id}` is not present in `sitemap.xml` (12.4, already implied by the existing enumeration logic — a regression test, not new production code).
- `CustomFeedControllerTest` (`@WebMvcTest`): no-visitor read endpoints behavior (10.1, 10.2); `Cache-Control: no-store` on every response (10.7); preview rate limit returns 429 (10.8).
- `CustomFeedRulesLoaderTest` (mirrors the existing `FeedRulesOutsideTransactionTest`): rules and source ids are readable outside a transaction/session after `load()` returns (10.10).
- `VisitorCleanupTest` (extending the existing test, if any, or new): cascade delete of a stale visitor's Custom_Feeds/sources/rules (11.3); a visitor-only `Feed` with zero `Subscription`s and zero `CustomFeedSource`s is orphaned, and each of the other three combinations in the 2x2 matrix is not (11.4, four concrete cases); an admin-deleted main feed referenced by a `CustomFeedSource` is demoted instead of deleted (11.5); cleanup run logs a count line (11.7, smoke-level assertion only, not content-matched in detail).
- `ArticleServiceRegressionTest`/existing `VisitorPrivacyRepositoryTest`/`VisitorPrivacyAndDefaultsTest`: run unmodified to confirm Requirement 12.5/12.6/10.9 (no source file in their dependency chain changes).
- Config/compatibility checks (simple assertions, not property or integration tests): every new `rss.custom.*` property documented in `application.properties` with its default (14.1); Docker/Render startup without new external services (14.4) is a manual deployment check, consistent with how `feed-quality-filters` treated its own 6.4.

**Out of scope for both PBT and unit testing**, consistent with `feed-quality-filters`' own boundaries: the three response-time budgets (14.6, 14.7, 14.8) are non-functional/load-test concerns verified manually against a 5,000-article, 20-source dataset, not part of the automated suite; the Builder's UI structure, debounce timing, labels and confirmation copy (Requirement 13) are presentation concerns covered, if at all, by manual QA against the rss.app feed-bundle reference, exactly as `feed-quality-filters` treated its own "Manage feeds" form layout criteria.

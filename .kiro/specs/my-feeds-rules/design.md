# Design Document: My Feeds Rules

## Overview

Phase 1 gives each `Subscription` row its own `FeedRules`, applied at read time by a new `MyFeedFilter` pure pipeline, wired into the existing `MyFeedService` (`sections`, `articles`). It reuses `FeedRuleEngine`, `Deduplicator` and `SourceCapSelector` from `feed-quality-filters` unchanged, plus one new nullable `Article.dateFromFeed` column so "require date" has a real signal. Phase 2 gives each of a visitor's `My_Feed_Topic`s an unguessable public link (`TopicLink` entity) serving the same filtered output as RSS/Atom/JSON Feed, reusing the `FeedRenderer`/`XmlText` design from the superseded `custom-feed-builder` spec.

Both phases are strictly additive: a new `FeedRules` column group on `subscriptions` (via a JSON-converter column, see "Storing rules on Subscription" below), a new nullable `Article` column, a new `topic_links` table, new config properties with safe defaults, and two new URL spaces (`/api/me/feeds/{feedId}/rules`, `/api/me/topics/{topic}/links`) plus the public `/f/**` space. No existing endpoint shape changes; `/api/me/sections`, `/api/me/articles`, `/api/me/feeds` keep their current response shapes.

## Architecture

```mermaid
flowchart TD
    subgraph "Phase 1: My feeds rules (cookie-authenticated)"
        UI[My feeds panel<br/>Rules button] -->|GET/PUT| RC[MyFeedRulesController<br/>/api/me/feeds/{id}/rules]
        RC --> MFS[MyFeedService.getRules/updateRules]
        MFS --> SUB[(subscriptions.rules)]
        MFS -->|shared validation| VAL[FeedRulesValidation<br/>extracted from FeedService.updateRules]

        SEC[GET /api/me/sections] --> MFS2[MyFeedService.sections]
        ART[GET /api/me/articles] --> MFS3[MyFeedService.articles]
        MFS2 --> LOADER[SubscriptionRulesLoader<br/>one query per request, detached copies]
        MFS3 --> LOADER
        LOADER --> FILTER[MyFeedFilter]
        FILTER --> RULE[FeedRuleEngine<br/>reused as-is]
        RULE --> DEDUP[Deduplicator]
        DEDUP --> CAP[SourceCapSelector]
    end

    subgraph "Write path (unchanged + one new flag)"
        FEED[FeedService.toArticle] --> DATEFLAG[Article.dateFromFeed]
    end

    subgraph "Phase 2: Public topic links (no cookie)"
        READER[Any feed reader] --> PFC[PublicTopicController<br/>/f/{token}.xml .atom .json]
        PFC -->|rate limit, ETag, cache| TLS[TopicLinkService]
        TLS --> TL[(topic_links)]
        TLS --> MFS3
        PFC --> FR[FeedRenderer<br/>RSS / Atom / JSON Feed]
        LINKS[My feeds panel<br/>Links button] -->|GET/POST regenerate| LC[TopicLinkController<br/>/api/me/topics/{topic}/links]
        LC --> TLS
    end
```

### Storing rules on Subscription

`FeedRules`'s `@ElementCollection`s have fixed `@CollectionTable` names (`feed_include_keywords`, etc.) joined on `feed_id`. JPA has no standard way to give a second `@Embedded FeedRules` field on a different entity a different set of `@CollectionTable` names without either redeclaring the fields (duplicating the class) or relying on `@AssociationOverride` on an `@ElementCollection` inside an `@Embeddable`, which the `custom-feed-builder` design flagged as uncertain and offered a composition fallback for. Rather than resolve that uncertainty, this design avoids element collections for `Subscription` rules entirely.

**Decision: a `rules` column on `Subscription`, stored as a JSON string through a JPA `AttributeConverter<FeedRules, String>` (Jackson).**

```java
@Convert(converter = FeedRulesJsonConverter.class)
@Column(name = "rules", length = 4000)
private FeedRules rules = new FeedRules();
```

`FeedRulesJsonConverter` serializes/deserializes a detached `FeedRules` (its five booleans, two keyword lists, two keyword-field sets, `autoCleanSourceName`, `cleanupPatterns`) to/from a plain JSON object using a shared `ObjectMapper` bean. This is standard JPA (`@Convert` on a scalar column), needs no new tables, requires no change to `FeedRules`'s existing `@Embeddable` mapping on `Feed` (Requirement 1.8's "leaving the shared Feed row... unchanged" holds trivially since no code path touches `Feed.rules`), and sidesteps lazy collections altogether — reading a `Subscription` row already returns a fully usable `FeedRules` with no session needed (Requirement 5). Batch-loading every subscription's rules for one visitor is a single `select rules from subscriptions where visitorId = ?` — one query, no N+1, satisfying Requirement 5.2 for free, since there is no separate collection fetch at all.

The empty-Keyword_Fields default behavior (`FeedRules.getIncludeKeywordFields()`/`getExcludeKeywordFields()` returning `{TITLE, DESCRIPTION}` when empty) is unaffected: the converter round-trips the stored sets as-is (including empty), and `FeedRules`'s existing getters apply the default when read, exactly as they do for `Feed`. Requirement 1.9's round-trip property holds because the converter is a lossless `FeedRules → JSON → FeedRules` mapping over exactly the fields `FeedRules` exposes.

A `@Convert`ed column needs no custom DDL beyond a `varchar`/`text` column, which `ddl-auto=update` adds automatically (Compatibility 3) with existing `Subscription` rows reading back `rules = null` → mapped to a fresh `new FeedRules()` by the converter's null-read branch, i.e. default (unfiltered) rules.

### Why read-time filtering, not write-time

Visitor rules must affect articles already stored (Requirement 2, "read time... also cover articles already stored"). This is the same problem `feed-quality-filters` solved for cross-source dedup and the per-source cap: a pure post-filter over an already-fetched `List<Article>`. `MyFeedFilter` generalizes that to also run `FeedRuleEngine`'s Hide_Posts_Group, Whitelist/Blacklist and title cleanup (write-time-only for `Feed.rules`) at read time for `Subscription.rules`. Running these pure functions at read time is safe — they are side-effect-free; only *when* they run changes.

### Ordering inside `MyFeedFilter` (Requirement 2.2)

1. **Hide_Posts_Group** against the stored article: `requireImage→imageUrl != null`, `requireDescription→summary non-blank`, `requireSecureLink→link starts with https://`, `requireDate→dateFromFeed != FALSE`. `hideDuplicateDescriptions` is always `false` for Visitor_Rules (Requirement 1.5), so that clause never triggers; `existingNormalizedDescriptions` is passed as `Set.of()`.
2. **Whitelist/Blacklist**, matched against the stored `title`, `summary`, `link`, `imageUrl` via `FeedRuleEngine.passesKeywordLists` (same function `feed-quality-filters` wrote).
3. **Title cleanup** via `FeedRuleEngine.cleanTitle(rules, effectiveSourceName, article.getTitle())`, where `effectiveSourceName` is the Subscription's own title override or the feed's title (the same value `MyFeedService.personalize` already computes) — omit if blank.
4. **Duplicate removal** (`Deduplicator.removeNearDuplicates`, three-argument overload keyed on the cleaned title, mirroring the `custom-feed-builder` design's additive overload) — only for `sections` (within one topic) and `articles` (across the whole listing/pages).
5. **Per-source cap** (`SourceCapSelector.capPerSource`, unchanged) — only for `sections`.

This mapping of `RawEntry` fields from a stored `Article` (`title`, `summary`, `link`, `imageUrl`, and `publishedAt` derived from `dateFromFeed`) is the same `toRawEntry` adapter the `custom-feed-builder` design used for its `CustomFeedFilter`.

## Components and Interfaces

### `Article` — one new column (Requirement 4)

```java
@Column // nullable, no default
private Boolean dateFromFeed;
```

Set in `FeedService.toArticle`: `article.setDateFromFeed(entry.timestamp() != null);`, next to the existing `publishedAt` computation. No other field, query, or ordering changes.

### `FeedRulesJsonConverter` (new, `com.rss.entity`)

```java
@Converter
class FeedRulesJsonConverter implements AttributeConverter<FeedRules, String> {
    String convertToDatabaseColumn(FeedRules rules);       // ObjectMapper.writeValueAsString(Snapshot.of(rules))
    FeedRules convertToEntityAttribute(String json);       // null/blank -> new FeedRules(); else parse Snapshot, rebuild FeedRules
}
```

Converts through a small `Snapshot` record (five booleans, two `List<String>`, two `Set<KeywordField>`, `cleanupPatterns`) rather than serializing `FeedRules` directly, so `FeedRules`'s Hibernate annotations are irrelevant to the JSON shape and a future `Feed`-side schema change cannot silently change the JSON. A malformed stored value (should not occur outside manual DB edits) falls back to `new FeedRules()` rather than throwing, consistent with the "default is unfiltered" posture elsewhere in the codebase.

### `Subscription` — new field

```java
@Convert(converter = FeedRulesJsonConverter.class)
@Column(name = "rules", length = 4000)
private FeedRules rules = new FeedRules();
public FeedRules getRules() { return rules; }
public void setRules(FeedRules rules) { this.rules = rules == null ? new FeedRules() : rules; }
```

### `FeedRulesValidation` (new, `com.rss.service`) — shared validator (Requirement 1.6)

```java
public final class FeedRulesValidation {
    public static FeedRules validateAndBuild(FeedRulesDto dto, boolean hideDuplicateDescriptionsAllowed);
}
```

Extracted verbatim from the body of `FeedService.updateRules` (the `cleanList` 50-entries/100-chars checks, the "Keywords present with empty Keyword_Fields rejected naming the list" check) into one static method returning a populated `FeedRules`, leaving the stored entity's rules untouched until validation fully succeeds (Requirement 1.7). `FeedService.updateRules` is refactored to call this helper instead of its inline checks — same limits, same exception messages, used by both call sites, so Requirement 1.6's "same validator code" is literally true, not just equivalent. When `hideDuplicateDescriptionsAllowed` is `false` (the Visitor call site), the returned `FeedRules.hideDuplicateDescriptions` is forced to `false` regardless of what `dto.hideDuplicateDescriptions()` was (Requirement 1.5), before any other field is set.

### `SubscriptionRulesLoader` (new, `com.rss.service`) — batch load (Requirement 5)

```java
@Service
class SubscriptionRulesLoader {
    @Transactional(readOnly = true)
    Map<Long, FeedRules> loadByVisitor(Long visitorId); // one query: select feedId, rules from subscriptions where visitorId = ?
}
```

Since `Subscription.rules` is a plain converted column (no lazy collection), this needs a transaction only because it is a repository call; the returned `FeedRules` objects are detached value objects already (built fresh by the converter on each read), so they are safe to use outside the transaction without calling `.copy()` — `FeedRules.copy()` remains used only for `Feed.rules`, which still has lazy collections. `MyFeedService.sections`/`articles` call this once per request and pass the resulting map into `MyFeedFilter`, satisfying Requirement 5.2 (one query, not one per subscription).

### `MyFeedFilter` (new, pure, `com.rss.service`)

```java
final class MyFeedFilter {
    /** Hide_Posts_Group + Whitelist/Blacklist + title cleanup for one subscription's articles. No dedup/cap. */
    static List<Output> applyRules(List<Article> articles, FeedRules rules, String effectiveSourceName);

    record Output(Article article, String displayTitle) {}
}
```

`applyRules` returns the surviving articles paired with their cleaned title (mirroring the `custom-feed-builder` design's `cleanedTitles` map, but as a list of pairs since `MyFeedFilter` has no entity-id lookup concerns here). `MyFeedService` then:
- for **sections**: groups `Output`s by topic, calls `Deduplicator.removeNearDuplicates(outputs, threshold, Output::displayTitle)` (new three-arg overload, existing two-arg overload delegates to it with `Article::getTitle` unchanged — exactly the additive change the `custom-feed-builder` design specified), then `SourceCapSelector.capPerSource` on the result (unchanged, operates on `Article`, so the cap step maps `Output::article` through and zips the title back);
- for **articles/feed listing**: calls the three-arg `Deduplicator` overload over the whole accumulated backfill list (no cap).

### `MyFeedService` changes

```java
public SectionDto... sections(Visitor visitor, int limit) {
    Map<Long, FeedRules> rulesByFeed = rulesLoader.loadByVisitor(visitor.getId()); // Requirement 5.2
    // existing grouping by topic, with pool = limit * SECTION_POOL_FACTOR (mirrors ArticleService) ...
    // for each topic: fetch pool rows via findSectionByFeeds (unchanged query), MyFeedFilter.applyRules per subscription's own rules,
    // merge back into rank order, Deduplicator (3-arg), SourceCapSelector, take `limit`.
}

public List<ArticleDto> articles(Visitor visitor, String topic, Long feedId, int page, int size) {
    // existing subscription filtering unchanged; backfill loop (new, mirrors ArticleService.dedupPage):
    // fetch chunk via findByFeeds, MyFeedFilter.applyRules per article's subscription's rules, accumulate,
    // Deduplicator (3-arg) over the accumulated list, continue until page full / rows exhausted / Scan_Limit (Requirement 6).
}

public FeedRulesDto getRules(Visitor visitor, Long feedId);                 // Requirement: new endpoint
public FeedRulesDto updateRules(Visitor visitor, Long feedId, FeedRulesDto dto); // Requirement 1.6-1.8
```

`getRules`/`updateRules` load the `Subscription` by `(visitorId, feedId)` — exactly like `remove` already does — so a subscription owned by another visitor is indistinguishable from a non-existent one (404 via the existing `NoSuchElementException` → `ApiExceptionHandler` mapping), the same isolation pattern `MyFeedController` already uses.

**Section pool sizing.** `sections` currently reads `PageRequest.of(0, limit)` directly from `findSectionByFeeds` (Requirement 3's reversal point). With rules now able to drop articles, a plain `limit`-sized read could under-fill a section. `MyFeedService.sections` adopts the same `SECTION_POOL_FACTOR = 5` pattern `ArticleService` uses: read `limit * 5` rows per topic, apply `MyFeedFilter` + dedup + cap, then take `limit`. This is the natural read-time consequence of Requirement 3 (dedup/cap now apply to My feeds) and Requirement 2 (rules can drop rows); it is not a new requirement by itself but a sizing detail needed to satisfy both without starving sections.

**Backfill for `articles`.** `MyFeedService.articles` gains the same chunked backfill loop `ArticleService.dedupPage` uses: fetch a chunk from `findByFeeds`, apply `MyFeedFilter` per-row (using that row's own subscription's rules, since `topic`/`feedId`-less listings can span several subscriptions with different rules), accumulate, dedup across the whole accumulated list, continue until the requested page is full, the repository is exhausted, or `rss.myfeeds.max-scan-rows` (Scan_Limit) rows have been scanned (Requirement 6).

### `MyFeedController` — new endpoints

```java
@GetMapping("/feeds/{feedId}/rules")
public FeedRulesDto getRules(@PathVariable Long feedId, HttpServletRequest request) {
    return visitorService.current(request).map(v -> myFeedService.getRules(v, feedId))
            .orElseThrow(() -> new NoSuchElementException("You don't follow this feed"));
}

@PutMapping("/feeds/{feedId}/rules")
public FeedRulesDto updateRules(@PathVariable Long feedId, @RequestBody FeedRulesDto body,
                                HttpServletRequest request) {
    Visitor v = visitorService.current(request)
            .orElseThrow(() -> new NoSuchElementException("You don't follow this feed"));
    return myFeedService.updateRules(v, feedId, body);
}
```

Both reuse the existing `FeedRulesDto` record (Requirement 1.4's field set is identical to the admin one; the form simply hides `hideDuplicateDescriptions`). No new DTO type is needed. A read/write attempt from a visitor with no cookie, or for a feed the visitor doesn't follow, returns 404 — consistent with `remove`'s existing behavior, not 401/403 (there is no login to fail).

### Frontend: shared `FeedRulesForm`

`FeedRulesForm` (currently a module-private function inside `FeedManager.jsx`) is extracted to `frontend/src/components/FeedRulesForm.jsx` as:

```jsx
export default function FeedRulesForm({ title, load, save, hideOptions = [], onClose }) { ... }
```

- `hideOptions`: array of rule keys to omit from the "Hide posts with" list; `FeedManager.jsx` passes `[]` (unchanged admin behavior, Requirement 1.3), the new My-feeds call site passes `['hideDuplicateDescriptions']` (Requirement 1.5).
- `load`/`save`: injected async functions, so the component has no knowledge of whether it is talking to `/api/feeds/{id}/rules` or `/api/me/feeds/{id}/rules`.
- `FeedManager.jsx` keeps its existing `<FeedRulesForm feed={...} onClose={...}>` call site in spirit but now via `title={feed.title}`, `load={() => rssService.getFeedRules(feed.id)}`, `save={(r) => rssService.updateFeedRules(feed.id, r)}`, `hideOptions={[]}` — pixel- and behavior-identical.
- `MyFeedsManager.jsx` adds a "Rules" button per row (next to "Remove") opening `<FeedRulesForm title={f.title} load={() => rssService.getMyFeedRules(f.feedId)} save={(r) => rssService.updateMyFeedRules(f.feedId, r)} hideOptions={['hideDuplicateDescriptions']} onClose={...}>` (Requirements 1.1, 1.2, 1.4, 1.5).
- `rssService.js` gains `getMyFeedRules(feedId)` / `updateMyFeedRules(feedId, rules)` calling the new endpoints, mirroring `getFeedRules`/`updateFeedRules`.

### Phase 2: `TopicLink` entity (new, `com.rss.entity`)

```java
@Entity
@Table(name = "topic_links",
        uniqueConstraints = {
            @UniqueConstraint(name = "uk_topic_link_token", columnNames = "token"),
            @UniqueConstraint(name = "uk_topic_link_visitor_topic", columnNames = {"visitorId", "topic"})
        },
        indexes = @Index(name = "idx_topic_link_visitor", columnList = "visitorId"))
class TopicLink {
    Long id;
    Long visitorId;
    String topic;             // matches Subscription.topic for this visitor
    String token;             // 32 base64url chars, unique
    Instant createdAt;
    Instant lastAccessedAt;    // null until first public fetch; bumped <=1x/hour
}
```

One row per `(visitor, topic)`, created lazily — not when the topic is first used in My feeds, but the first time the owner opens the topic's "Links" panel (Requirement 7's "created lazily when the owner first asks for links"). `uk_topic_link_visitor_topic` means regenerating a token is an update to the existing row (new `token`, not a new row), and deleting the owner's last subscription in that topic does not need to eagerly delete the `TopicLink` — it is deleted by `VisitorCleanup` when the visitor itself is cleaned up (Requirement 7's "delete links when the visitor is cleaned up"), or made unreachable immediately in practice since `TopicLinkService.resolve` below 404s once no subscription of that topic remains.

**Renaming/removing a topic.** A topic has no separate identity row — it is just the string value of `Subscription.topic`. If the visitor removes every subscription in a topic (or the UI lets them bulk-retag a topic's name, which Phase 1 does not add), the `TopicLink` row can outlive any subscription with that topic string. **Decision: `TopicLinkService.resolve(token)` returns 404 whenever the visitor has no subscription with that topic at request time**, even though the `TopicLink` row still exists; the row is cleaned up for real only by `VisitorCleanup`. This keeps `TopicLinkService` simple (no need to eagerly scan for orphaned links on every subscription removal) while meeting the requirement's recommended behavior (404, not an empty document, for a topic the visitor no longer has).

### `TopicLinkService` (new, `com.rss.service`)

```java
@Service
class TopicLinkService {
    TopicLinkDto getOrCreate(Visitor owner, String topic);          // lazy creation, Requirement 7
    TopicLinkDto regenerate(Visitor owner, String topic);           // new token, old one 404s immediately
    Optional<ResolvedTopic> resolve(String token);                  // public lookup: visitorId, topic, iff subscription exists
    void recordAccess(Long topicLinkId);                            // <=1 write/hour, mirrors VisitorService.touch
}
record TopicLinkDto(String topic, String rssUrl, String atomUrl, String jsonUrl) {}
record ResolvedTopic(Long topicLinkId, Long visitorId, String topic) {}
```

`getOrCreate` validates the owner actually has a subscription with that topic (404 otherwise — same isolation idiom as `MyFeedService.getRules`), then finds-or-inserts the `TopicLink` row, generating the token the same way `VisitorService.create` does (`SecureRandom`, 24 raw bytes, `Base64.getUrlEncoder().withoutPadding()` — Requirement 7.5's 24 bytes/32 chars matches this exactly, one byte-count difference from `VisitorService`'s own 32-byte cookie token, which is intentional and already specified in the requirements). `regenerate` assigns a new token to the existing row (retrying on the practically-impossible unique collision) — the old token is simply gone from the table, so `resolve(oldToken)` 404s immediately (Requirement 7.4), no cache invalidation needed since there is no cache keyed by the old value once this transaction commits. `resolve` is used by `PublicTopicController`; it returns empty when the token doesn't parse, doesn't exist, or the owning visitor no longer has a subscription with that topic — all three map to 404.

### `PublicTopicController` (new, `com.rss.controller`) and rendering reuse

```java
@RestController
class PublicTopicController {
    @GetMapping("/f/{token}.xml")  ResponseEntity<String> rss(@PathVariable String token, WebRequest req);
    @GetMapping("/f/{token}.atom") ResponseEntity<String> atom(...);
    @GetMapping("/f/{token}.json") ResponseEntity<String> json(...);
}
```

Per-handler flow (adapted from the `custom-feed-builder` design's `PublicFeedController`, trimmed to what this spec needs — no draft-rules preview, no in-process result cache beyond what's described):
1. Per-IP `RateLimiter` check (`rss.public.requests-per-minute-per-ip`) before any lookup (Requirement 7.10).
2. Token shape check (`^[A-Za-z0-9_-]{32}$`); mismatch → 404, no repository call (Requirement 7.5's shape doubles as a fast-reject filter).
3. `TopicLinkService.resolve(token)`; empty → 404 (covers unknown token, and the "no subscription with that topic" case from the renaming/removal decision above).
4. Per-token `RateLimiter` check (`rss.public.requests-per-minute-per-token`) (Requirement 7.10).
5. `MyFeedService.articles(visitor, topic, null, 0, maxItems)` — the exact same filtered pipeline (rules, dedup, cap) the owner's own `/api/me/articles?topic=...` call uses (Requirement 7.1's "same filtered output"); `maxItems` from `rss.public.max-items` (Requirement 7.13).
6. Compute `ETag`/`Last-Modified` from the item list (same `sha256` idiom `FeedRenderer.etag` uses in the `custom-feed-builder` design) and evaluate `WebRequest.checkNotModified(etag, lastModified)` for 304 (Requirement 7.7).
7. Render via `FeedRenderer.rss/atom/json` (reused byte-for-byte from the `custom-feed-builder` design, moved into this spec's `com.rss.feed` package since that spec was rejected) and `RenderItem`'s public-safe projection (uid, title, link, summary, imageUrl, sourceName, sourceDomain, publishedAt — no visitor id, no feed URL, no rules; Requirement 7.12).
8. Set `Cache-Control: max-age=<rss.public.cache-seconds>`, `X-Robots-Tag: noindex, nofollow`, `Access-Control-Allow-Origin: *` (via `CorsConfig`, below) on every response including 404/429 (Requirement 7.8, 7.11).
9. On a 200 (not 304), call `TopicLinkService.recordAccess(topicLinkId)`, which only writes when the stored `lastAccessedAt` is more than an hour old — the same `LAST_SEEN_RESOLUTION` idiom `VisitorService.touch` already implements (Requirement 7.14). The write also refreshes the *visitor's* `lastSeenAt` (via `VisitorService`-style touch on `visitorId`) so a visitor polled only through public links is not cleaned up as inactive — this is the concrete mechanism behind Requirement 7.14 "record that as Visitor activity for Visitor_Cleanup purposes."

`FeedRenderer`, `RenderItem` and `XmlText.escape` are new files in `com.rss.feed`, carried over from the `custom-feed-builder` design's Components section unchanged (pure, format-agnostic rendering of a `List<RenderItem>` to RSS 2.0 / Atom 1.0 / JSON Feed 1.1, with `etag()` for the cache check). No `CustomFeed`-specific fields exist in `RenderItem`.

### Controllers/config touched (minimal)

- **`CorsConfig`**: add `registry.addMapping("/f/**").allowedOrigins("*").allowedMethods("GET", "HEAD", "OPTIONS")`, separate from the existing credentialed `/api/**` mapping (Requirement 7.9).
- **`SitemapController.robots()`**: add `"Disallow: " + context + "/f/\n"` (Requirement 7.11); `sitemap()` is untouched, since it only ever lists main-feed topic/source pages, never `/my/**` or `/f/**` (Requirement 7.11's "not in sitemap.xml" holds by construction).
- **`VisitorCleanup`**: when deleting a batch of stale visitor ids, also `topicLinkRepository.deleteByVisitorIds(batch)` (parallel to the existing `subscriptionRepository.deleteByVisitorIds(batch)` call).

### `TopicLinkController` (new) — owner-facing

```java
@RestController
@RequestMapping("/api/me/topics/{topic}/links")
class TopicLinkController {
    @GetMapping            TopicLinkDto get(...);               // getOrCreate
    @PostMapping("/regenerate") TopicLinkDto regenerate(...);   // after owner confirms, Requirement 7.4
}
```

Both 404 via `NoSuchElementException` when the visitor has no subscription with that topic — same pattern as the rules endpoints.

### Frontend: links panel

`MyFeedsManager.jsx` groups feeds by topic (it already has `myTopics` derived); add a "Links" action per topic heading (not per feed row, since links are per-`My_Feed_Topic`) that calls `rssService.getTopicLinks(topic)` and shows the three URLs with copy buttons and a "Regenerate" button behind a `window.confirm`-style dialog, calling `rssService.regenerateTopicLinks(topic)` (Requirement 7.3, 7.4). `rssService.js` gains `getTopicLinks(topic)` / `regenerateTopicLinks(topic)`.

## Data Models

### `subscriptions` table — one new column

| column | type | notes |
|---|---|---|
| rules | varchar(4000), nullable | JSON via `FeedRulesJsonConverter`; null reads back as default `FeedRules` |

### `articles` table — one new column

| column | type | notes |
|---|---|---|
| date_from_feed | boolean (tinyint), nullable, no default | `true`/`false` set by `FeedService.toArticle`; `null` for pre-existing rows |

### `topic_links` table (new)

| column | type | notes |
|---|---|---|
| id | bigint PK | |
| visitor_id | bigint, not null, indexed | no FK constraint, matching `Subscription` style |
| topic | varchar(100), not null | matches `Subscription.topic` |
| token | varchar(32), not null, unique | |
| created_at | timestamp, not null | |
| last_accessed_at | timestamp, nullable | null until first public fetch |

Unique on `(visitor_id, topic)`: one link identity per topic; `token` changes in place on regenerate.

## Correctness Properties

*A property is a characteristic or behavior that should hold true across all valid executions of a system—essentially, a formal statement about what the system should do. Properties serve as the bridge between human-readable specifications and machine-verifiable correctness guarantees.*

### Property 1: Visitor rules never store "hide duplicate descriptions"

For any submitted `FeedRulesDto` (any value of `hideDuplicateDescriptions`), validating and building Visitor_Rules through `FeedRulesValidation.validateAndBuild(dto, false)` SHALL always produce a `FeedRules` with `hideDuplicateDescriptions == false`.

**Validates: Requirements 1.5**

### Property 2: Shared validation is equivalent for admin and visitor call sites

For any `FeedRulesDto`, calling `FeedRulesValidation.validateAndBuild` from the admin path and from the Visitor path SHALL accept or reject the same input identically (same thrown exception type and message) for every field except `hideDuplicateDescriptions`, which Property 1 governs separately.

**Validates: Requirements 1.6**

### Property 3: Failed validation leaves stored rules unchanged

For any Subscription with existing Visitor_Rules and any invalid `FeedRulesDto` (violating a limit `FeedRulesValidation` enforces), calling `MyFeedService.updateRules` SHALL throw and SHALL leave the Subscription's stored rules equal to what they were before the call.

**Validates: Requirements 1.7**

### Property 4: Updating one Subscription's rules isolates every other entity

For any set of Subscriptions (possibly sharing a Feed, possibly belonging to different visitors) and any valid rules update to one of them, every other Subscription's stored rules, the shared Feed row, and its admin Feed_Rules SHALL be unchanged after the call.

**Validates: Requirements 1.8**

### Property 5: Visitor rules round-trip

For all valid Visitor_Rules (including both Keyword_Field selections, including the empty-set case), storing them on a Subscription and reading them back SHALL return an equivalent `FeedRules`, with empty Keyword_Fields read back as `{TITLE, DESCRIPTION}` exactly as `Feed.rules` already behaves.

**Validates: Requirements 1.9**

### Property 6: Hide_Posts_Group field checks match the stored article

For any stored Article and any combination of `requireImage`/`requireDescription`/`requireSecureLink` flags, `MyFeedFilter.applyRules` SHALL keep the article if and only if every enabled check's underlying stored field (image URL present, summary non-blank, link starts with `https://`) is satisfied.

**Validates: Requirements 2.3, 2.4, 2.5**

### Property 7: Date_From_Feed drives "require date"

For any stored Article with `dateFromFeed` in `{true, false, null}`, `MyFeedFilter.applyRules` with `requireDate` on SHALL omit the article if and only if `dateFromFeed == false`.

**Validates: Requirements 2.6, 4.3**

### Property 8: Whitelist/Blacklist follow the field-scoped, exclude-dominates rule

For any list of stored Articles and any Whitelist/Blacklist keyword and Keyword_Field configuration, `MyFeedFilter.applyRules` SHALL keep exactly the articles that (a) match at least one Whitelist keyword in a selected Whitelist field when the Whitelist is non-empty, and (b) match no Blacklist keyword in a selected Blacklist field — an article matching both lists SHALL be omitted.

**Validates: Requirements 2.7, 2.8, 2.9**

### Property 9: Title cleanup uses the subscription's own source name

For any Subscription (with or without a title override) and any stored Article, the `displayTitle` `MyFeedFilter.applyRules` returns SHALL equal `FeedRuleEngine.cleanTitle(rules, effectiveSourceName, article.getTitle())` where `effectiveSourceName` is the Subscription's title override or else the Feed's title, and the article SHALL be omitted if and only if that result is blank.

**Validates: Requirements 2.10**

### Property 10: Only the title changes in an Output_Item

For any Article that survives `MyFeedFilter.applyRules`, every field of the resulting Output_Item except the title SHALL equal the corresponding stored Article field.

**Validates: Requirements 2.11**

### Property 11: Visitor rules are isolated per Subscription on read

For any two Subscriptions with different Visitor_Rules (whether on the same Feed or different visitors) and any main-feed `ArticleService` output, filtering one Subscription's articles through `MyFeedFilter` SHALL depend only on that Subscription's own rules and stored articles, and main-feed Section/Topic_Page/Source_Page output SHALL be identical whether or not any Subscription has Visitor_Rules set.

**Validates: Requirements 2.12**

### Property 12: Section building composes cleaned-title dedup and per-source cap correctly

For any set of a visitor's Subscriptions in one topic and their stored articles, `MyFeedService.sections` SHALL remove near-duplicates computed on cleaned titles (keeping the first in rank order) and SHALL keep at most Max_Per_Source Output_Items per source counted after that duplicate removal.

**Validates: Requirements 3.1, 3.2**

### Property 13: Topic/feed listing backfill reaches the requested page across chunk boundaries

For any Scan_Limit and any set of a visitor's stored articles across several Subscriptions (including near-duplicates and rule-rejected rows spread across chunk boundaries), `MyFeedService.articles` SHALL return a page that is the correct slice of the fully deduplicated, rule-filtered, newest-first sequence, reaching the requested page whenever enough distinct qualifying articles exist within Scan_Limit rows scanned.

**Validates: Requirements 3.3, 6.1, 6.3**

### Property 14: My feeds filtering is idempotent

For any list of a visitor's articles across several Subscriptions, applying `MyFeedFilter` + duplicate removal + per-source cap to an already-filtered list SHALL return the same list.

**Validates: Requirements 3.7**

### Property 15: Date_From_Feed is set from the entry's own timestamp

For any parsed feed entry with or without its own timestamp, `FeedService.toArticle` SHALL store `dateFromFeed = true` when the entry has a timestamp and `false` otherwise.

**Validates: Requirements 4.1**

### Property 16: Public documents render exactly the filtered Output_Items

For any topic's filtered Output_Item list, the RSS, Atom and JSON Feed documents `FeedRenderer` produces for that list SHALL contain one entry per Output_Item with the same title, link, summary, image, source and publication time, and no additional or missing entries.

**Validates: Requirements 7.1**

### Property 17: Regenerating a token invalidates the old one

For any TopicLink with an existing token, calling `TopicLinkService.regenerate` SHALL produce a new token different from the old one, SHALL make `resolve(oldToken)` return empty afterward, and SHALL make `resolve(newToken)` resolve to the same visitor and topic the old token resolved to.

**Validates: Requirements 7.4**

### Property 18: Feed tokens are well-formed and collision-free

For any number of generated TopicLink tokens, each SHALL match `^[A-Za-z0-9_-]{32}$` and no two distinct TopicLinks SHALL share a token.

**Validates: Requirements 7.5**

### Property 19: Rendered documents are well-formed and free of disallowed characters

For any Output_Item list, including titles/summaries containing control characters, ampersands, angle brackets, and surrogate pairs, the RSS and Atom documents `FeedRenderer` produces SHALL be parseable XML containing no character disallowed by XML 1.0, and the JSON Feed document SHALL be valid JSON.

**Validates: Requirements 7.6**

### Property 20: Rate limiting composes per-IP and per-token correctly

For any sequence of requests to `/f/**` from a given IP and token, a request SHALL be rejected with 429 if and only if either the per-IP or the per-token limit for the current window has already been reached by prior requests in that sequence.

**Validates: Requirements 7.10**

### Property 21: Served documents never expose owner identity or configuration

For any TopicLink and its owner's Subscriptions and Visitor_Rules (including arbitrary keyword lists and feed URLs), the rendered RSS/Atom/JSON text SHALL NOT contain the visitor's id, any of the owner's source feed URLs, or any configured Visitor_Rules keyword, except where such text coincidentally also appears inside an Output_Item's own title/summary/link.

**Validates: Requirements 7.12**

### Property 22: Public access is recorded at most once per hour

For any sequence of public fetch timestamps for one TopicLink, the stored `lastAccessedAt` (and the owning visitor's `lastSeenAt`) SHALL be updated only on fetches that are more than one hour after the previously stored value, never more often.

**Validates: Requirements 7.14**

## Error Handling

- **Validation failures** (`FeedRulesValidation`) throw `IllegalArgumentException` with the same messages `FeedService.updateRules` already produces; `ApiExceptionHandler` maps these to 400, unchanged.
- **Unknown/foreign Subscription** (rules or links endpoints for a `feedId`/`topic` the visitor doesn't have) throws `NoSuchElementException`, mapped to 404 — same idiom as `MyFeedService.remove`.
- **Unknown or shape-invalid public token** (`/f/{token}.*`): `PublicTopicController` returns 404 directly (not via `ApiExceptionHandler`, since this controller does not throw for the common case — it is checked explicitly to avoid a stack trace per bad guess).
- **Rate limit exceeded** (either `/api/me/feeds/add` style limiter reuse is not needed here, but `/f/**`'s own limiters): throws the existing `TooManyRequestsException`, mapped to 429 by `ApiExceptionHandler`, with `Retry-After` set by the controller from the limiter's window.
- **Scan_Limit misconfiguration** (`rss.myfeeds.max-scan-rows < 1`): `MyFeedService`'s constructor logs a warning and falls back to a default, mirroring `ArticleService`'s existing `maxPerSource` fallback pattern exactly.
- **Malformed stored `Subscription.rules` JSON**: `FeedRulesJsonConverter` falls back to `new FeedRules()` rather than throwing, so a corrupted row degrades to "unfiltered" instead of breaking the whole `/api/me` response.

## Testing Strategy

**Unit and property tests (jqwik, minimum 100 iterations per property, tagged `// Feature: my-feeds-rules, Property N: ...`)** cover the properties above. Properties reusing already-proven pure functions (`Deduplicator`, `SourceCapSelector`, `FeedRuleEngine.passesKeywordLists`, `FeedRenderer`'s core escaping) are scoped to the *new* wiring (subscription-specific source name, per-topic grouping, converter round-trip, token generation/rotation) rather than re-deriving `feed-quality-filters`'/`custom-feed-builder`'s own already-tested internals.

**Example-based / integration tests** cover what properties do not usefully fuzz:
- `FeedRulesJsonConverter` and `Subscription` persistence round-trip via `@DataJpaTest`, parallel to `FeedRulesOutsideTransactionTest`, confirming no session is needed to read `Subscription.rules` back (Requirement 5.1).
- A query-count assertion (e.g. Hibernate statement inspector or a spy on `SubscriptionRepository`) that building one visitor's sections/articles issues exactly one rules-bearing query, not one per subscription (Requirement 5.2).
- `VisitorPrivacyRepositoryTest`/`VisitorPrivacyAndDefaultsTest` updated per Requirement 3.6: their repository-level assertions (`findByFeeds`/`findSectionByFeeds` stay raw and unfiltered; main-feed queries exclude visitor-only feeds) are kept as-is, while any assertion that used to describe `MyFeedService`-level visitor output as "not deduplicated/capped" is rewritten to describe the new, deduplicated/capped `MyFeedService` behavior instead — the two kept via distinct test methods so repository-level and service-level claims don't collide.
- A legacy-row scenario confirming `articles.date_from_feed` reads back `null` for a pre-existing row and `subscriptions.rules` reads back as default `FeedRules` for a pre-existing row (Compatibility 3), parallel to the existing `feedWithoutRuleDataReadsBackWithDefaults` test.
- Scan_Limit configuration fallback (`rss.myfeeds.max-scan-rows < 1` logs a warning and uses the default), parallel to `ArticleService`'s existing `maxPerSource` fallback test.
- ETag/Last-Modified/304 behavior, `Cache-Control` max-age, `X-Robots-Tag` presence across the 200/304/404/429 branches, and the empty-topic 200-with-valid-empty-document case: each as one or two representative `MockMvc`/`@SpringBootTest` scenarios per branch, since these are conditional header-setting logic, not data-varying behavior.
- Admin "Manage feeds" rules form continues to work unchanged after `FeedRulesForm` extraction (`hideOptions=[]` renders all five Hide_Posts options) — a frontend/component-level smoke check, not part of the jqwik suite.

## Configuration

New properties, documented with defaults in both `backend/src/main/resources/application.properties` and `backend/src/test/resources/application.properties`:

```properties
# My feeds rules (Phase 1): stored rows scanned (not returned) to fill one page/section under strict rules
rss.myfeeds.max-scan-rows=500

# Public topic links (Phase 2)
# Item count per /f/** document
rss.public.max-items=50
# Cache-Control max-age (seconds) on /f/** responses
rss.public.cache-seconds=300
# Per-IP request limit for /f/**
rss.public.requests-per-minute-per-ip=60
# Per-token request limit for /f/**
rss.public.requests-per-minute-per-token=120
```

No new external services or required environment variables; the existing root Dockerfile and Render database continue to work unchanged (Compatibility 1).

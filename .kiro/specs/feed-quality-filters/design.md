# Design Document: Feed Quality Filters

## Overview

This feature adds four independent, composable quality layers on top of the existing feed pipeline, plus a new kind of read-only derived topic:

1. **Cross-source duplicate removal** — a pure, stateless post-filter applied when `Article_Service` assembles a Section, Topic_Page or Source_Page.
2. **Tracking-parameter link cleanup** — a pure URL transform applied once, in `Feed_Service`, when an entry is turned into an `Article`, before it is saved.
3. **Per-source card limit** — a pure selection post-filter applied only when `Article_Service` assembles a Section (not Topic_Page/Source_Page), after duplicate removal.
4. **Per-feed rules** — a "Hide posts with" group (require image, require description, require date, require secure link, hide duplicate descriptions), a Whitelist (include Keywords) and a Blacklist (exclude Keywords) each with their own Keyword_Fields ("Apply To": Title, Description, Link, Image URL), and a "Clean title" group (auto-clean source name, Cleanup_Patterns). All applied in `Feed_Service`, per entry, at fetch time, before the entry is stored. Rules live on `Feed` as a new embedded structure with filtering-free defaults.
5. **Keyword topics** — a new, feed-less kind of topic, defined in code next to `DefaultFeeds`, evaluated at read time by filtering the article pool of its `Source_Topics`.

The design keeps the existing read path (`ArticleRepository` queries, `MAIN_FEEDS` filter, `/api/me` visitor path) untouched at the SQL level: all new filtering (dedup, per-source cap, keyword-topic membership) happens in Java, in `ArticleService`, on the `List<Article>` already fetched from the repository. This keeps Requirement 1.11 and 6.1 (visitor feeds unaffected) true by construction — the visitor code path (`findByFeeds`, `findSectionByFeeds`) is never touched.

Everything introduced is additive: new columns/tables with safe defaults (`ddl-auto=update`), new config properties with defaults matching current behavior, and no change to existing endpoints' URL shapes or response shapes beyond new optional fields.

## Architecture

```mermaid
flowchart TD
    subgraph "Write path (Feed_Service)"
        E[Feed entry] --> C0[Evaluate Hide_Posts_Group<br/>image / description / date / secure link /<br/>duplicate description, against entry as received]
        C0 -->|rejected| DROP[entry skipped]
        C0 -->|accepted| C1[Link cleanup<br/>strip Tracking_Parameters]
        C1 --> C2[Whitelist / Blacklist<br/>match Keyword_Fields of raw entry]
        C2 -->|rejected| DROP
        C2 -->|accepted| C3[Title cleanup<br/>auto-clean source name, then Cleanup_Patterns]
        C3 -->|blank title| DROP
        C3 -->|ok| SAVE[(Article saved)]
    end

    subgraph "Read path (Article_Service)"
        Q[ArticleRepository query<br/>existing SQL, unchanged] --> D1[Duplicate removal<br/>Near_Duplicate by Title_Key]
        D1 --> K{Section?}
        K -->|yes| D2[Max_Per_Source cap]
        K -->|no, Topic/Source page| D3[page/backfill to size N]
        D2 --> OUT[SectionDto]
        D3 --> OUT2[ArticleDto list]
    end

    subgraph "Keyword topics"
        KT[Keyword_Topic definition] --> KF[filter Source_Topics' articles<br/>by Keyword match]
        KF --> D1
    end
```

### Why filtering happens in Java, not SQL

Near_Duplicate comparison (Jaccard similarity of word sets) and per-source capping are not expressible as plain SQL predicates without per-pair comparison, and the existing queries already return a bounded, ranked page (`PageRequest`). Doing the extra filtering in `ArticleService` on the already-fetched `List<Article>` keeps the repository layer, the `MAIN_FEEDS` boundary, and the visitor (`/api/me`) path completely unchanged, directly satisfying Requirement 1.11 and 6.1.

Because filtering can reduce a fetched page below the requested size, `ArticleService` needs a **backfill loop**: fetch a page, filter, and if short of the requested size and more rows might exist, fetch the next page and continue (Requirement 1.9). The loop stops when either the result reaches the requested size or a fetch returns fewer rows than asked (no more data).

### Why Feed_Rules happen in `Feed_Service`, not `Article_Service`

Feed_Rules are about what gets **stored**, not how stored articles are later **displayed**. Keeping them in `FeedService.toArticle` / `storeEntries` means they run once per entry at fetch time (cheap), not on every page read, and they naturally only affect newly fetched entries (Requirement 4.11), since already-stored `Article` rows are never re-processed. Link cleanup (Requirement 2) lives in the same place for the same reason.

### Ordering inside the write path

Requirement 4.9 and 4.30 pin down evaluation order precisely, and the architecture above follows it exactly:

1. **Hide_Posts_Group** (require image, require description, require date, require secure link, hide duplicate descriptions) is evaluated against the entry **as received**: original image URL, original summary, the feed-supplied Published_Date, the original link (before Requirement 2 cleanup), and the Normalized_Description compared against already-stored articles of the same feed.
2. **Link cleanup** (Requirement 2) runs next, computing the cleaned link that will be stored.
3. **Whitelist/Blacklist** matching runs against the entry **as received** too (original title before title cleanup, summary as received, original link before cleanup, original Image_URL), per Keyword_Fields.
4. **Title cleanup** (auto-clean source name, then Cleanup_Patterns) runs last, only on entries that passed every prior check, and only changes the title.

This ordering means a Keyword or Cleanup_Pattern that happens to match text introduced or removed by an earlier step still behaves predictably: filtering always sees the original entry, cleanup always runs after filtering decided to keep the entry.

## Components and Interfaces

### New pure utility classes (backend/src/main/java/com/rss/feed and com/rss/service)

**`TitleSimilarity`** (new, `com.rss.feed` package, next to `Html.java`) — pure functions, no Spring dependencies, easy to property-test directly:

```java
final class TitleSimilarity {
    static String titleKey(String title);                 // Requirement 1.4
    static boolean isNearDuplicate(String keyA, String keyB, double threshold); // Requirement 1.5, 1.7
}
```

`titleKey`: lower-case → replace non-letter/digit runs with a single space → trim/collapse whitespace → split into words → drop stop words and words of length < 3 → rejoin with single spaces, preserving relative order (order does not affect the Jaccard set-comparison but keeps the key human-debuggable in logs).

A small built-in stop-word list (English + Latvian + Russian, the three content languages in `DefaultFeeds`) lives as a `Set<String>` constant; it is intentionally short (articles, conjunctions, prepositions) since the Jaccard threshold already tolerates minor wording differences.

`isNearDuplicate`: if either key has fewer than 3 words (Requirement 1.7), return `keyA.equals(keyB)`; otherwise compute Jaccard similarity of the two word sets and compare to `threshold`.

**`Deduplicator`** (new, `com.rss.service`):

```java
final class Deduplicator {
    static List<Article> removeNearDuplicates(List<Article> rankedArticles, double threshold);
}
```

Single linear pass over the already-ranked input: for each article, compute `titleKey(title)` and compare against the keys of articles already kept (same grouping call — the caller only ever passes articles from one Section/topic/source, satisfying Requirement 1.8); keep the article unless it is a Near_Duplicate of one already kept. This directly implements "keep first occurrence, drop the rest" (Requirement 1.3) and the order-preservation / no-two-survivors-are-duplicates invariant (Requirement 1.13). Comparing each new article only against *kept* articles (not all previous articles) is what makes the result's survivors pairwise non-duplicate while still being a single linear pass. The same function serves Sections, Topic_Pages and Source_Pages (Requirement 1.1, 1.2, 1.10) — only the list the caller passes in differs.

**`SourceCapSelector`** (new, `com.rss.service`):

```java
final class SourceCapSelector {
    static List<Article> capPerSource(List<Article> rankedArticles, int maxPerSource);
}
```

Single linear pass, keeping a running `Map<String sourceName, Integer count>`; keep an article iff its source's count is below `maxPerSource`, in which case increment the count (Requirement 3.1, 3.3, 3.5, 3.6 — this is exactly "take while respecting a per-key cap", which both yields a subsequence of the input order and fills slots with the next eligible candidate because it is evaluated strictly in rank order).

**`LinkCleaner`** (new, `com.rss.feed`, next to `UrlGuard.java`):

```java
final class LinkCleaner {
    static String stripTrackingParams(String link);
}
```

Parses the link with `java.net.URI`/manual query-string split; if parsing fails, returns the input unchanged (Requirement 2.5). Otherwise splits the query string on `&`, drops any pair whose name (case-insensitively) starts with `utm_` or equals `at_medium`, `at_campaign`, `fbclid`, `gclid`, rejoins the remaining pairs in original order, and reattaches them to scheme+host+path (+ fragment) without a trailing `?` if no pairs remain (Requirement 2.2, 2.3, 2.4, 2.9).

**`FeedRules`** (new embeddable, `com.rss.entity`):

```java
@Embeddable
class FeedRules {
    // Hide_Posts_Group (Requirement 4.2, 4.23-4.26)
    boolean requireImage;
    boolean requireDescription;
    boolean requireDate;
    boolean requireSecureLink;
    boolean hideDuplicateDescriptions;

    // Whitelist / Blacklist (Requirement 4.3-4.5, 4.35-4.49)
    @ElementCollection List<String> includeKeywords;      // "Whitelist"
    @ElementCollection List<String> excludeKeywords;      // "Blacklist"
    @ElementCollection @Enumerated(STRING) Set<KeywordField> includeKeywordFields; // default {TITLE, DESCRIPTION}
    @ElementCollection @Enumerated(STRING) Set<KeywordField> excludeKeywordFields; // default {TITLE, DESCRIPTION}

    // Clean_Title_Group (Requirement 4.6, 4.27-4.29)
    boolean autoCleanSourceName;
    @ElementCollection List<String> cleanupPatterns;
}

enum KeywordField { TITLE, DESCRIPTION, LINK, IMAGE_URL }
```

**`FeedRuleEngine`** (new, `com.rss.service`): the pure decision/transform functions used by `FeedService`:

```java
final class FeedRuleEngine {
    // Hide_Posts_Group, evaluated against the entry as received (4.2, 4.23-4.26, 4.30)
    static boolean passesHidePostsGroup(FeedRules rules, RawEntry entry, Set<String> existingNormalizedDescriptions);

    // Whitelist/Blacklist, evaluated against the entry as received, per Keyword_Fields (4.3-4.5, 4.40-4.45, 4.9)
    static boolean passesKeywordLists(FeedRules rules, RawEntry entry);

    // Title cleanup: auto-clean source name, then Cleanup_Patterns (4.6, 4.27, 4.29)
    static String cleanTitle(FeedRules rules, String sourceName, String title);

    static List<String> sanitizeList(List<String> raw);                              // 4.15, 4.16
    static boolean containsKeyword(String haystack, String keyword);                  // 4.8, 4.43 literal, case-insensitive
    static String normalizeDescription(String summary);                               // Normalized_Description, 4.26
}
```

`RawEntry` is a small record (`title, summary, link, imageUrl, publishedAt`) carrying the feed entry's fields exactly as parsed, before any cleanup — used so the pure functions above do not depend on `FeedEntry`/Spring types and can be property-tested directly.

`passesHidePostsGroup` rejects iff: `requireImage` and the image URL is missing or not http(s); or `requireDescription` and the summary is missing/blank after trim; or `requireDate` and there is no Published_Date; or `requireSecureLink` and the link's scheme is not `https`; or `hideDuplicateDescriptions` and the entry's Normalized_Description is non-blank and present in `existingNormalizedDescriptions` (the set of Normalized_Descriptions of articles already stored for the same feed within the retention period, computed once per `storeEntries` call — Requirement 4.26, 4.30).

`passesKeywordLists` rejects iff: `includeKeywords` is non-empty and none of them occurs (via `containsKeyword`) in any field selected by `includeKeywordFields`; or any entry of `excludeKeywords` occurs in any field selected by `excludeKeywordFields` (exclude dominates — Requirement 4.5). Each Keyword_Field maps to the corresponding raw entry value (`TITLE`→title, `DESCRIPTION`→summary, `LINK`→link, `IMAGE_URL`→imageUrl); matching is plain substring search on lower-cased strings (Requirement 4.8, 4.43) — no regex compilation, so regex metacharacters in a keyword are treated literally by construction.

`cleanTitle` first applies auto-clean source name — if `autoCleanSourceName` is set, it checks (case-insensitively, literal) whether the title starts or ends with the feed's Source name immediately followed/preceded by one of the Title_Separators (`" - "`, `" | "`, `" : "`, `" – "`, `" — "`), and if so removes that leading/trailing `Source + separator` segment — then removes every occurrence of every Cleanup_Pattern (case-insensitively, literal substring replace — implemented with a manual lower-case index search, not `String.replaceAll`, to avoid regex semantics), and finally trims the result once (Requirement 4.27, 4.29).

`sanitizeList` trims each entry, drops blanks, and is used both when saving `FeedRules` (Requirement 4.15) and when validating (Requirement 4.16, together with a size/length check applied by the controller before saving, and the Keyword_Fields-must-be-non-empty-when-Keywords-present check from Requirement 4.44/4.45).

### Keyword topics

**`KeywordTopics`** (new, `com.rss.service`, alongside `DefaultFeeds`):

```java
public final class KeywordTopics {
    public record Definition(String name, List<String> sourceTopics, List<String> keywords, String region) {}
    public static final List<Definition> ALL = List.of(
        new Definition("Hockey", List.of("Latvija: Sports"),
                List.of("hokej", "hockey", "хокке"), Regions.LATVIA_LV.key())
    );
}
```

(Latvian "hokejs"/"hokeju..." and Russian "хоккей" both match the short literal substrings above case-insensitively; English "hockey" covers the international spelling. One Latvian region key is used, matching Requirement 5.13's instruction to define the first Keyword_Topic in the Latvian region from "Latvija: Sports".)

At startup, `RefreshScheduler` (or a small new `@EventListener(ApplicationReadyEvent.class)` method next to `seed()`) validates `KeywordTopics.ALL`: throws a startup error naming any `Definition.name()` that collides with an existing feed topic (`DefaultFeeds.TOPIC_ORDER`, Requirement 5.10), and logs a warning (without failing startup) for any `sourceTopics` entry not present in `DefaultFeeds.TOPIC_ORDER` (Requirement 5.11), then drops that missing source topic from the effective list used at read time.

`ArticleService.topics()` appends `KeywordTopics.ALL` names after the built-in topics (Requirement 5.5). `ArticleService.sectionsFor`/`articles` recognize a Keyword_Topic name and, instead of querying `ArticleRepository` by `topic = :topic`, query by `topic in :sourceTopics` and then filter in Java by keyword match (`FeedRuleEngine.containsKeyword`), before feeding the result through the same dedup/cap/backfill pipeline as any other topic (Requirement 5.3, 5.4, 5.14). Region visibility (Requirement 5.6) reuses the existing `DefaultFeeds.regionOf`-style lookup, extended with a `KeywordTopics` lookup, in the same filter `ArticleService.sectionsFor` already applies.

### Controllers

- `FeedController`: `FeedDto` gains a `rules` field (new `FeedRulesDto`); a new endpoint `PUT /api/feeds/{id}/rules` (admin-only, reuses `adminGuard.requireAdmin`) validates (size/length, Keyword_Fields-non-empty — Requirement 4.16, 4.44) and saves `FeedRules` via a new `FeedService.updateRules(id, FeedRulesDto)` (Requirement 4.13, 4.14).
- `SitemapController`: topic loop already iterates `articleService.topics()`, so Keyword_Topics are included automatically; `newestByTopic()` needs a variant (or Java-side max) for Keyword_Topics since their "topic" is virtual — computed as the max of `newestByTopic()` over their `sourceTopics`, restricted to matching articles. Simplest correct approach: reuse `findTopicPage`-style data already loaded for `topics()` is not enough for "newest matching article", so `SitemapController` calls a new `ArticleService.newestForTopic(topic)` that internally dispatches to either the plain `byTopic.get(topic)` map or, for a Keyword_Topic, scans its `sourceTopics`' articles for the newest keyword match.
- `AdminController`: unchanged.
- `HomeController`/`ArticleController`: unchanged signatures; behavior changes only inside `ArticleService`.

### Frontend

- `FeedManager.jsx` gains a "Rules" row-action per feed opening a small inline form modelled on the rss.app Global Filter panel:
  - a "Hide posts with" checkbox group (require image, require description, require date, require secure link, hide duplicate descriptions);
  - a "Whitelist" panel: a chip input for include Keywords (add on confirm/Enter, remove on chip's remove control) plus an "Apply To" checkbox group (Title, Description, Link, Image URL);
  - a "Blacklist" panel with the same chip input and its own independent "Apply To" group;
  - a "Clean title" group: an auto-clean-source-name toggle and a textarea for Cleanup_Patterns, one per line.
  - calls new `rssService.getFeedRules(id)` / `updateFeedRules(id, rules)` → `GET`/`PUT /api/feeds/{id}/rules`.
  - This is a straightforward CRUD form over an admin-only resource; no property-based testing applies here (see Testing Strategy).
- No other frontend changes are required: Sections/Topic/Source pages already render whatever `ArticleDto` list the backend returns, and Keyword_Topics appear automatically wherever `topics()`/`/api/sections` are consumed. `layout.js` (`mixSections`) and the region selector in `App.jsx` are untouched (Requirement 3.9, 6.2).

## Data Models

### `Feed` entity — new embedded column group

```java
@Embedded
private FeedRules rules = new FeedRules(); // every flag false, every list/set empty except the two
                                            // Keyword_Fields sets, which default to {TITLE, DESCRIPTION}
```

`FeedRules` is `@Embeddable` with:
- Five `boolean` flags (`requireImage`, `requireDescription`, `requireDate`, `requireSecureLink`, `hideDuplicateDescriptions`), each a plain column with Hibernate column default `0` (`false`), satisfying "defaults that apply no filtering" (Requirement 4.1).
- `autoCleanSourceName: boolean`, same default-`false` pattern.
- `includeKeywords`, `excludeKeywords`, `cleanupPatterns`: `@ElementCollection(fetch = LAZY) @CollectionTable(...)`, each a `List<String>` of length ≤ 100 chars, list size ≤ 50 (enforced in the service/controller, not the schema). New tables created by `ddl-auto=update`; an absent row means an empty list.
- `includeKeywordFields`, `excludeKeywordFields`: `@ElementCollection` of `KeywordField` enum values, own join tables. **Default when the table has no rows for a feed is `{TITLE, DESCRIPTION}`**, not empty — this is implemented in `FeedRulesDto.from`/the entity's getter rather than relying on an empty collection reading back as "no fields", so existing feed rows (no rows in the new table) behave exactly as criteria 3, 4 and 9 required before Keyword_Fields existed (Requirement 4.39).

Existing feed rows get all five boolean flags `false`, `autoCleanSourceName = false`, no rows in any of the new collection tables (read back as empty keyword/pattern lists and as the `{TITLE, DESCRIPTION}` default for both Keyword_Fields sets) — satisfying Requirement 6.3 without a data migration script.

### `Article` entity

No new columns. `link` and `sourceDomain` already store whatever `toArticle` computes; `toArticle` is changed to compute them from the *cleaned* link (Requirement 2.7). `uid` continues to be computed from `guid` or link exactly as today (Requirement 2.6) — critically, the uid is computed from the **pre-cleanup** key the code already extracts (`entry.guid()` or `entry.link()` straight from the parsed feed, before `LinkCleaner` runs), so deployment of this feature does not change any existing article's uid and does not cause re-insertion.

### `FeedRulesDto` (new)

```java
public record FeedRulesDto(
        boolean requireImage, boolean requireDescription, boolean requireDate,
        boolean requireSecureLink, boolean hideDuplicateDescriptions,
        List<String> includeKeywords, Set<KeywordField> includeKeywordFields,
        List<String> excludeKeywords, Set<KeywordField> excludeKeywordFields,
        boolean autoCleanSourceName, List<String> cleanupPatterns) {
    public static FeedRulesDto from(FeedRules r) { ... } // applies the {TITLE, DESCRIPTION} default
}
```

### Configuration (`application.properties`)

```properties
# Cross-source duplicate removal (Requirement 1)
# Minimum title-word-set similarity (Jaccard) for two articles to be treated as the same story.
rss.dedup.threshold=0.8
# Maximum cards from one source in a single home section (Requirement 3)
rss.section.max-per-source=2
```

### `KeywordTopics.Definition`

Plain in-memory record, not persisted; listed in full above under Components.

## Correctness Properties

*A property is a characteristic or behavior that should hold true across all valid executions of a system—essentially, a formal statement about what the system should do. Properties serve as the bridge between human-readable specifications and machine-verifiable correctness guarantees.*

### Redundancy reflection (removed from the raw prework)

The prework above identified many testable criteria that collapse into a smaller set of properties once redundancy is removed:

- Requirements 1.1, 1.2, 1.3, 1.10 and 1.13 are all instances of one property of `Deduplicator.removeNearDuplicates`: it returns an order-preserving sublist where every kept article was first-in-group and no two kept articles are Near_Duplicates. One property (Property 3) covers all four.
- Requirements 1.7 is the boundary clause of the same relation Requirement 1.5 defines; both become one property of `isNearDuplicate` (Property 2).
- Requirements 2.1, 2.2, 2.3, 2.4 and 2.9 are all facets of a single "only Tracking_Parameters are removed, everything else is preserved" property of `stripTrackingParams` (Property 6).
- Requirements 3.1, 3.3, 3.5, 3.6 are all facets of one "rank-order-preserving, cap-respecting subsequence" property of `capPerSource` (Property 9).
- Requirements 4.2, 4.23, 4.24, 4.25 and 4.26 are five independent clauses of one boolean decision function, `passesHidePostsGroup`; they become one property (Property 10) with five sub-clauses, since they share one "accepts iff all enabled checks pass" structure and a single generator can vary all five dimensions at once.
- Requirements 4.3, 4.4, 4.5, 4.40, 4.41 are all clauses of `passesKeywordLists`'s "include-or-no-include-keywords AND NOT exclude, each restricted to its own Keyword_Fields" rule; one property (Property 11) covers all five.
- Requirements 4.8 and 4.43 are the same literal-matching guarantee applied to two call sites that both go through `containsKeyword`; one property (Property 12) covers both.
- Requirements 4.15, 4.16, 4.44, 4.45 are all clauses of one list-sanitization-and-validation property (Property 15).
- Requirements 4.10 and 4.46 both state "Feed_Rules evaluation never mutates fields it only inspects"; one property (Property 17) covers description, link and image.
- Requirements 4.22 and 4.49 are both round-trip clauses of the same `FeedRules` persistence property (Property 16), extended to also cover the two Keyword_Fields sets.
- Requirements 4.27 and 4.34 are, respectively, the well-formedness and idempotence of the same `cleanTitle`-with-auto-clean transform; kept as two properties (14a well-formedness is folded into Property 13/14 below) since one is a shape guarantee and the other an idempotence guarantee — different proof obligations even on the same function.
- Requirements 5.7 and 4.8/4.43 are the same literal-matching guarantee again; already covered by Property 12.
- Requirements 1.11, 3.4, 3.8, 1.8, 4.9, 4.11, 4.12, 4.17, 4.18, 4.29, 4.30, 4.42, 5.4, 5.5, 5.8, 5.10, 5.11, 5.12, 5.13, 6.1, 6.3 are pipeline-composition, ordering, authorization, startup-validation and persistence-wiring contracts best verified as concrete unit/integration examples (see Testing Strategy) rather than universal properties, because they describe *which code calls which*, not a pure function's input/output relationship.

### Property 1: Title_Key normalization is well-formed

For all title strings, `TitleSimilarity.titleKey(title)` contains only lower-case letters, digits, and single spaces between words, has no leading/trailing whitespace, and contains no word of length less than 3 and no word from the stop-word list.

**Validates: Requirements 1.4**

### Property 2: Near_Duplicate predicate matches the Jaccard rule

For all pairs of title strings whose computed Title_Keys each have at least 3 words, `TitleSimilarity.isNearDuplicate` returns true if and only if the Jaccard similarity of the two Title_Keys' word sets is at least the configured threshold; for all pairs where at least one Title_Key has fewer than 3 words, it returns true if and only if the two Title_Keys are equal.

**Validates: Requirements 1.5, 1.7**

### Property 3: Duplicate removal keeps the first of each Near_Duplicate group and preserves order

For all ranked lists of articles (from a Section, a Topic_Page or a Source_Page), `Deduplicator.removeNearDuplicates` returns a sublist (preserving relative order) such that: every kept article was the first occurrence, in input order, of its Near_Duplicate group; no two kept articles are Near_Duplicates of each other; and every omitted article is a Near_Duplicate of some kept article that precedes it in the input.

**Validates: Requirements 1.1, 1.2, 1.3, 1.10, 1.13**

### Property 4: Duplicate removal is idempotent

For all ranked lists of articles, applying `Deduplicator.removeNearDuplicates` to its own output returns the same list.

**Validates: Requirements 1.12**

### Property 5: Topic/source page backfill reaches the requested size whenever enough distinct articles exist

For all simulated article sources that can supply at least N articles with pairwise-distinct Title_Keys for a given topic/source, the page-building backfill loop returns exactly N articles after duplicate removal; for all simulated sources that can supply fewer than N such articles in total, the loop terminates and returns all of them, no more and no fewer.

**Validates: Requirements 1.9**

### Property 6: Link cleanup removes only Tracking_Parameters and preserves everything else

For all URLs with an arbitrary mix of tracking and non-tracking query parameters (names in arbitrary case) built on an arbitrary scheme/host/path/fragment, `LinkCleaner.stripTrackingParams` returns a URL with the same scheme, host, path and fragment, with every non-tracking parameter preserved with its original value, order and casing, and with no parameter whose name case-insensitively starts with `utm_` or equals `at_medium`, `at_campaign`, `fbclid` or `gclid`; when no parameters remain, the result has no `?`; when no parameters are tracking parameters, the result equals the input.

**Validates: Requirements 2.1, 2.2, 2.3, 2.4, 2.9**

### Property 7: Link cleanup is idempotent

For all link strings, `stripTrackingParams(stripTrackingParams(link))` equals `stripTrackingParams(link)`.

**Validates: Requirements 2.8**

### Property 8: Unparsable links are returned unchanged

For all strings that are not a valid URL, `stripTrackingParams` returns the input string unchanged.

**Validates: Requirements 2.5**

### Property 9: Per-source cap selects a rank-order-preserving subsequence respecting the limit

For all ranked lists of articles (each with a source) and all positive `maxPerSource` values, `SourceCapSelector.capPerSource` returns a subsequence of the input (same relative order) in which no source appears more than `maxPerSource` times, and every included article's position is justified by its source not yet having reached the limit at that point in the scan; for all sources with fewer eligible articles than the limit, all of that source's eligible articles are included.

**Validates: Requirements 3.1, 3.3, 3.5, 3.6**

### Property 10: Hide_Posts_Group accepts an entry if and only if every enabled check passes

For all combinations of the five Hide_Posts_Group flags and an entry (image URL including null/blank/non-http/http/https, summary including null/blank/non-blank, presence or absence of a Published_Date, link scheme http or https, and a Normalized_Description either absent or present in the "already stored for this feed" set), `FeedRuleEngine.passesHidePostsGroup` returns true if and only if: `requireImage` is false or the image URL is a valid http/https URL, AND `requireDescription` is false or the summary is non-blank after trim, AND `requireDate` is false or a Published_Date is present, AND `requireSecureLink` is false or the link's scheme is `https`, AND `hideDuplicateDescriptions` is false or the entry's Normalized_Description is blank or absent from the already-stored set.

**Validates: Requirements 4.2, 4.23, 4.24, 4.25, 4.26**

### Property 11: Whitelist/Blacklist filtering follows the exclude-dominates, field-scoped rule

For all combinations of title text, summary text, link, image URL, a Whitelist (Keywords + Keyword_Fields) and a Blacklist (Keywords + Keyword_Fields), `FeedRuleEngine.passesKeywordLists` returns true if and only if (the Whitelist's Keywords list is empty, or at least one Whitelist Keyword is found, case-insensitively, in at least one field selected by the Whitelist's Keyword_Fields) and (no Blacklist Keyword is found in any field selected by the Blacklist's Keyword_Fields).

**Validates: Requirements 4.3, 4.4, 4.5, 4.40, 4.41**

### Property 12: Keyword and pattern matching is literal and case-insensitive

For all haystack strings and all keyword/pattern strings — including keywords containing regex metacharacters such as `.`, `*`, `(`, `|` — `FeedRuleEngine.containsKeyword` (used for Whitelist/Blacklist matching and for `cleanTitle`) returns true if and only if a case-insensitive exact substring of the keyword occurs in the haystack, with no regex interpretation of the keyword's characters.

**Validates: Requirements 4.8, 4.43, 5.7**

### Property 13: Title cleanup removes every occurrence of every Cleanup_Pattern

For all titles and lists of Cleanup_Patterns, applying `cleanTitle` yields a trimmed result that contains no case-insensitive occurrence of any non-blank Cleanup_Pattern from the list.

**Validates: Requirements 4.6**

### Property 14: Title cleanup is idempotent

For all titles, Source names and `FeedRules` values, `cleanTitle(rules, source, cleanTitle(rules, source, title))` equals `cleanTitle(rules, source, title)`.

**Validates: Requirements 4.21, 4.34**

### Property 15: Feed_Rules list sanitization and validation enforce exactly the stated limits

For all lists of strings (including blank, whitespace-only, and non-blank entries), `FeedRuleEngine.sanitizeList` returns a list containing exactly the trimmed non-blank entries in original order; for all lists with more than 50 non-blank entries, or containing an entry longer than 100 characters after trimming, the validation step used by the controller rejects the request; for all Whitelist/Blacklist configurations where the Keywords list is non-empty and the corresponding Keyword_Fields set is empty, validation rejects the request naming that list; for all configurations where the Keywords list is empty, any Keyword_Fields selection (including empty) is accepted and no filtering is applied for that list.

**Validates: Requirements 4.15, 4.16, 4.44, 4.45**

### Property 16: Feed_Rules persistence round-trips

For all `FeedRules` values (the five boolean flags, `autoCleanSourceName`, and lists/sets of include Keywords with their Keyword_Fields, exclude Keywords with their Keyword_Fields, and Cleanup_Patterns, all within the size/length limits), saving the owning `Feed` and reading it back by id yields an equivalent `FeedRules` (same flags, same lists as sets of trimmed values and same Keyword_Fields sets, ignoring persisted order where JPA does not guarantee it).

**Validates: Requirements 4.22, 4.49**

### Property 17: Feed_Rules evaluation does not mutate fields it only inspects

For all entries and all `FeedRules` values, the `Article` produced by `toArticle` has the same `summary`, the same `imageUrl`, and the same cleaned `link` (per Property 6) regardless of the `FeedRules` applied, except that the entry may be skipped entirely or its title changed by title cleanup.

**Validates: Requirements 4.10, 4.46**

### Property 18: Title_Separator auto-clean removes only a matching leading/trailing Source segment

For all titles built by prepending or appending `Source + one of the Title_Separators` to an arbitrary base title, and for all other Source names, `cleanTitle` with `autoCleanSourceName` enabled removes exactly that leading/trailing `Source + separator` segment when the title's own feed Source matches (case-insensitively), and leaves the title unchanged (before Cleanup_Patterns) when the configured Source does not appear as a correctly separated leading/trailing segment.

**Validates: Requirements 4.27**

### Property 19: Keyword_Topic results only contain matching articles from the right source topics

For all `KeywordTopics.Definition` values and all pools of articles spread across several topics, every article returned by the Keyword_Topic's Topic_Page or Section query belongs to one of the Definition's `sourceTopics` and contains, case-insensitively, at least one of the Definition's keywords in its title or summary.

**Validates: Requirements 5.14**

### Property 20: Keyword_Topic pages are newest-first and paged like any other topic

For all pools of matching articles larger than one page, the Keyword_Topic's Topic_Page results are ordered by descending `publishedAt` (ties broken by descending id, matching `findTopicPage`), and requesting successive pages yields the same articles that a single request for the concatenated size would yield, with no duplicate across pages.

**Validates: Requirements 5.3**

### Property 21: Region-scoped Keyword_Topics are visible only in their region

For all Keyword_Topic definitions with a region set, and for all regions a visitor may be resolved to, the topic appears in `sectionsFor(region, ...)`'s output if and only if the visitor's region equals the Keyword_Topic's configured region; Keyword_Topics with no region appear for every region.

**Validates: Requirements 5.6**

## Error Handling

- **Invalid/unparsable article link** (Requirement 2.5): `LinkCleaner.stripTrackingParams` catches `URISyntaxException`/`IllegalArgumentException` internally and returns the original string; `toArticle` already rejects entries whose link is not http(s) via the existing `isHttp` check, so a non-parsable tracking-cleanup result still can't slip past the existing link validation — cleanup runs first, and `isHttp` is re-checked on its output.
- **Feed_Rules validation failure** (Requirement 4.16, 4.44): the new `PUT /api/feeds/{id}/rules` endpoint throws `IllegalArgumentException` (list too long, entry too long, or Keywords present with no Keyword_Field selected) which `ApiExceptionHandler.badRequest` already converts to the standard `{"ok": false, "error": "..."}` 400 shape — no new exception type needed.
- **Non-admin rule change** (Requirement 4.14): reuses `AdminGuard.requireAdmin`, which throws `ForbiddenException`, already mapped to 403 by `ApiExceptionHandler.forbidden`.
- **Feed not found / not a main feed**: the new rules endpoint follows the existing pattern in `FeedService.setEnabled`/`refreshFeedById` — `feedRepository.findById(id).filter(Feed::isDefaultFeed).orElseThrow(NoSuchElementException::new)`, mapped to 404 by the existing handler.
- **Keyword_Topic name collision with an existing feed topic** (Requirement 5.10): thrown as a plain `IllegalStateException` from the new startup validation method, naming the colliding topic in the message; an application-startup failure is appropriate here since it is a code/config authoring mistake, not a runtime condition.
- **Keyword_Topic referencing a missing source topic** (Requirement 5.11): logged via SLF4J `log.warn(...)` naming the missing topic; the startup validation method removes that one source topic from the effective definition used at read time and continues — it does not throw, so one bad `sourceTopics` entry cannot take down the whole app.
- **Title becomes blank after cleanup** (Requirement 4.7, 4.28): `storeEntries`/`toArticle` treats a blank title produced by either auto-clean-source-name or Cleanup_Patterns the same as today's blank-title case — `toArticle` already returns `null` for a blank title, so cleanup happens before that existing blank check, and no new error path is introduced.
- **Degenerate per-feed rules at the data level**: a feed with no rules set (all defaults) must behave exactly as today — `passesHidePostsGroup` and `passesKeywordLists` with every flag false and every keyword list empty always return true, and `cleanTitle` with `autoCleanSourceName=false` and an empty pattern list returns the trimmed original title unchanged, so existing feeds are provably unaffected by construction rather than by a special-cased branch.
- **Hide-duplicate-descriptions needs per-feed state**: computing `existingNormalizedDescriptions` requires one query per `storeEntries` call (`articleRepository` by `feedId` and retention window); if that query fails or the feed has no stored articles yet, the set is simply empty and no entry is rejected on that basis — fail-open, consistent with "no filtering" being the safe default.

## Testing Strategy

**Property-based tests** (the 21 properties above) are implemented with [jqwik](https://jqwik.net/), added as a new test-scope Maven dependency (`net.jqwik:jqwik:1.9.x`), since the project currently has no property-based testing library. jqwik integrates with JUnit 5, which `spring-boot-starter-test` already pulls in. Each property:

- Runs with `@Property(tries = 100)` at minimum (several run with more tries where the input space is large, e.g. Property 6's tracking-parameter mixes, or Property 10/11's multi-dimensional flag combinations).
- Uses jqwik `@Provide` generators for articles (random titles built from a small vocabulary plus controlled overlap, to ensure both duplicate and non-duplicate pairs are generated), URLs (random scheme/host/path/fragment/query-param combinations including tracking and non-tracking names in random case), `RawEntry` values (bounded random title/summary/link/imageUrl/date combinations), and `FeedRules` (bounded-size keyword/pattern lists, random flag and Keyword_Fields combinations).
- Is tagged with a comment referencing its design property, in the format: `// Feature: feed-quality-filters, Property N: <property text>`.
- Lives in new test classes next to the pure classes they exercise: `TitleSimilarityPropertyTest`, `DeduplicatorPropertyTest`, `LinkCleanerPropertyTest`, `SourceCapSelectorPropertyTest`, `FeedRuleEnginePropertyTest`, `FeedRulesRoundTripPropertyTest` (uses `@DataJpaTest` with H2, already a test dependency), `KeywordTopicPropertyTest`.

**Unit/example tests** cover the non-PBT acceptance criteria and integration points, using JUnit 5 + Mockito/`@DataJpaTest` (H2) already available via `spring-boot-starter-test`:

- `ArticleServiceTest`: dedup/cap/backfill applied to Sections and Topic_Pages but not Source_Pages per the right rules (1.8, 1.11, 3.4, 3.8); Keyword_Topic wiring into `topics()`, `sectionsFor`, `articles` (5.4, 5.5, 5.8, 5.9, 5.12).
- `FeedServiceTest`: `uid` computed from the pre-cleanup guid/link (2.6); cleaned link stored in `link`/`sourceDomain` (2.7); Hide_Posts_Group and Whitelist/Blacklist evaluated against the entry as received, before title cleanup (4.9, 4.30, 4.42); auto-clean source name composed with Cleanup_Patterns, final trim (4.29); Feed_Rules apply only to newly fetched entries, not re-applied to stored rows (4.11, 4.47).
- `RefreshSchedulerTest`: `seed()` leaves admin-edited `FeedRules` on existing feeds untouched, and applies a `Seed`'s initial rules only on first creation (4.17, 4.18); Keyword_Topic startup validation rejects a name collision with the topic name in the message, and logs-and-continues on one missing source topic (5.10, 5.11).
- `FeedControllerTest` (`@WebMvcTest`): non-admin request to `PUT /api/feeds/{id}/rules` returns 403 with the standard error shape (4.14); admin request round-trips through the DTO (4.13, complementing the persistence property); a Whitelist/Blacklist with Keywords but no Keyword_Field selected is rejected with a 400 naming the list (4.44).
- `SitemapControllerTest`: a Keyword_Topic with a matching article appears in `sitemap.xml` with the newest matching article's date (5.12); one with no region appears in every region's home entry, one with a region only in that region's.
- Config/compatibility checks (not property or integration tests, simple assertions): `rss.dedup.threshold` and `rss.section.max-per-source` default to 0.8/2 when unset and fall back to the default with a logged warning when `max-per-source < 1` (1.6, 3.2, 3.7); a `Feed` row created before this feature (no `FeedRules` collection rows) reads back as all-defaults including the `{TITLE, DESCRIPTION}` Keyword_Fields default (4.39, 6.3).

**Out of scope for both PBT and unit testing, per the requirements' own boundaries**: the home-page response-time budget (6.6) is a non-functional/performance concern better suited to a separate load-test script run manually against a 5,000-article dataset, not part of the automated unit/property suite; Docker/Render startup without new external services (6.4) and documentation of new properties (6.5) are operational/documentation checks verified by manual deployment and code review, not executable tests; the Manage Feeds Feed_Rules form's layout and chip-input interaction (4.32, 4.35, 4.36, 4.37) are UI presentation concerns with no backend property to verify and are covered, if at all, by manual QA against the rss.app Global Filter panel reference.

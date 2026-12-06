                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            # Implementation Plan: Feed Quality Filters

## Overview

Implementation language: Java (Spring Boot backend, `com.rss.*`) and React (frontend), as in the design. Work follows the requirement priority order: duplicate removal, link cleanup, per-source cap, per-feed rules (Hide posts group, Whitelist/Blacklist with Keyword_Fields, Clean title) with the "Manage feeds" form, keyword topics, then compatibility and configuration. Pure logic classes are built first and tested with jqwik property tests, then wired into `ArticleService`, `FeedService`, `FeedController` and `RefreshScheduler`.

## Tasks

- [x] 1. Project setup and configuration
  - [x] 1.1 Add jqwik test dependency and configuration properties
    - Add `net.jqwik:jqwik` (test scope) to `backend/pom.xml`
    - Add `rss.dedup.threshold=0.8` and `rss.section.max-per-source=2` with explanatory comments to `application.properties`
    - _Requirements: 1.6, 3.2, 6.5_

- [x] 2. Cross-source duplicate removal (Requirement 1)
  - [x] 2.1 Implement `TitleSimilarity`
    - Create `com.rss.feed.TitleSimilarity` with `titleKey` (lower-case, punctuation to spaces, collapse, drop stop words EN/LV/RU and words shorter than 3) and `isNearDuplicate` (Jaccard, identical-key rule for fewer than 3 words)
    - _Requirements: 1.4, 1.5, 1.7_
  - [ ]* 2.2 Write property tests for `TitleSimilarity`
    - **Property 1: Title_Key normalization is well-formed**
    - **Property 2: Near_Duplicate predicate matches the Jaccard rule**
    - **Validates: Requirements 1.4, 1.5, 1.7**
  - [x] 2.3 Implement `Deduplicator`
    - Create `com.rss.service.Deduplicator.removeNearDuplicates(List<Article>, double)`: single pass, compare only against kept articles, keep first, preserve order
    - _Requirements: 1.1, 1.2, 1.3, 1.10, 1.12, 1.13_
  - [ ]* 2.4 Write property tests for `Deduplicator`
    - **Property 3: Duplicate removal keeps the first of each Near_Duplicate group and preserves order**
    - **Property 4: Duplicate removal is idempotent**
    - **Validates: Requirements 1.1, 1.2, 1.3, 1.10, 1.12, 1.13**
  - [x] 2.5 Wire duplicate removal into `ArticleService`
    - Inject `rss.dedup.threshold`; apply to main-feed Sections, Topic_Pages and Source_Pages only (not `/api/me` paths)
    - Add a backfill loop for Topic_Pages and Source_Pages: fetch, filter, keep fetching until N articles or no more rows; dedup across earlier pages of the same topic
    - Compare titles only within one Section, topic or source
    - _Requirements: 1.1, 1.2, 1.8, 1.9, 1.10, 1.11_
  - [ ]* 2.6 Write property test for backfill and unit tests for `ArticleService` dedup
    - **Property 5: Topic/source page backfill reaches the requested size whenever enough distinct articles exist**
    - Unit tests: region scoping, visitor lists unchanged, cross-page duplicates
    - **Validates: Requirements 1.8, 1.9, 1.11**

- [x] 3. Checkpoint - Ensure all tests pass
  - Ensure all tests pass, ask the user if questions arise.

- [x] 4. Tracking-parameter link cleanup (Requirement 2)
  - [x] 4.1 Implement `LinkCleaner`
    - Create `com.rss.feed.LinkCleaner.stripTrackingParams`: drop `utm_*`, `at_medium`, `at_campaign`, `fbclid`, `gclid` case-insensitively, keep other params in order, drop `?` when empty, return input on parse failure
    - _Requirements: 2.1, 2.2, 2.3, 2.4, 2.5, 2.8, 2.9_
  - [ ]* 4.2 Write property tests for `LinkCleaner`
    - **Property 6: Link cleanup removes only Tracking_Parameters and preserves everything else**
    - **Property 7: Link cleanup is idempotent**
    - **Property 8: Unparsable links are returned unchanged**
    - **Validates: Requirements 2.1, 2.2, 2.3, 2.4, 2.5, 2.8, 2.9**
  - [x] 4.3 Wire link cleanup into `FeedService.toArticle`
    - Compute `uid` from guid or the original link before cleanup; store the cleaned link in `Article.link` and use it for `sourceDomain`; re-check `isHttp` on the cleaned link
    - _Requirements: 2.1, 2.6, 2.7_
  - [ ]* 4.4 Write unit tests for `FeedService` link handling
    - uid unchanged by cleanup, cleaned link and domain stored
    - _Requirements: 2.6, 2.7_

- [x] 5. Per-source card limit (Requirement 3)
  - [x] 5.1 Implement `SourceCapSelector`
    - Create `com.rss.service.SourceCapSelector.capPerSource(List<Article>, int)` with a per-source counter in rank order
    - _Requirements: 3.1, 3.3, 3.5, 3.6_
  - [ ]* 5.2 Write property test for `SourceCapSelector`
    - **Property 9: Per-source cap selects a rank-order-preserving subsequence respecting the limit**
    - **Validates: Requirements 3.1, 3.3, 3.5, 3.6**
  - [x] 5.3 Wire the cap into `ArticleService` Sections
    - Apply after duplicate removal and existing ranking, Sections only; read `rss.section.max-per-source`; fall back to 2 with a startup warning when below 1; leave region order and `layout.js` unchanged
    - _Requirements: 3.1, 3.2, 3.4, 3.5, 3.7, 3.8, 3.9_
  - [ ]* 5.4 Write unit tests for the cap wiring
    - Not applied to Topic_Pages or Source_Pages; invalid config falls back to 2; duplicates do not count toward the limit
    - _Requirements: 3.4, 3.7, 3.8_

- [x] 6. Checkpoint - Ensure all tests pass
  - Ensure all tests pass, ask the user if questions arise.

- [x] 7. Per-feed rules (Requirement 4)
  - [x] 7.1 Add the `FeedRules` model
    - Create `KeywordField` enum and `@Embeddable FeedRules` (five Hide_Posts flags, include/exclude keyword lists and Keyword_Fields sets, `autoCleanSourceName`, `cleanupPatterns`); embed in `Feed` with off/empty defaults
    - Apply the `{TITLE, DESCRIPTION}` default when a Keyword_Fields set has no rows, so existing feeds behave as before
    - _Requirements: 4.1, 4.20, 4.31, 4.38, 4.39, 4.48, 6.3_
  - [x] 7.2 Implement `FeedRuleEngine` and `RawEntry`
    - `passesHidePostsGroup`, `passesKeywordLists`, `cleanTitle` (auto-clean with Title_Separators, then Cleanup_Patterns, manual lower-case search, final trim), `sanitizeList`, `containsKeyword`, `normalizeDescription`; no regex
    - _Requirements: 4.2-4.9, 4.15, 4.23-4.30, 4.40-4.43, 4.45_
  - [ ]* 7.3 Write property test for the Hide posts group
    - **Property 10: Hide_Posts_Group accepts an entry if and only if every enabled check passes**
    - **Validates: Requirements 4.2, 4.23, 4.24, 4.25, 4.26**
  - [ ]* 7.4 Write property tests for keyword matching
    - **Property 11: Whitelist/Blacklist filtering follows the exclude-dominates, field-scoped rule**
    - **Property 12: Keyword and pattern matching is literal and case-insensitive**
    - **Validates: Requirements 4.3, 4.4, 4.5, 4.8, 4.40, 4.41, 4.43, 5.7**
  - [ ]* 7.5 Write property tests for title cleanup
    - **Property 13: Title cleanup removes every occurrence of every Cleanup_Pattern**
    - **Property 14: Title cleanup is idempotent**
    - **Property 18: Title_Separator auto-clean removes only a matching leading/trailing Source segment**
    - **Validates: Requirements 4.6, 4.21, 4.27, 4.34**
  - [x] 7.7 Wire rules into `FeedService.storeEntries` and `toArticle`
    - Order: Hide_Posts_Group on the entry as received (load existing normalized descriptions of the feed once per call, fail-open), link cleanup, Whitelist/Blacklist on the raw entry, title cleanup, skip on blank title
    - Apply to newly fetched entries only; leave stored articles, descriptions, links and images unchanged
    - _Requirements: 4.2-4.12, 4.19, 4.23-4.30, 4.42, 4.46, 4.47_
  - [ ]* 7.8 Write unit tests and a property test for rule wiring
    - **Property 17: Feed_Rules evaluation does not mutate fields it only inspects**
    - Unit tests: evaluation order, source-name plus patterns composition, defaults leave feeds unaffected
    - **Validates: Requirements 4.9, 4.10, 4.29, 4.30, 4.42, 4.46**
  - [x] 7.9 Add `FeedRulesDto`, validation and the admin API
    - Add `FeedRulesDto` (with `from`) and `rules` in `FeedDto`; `GET`/`PUT /api/feeds/{id}/rules` guarded by `AdminGuard.requireAdmin`; `FeedService.updateRules` restricted to main feeds
    - Validate: max 50 entries and 100 characters per list, blank entries dropped, Keywords present with empty Keyword_Fields rejected naming the list, empty Keywords accept any Keyword_Fields
    - _Requirements: 4.13, 4.14, 4.15, 4.16, 4.38, 4.44, 4.45_
  - [ ]* 7.6 Write property test for list sanitization and validation
    - **Property 15: Feed_Rules list sanitization and validation enforce exactly the stated limits**
    - **Validates: Requirements 4.15, 4.16, 4.44, 4.45**
  - [ ]* 7.10 Write persistence and controller tests
    - **Property 16: Feed_Rules persistence round-trips** (`@DataJpaTest`)
    - Controller tests: non-admin gets 403, validation errors give 400, admin round-trip
    - **Validates: Requirements 4.13, 4.14, 4.22, 4.44, 4.49**
  - [x] 7.11 Keep rules stable across seeding
    - `RefreshScheduler.seed()` leaves Admin-set rules on existing feeds unchanged; apply initial rules from a `DefaultFeeds` Seed only to newly created feeds
    - _Requirements: 4.17, 4.18_
  - [ ]* 7.12 Write unit tests for seed behaviour
    - Existing feed rules preserved; new feed gets seed rules
    - _Requirements: 4.17, 4.18_
  - [x] 7.13 Add frontend API methods for rules
    - Add `getFeedRules(id)` and `updateFeedRules(id, rules)` to the rss service module, calling `GET`/`PUT /api/feeds/{id}/rules`
    - _Requirements: 4.13_
  - [x] 7.14 Build the Feed_Rules form in `FeedManager.jsx`
    - Per-feed "Rules" action opening a form modelled on the rss.app Global Filter panel
    - "Hide posts with" checkbox group (require image, description, date, secure link, hide duplicate descriptions)
    - "Whitelist" and "Blacklist" panels: chip input (add on Enter, remove control per chip) and an independent "Apply To" group (Title, Description, Link, Image URL)
    - "Clean title" group: auto-clean source name toggle and a Cleanup_Pattern list
    - Show server validation errors; no cross-source duplicate checkbox
    - _Requirements: 4.13, 4.32, 4.33, 4.35, 4.36, 4.37, 4.38_

- [x] 8. Checkpoint - Ensure all tests pass
  - Ensure all tests pass, ask the user if questions arise.

- [x] 9. Keyword topics (Requirement 5)
  - [x] 9.1 Add `KeywordTopics` and startup validation
    - Create `com.rss.service.KeywordTopics` with `Definition` and the "Hockey" definition (region Latvia, source topic "Latvija: Sports", LV/EN keywords)
    - In `RefreshScheduler`, fail startup naming a topic that collides with an existing feed topic; warn and drop missing source topics
    - _Requirements: 5.1, 5.2, 5.10, 5.11, 5.13_
  - [x] 9.2 Integrate keyword topics into `ArticleService`
    - Append names to `topics()` after built-in topics; query by source topics, filter by keyword in title or summary at read time, then run the same ranking, dedup, cap and paging; apply region visibility; omit empty Sections and return empty pages
    - _Requirements: 5.3, 5.4, 5.5, 5.6, 5.7, 5.8, 5.9, 5.14_
  - [x] 9.3 Include keyword topics in the sitemap
    - Add `ArticleService.newestForTopic(topic)` (newest matching article for keyword topics) and use it in `SitemapController`
    - _Requirements: 5.12_
  - [ ]* 9.4 Write property tests and unit tests for keyword topics
    - **Property 19: Keyword_Topic results only contain matching articles from the right source topics**
    - **Property 20: Keyword_Topic pages are newest-first and paged like any other topic**
    - **Property 21: Region-scoped Keyword_Topics are visible only in their region**
    - Unit tests: startup collision and missing-topic handling, sitemap entry, empty topic
    - **Validates: Requirements 5.3, 5.6, 5.9, 5.10, 5.11, 5.12, 5.14**

- [x] 10. Compatibility and operations (Requirement 6)
  - [x] 10.1 Verify visitor privacy and defaults
    - Add tests that `/api/me` lists and `findByFeeds` paths are unaffected and main-feed queries exclude visitor-only feeds; a Feed row without rule data reads back with defaults including `{TITLE, DESCRIPTION}`
    - _Requirements: 6.1, 6.2, 6.3_
  - [x] 10.2 Confirm configuration documentation
    - Ensure `application.properties` documents `rss.dedup.threshold` and `rss.section.max-per-source` with defaults; confirm no new env vars or services are needed for the Dockerfile
    - _Requirements: 6.4, 6.5, 6.7_

- [x] 11. Final checkpoint - Ensure all tests pass
  - Ensure all tests pass, ask the user if questions arise.

## Notes

- Tasks marked with `*` are optional and can be skipped for a faster MVP
- Each task references specific requirements for traceability
- Property tests use jqwik and carry the tag `// Feature: feed-quality-filters, Property N: ...`
- The home page response-time budget (6.6) is checked manually against a 5,000-article dataset, not by an automated task
- Sub-task numbers 7.6 to 7.14 are not in reading order in the list; the dependency graph below defines execution order

## Task Dependency Graph

```json
{
  "waves": [
    { "id": 0, "tasks": ["1.1"] },
    { "id": 1, "tasks": ["2.1", "4.1", "5.1", "7.1"] },
    { "id": 2, "tasks": ["2.2", "2.3", "4.2", "5.2", "7.2"] },
    { "id": 3, "tasks": ["2.4", "2.5", "4.3", "7.3", "7.4", "7.5"] },
    { "id": 4, "tasks": ["2.6", "4.4", "5.3", "7.7"] },
    { "id": 5, "tasks": ["5.4", "7.8", "7.9", "9.1"] },
    { "id": 6, "tasks": ["7.6", "7.10", "7.11", "7.13", "9.2"] },
    { "id": 7, "tasks": ["7.12", "7.14", "9.3"] },
    { "id": 8, "tasks": ["9.4", "10.1", "10.2"] }
  ]
}
```

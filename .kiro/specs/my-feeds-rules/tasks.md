# Implementation Plan: My Feeds Rules

## Overview

Implementation language: Java (Spring Boot backend, `com.rss.*`) and React (frontend), matching the design and the existing codebase. Phase 1 (per-subscription rules, read-time filtering, dedup/cap parity with main feeds) is implemented and checkpointed first, ending with a working "Rules" button and a building backend. Phase 2 (public per-topic links) follows, reusing the `custom-feed-builder` spec's `FeedRenderer`/`XmlText` design.

## Tasks

- [x] 1. Project setup and configuration
  - [x] 1.1 Add Phase 1 configuration properties
    - Add `rss.myfeeds.max-scan-rows=500` with an explanatory comment to `backend/src/main/resources/application.properties` and `backend/src/test/resources/application.properties`
    - _Requirements: 6.2_

- [x] 2. Date_From_Feed flag (Requirement 4)
  - [x] 2.1 Add the `dateFromFeed` column to `Article`
    - Add `private Boolean dateFromFeed;` (nullable, no default) with getter/setter
    - _Requirements: 4.2, 4.4_
  - [x] 2.2 Set `dateFromFeed` in `FeedService.toArticle`
    - One line: `article.setDateFromFeed(entry.timestamp() != null);` next to the existing `publishedAt` computation; leave `publishedAt`, `uid` and every existing query unchanged
    - _Requirements: 4.1, 4.4_
  - [ ]* 2.3 Write property test for `dateFromFeed`
    - **Property 15: Date_From_Feed is set from the entry's own timestamp**
    - **Validates: Requirements 4.1**

- [x] 3. Subscription rules storage (Requirement 1, 5)
  - [x] 3.1 Add `FeedRulesJsonConverter`
    - Create `com.rss.entity.FeedRulesJsonConverter` (`AttributeConverter<FeedRules, String>`) using a shared Jackson `ObjectMapper`, converting through a small `Snapshot` record of `FeedRules`'s fields; null/blank/malformed JSON reads back as `new FeedRules()`
    - _Requirements: 1.9, 5.1_
  - [x] 3.2 Add the `rules` column to `Subscription`
    - Add `@Convert(converter = FeedRulesJsonConverter.class) @Column(name = "rules", length = 4000) private FeedRules rules = new FeedRules();` with getter/setter (setter maps `null` to `new FeedRules()`)
    - _Requirements: 1.8, 1.9_
  - [ ]* 3.3 Write property test for the rules converter round trip
    - **Property 5: Visitor rules round-trip**
    - **Validates: Requirements 1.9**
  - [ ]* 3.4 Write persistence test for `Subscription.rules` outside a transaction
    - Parallel to `FeedRulesOutsideTransactionTest`: save a `Subscription` with rules set, read it back with no open session, confirm no `LazyInitializationException` and correct field values
    - _Requirements: 5.1_

- [x] 4. Shared rules validation (Requirement 1.6, 1.7)
  - [x] 4.1 Extract `FeedRulesValidation`
    - Create `com.rss.service.FeedRulesValidation.validateAndBuild(FeedRulesDto dto, boolean hideDuplicateDescriptionsAllowed)`, moving the list-length/entry-length checks and the "Keywords present with empty Keyword_Fields" check out of `FeedService.updateRules` into this static method; force `hideDuplicateDescriptions = false` when `hideDuplicateDescriptionsAllowed` is `false`
    - Update `FeedService.updateRules` to call this helper instead of its inline checks, preserving its exact existing behavior and messages
    - _Requirements: 1.5, 1.6, 1.7_
  - [ ]* 4.2 Write property tests for validation
    - **Property 1: Visitor rules never store "hide duplicate descriptions"**
    - **Property 2: Shared validation is equivalent for admin and visitor call sites**
    - **Validates: Requirements 1.5, 1.6**
  - [ ]* 4.3 Write unit tests for admin rules regression
    - Confirm `FeedService.updateRules` (admin path, `hideDuplicateDescriptionsAllowed = true`) behaves exactly as before the extraction: same accepted/rejected inputs, same messages
    - _Requirements: 1.6_

- [~] 5. Checkpoint - Ensure all tests pass
  - Ensure all tests pass, ask the user if questions arise.

- [x] 6. `MyFeedFilter` pure pipeline (Requirement 2)
  - [x] 6.1 Implement `MyFeedFilter.applyRules`
    - Create `com.rss.service.MyFeedFilter` with `applyRules(List<Article>, FeedRules, String effectiveSourceName)` returning `List<Output>` (`record Output(Article article, String displayTitle)`); map each `Article` to a `RawEntry` (title, summary, link, imageUrl, `dateFromFeed == FALSE ? null : Instant.EPOCH` as the date signal), run `FeedRuleEngine.passesHidePostsGroup` (with `existingNormalizedDescriptions = Set.of()`) then `passesKeywordLists`, then `FeedRuleEngine.cleanTitle(rules, effectiveSourceName, article.getTitle())`, dropping blank-titled results
    - _Requirements: 2.1, 2.2, 2.3, 2.4, 2.5, 2.6, 2.7, 2.8, 2.9, 2.10, 2.11, 4.3_
  - [ ]* 6.2 Write property tests for `MyFeedFilter.applyRules`
    - **Property 6: Hide_Posts_Group field checks match the stored article**
    - **Property 7: Date_From_Feed drives "require date"**
    - **Property 8: Whitelist/Blacklist follow the field-scoped, exclude-dominates rule**
    - **Property 9: Title cleanup uses the subscription's own source name**
    - **Property 10: Only the title changes in an Output_Item**
    - **Validates: Requirements 2.3, 2.4, 2.5, 2.6, 2.7, 2.8, 2.9, 2.10, 2.11, 4.3**
  - [x] 6.3 Add the three-argument `Deduplicator.removeNearDuplicates` overload
    - Add `removeNearDuplicates(List<T>, double threshold, Function<T, String> titleFn)` as the primitive implementation; make the existing `List<Article>`-returning two-argument overload delegate to it with `Article::getTitle`, so every existing caller and test is unaffected
    - _Requirements: 3.1, 3.7_
  - [ ]* 6.4 Write regression test confirming the existing `Deduplicator` overload is unchanged
    - Re-run (or assert equivalence against) `feed-quality-filters`' existing `Deduplicator` property expectations through the two-argument overload
    - _Requirements: 3.7_

- [x] 7. `SubscriptionRulesLoader` (Requirement 5.2)
  - [x] 7.1 Implement `SubscriptionRulesLoader.loadByVisitor`
    - Create `com.rss.service.SubscriptionRulesLoader` with a `@Transactional(readOnly = true)` method returning `Map<Long, FeedRules>` keyed by `feedId`, backed by one repository query (`select s.feedId, s.rules from Subscription s where s.visitorId = :visitorId`, or `findByVisitorIdOrderByTopicAscCreatedAtAsc` reused and mapped in Java if a projection query is awkward with the converter)
    - _Requirements: 5.2_
  - [ ]* 7.2 Write a query-count test for `SubscriptionRulesLoader`
    - Confirm loading rules for a visitor with several subscriptions issues exactly one query (Hibernate statement inspector or repository spy), not one per subscription
    - _Requirements: 5.2_

- [x] 8. Wire `MyFeedFilter` into `MyFeedService.sections` (Requirement 2, 3.1, 3.2)
  - [x] 8.1 Rewrite `MyFeedService.sections` to apply rules, dedup and cap
    - Load rules via `SubscriptionRulesLoader`; per topic, read `limit * SECTION_POOL_FACTOR` rows via the existing `findSectionByFeeds` query (unchanged SQL); run `MyFeedFilter.applyRules` per subscription's own rules and effective source name; run the new three-argument `Deduplicator` overload over the merged, rank-ordered `Output` list; run `SourceCapSelector.capPerSource` (mapping `Output::article`, zipping the cleaned title back onto the result); take `limit`
    - _Requirements: 2.1, 2.2, 2.12, 3.1, 3.2, 3.4, 3.5_
  - [ ]* 8.2 Write property test for section wiring
    - **Property 12: Section building composes cleaned-title dedup and per-source cap correctly**
    - **Validates: Requirements 3.1, 3.2**
  - [ ]* 8.3 Write property test for cross-subscription isolation on sections
    - **Property 11: Visitor rules are isolated per Subscription on read**
    - **Validates: Requirements 2.12**

- [x] 9. Wire `MyFeedFilter` into `MyFeedService.articles` with backfill (Requirement 2, 3.3, 6)
  - [x] 9.1 Rewrite `MyFeedService.articles` with a chunked backfill loop
    - Load rules via `SubscriptionRulesLoader`; mirror `ArticleService.dedupPage`'s loop: fetch a chunk via the existing `findByFeeds` query, run `MyFeedFilter.applyRules` per row's own subscription's rules and effective source name, accumulate, run the three-argument `Deduplicator` overload over the full accumulated list, continue until the requested page is full, the repository is exhausted, or `rss.myfeeds.max-scan-rows` rows have been scanned; read the limit from a constructor `@Value` with a default and a startup warning when below 1, mirroring `ArticleService`'s `maxPerSource` fallback
    - _Requirements: 2.1, 2.2, 2.12, 3.3, 3.4, 3.5, 6.1, 6.2, 6.3_
  - [ ]* 9.2 Write property test for backfill
    - **Property 13: Topic/feed listing backfill reaches the requested page across chunk boundaries**
    - **Validates: Requirements 3.3, 6.1, 6.3**
  - [ ]* 9.3 Write property test for filtering idempotence
    - **Property 14: My feeds filtering is idempotent**
    - **Validates: Requirements 3.7**
  - [ ]* 9.4 Write unit test for Scan_Limit configuration fallback
    - `rss.myfeeds.max-scan-rows` below 1 falls back to the default with a startup warning, mirroring the existing `ArticleService.maxPerSource` fallback test
    - _Requirements: 6.2_

- [~] 10. Checkpoint - Ensure all tests pass
  - Ensure all tests pass, ask the user if questions arise.

- [x] 11. Rules API for My feeds (Requirement 1.1-1.8)
  - [x] 11.1 Add `MyFeedService.getRules` and `updateRules`
    - `getRules(Visitor, feedId)`: load the visitor's `Subscription` for that feed (404 via `NoSuchElementException` if none) and return `FeedRulesDto.from(subscription.getRules())`
    - `updateRules(Visitor, feedId, FeedRulesDto)`: load the subscription (404 if none), call `FeedRulesValidation.validateAndBuild(dto, false)`, set the built `FeedRules` on the subscription, save, return the DTO
    - _Requirements: 1.5, 1.6, 1.7, 1.8_
  - [ ]* 11.2 Write property tests for rules update isolation
    - **Property 3: Failed validation leaves stored rules unchanged**
    - **Property 4: Updating one Subscription's rules isolates every other entity**
    - **Validates: Requirements 1.7, 1.8**
  - [x] 11.3 Add `GET`/`PUT /api/me/feeds/{feedId}/rules` to `MyFeedController`
    - Both resolve the current visitor (404 if no cookie or no matching subscription, same idiom as `remove`); reuse the existing `FeedRulesDto` record, no new DTO
    - _Requirements: 1.1, 1.2_
  - [ ]* 11.4 Write controller tests for the new rules endpoints
    - No-cookie and wrong-feed give 404; validation errors give 400; round trip through `PUT` then `GET` returns the saved rules
    - _Requirements: 1.6, 1.7, 1.9_

- [x] 12. Frontend: shared `FeedRulesForm` and My feeds "Rules" button (Requirement 1.1-1.5)
  - [x] 12.1 Extract `FeedRulesForm` into its own component
    - Move the `FeedRulesForm` function out of `frontend/src/components/FeedManager.jsx` into `frontend/src/components/FeedRulesForm.jsx`, generalized to accept `{ title, load, save, hideOptions = [], onClose }` props instead of a `feed` prop and hard-coded `rssService` calls
    - Update `FeedManager.jsx`'s call site to `<FeedRulesForm title={feed.title} load={() => rssService.getFeedRules(feed.id)} save={(r) => rssService.updateFeedRules(feed.id, r)} hideOptions={[]} onClose={...} />`, preserving existing admin behavior exactly
    - _Requirements: 1.3_
  - [x] 12.2 Add `getMyFeedRules`/`updateMyFeedRules` to `rssService.js`
    - `getMyFeedRules(feedId)` → `GET /api/me/feeds/{feedId}/rules`; `updateMyFeedRules(feedId, rules)` → `PUT /api/me/feeds/{feedId}/rules`
    - _Requirements: 1.6_
  - [x] 12.3 Add the "Rules" button and form to `MyFeedsManager.jsx`
    - Add a "Rules" button next to "Remove" on each row, opening `<FeedRulesForm title={f.title} load={() => rssService.getMyFeedRules(f.feedId)} save={(r) => rssService.updateMyFeedRules(f.feedId, r)} hideOptions={['hideDuplicateDescriptions']} onClose={...} />`
    - _Requirements: 1.1, 1.2, 1.4, 1.5_
  - [ ]* 12.4 Write a component smoke test for the admin form regression
    - Confirm `FeedManager.jsx`'s rules form still renders all five "Hide posts with" options after the extraction
    - _Requirements: 1.3_

- [x] 13. Update existing privacy tests for the new My feeds behavior (Requirement 3.6)
  - [x] 13.1 Update `VisitorPrivacyRepositoryTest`
    - Keep its repository-level assertions (`findByFeeds`/`findSectionByFeeds` return raw, unfiltered, uncapped results; main-feed queries exclude visitor-only feeds) unchanged; where a comment or assertion describes "visitor lists are not deduplicated/capped" as the end-to-end behavior, either remove that framing or move it to a new `MyFeedServiceDeduplicationTest`-style assertion describing the new `MyFeedService`-level behavior instead
    - _Requirements: 3.4, 3.5, 3.6_
  - [x] 13.2 Update `VisitorPrivacyAndDefaultsTest`
    - Same treatment as 13.1: `visitorQueriesKeepNearDuplicatesAndDoNotCapPerSource` continues to assert the raw repository query is unfiltered, but any test-name or comment claiming this is the visitor's final displayed behavior is corrected to say the final behavior is now produced by `MyFeedService`, not the raw query
    - _Requirements: 3.4, 3.5, 3.6_
  - [ ]* 13.3 Write a new `MyFeedService`-level test for deduplication and capping
    - Confirm `MyFeedService.sections`/`articles` output IS deduplicated and capped for a visitor with near-duplicate or over-represented-source articles, closing the gap left by 13.1/13.2
    - _Requirements: 3.1, 3.2, 3.3_

- [x] 14. Compatibility check for Phase 1
  - [x] 14.1 Write a legacy-row compatibility test
    - Insert a `subscriptions` row with `rules` left `null` via `jdbc.update`, confirm it reads back as default (unfiltered) `FeedRules`; confirm a legacy `articles` row with no `date_from_feed` value reads back as `null`, parallel to the existing `feedWithoutRuleDataReadsBackWithDefaults` test
    - _Requirements: Compatibility 3_

- [~] 15. Checkpoint - Ensure the backend builds and the My feeds Rules button works
  - Ensure all tests pass and the backend builds; ask the user if questions arise before starting Phase 2.

- [x] 16. Phase 2 setup: `TopicLink` entity and repository (Requirement 7)
  - [x] 16.1 Add the `TopicLink` entity
    - Create `com.rss.entity.TopicLink` with `visitorId`, `topic`, unique `token`, `createdAt`, nullable `lastAccessedAt`; unique constraints on `token` and on `(visitorId, topic)`
    - _Requirements: 7.2, 7.5_
  - [x] 16.2 Add `TopicLinkRepository`
    - `findByToken(String)`, `findByVisitorIdAndTopic(Long, String)`, `deleteByVisitorIds(Collection<Long>)` (modifying, parallel to `SubscriptionRepository.deleteByVisitorIds`)
    - _Requirements: 7.4_
  - [x] 16.3 Add Phase 2 configuration properties
    - Add `rss.public.max-items=50`, `rss.public.cache-seconds=300`, `rss.public.requests-per-minute-per-ip=60`, `rss.public.requests-per-minute-per-token=120` with explanatory comments to both `application.properties` files
    - _Requirements: 7.8, 7.10, 7.13_

- [x] 17. `TopicLinkService` (Requirement 7.2, 7.4, 7.5, 7.14)
  - [x] 17.1 Implement token generation and `getOrCreate`
    - `getOrCreate(Visitor, topic)`: 404 (`NoSuchElementException`) if the visitor has no subscription with that topic; otherwise find-or-insert the `TopicLink` row, generating a token as 24 `SecureRandom` bytes, `Base64.getUrlEncoder().withoutPadding()`, retrying on unique-constraint collision
    - _Requirements: 7.2, 7.5_
  - [x] 17.2 Implement `regenerate` and `resolve`
    - `regenerate(Visitor, topic)`: 404 if no such link/topic; assign a new token to the existing row (retry on collision), return the updated DTO
    - `resolve(token)`: empty when the token doesn't match the shape, doesn't exist, or the owning visitor no longer has a subscription with that topic
    - _Requirements: 7.4_
  - [x] 17.3 Implement `recordAccess`
    - Writes `lastAccessedAt` (and touches the owning `Visitor.lastSeenAt`) only when the stored value is more than one hour old, mirroring `VisitorService.touch`
    - _Requirements: 7.14_
  - [ ]* 17.4 Write property tests for `TopicLinkService`
    - **Property 17: Regenerating a token invalidates the old one**
    - **Property 18: Feed tokens are well-formed and collision-free**
    - **Property 22: Public access is recorded at most once per hour**
    - **Validates: Requirements 7.4, 7.5, 7.14**

- [x] 18. `FeedRenderer`, `RenderItem` and `XmlText` (Requirement 7.1, 7.6, 7.12)
  - [x] 18.1 Implement `XmlText.escape`
    - Create `com.rss.feed.XmlText` with a pure `escape(String)` stripping characters disallowed by XML 1.0 and escaping `& < > " '`
    - _Requirements: 7.6_
  - [x] 18.2 Implement `RenderItem` and `FeedRenderer`
    - `record RenderItem(String uid, String title, String link, String summary, String imageUrl, String sourceName, String sourceDomain, Instant publishedAt)` — the public-safe projection, no visitor/feed/rule fields
    - `FeedRenderer.rss/atom/json(String title, String selfUrl, String siteUrl, List<RenderItem> items)` producing RSS 2.0 / Atom 1.0 / JSON Feed 1.1 text; `FeedRenderer.etag(List<RenderItem>)` using the same SHA-256 idiom as `FeedService`/`VisitorService`
    - _Requirements: 7.1, 7.6, 7.7, 7.12, 7.13_
  - [ ]* 18.3 Write property tests for rendering
    - **Property 19: Rendered documents are well-formed and free of disallowed characters**
    - **Property 21: Served documents never expose owner identity or configuration**
    - **Validates: Requirements 7.6, 7.12**
  - [ ]* 18.4 Write unit test for the empty-topic document
    - Rendering an empty `RenderItem` list produces a valid, well-formed, empty RSS/Atom/JSON document for each format
    - _Requirements: 7.13_

- [~] 19. Checkpoint - Ensure all tests pass
  - Ensure all tests pass, ask the user if questions arise.

- [x] 20. `PublicTopicController` (Requirement 7.1, 7.6-7.11, 7.13, 7.14)
  - [x] 20.1 Implement the controller's three endpoints
    - `GET /f/{token}.xml`, `.atom`, `.json`: per-IP rate limit, token shape check (404 on mismatch without a repository call), `TopicLinkService.resolve` (404 on empty), per-token rate limit, `MyFeedService.articles(visitor, topic, null, 0, maxItems)` for the filtered list, ETag/Last-Modified computation and `WebRequest.checkNotModified` for 304, `FeedRenderer` call, `TopicLinkService.recordAccess` on 200
    - Set `Cache-Control`, `X-Robots-Tag: noindex, nofollow` and the correct content type on every response (200/304/404/429); set `Retry-After` on 429
    - _Requirements: 7.1, 7.6, 7.7, 7.8, 7.10, 7.11, 7.13, 7.14_
  - [ ]* 20.2 Write property test for public document content
    - **Property 16: Public documents render exactly the filtered Output_Items**
    - **Validates: Requirements 7.1**
  - [ ]* 20.3 Write property test for rate limit composition
    - **Property 20: Rate limiting composes per-IP and per-token correctly**
    - **Validates: Requirements 7.10**
  - [ ]* 20.4 Write integration tests for caching and header branches
    - 200 then 304 on matching `If-None-Match`; `Cache-Control` max-age present on 200 and 304; `X-Robots-Tag` present on 200, 404 and 429; 404 on bad token shape, unknown token, and a topic with no subscriptions
    - _Requirements: 7.7, 7.8, 7.11_

- [x] 21. Wire CORS, robots.txt and visitor cleanup for public links (Requirement 7.9, 7.11, part of 7.4)
  - [x] 21.1 Extend `CorsConfig`
    - Add a second mapping: `registry.addMapping("/f/**").allowedOrigins("*").allowedMethods("GET", "HEAD", "OPTIONS")`, independent of the existing `/api/**` mapping
    - _Requirements: 7.9_
  - [x] 21.2 Extend `SitemapController.robots()`
    - Add `"Disallow: " + context + "/f/\n"`; leave `sitemap()` untouched
    - _Requirements: 7.11_
  - [x] 21.3 Extend `VisitorCleanup` to delete orphaned `TopicLink` rows
    - Add `topicLinkRepository.deleteByVisitorIds(batch)` alongside the existing `subscriptionRepository.deleteByVisitorIds(batch)` call for each batch of stale visitor ids
    - _Requirements: part of Requirement 7 (links deleted when the visitor is cleaned up)_
  - [ ]* 21.4 Write a unit test for `VisitorCleanup` deleting `TopicLink` rows
    - A stale visitor's `TopicLink` rows are removed along with their subscriptions
    - _Requirements: part of Requirement 7_

- [x] 22. Owner-facing links API and UI (Requirement 7.3)
  - [x] 22.1 Add `TopicLinkController`
    - `GET /api/me/topics/{topic}/links` → `TopicLinkService.getOrCreate`; `POST /api/me/topics/{topic}/links/regenerate` → `TopicLinkService.regenerate`; both resolve the current visitor and 404 on no cookie or no matching topic
    - _Requirements: 7.3, 7.4_
  - [ ]* 22.2 Write controller tests for the links endpoints
    - No-cookie and wrong-topic give 404; regenerate changes the returned URLs' token
    - _Requirements: 7.3, 7.4_
  - [x] 22.3 Add `getTopicLinks`/`regenerateTopicLinks` to `rssService.js`
    - `getTopicLinks(topic)` → `GET /api/me/topics/{topic}/links`; `regenerateTopicLinks(topic)` → `POST /api/me/topics/{topic}/links/regenerate`
    - _Requirements: 7.3_
  - [x] 22.4 Add a "Links" action per topic in `MyFeedsManager.jsx`
    - Using the existing `myTopics` grouping, add a per-topic "Links" button opening a small panel with the three URLs, copy buttons, and a "Regenerate" button behind a confirmation
    - _Requirements: 7.3, 7.4_

- [~] 23. Final checkpoint - Ensure all tests pass
  - Ensure all tests pass, ask the user if questions arise.

## Notes

- Tasks marked with `*` are optional and can be skipped for a faster MVP
- Each task references specific requirements for traceability
- Property tests use jqwik and carry the tag `// Feature: my-feeds-rules, Property N: ...`
- `FeedRenderer`/`RenderItem`/`XmlText` are new files carried over in design from the rejected `custom-feed-builder` spec's equivalent components, not imports from that spec (it was never implemented)
- Task 13 (updating existing privacy tests) is non-optional: without it, `VisitorPrivacyRepositoryTest`/`VisitorPrivacyAndDefaultsTest` would fail once Phase 1's dedup/cap wiring (tasks 8-9) lands

## Task Dependency Graph

```json
{
  "waves": [
    { "id": 0, "tasks": ["1.1"] },
    { "id": 1, "tasks": ["2.1", "3.1", "4.1", "16.1", "18.1"] },
    { "id": 2, "tasks": ["2.2", "2.3", "3.2", "4.2", "4.3", "16.2", "16.3", "18.2"] },
    { "id": 3, "tasks": ["3.3", "3.4", "6.1", "7.1", "17.1", "18.3", "18.4"] },
    { "id": 4, "tasks": ["6.2", "6.3", "7.2", "11.1", "17.2", "17.3"] },
    { "id": 5, "tasks": ["6.4", "8.1", "9.1", "11.2", "11.3", "17.4", "21.1", "21.2", "21.3"] },
    { "id": 6, "tasks": ["8.2", "8.3", "9.2", "9.3", "9.4", "11.4", "12.1", "20.1", "21.4", "22.1"] },
    { "id": 7, "tasks": ["12.2", "13.1", "13.2", "14.1", "20.2", "20.3", "20.4", "22.2", "22.3"] },
    { "id": 8, "tasks": ["12.3", "13.3", "22.4"] },
    { "id": 9, "tasks": ["12.4"] }
  ]
}
```

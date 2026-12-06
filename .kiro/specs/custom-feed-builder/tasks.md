# Implementation Plan: Custom Feed Builder

## Overview

Implementation language: Java (Spring Boot backend, `com.rss.*`) and React (frontend), as in the design. Work proceeds bottom-up: the schema and pure logic first (token format, `FeedRenderer`, the extended `Deduplicator` overload, `CustomFeedFilter`), then the owning service and controllers, then the public endpoint, then "My feeds" integration, then the Builder UI, then cleanup/compatibility. Each task is scoped to one file or one tightly related group of files so it can be executed independently once its dependencies are done.

## Tasks

- [ ] 1. Schema and configuration
  - [ ] 1.1 Add `Article.dateFromFeed` and set it in `FeedService`
    - Add nullable `Boolean dateFromFeed` column (no default) to `Article`, with getter/setter
    - In `FeedService.toArticle`, set `article.setDateFromFeed(entry.timestamp() != null)`
    - _Requirements: 5.1, 5.2, 5.4_
  - [ ]* 1.2 Write property test for `dateFromFeed` assignment
    - **Property 25: Date_From_Feed is set from the presence of the entry's own Published_Date**
    - **Validates: Requirements 5.1**
  - [ ] 1.3 Add `rss.custom.*` configuration properties
    - Add all eleven properties from the design's Configuration section, with comments and defaults, to `application.properties` and `backend/src/test/resources/application.properties`
    - _Requirements: 14.1_

- [ ] 2. Entities and repositories for Custom_Feeds
  - [ ] 2.1 Create `CustomFeed` and `CustomFeedSource` entities
    - `CustomFeed`: id, visitorId, name, token (unique), createdAt, updatedAt, lastAccessedAt, `@Embedded FeedRules rules` with `@AssociationOverrides` pointing at new `custom_feed_*` collection tables (or the composition-wrapper fallback described in the design if overrides prove awkward)
    - `CustomFeedSource`: id, customFeedId, feedId, createdAt, unique (customFeedId, feedId)
    - _Requirements: 1.1, 2.1, 2.3, 3.1, 3.10_
  - [ ] 2.2 Create `CustomFeedRepository` and `CustomFeedSourceRepository`
    - `CustomFeedRepository`: `findByVisitorId`, `countByVisitorId`, `findByToken`, `findByIdAndVisitorId`
    - `CustomFeedSourceRepository`: `findByCustomFeedId`, `existsByCustomFeedIdAndFeedId`, `countByCustomFeedId`, `countByCustomFeedIdIn(visitor's feed ids)`, `existsByFeedId`, `deleteByCustomFeedIdAndFeedId`
    - _Requirements: 1.4, 1.8, 2.3, 2.4, 2.5, 11.4, 11.5_
  - [ ] 2.3 Add `ArticleRepository.findByFeedIdsPage`
    - New query, same shape as `findByFeeds`, ordered `publishedAt desc, id desc`, kept independent of `findByFeeds`
    - _Requirements: 6.1, 6.2, 10.9_
  - [ ] 2.4 Update `FeedRepository.findOrphanVisitorFeedIds` and `FeedService.deleteFeed`
    - Add "and not exists (select ... from CustomFeedSource cfs where cfs.feedId = f.id)" to the orphan query
    - Add `customFeedSourceRepository.existsByFeedId(id)` alongside the existing `Subscription` check in `deleteFeed`, demoting instead of deleting
    - _Requirements: 11.4, 11.5_
  - [ ]* 2.5 Write unit tests for the orphan-feed matrix and feed demotion
    - Four cases: (subscription, no custom source), (no subscription, custom source), (both), (neither)
    - Admin delete of a main feed referenced by a Custom_Feed_Source demotes it instead of deleting
    - **Validates: Requirements 11.4, 11.5**

- [ ] 3. Checkpoint - Ensure all tests pass
  - Ensure all tests pass, ask the user if questions arise.

- [ ] 4. Pure filter and paging logic
  - [ ] 4.1 Extend `Deduplicator` with a title-function overload
    - Add `removeNearDuplicates(List<Article>, double, Function<Article, String>)`; make the existing two-argument method delegate to it with `Article::getTitle`
    - _Requirements: 4.13 (design), 4.18_
  - [ ]* 4.2 Write a test confirming the two overloads agree
    - For all article lists and thresholds, the two-argument method's result equals the three-argument method called with `Article::getTitle`
    - Confirm existing `feed-quality-filters` `DeduplicatorPropertyTest` still passes unmodified
    - _Requirements: 4.18_
  - [ ] 4.3 Implement `CustomFeedFilter`
    - Pure class: Hide_Posts_Group (via `FeedRuleEngine.passesHidePostsGroup` with a `RawEntry` mapped from `Article`, `dateFromFeed` mapped to a present/absent `Instant`), Whitelist/Blacklist, title cleanup via `FeedRuleEngine.cleanTitle` with a cleaned-title map (not entity mutation), duplicate removal via the new three-argument `Deduplicator` overload, `SourceCapSelector.capPerSource`
    - Expose the cleaned-title lookup so callers can build `Output_Item`s with the right title
    - _Requirements: 4.1, 4.2, 4.3-4.12, 4.17, 5.3_
  - [ ]* 4.4 Write property tests for `CustomFeedFilter`'s rule evaluation
    - **Property 4: Hide_Posts_Group on stored articles accepts an article if and only if every enabled check passes**
    - **Property 5: Whitelist/Blacklist on stored articles follows the exclude-dominates, field-scoped rule**
    - **Property 9: Title cleanup composition on stored articles**
    - **Validates: Requirements 4.3, 4.4, 4.5, 4.6, 4.7, 4.8, 4.9, 4.11, 4.12, 5.3**
  - [ ]* 4.5 Write property tests for `CustomFeedFilter`'s composition
    - **Property 22: Custom_Feed output is a duplicate-free, cap-respecting subsequence consistent with the reference pipeline**
    - **Property 23: Filtering a prefix of the input yields a prefix of filtering the whole input**
    - **Validates: Requirements 4.18, 4.19, 4.20**
  - [ ] 4.6 Implement `CustomFeedReader`
    - Backfill loop over `ArticleRepository.findByFeedIdsPage`, chunk by chunk, de-duplicating repeated row ids via id-keyed accumulation, applying `CustomFeedFilter` after each chunk, stopping at `offset + size`, end of rows, or `rss.custom.max-scan-rows` (falling back to 2000 with a startup warning if configured below 1)
    - Validate requested page size (1-100) and page index (0-1000)
    - _Requirements: 6.1-6.8_
  - [ ]* 4.7 Write property tests for `CustomFeedReader`
    - **Property 10: Custom_Feed paging has no duplicate and no loss across pages**
    - **Property 11: Custom_Feed paging is bounded by the Scan_Limit**
    - **Property 12: A repeated article row across chunk boundaries counts once**
    - **Property 13: Page size and index validation**
    - **Validates: Requirements 6.2, 6.3, 6.4, 6.6, 6.8, 6.9, 6.10**
  - [ ]* 4.8 Write unit test for the Scan_Limit configuration fallback
    - Value below 1 falls back to 2000 with a logged warning
    - _Requirements: 6.7_

- [ ] 5. Checkpoint - Ensure all tests pass
  - Ensure all tests pass, ask the user if questions arise.

- [ ] 6. Feed_Token generation and rendering
  - [ ] 6.1 Implement a shared token generator
    - Small static helper (e.g. in `CustomFeedService` or a new `Tokens` utility) producing 24 `SecureRandom` bytes as 32 base64url characters without padding
    - _Requirements: 7.1, 9.1, 9.5_
  - [ ]* 6.2 Write property test for token format
    - **Property 14: Feed_Token format**
    - **Validates: Requirements 7.1, 9.5**
  - [ ] 6.3 Implement `XmlText` escaping utility
    - Pure function escaping `&`, `<`, `>`, `"`, `'` and stripping characters outside the XML 1.0 allowed range
    - _Requirements: 8.1_
  - [ ]* 6.4 Write property test for `XmlText`
    - **Property 16: XML rendering escapes text and strips invalid characters, round-trip-safe**
    - **Validates: Requirements 8.1, 8.8**
  - [ ] 6.5 Implement `FeedRenderer` (`RenderItem`, `rss`, `atom`, `json`, `etag`)
    - RSS 2.0, Atom 1.0 and JSON Feed 1.1 output per the design's element lists; `etag` as a SHA-256 of a stable item summary string
    - _Requirements: 7.4, 8.2, 8.3, 8.4, 8.5, 8.6_
  - [ ]* 6.6 Write property tests for `FeedRenderer`
    - **Property 15: A public feed document contains at most Max_Items, in order, truncated from the front**
    - **Property 17: No owner, token or source configuration appears in a rendered document**
    - **Property 18: Rendering then parsing preserves items, order and cross-format identity**
    - **Property 19: ETag reflects content**
    - **Validates: Requirements 7.4, 7.17, 8.2, 8.3, 8.4, 8.5, 8.6, 8.7, 8.9, 10.4**
  - [ ]* 6.7 Write unit tests for optional per-item elements
    - `enclosure`/`media:content` (RSS) and image `link rel="enclosure"` (Atom) present only when the article has an image
    - _Requirements: 8.2, 8.3_

- [ ] 7. Checkpoint - Ensure all tests pass
  - Ensure all tests pass, ask the user if questions arise.

- [ ] 8. `CustomFeedService`: ownership, lifecycle, sources, rules
  - [ ] 8.1 Add `FeedRulesValidation` shared helper
    - Extract `FeedService.updateRules`'s inline sanitize/size/length/Keyword_Fields-required checks into a static helper; call it from `FeedService.updateRules` unchanged
    - _Requirements: 3.6, 14.5_
  - [ ]* 8.2 Write unit test confirming admin rule validation is unchanged
    - Existing `FeedService`/`FeedController` rule validation tests still pass after the extraction
    - _Requirements: 14.5_
  - [ ] 8.3 Implement `CustomFeedRulesLoader`
    - Mirrors `FeedRulesLoader`: `@Transactional(readOnly = true)` load returning a detached snapshot (rules copy + source feed ids)
    - _Requirements: 10.10_
  - [ ] 8.4 Implement `CustomFeedService`: create, rename, delete, list, get
    - Name validation (trim, 1-100 chars); `rss.custom.max-feeds-per-visitor` enforcement on create; rename bumps `updatedAt`; delete cascades sources and rules; list/get scoped to `visitorId`, not-found-or-not-owned both return the same 404 via `NoSuchElementException`
    - _Requirements: 1.1, 1.2, 1.3, 1.4, 1.5, 1.6, 1.8, 1.9, 10.1, 10.2, 10.3_
  - [ ]* 8.5 Write property tests for `CustomFeedService` lifecycle
    - **Property 1: Custom_Feed name validation accepts exactly non-blank, ≤100-character names**
    - **Property 2: A Custom_Feed cannot exceed the per-visitor feed limit**
    - **Property 3: Listing Custom_Feeds returns exactly one owner's feeds**
    - **Property 26: Not-found and not-owned Custom_Feeds are indistinguishable**
    - **Validates: Requirements 1.1, 1.3, 1.4, 1.8, 10.3**
  - [ ]* 8.6 Write unit tests for `CustomFeedService` lifecycle wiring
    - Create without an existing visitor creates one and sets the cookie; delete removes sources/rules rows; deleted feed's tokens 404; two feeds share a name
    - **Validates: Requirements 1.2, 1.6, 1.7, 1.9**
  - [ ] 8.7 Implement `CustomFeedService.addSource` / `removeSource`
    - Order: per-IP rate limit check, `FeedService.findOrCreateVisitorFeed`, per-feed source-count check, per-visitor aggregate source-count check, duplicate-source check (pre-check + unique-constraint fallback); `removeSource` deletes only the link row
    - _Requirements: 2.1-2.8, 2.11_
  - [ ]* 8.8 Write property tests for source limits
    - **Property 27: A duplicate source is rejected without changing the existing source list**
    - **Property 28: Source count limits are enforced per feed and per visitor**
    - **Validates: Requirements 2.3, 2.4, 2.5**
  - [ ]* 8.9 Write unit tests for `addSource`/`removeSource` wiring
    - Reuses an existing `Feed` row (spy verifying no duplicate fetch); rate limit checked before fetch; remove leaves the shared `Feed`/articles untouched; no `Subscription` row is created
    - **Validates: Requirements 2.1, 2.6, 2.7, 2.8**
  - [ ] 8.10 Implement `CustomFeedService.getRules` / `updateRules`
    - Calls `FeedRulesValidation.validate`; forces `hideDuplicateDescriptions = false`; leaves stored rules untouched on validation failure; bumps `updatedAt` on success
    - _Requirements: 3.1-3.9_
  - [ ]* 8.11 Write property tests for Custom_Rules
    - **Property 6: `hideDuplicateDescriptions` is always stored and returned as false for Custom_Rules**
    - **Property 7: A rejected Custom_Rules update leaves the stored rules unchanged**
    - **Property 8: Custom_Rules persistence round-trips**
    - **Validates: Requirements 3.3, 3.7, 3.9**
  - [ ] 8.12 Implement `CustomFeedService.regenerateToken` and `preview`
    - `regenerateToken`: new token differing from the old one, retried on collision, bumps `updatedAt`, leaves name/sources/rules unchanged
    - `preview`: applies `CustomFeedFilter`/`CustomFeedReader` to draft (unsaved) rules, capped at the requested limit (≤20), rate-limited per visitor per minute
    - _Requirements: 9.1, 9.3, 10.8, 13.6_
  - [ ]* 8.13 Write property test for token regeneration
    - **Property 20: Regenerating a token changes only the token and the change time**
    - **Validates: Requirements 9.1, 9.3**

- [ ] 9. Checkpoint - Ensure all tests pass
  - Ensure all tests pass, ask the user if questions arise.

- [ ] 10. DTOs and `CustomFeedController`
  - [ ] 10.1 Add DTOs and the shared `SiteUrls.baseUrl` helper
    - `CustomFeedSummary`, `CustomFeedSourceDto`, `CustomFeedDetail`, `CreateCustomFeedRequest`, `AddCustomFeedSourceRequest`
    - Extract `SitemapController.baseUrl` into a shared `SiteUrls.baseUrl(HttpServletRequest, String configured)` static, used by both controllers without changing `SitemapController`'s behavior
    - _Requirements: 1.8, 2.11_
  - [ ]* 10.2 Write unit test confirming `SitemapController` behavior is unchanged
    - Existing sitemap/robots tests still pass after the extraction
    - _Requirements: 14.4_
  - [ ] 10.3 Implement `CustomFeedController` under `/api/me/custom-feeds`
    - All endpoints from the design (list, create, rename, delete, get, add/remove source, get/update rules, preview, regenerate-token, articles); cookie-only auth via `VisitorService`; `Cache-Control: no-store` on every response
    - _Requirements: 10.1, 10.2, 10.7_
  - [ ]* 10.4 Write controller tests for `CustomFeedController`
    - No-visitor list returns empty array without creating a visitor; no-visitor single-feed endpoints 404; every response carries `Cache-Control: no-store`; preview exceeding the per-minute limit returns 429
    - **Validates: Requirements 10.1, 10.2, 10.7, 10.8**

- [ ] 11. Checkpoint - Ensure all tests pass
  - Ensure all tests pass, ask the user if questions arise.

- [ ] 12. Public feed endpoint
  - [ ] 12.1 Implement `PublicFeedService`
    - Token-shape validation (no DB call on malformed tokens); in-process cache keyed by token with `rss.custom.cache-seconds` TTL and explicit invalidation on rename/rule-change/regenerate; per-IP and per-token `RateLimiter` instances; access-time recording with at most one write per hour per Custom_Feed
    - _Requirements: 7.1, 7.6, 7.14, 7.15, 7.16, 9.2, 11.1_
  - [ ] 12.2 Implement `PublicFeedController` at `/f/{token}.xml|.atom|.json`
    - Per-IP limit check before token lookup; 404 for malformed/unknown tokens; `ETag`/`Last-Modified` via `WebRequest.checkNotModified`; `Cache-Control`, CORS, `X-Robots-Tag`, `X-Content-Type-Options` headers on every response including errors; no cookie set
    - _Requirements: 7.2, 7.3, 7.5, 7.7-7.13, 7.16, 7.17_
  - [ ] 12.3 Extend `CorsConfig` for `/f/**`
    - Separate mapping: `allowedOrigins("*")`, methods GET/HEAD/OPTIONS, no credentials
    - _Requirements: 7.10_
  - [ ] 12.4 Update `SitemapController.robots()`
    - Add `Disallow: {context}/f/`
    - _Requirements: 7.12_
  - [ ]* 12.5 Write controller tests for the public feed endpoint
    - Three extensions route correctly with no `Set-Cookie`; correct content types; malformed-token 404 without a repository call (mocked repository, verify no interaction); conditional-request 304; cache headers on 200/304/404; CORS headers present; `X-Robots-Tag`/`X-Content-Type-Options` present; no `Visitor` row created; cache invalidated immediately on regenerate; 429 with `Retry-After` when a limiter is exceeded; `robots.txt` contains the new `Disallow` line
    - **Validates: Requirements 7.2, 7.3, 7.5, 7.6, 7.8, 7.9, 7.10, 7.11, 7.12, 7.13, 7.14, 7.15, 9.2**
  - [ ]* 12.6 Write property test for access-time recording
    - **Property 21** does not cover this directly; add a focused property or parameterized test: for all sequences of fetch timestamps within and across hour boundaries, at most one write per Custom_Feed per hour occurs and the stored value is within the window
    - **Validates: Requirements 11.1**

- [ ] 13. Checkpoint - Ensure all tests pass
  - Ensure all tests pass, ask the user if questions arise.

- [ ] 14. "My feeds" integration and Visitor_Cleanup
  - [ ] 14.1 Add `CustomFeedController` articles endpoint and private page wiring
    - `GET /{id}/articles` using `CustomFeedReader` with Requirement 6 paging, 24 per page
    - _Requirements: 12.2_
  - [ ]* 14.2 Write property test for "My feeds" consistency
    - **Property 24: The "My feeds" Custom_Feed section matches the public pipeline**
    - **Validates: Requirements 12.1**
  - [ ]* 14.3 Write unit/regression tests for private-page isolation
    - `/my/custom/{id}` not listed in `sitemap.xml`; existing `VisitorPrivacyRepositoryTest` and `VisitorPrivacyAndDefaultsTest` pass unmodified
    - **Validates: Requirements 12.4, 12.5, 12.6**
  - [ ] 14.4 Update `VisitorCleanup` for Custom_Feed-aware inactivity
    - A visitor is deleted only when last-seen is before the cutoff and no Custom_Feed's `lastAccessedAt` is on or after the cutoff; cascade-delete the visitor's Custom_Feeds, sources and rule rows; log counts
    - _Requirements: 11.2, 11.3, 11.6, 11.7, 11.8_
  - [ ]* 14.5 Write property test for the visitor-deletion decision rule
    - **Property 21: A visitor is deleted if and only if it and every one of its Custom_Feeds have been inactive since the cutoff**
    - **Validates: Requirements 11.2, 11.8**
  - [ ]* 14.6 Write unit test for cascade delete on visitor cleanup
    - A deleted stale visitor's Custom_Feeds, sources and rule-collection rows are all removed
    - **Validates: Requirements 11.3**

- [ ] 15. Checkpoint - Ensure all tests pass
  - Ensure all tests pass, ask the user if questions arise.

- [ ] 16. Frontend: shared rules form and service methods
  - [ ] 16.1 Extract `FeedRulesForm` into a standalone component
    - New `components/FeedRulesForm.jsx` accepting `{ title, load, save, hiddenOptions, onClose }`; update `FeedManager.jsx` to import it with `hiddenOptions={[]}` and no behavior change
    - _Requirements: 13.9_
  - [ ] 16.2 Add Custom_Feed methods to `rssService.js`
    - `getCustomFeeds`, `addCustomFeed`, `renameCustomFeed`, `deleteCustomFeed`, `getCustomFeed`, `addCustomFeedSource`, `removeCustomFeedSource`, `getCustomFeedRules`, `updateCustomFeedRules`, `previewCustomFeed`, `regenerateCustomFeedToken`, `getCustomFeedArticles`
    - _Requirements: 13.1, 13.6, 13.7, 13.8_
  - [ ] 16.3 Add `myCustomFeedPath` and the `my/custom` route
    - Extend `router.js`'s path helpers and route regex
    - _Requirements: 12.2_

- [ ] 17. Frontend: Builder panel
  - [ ] 17.1 Implement `CustomFeedsManager.jsx`: list, create, rename, delete
    - List with create form; rename inline; delete with a confirmation dialog
    - _Requirements: 13.1_
  - [ ] 17.2 Implement the Sources group
    - URL input, "Find feeds" (reusing the existing detect flow), source table with status and remove action
    - _Requirements: 13.3_
  - [ ] 17.3 Implement the Filters group using the shared `FeedRulesForm`
    - `hiddenOptions={['hideDuplicateDescriptions']}`; load/save wired to the new service methods
    - _Requirements: 13.4, 13.5_
  - [ ] 17.4 Implement the Preview group
    - Debounced (500 ms) call to `previewCustomFeed` on draft rule/source changes; loading, empty and error states; renders up to 20 items with the existing `ArticleCard`
    - _Requirements: 13.6_
  - [ ] 17.5 Implement the Share group
    - RSS/Atom/JSON URLs with copy buttons and confirmation text; "Regenerate link" with a confirmation dialog warning that old links stop working
    - _Requirements: 13.8, 9.4_
  - [ ] 17.6 Wire the "Custom feeds" header button into `App.jsx`
    - New `togglePanel('custom')` button next to "My feeds"; render `CustomFeedsManager`; fetch and render Custom_Feed sections on the home page via `TopicSection` with `personal` styling, linking to `/my/custom/{id}`
    - _Requirements: 12.1, 13.1_
  - [ ] 17.7 Implement the `/my/custom/{id}` page
    - Extend `TopicPage.jsx` with a `kind === 'my-custom'` branch calling `getCustomFeedArticles`, parallel to the existing `my-feed` branch
    - _Requirements: 12.2, 12.3_
  - [ ] 17.8 Add labels and error presentation
    - Every input/button labelled; errors shown in an element with `role="alert"`, consistent with existing manager components
    - _Requirements: 13.10_

- [ ] 18. Final checkpoint - Ensure all tests pass
  - Ensure all tests pass, ask the user if questions arise.

## Notes

- Tasks marked with `*` are optional and can be skipped for a faster MVP.
- Each task references specific requirements for traceability.
- Property tests use jqwik and carry the tag `// Feature: custom-feed-builder, Property N: ...`.
- The three response-time budgets (14.6, 14.7, 14.8) are checked manually against a 5,000-article, 20-source dataset, not by an automated task.
- Builder UI presentation details beyond 13.10 (labels/errors) are covered by the tasks that build each group; no separate manual-QA task is listed since it is not a coding task.

## Task Dependency Graph

```json
{
  "waves": [
    { "id": 0, "tasks": ["1.1", "1.3", "2.1", "4.1", "6.1", "6.3", "16.1"] },
    { "id": 1, "tasks": ["1.2", "2.2", "2.3", "2.4", "4.2", "4.3", "6.2", "6.4", "8.1"] },
    { "id": 2, "tasks": ["2.5", "4.4", "4.5", "4.6", "6.5", "8.2", "8.3"] },
    { "id": 3, "tasks": ["4.7", "4.8", "6.6", "6.7", "8.4", "8.7"] },
    { "id": 4, "tasks": ["8.5", "8.6", "8.8", "8.9", "8.10", "10.1"] },
    { "id": 5, "tasks": ["8.11", "8.12", "10.2", "10.3", "12.1"] },
    { "id": 6, "tasks": ["8.13", "10.4", "12.2", "12.3", "12.4", "14.1", "16.2", "16.3"] },
    { "id": 7, "tasks": ["12.5", "12.6", "14.2", "14.3", "14.4", "17.1"] },
    { "id": 8, "tasks": ["14.5", "14.6", "17.2", "17.3"] },
    { "id": 9, "tasks": ["17.4", "17.5"] },
    { "id": 10, "tasks": ["17.6", "17.7"] },
    { "id": 11, "tasks": ["17.8"] }
  ]
}
```

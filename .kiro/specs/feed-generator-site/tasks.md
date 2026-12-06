# Implementation Plan: Feed Generator Site

## Overview

Implementation language: Java (Spring Boot backend, `com.rss.*`) and React (frontend), matching the design and the rest of the codebase. Phase A builds the pure resolver, the `/api/generate/**` endpoints, and a usable Generator + Result Feed page end to end (checkpoint). Phase B adds the Landing Page shell, Catalog, Builder, the "/reader" relocation, SEO housekeeping, and deployment notes (final checkpoint). Pure logic (`InputResolver`, `MyFeedService.addWithUniqueTopic`) is built and property-tested first, then wired into controllers and UI.

## Tasks

### Phase A — Resolver, Generator API, Result Feed page

- [x] 1. Project setup
  - [x] 1.1 Add generator configuration properties
    - Add `rss.generate.resolves-per-hour-per-ip=30` and `rss.generate.preview-items=24` with explanatory comments to `backend/src/main/resources/application.properties`
    - _Requirements: 9.1, 9.3_

- [x] 2. Implement `InputResolver` (pure classification)
  - [x] 2.1 Create `com.rss.feed.generator.InputResolver` with `InputKind`, `SearchRegion`, `Resolution` and `classify(String input, SearchRegion defaultRegion)`
    - Trim/length validation; `r/name`, `u/name` text patterns checked before URI parsing; YouTube/Reddit domain and path/query matching case-insensitively; Website_URL and Keyword_Search fallbacks; percent-encoding of dynamic segments; Google News URL template with region defaulting/override
    - _Requirements: 1.1-1.14, 2.1, 2.2, 2.3, 2.4_
  - [ ]* 2.2 Write property tests for `InputResolver` classification
    - **Property 1: Classification is a total, deterministic function over accepted Inputs**
    - **Property 2: Every http(s) Input is classified into exactly one of the seven URL-based kinds, case-insensitively**
    - **Property 3: Non-URL, non-Reddit-pattern Inputs are always Keyword_Search**
    - **Validates: Requirements 1.2-1.9, 1.10, 1.11, 1.13**
  - [ ]* 2.3 Write property tests for built Feed_URLs
    - **Property 4: Built Feed_URLs are well-formed and host-correct**
    - **Property 5: Dynamic segments are round-trip safe through percent-encoding**
    - **Property 6: Region defaulting and override are mutually exclusive and total**
    - **Validates: Requirements 1.12, 1.14, 2.1, 2.2, 2.3, 2.4**
  - [ ]* 2.4 Write unit tests for the documented examples
    - `/channel/UC...`, `?list=...`, `@handle`/`/c/`/`/user/` URLs, `r/name`, `/r/name`, reddit.com URL forms, `u/name`, bare keyword phrase, blank input, input over 500 characters
    - _Requirements: 1.1-1.11_

- [x] 3. Implement `MyFeedService.addWithUniqueTopic`
  - [x] 3.1 Add `addWithUniqueTopic(Visitor visitor, String url, String desiredTopic)` to `MyFeedService`
    - Compute the visitor's existing topic set from `subscriptionRepository.findByVisitorIdOrderByTopicAscCreatedAtAsc`; append " (2)", " (3)", ... until unique; delegate to existing `add(visitor, url, null, uniqueTopic)`
    - _Requirements: 4.2, 4.3, 4.7, 5.2_
  - [ ]* 3.2 Write property test and unit tests for topic uniqueness
    - **Property 7: Topic uniqueness never collides and is stable when already unique**
    - Unit tests: empty topic set, one collision, multiple collisions, exact-match comparison
    - **Validates: Requirements 4.2, 4.7, 5.2**

- [x] 4. Generator DTOs
  - [x] 4.1 Add `GenerateDtos`
    - Create `com.rss.dto.GenerateDtos` with `ResolveRequest`, `FeedChoice`, `ResolveResponse`, `CreateGeneratedFeedRequest` records and validation annotations
    - _Requirements: 1.10, 1.11, 9.4_

- [x] 5. Implement `GenerateController`
  - [x] 5.1 Add `POST /api/generate/resolve`
    - Apply a `ResolveLimiter` (`RateLimiter`, `rss.generate.resolves-per-hour-per-ip`) per client IP before any fetch; call `InputResolver.classify`; for Website_URL/YouTube_Handle call `FeedApiService.detect` and map 0/1/N results to `not_found`/`resolved`/`choose`; for other kinds call `FeedApiService.load` on the built Feed_URL and map success/`FeedException` to `resolved`/propagated error
    - _Requirements: 3.1-3.11, 9.1, 9.2, 9.4_
  - [x] 5.2 Add `GET /api/generate/preview`
    - Load the given Feed_URL via `FeedApiService.load`, cap the returned entries to `rss.generate.preview-items`, rate-limited by the same `ResolveLimiter`
    - _Requirements: 9.1, 9.2, 9.3_
  - [x] 5.3 Add `POST /api/generate/feeds`
    - Call `myFeedService.checkAddAllowed(ip)` then `myFeedService.addWithUniqueTopic(visitor, feedUrl, topic)`; return the existing `MyFeedDto` shape
    - _Requirements: 4.1, 4.2, 4.3, 4.8, 5.2, 9.5_
  - [ ]* 5.4 Write controller tests for `GenerateController`
    - Resolve: ok/choose/not_found/error per Input_Kind category (mocked `FeedApiService`); SSRF-guarded host rejected end to end; rate limit exceeded returns 429 with `Retry-After`; feed creation returns 201 with a unique topic; duplicate add returns the existing "already follow" conflict
    - **Validates: Requirements 3.1-3.11, 4.1, 4.2, 4.3, 4.8, 9.1, 9.2, 9.4, 9.5**

- [~] 6. Checkpoint — Ensure all tests pass
  - Ensure all tests pass, ask the user if questions arise.

- [x] 7. Frontend generator service and UI
  - [x] 7.1 Add frontend `generateService`
    - Create `frontend/src/services/generateService.js` with `resolve(input, region)`, `preview(feedUrl)`, `createFeed(feedUrl, topic)`, following the `axios`/error-handling pattern of `rssService.js`
    - _Requirements: 3.1-3.6, 4.1, 9.3_

- [x] 8. Build the Generator tab UI
  - [x] 8.1 Create `frontend/src/components/LinkRow.jsx`
    - Extract the copy-to-clipboard input row from `MyFeedsManager.jsx`'s inline `LinkRow` into a shared, reusable component with the same behavior
    - _Requirements: 4.4_
  - [x] 8.2 Create `frontend/src/components/ResultFeed.jsx`
    - Show source name, an `ArticleCard` grid from `rssService.getMyArticles({topic})`, the three Public_Link URLs via `LinkRow` (fetched through `rssService.getTopicLinks`), an "Add filters" button opening `FeedRulesForm`, and a "Saved to My feeds" confirmation
    - _Requirements: 4.4, 4.5, 4.6, 4.7, 4.8_
  - [x] 8.3 Create `frontend/src/components/Generator.jsx`
    - Single input with placeholder guidance, "Create feed" button; calls `generateService.resolve`; renders a feed-choice list for `status: "choose"`, an inline message for `status: "not_found"`, and on `status: "resolved"` calls `generateService.createFeed` and renders `ResultFeed`
    - _Requirements: 6.2, 6.3, 3.5, 3.6, 4.1_
  - [ ]* 8.4 Write component tests for `Generator` and `ResultFeed`
    - Typing an input and submitting calls the service; a "choose" response renders selectable choices; a "not_found" response renders the no-feed message; a resolved response renders `ResultFeed` with links and the filters button
    - _Requirements: 4.4, 4.5, 4.6, 3.5, 3.6_

- [~] 9. Checkpoint — Ensure all tests pass
  - Ensure all tests pass, ask the user if questions arise.

### Phase B — Landing page, Catalog, Builder, Reader relocation, SEO, deployment

- [x] 10. Implement the Catalog backend resource
  - [x] 10.1 Create `com.rss.service.Catalog` with `Entry` records and `CATEGORIES`, reusing `DefaultFeeds` entries where an equivalent main feed already exists
    - Include helper entries for "YouTube channel", "Subreddit" and "Google News keyword" with a `kind` marker instead of a fixed Feed_URL
    - _Requirements: 7.1, 7.4, 7.6, 7.7, 7.8_
  - [x] 10.2 Add `GET /api/catalog` to `GenerateController`
    - Return `{ categories, entries }` with `Cache-Control: public, max-age=3600`
    - _Requirements: 7.6_
  - [ ]* 10.3 Write unit tests for the Catalog endpoint
    - Response contains all configured categories; every entry has a non-blank name and (a feedUrl or a helper kind)
    - _Requirements: 7.1, 7.3, 7.4_

- [x] 11. Build the Catalog UI
  - [x] 11.1 Create `frontend/src/components/Catalog.jsx`
    - Category sidebar, search box filtering entries by name, card grid with favicon (via the same `faviconUrl` helper pattern as `ArticleCard.jsx`) or letter-icon fallback; selecting a source card calls `onPickFeedUrl`, selecting a helper card calls `onPickHelper`
    - _Requirements: 7.1, 7.2, 7.3, 7.4, 7.5, 6.10_
  - [ ]* 11.2 Write component tests for `Catalog`
    - Typing in the search box filters the rendered cards by name (case-insensitive substring); selecting a source card invokes `onPickFeedUrl` with its feedUrl; selecting a helper card invokes `onPickHelper` with its kind
    - _Requirements: 7.2, 7.4, 7.5_

- [ ] 12. Build the Builder tab UI
  - [x] 12.1 Create `frontend/src/components/Builder.jsx`
    - A name field, a list of source rows each running the Generator's resolve flow independently, "Create combined feed" calling `generateService.createFeed` for the first source via `addWithUniqueTopic`-backed endpoint and `rssService.addMyFeed` for subsequent sources under the minted topic
    - _Requirements: 5.1, 5.2, 5.5_
  - [x] 12.2 Wire per-source rules and the shared Public_Link into `Builder.jsx`
    - Reuse `FeedRulesForm` per source row and `LinkRow`/`rssService.getTopicLinks` for the one shared topic link; removing a source row calls `rssService.removeMyFeed` for that feed only
    - _Requirements: 5.3, 5.4, 5.6, 5.7_
  - [ ]* 12.3 Write component tests for `Builder`
    - Adding two sources creates one shared topic; removing one source leaves the other and the link unchanged; opening rules targets the correct source's feed id
    - _Requirements: 5.2, 5.5, 5.6_

- [x] 13. Build the Landing Page shell
  - [x] 13.1 Create `frontend/src/pages/LandingPage.jsx`
    - Hero (input + "Create feed", delegating to `Generator`), Generator/Builder tabs, how-it-works section, FAQ section, footer reusing the existing privacy note and DB-IP attribution markup from `App.jsx`
    - _Requirements: 6.1, 6.2, 6.3, 6.4, 6.5, 6.6, 6.7, 6.10_
  - [x] 13.2 Add SEO tags for the Landing Page
    - Set document title, meta description, Open Graph tags and a canonical link to `https://rssfeedscreen.com/` (reading the configured base URL where available, falling back to the literal canonical for static tags in `index.html`)
    - _Requirements: 6.8_
  - [ ]* 13.3 Write component tests for `LandingPage`
    - Renders Hero, both tabs, how-it-works, FAQ and footer; switching tabs shows `Generator` or `Builder`; keyboard Tab order reaches the Hero input, the tabs, the Catalog search box and the Create/Copy controls
    - _Requirements: 6.2, 6.3, 6.4, 6.5, 6.10_

- [x] 14. Relocate the Reader area to "/reader"
  - [x] 14.1 Update `frontend/src/router.js`
    - Add `readerPath()`; recognize `reader`, `reader/topic/...`, `reader/source/...`, `reader/my/...` as the existing Reader_Area route kinds; keep top-level `topic/**`, `source/**`, `my/**` matching unchanged; change `homePath()` to resolve to the Landing Page route
    - _Requirements: 8.1, 8.2_
  - [x] 14.2 Split `App.jsx` into `ReaderApp` and wire `main.jsx`
    - Move the existing region-aware home body into a `ReaderApp` component rendered for the `reader` route family and for the unchanged top-level `topic/**`/`source/**`/`my/**` routes; `main.jsx` renders `LandingPage` for the bare home route and `ReaderApp` otherwise
    - _Requirements: 8.1, 8.2, 8.3_
  - [x] 14.3 Update `com.rss.controller.SpaController`
    - Add `/reader`, `/reader/**` to the forwarded path patterns alongside the existing `/topic/**`, `/source/**`, `/my/**`
    - _Requirements: 8.3_
  - [ ]* 14.4 Write router tests
    - `/`, `/reader`, `/reader/topic/Music`, `/topic/Music`, `/source/BBC%20News`, `/my/feed/42` each resolve to the expected route object or Landing Page
    - _Requirements: 8.1, 8.2_

- [x] 15. Update sitemap and robots.txt
  - [x] 15.1 Update `com.rss.controller.SitemapController`
    - Add an entry for "/" (Landing Page) and for "/reader" (same newest-activity logic currently used for the region home entries), keep existing topic/source entries, keep private "/my/**" and article URLs omitted
    - _Requirements: 8.4_
  - [x] 15.2 Update the `robots.txt` body in `SitemapController`
    - Keep existing `Disallow` entries unchanged; do not disallow "/", "/reader", or the catalog/generator API paths that must stay crawlable for SSR-less rendering parity with existing pages
    - _Requirements: 8.5_
  - [ ]* 15.3 Write unit tests for sitemap/robots.txt content
    - Sitemap contains "/" and "/reader" URLs; robots.txt contains the existing disallow list and does not disallow "/" or "/reader"
    - _Requirements: 8.4, 8.5_

- [x] 16. Deployment documentation
  - [x] 16.1 Confirm base-URL usage and document the production setting
    - Confirm `rss.site.base-url`/`RSS_SITE_BASE_URL` is used unchanged by `SiteUrls`, `SitemapController`, `PublicTopicController` and the new canonical tag; add a short note to `README.md`/`RENDER.md` documenting that `RSS_SITE_BASE_URL=https://rssfeedscreen.com` must be set in production, without hardcoding the value in source
    - _Requirements: 8.6, 8.7, 8.8_

- [~] 17. Final checkpoint — Ensure all tests pass
  - Ensure all tests pass, ask the user if questions arise.

## Notes

- Tasks marked with `*` are optional and can be skipped for a faster MVP; they are not implemented by the executing agent per the workflow's testing rules, except where explicitly listed as a non-optional unit test task.
- Property tests use jqwik and carry the tag `// Feature: feed-generator-site, Property N: ...`, run at least 100 iterations each.
- Catalog feed URLs must be verified to load as real feeds at the time task 10.1 is implemented; any URL that does not parse as a feed must be dropped before merging.
- "Generating a feed" deliberately reuses `Subscription`/`TopicLinkService`/`MyFeedService` rather than introducing a new entity; no database migration task is needed for this feature.

## Task Dependency Graph

```json
{
  "waves": [
    { "id": 0, "tasks": ["1.1"] },
    { "id": 1, "tasks": ["2.1", "3.1", "4.1"] },
    { "id": 2, "tasks": ["2.2", "2.3", "2.4", "3.2", "5.1"] },
    { "id": 3, "tasks": ["5.2", "5.3"] },
    { "id": 4, "tasks": ["5.4", "7.1"] },
    { "id": 5, "tasks": ["8.1"] },
    { "id": 6, "tasks": ["8.2"] },
    { "id": 7, "tasks": ["8.3"] },
    { "id": 8, "tasks": ["8.4"] },
    { "id": 9, "tasks": ["10.1"] },
    { "id": 10, "tasks": ["10.2"] },
    { "id": 11, "tasks": ["10.3", "11.1"] },
    { "id": 12, "tasks": ["11.2", "12.1"] },
    { "id": 13, "tasks": ["12.2"] },
    { "id": 14, "tasks": ["12.3", "13.1"] },
    { "id": 15, "tasks": ["13.2"] },
    { "id": 16, "tasks": ["13.3", "14.1"] },
    { "id": 17, "tasks": ["14.2"] },
    { "id": 18, "tasks": ["14.3", "15.1"] },
    { "id": 19, "tasks": ["14.4", "15.2"] },
    { "id": 20, "tasks": ["15.3", "16.1"] }
  ]
}
```

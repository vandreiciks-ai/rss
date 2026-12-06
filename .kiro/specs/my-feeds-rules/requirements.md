# Requirements Document

## Introduction

This feature lets a Visitor set filtering and title-cleanup rules directly on their own "My feeds" rows, and later gives each of their topics a public feed link, in the style of https://rss.app/. It replaces the rejected `custom-feed-builder` spec, which proposed a separate "Custom feeds" panel left My feeds unchanged; this spec instead extends My feeds itself.

The rules reuse the `FeedRules` structure and `FeedRuleEngine` already built by `feed-quality-filters` for admin rules on main feeds. A Visitor's rules are stored on their own `Subscription` row, so they affect only that Visitor's view of that feed; other visitors and the main-feed pages are unaffected. Admin rules on the shared `Feed` (applied at fetch time) still apply first; Visitor rules apply on top, at read time, so they also cover articles already stored.

Work is split into two phases:

- **Phase 1** adds a "Rules" button to each My feeds row, backed by per-subscription rules applied at read time to `/api/me` sections, topic and feed pages. It deliberately reverses two points of `feed-quality-filters`: criterion 1.11 and the "visitor lists unchanged" part of Requirement 6, which said visitor queries are not deduplicated or capped. Under this spec, a Visitor's My feeds output IS deduplicated and capped like main-feed pages; the underlying repository queries stay unfiltered (they remain raw, un-deduplicated queries used by other callers too) — only the service-level `MyFeedService` output changes. Privacy (a visitor-only feed never appearing in main-feed queries) is unaffected and still holds.
- **Phase 2**, built after Phase 1 is complete, gives each of the Visitor's My feeds topics an unguessable public link serving that topic's filtered output as RSS 2.0, Atom 1.0 and JSON Feed 1.1, readable by any feed reader without the visitor cookie.

### Out of scope

- A separate "Custom feeds" concept distinct from My feeds (rejected direction, see `custom-feed-builder`).
- "Hide duplicate descriptions" for Visitor rules (needs fetch-time per-feed history that does not fit a read-time, per-subscription rule); the option is hidden in the visitor form and always stored as `false`.
- Accounts, login, or moving subscriptions between browsers.
- Embeddable widgets, translation, email digests, webhooks, OPML import/export.
- Per-topic public link vs. one "all my feeds" link is a decision this spec makes (per-topic); Requirement 7 states it explicitly as changeable in review.

## Glossary

- **Reader**: The RSS reader application (Spring Boot backend and React frontend).
- **Visitor**: An anonymous user identified by the `rss_vid` cookie (`VisitorService`, `Visitor`).
- **My_Feeds**: The Visitor's own set of followed feeds (`Subscription`, `/api/me/*`, `MyFeedsManager.jsx`).
- **My_Feed_Topic**: One of the Visitor's own groups shown as a section on the home page and as a page (`Subscription.topic`, e.g. "lenta", "rbc").
- **Visitor_Rules**: The `FeedRules` of one `Subscription`: the same structure as admin `Feed_Rules`, minus "hide duplicate descriptions", which is always stored as `false` for Visitor_Rules.
- **Feed_Rules**, **FeedRuleEngine**, **Keyword_Field**, **Whitelist**, **Blacklist**, **Cleanup_Pattern**, **Near_Duplicate**, **Duplicate_Threshold**, **Title_Key**, **Source**, **Published_Date**, **Secure_Link**, **Max_Per_Source**: As defined in `feed-quality-filters`.
- **My_Feed_Filter**: The read-time pipeline in `MyFeedService` that applies Admin rules (already baked into stored articles), then Visitor_Rules, then cross-source duplicate removal and the per-source cap, to one Subscription's articles.
- **Date_From_Feed**: A nullable flag on `Article`, true when the feed entry had its own Published_Date, false when the Reader defaulted `publishedAt` to the fetch time, null for articles stored before this feature (treated as "has a date").
- **My_Feed_Rules_Form**: The shared rules form component (extracted from the admin "Manage feeds" rules form) used both by the Admin ("Manage feeds") and by a Visitor ("My feeds").
- **Public_Feed_Topic_Link**: An unguessable public URL serving one My_Feed_Topic's filtered output as a feed document.
- **Feed_Token**: The random part of a Public_Feed_Topic_Link: 24 bytes from `SecureRandom`, encoded as 32 base64url characters without padding.
- **RSS_Document**, **Atom_Document**, **JSON_Feed_Document**: As defined in `custom-feed-builder` (RSS 2.0, Atom 1.0, JSON Feed 1.1 documents).
- **Output_Item**: One stored article as shown in a Public_Feed_Topic_Link or in the filtered My_Feeds view: title after Visitor_Rules title cleanup, all other fields as stored.
- **Scan_Limit**: The configured maximum number of stored article rows read to build one filtered result (`rss.myfeeds.max-scan-rows`).
- **Visitor_Cleanup**: The daily cleanup job (`VisitorCleanup`).
- **Activity_Window**: `rss.visitor.inactive-days`.

## Requirements

### Requirement 1: Rules button and shared form on My feeds

**User Story:** As a Visitor, I want a "Rules" button on each of my My feeds rows, so that I can filter and clean up that feed's posts the same way the admin does for main feeds.

#### Acceptance Criteria

1. THE Reader SHALL show a "Rules" button next to "Remove" on each row of the My_Feeds panel.
2. WHEN the Visitor activates the "Rules" button of a row, THE Reader SHALL open the My_Feed_Rules_Form for that Subscription.
3. THE Reader SHALL implement the admin "Manage feeds" rules form and the My_Feed_Rules_Form as one shared component, so that admin behavior is unchanged by this feature.
4. THE My_Feed_Rules_Form SHALL offer the same groups as the admin form: "Hide posts with" (require image, require description, require date, require secure link), an independent Whitelist and Blacklist each with their own "Apply To" Keyword_Field selection, and "Clean title" (auto-clean source name, Cleanup_Patterns).
5. THE My_Feed_Rules_Form SHALL NOT offer "hide duplicate descriptions", and THE Reader SHALL store `false` for that field regardless of what is submitted.
6. THE Reader SHALL validate Visitor_Rules with the same validator code used for admin Feed_Rules (same limits, same error messages), extracted into a function shared by both call sites.
7. IF Visitor_Rules fail validation, THEN THE Reader SHALL reject the request with the same error message the admin form would show and SHALL leave the stored Visitor_Rules unchanged.
8. WHEN the Visitor saves Visitor_Rules for a Subscription, THE Reader SHALL store them on that Subscription only, leaving the shared `Feed` row, its admin Feed_Rules, and every other Visitor's Subscription unchanged.
9. FOR ALL valid Visitor_Rules, storing them on a Subscription and reading them back SHALL return an equivalent set of Visitor_Rules, including both Keyword_Field selections (round-trip property).

### Requirement 2: Read-time application of Visitor_Rules

**User Story:** As a Visitor, I want my rules to apply to my My feeds pages immediately, so that they also clean up articles already stored.

#### Acceptance Criteria

1. WHEN My_Feed_Filter builds a Visitor's `/api/me/sections` section, `/api/me/articles` topic listing, or one-feed listing, THE My_Feed_Filter SHALL evaluate that Subscription's Visitor_Rules against the Subscription's stored articles.
2. THE My_Feed_Filter SHALL evaluate Visitor_Rules in the same order as `FeedRuleEngine` evaluates admin Feed_Rules: Hide_Posts_Group, then Whitelist/Blacklist, then title cleanup.
3. WHERE "require image" is on, THE My_Feed_Filter SHALL omit an article with no stored image URL.
4. WHERE "require description" is on, THE My_Feed_Filter SHALL omit an article whose stored summary is missing or blank after trimming.
5. WHERE "require secure link" is on, THE My_Feed_Filter SHALL omit an article whose stored link is not a Secure_Link.
6. WHERE "require date" is on, THE My_Feed_Filter SHALL omit an article whose Date_From_Feed is `false`, and SHALL keep an article whose Date_From_Feed is `true` or `null`.
7. WHERE the Whitelist has at least one Keyword, THE My_Feed_Filter SHALL keep only articles in which at least one Whitelist Keyword occurs, as a case-insensitive plain-text substring, in a field selected in the Whitelist's Keyword_Fields.
8. WHERE the Blacklist has at least one Keyword, THE My_Feed_Filter SHALL omit an article in which a Blacklist Keyword occurs, as a case-insensitive plain-text substring, in a field selected in the Blacklist's Keyword_Fields.
9. IF an article matches both the Whitelist and the Blacklist, THEN THE My_Feed_Filter SHALL omit the article.
10. WHERE "auto-clean source name" is on or Cleanup_Patterns are set, THE My_Feed_Filter SHALL compute the Output_Item title from the stored title using `FeedRuleEngine.cleanTitle` with the Subscription's own source name (title override, or the feed's title), and SHALL omit the article IF the cleaned title is blank.
11. THE My_Feed_Filter SHALL leave the stored summary, link, image URL, source name and publication time of an Output_Item equal to the stored values, apart from the title.
12. THE My_Feed_Filter SHALL apply Visitor_Rules only to the output of the Subscription they are stored on, and SHALL leave the output of every other Visitor's Subscriptions and every main-feed Section, Topic_Page and Source_Page unchanged.

### Requirement 3: Cross-source duplicate removal and per-source cap on My feeds

**User Story:** As a Visitor, I want duplicate stories and over-represented sources trimmed from my own feeds too, so that my sections and pages read as cleanly as the main site's.

#### Acceptance Criteria

1. WHEN My_Feed_Filter builds a Visitor's `/api/me/sections` section, THE My_Feed_Filter SHALL remove Near_Duplicates (by Title_Key, using the configured Duplicate_Threshold) within that section, keeping the article that comes first in the ordering, after Visitor_Rules title cleanup.
2. WHEN My_Feed_Filter builds a Visitor's `/api/me/sections` section, THE My_Feed_Filter SHALL include at most Max_Per_Source Output_Items from one Source in that section, counted after duplicate removal.
3. WHEN My_Feed_Filter builds a Visitor's `/api/me/articles` topic or feed listing, THE My_Feed_Filter SHALL remove Near_Duplicates across the whole listing, including across earlier pages of the same topic, the same way `ArticleService` does for a main Topic_Page.
4. THE Reader SHALL state explicitly that this reverses `feed-quality-filters` criterion 1.11 and the part of its Requirement 6 that required visitor lists to stay deduplicated- and capped-free; `ArticleRepository.findByFeeds` and `findSectionByFeeds` remain unfiltered, raw queries, and the change is made entirely in `MyFeedService`.
5. THE Reader SHALL keep `feed-quality-filters` Requirement 6.1 (a main-feed query never returns a visitor-only feed's articles) true and unchanged by this feature.
6. THE Reader SHALL update `VisitorPrivacyRepositoryTest` and `VisitorPrivacyAndDefaultsTest` so that their assertions describe the new `MyFeedService`-level behavior (deduplicated, capped) while keeping their assertions about the underlying repository queries (`findByFeeds`, `findSectionByFeeds` return raw, unfiltered results) and about main-feed/visitor-feed query isolation.
7. FOR ALL lists of a Visitor's articles across several Subscriptions, applying My_Feed_Filter's duplicate removal and per-source cap to an already-filtered list SHALL return the same list (idempotence), using the same `Deduplicator`/`SourceCapSelector` functions `feed-quality-filters` built.
8. The cap is a soft cap: WHEN fewer than the section limit remain from other sources, THE My_Feed_Filter SHALL fill the remaining slots with the capped source's next articles in rank order, so a single-source topic still fills its section.

### Requirement 4: Date_From_Feed flag

**User Story:** As a Visitor, I want "require date" to hide posts with no real publication date, so that posts are not shown with a made-up time.

#### Acceptance Criteria

1. WHEN Feed_Service stores a new article, THE Feed_Service SHALL set Date_From_Feed to `true` IF the feed entry has its own Published_Date, and to `false` otherwise.
2. THE Reader SHALL store Date_From_Feed in a new nullable `Article` column created by Hibernate `ddl-auto=update`, without a default, so articles stored before this feature read back as `null`.
3. THE My_Feed_Filter SHALL treat a `null` Date_From_Feed as "has a date".
4. THE Reader SHALL leave `publishedAt`, `uid`, and every existing `ArticleRepository` query and its ordering unchanged by the new column.

### Requirement 5: Loading rules without extra per-row queries

**User Story:** As the site owner, I want My feeds pages to stay fast and free of session errors, so that adding rules does not regress the reader.

#### Acceptance Criteria

1. THE Reader SHALL load the Visitor_Rules of every Subscription needed for one request (one `/api/me/sections`, `/api/me/articles`, or rules-form request) inside a single transaction, and SHALL use detached copies (`FeedRules.copy()`) outside that transaction, so that no `LazyInitializationException` can occur.
2. WHEN building a Visitor's sections or articles for one request, THE Reader SHALL load all of that Visitor's Subscription rules in one query per request, and SHALL NOT issue one rules query per Subscription per row.

### Requirement 6: Bounded backfill under strict rules

**User Story:** As a Visitor with strict rules, I want my pages to still fill up, so that one strict filter does not leave a page nearly empty.

#### Acceptance Criteria

1. WHEN a page of a Visitor's `/api/me/articles` topic or feed listing is requested, THE My_Feed_Filter SHALL read stored rows of the Subscription's feed(s) newest first in chunks, apply Visitor_Rules and duplicate removal to all rows read so far, and continue fetching until the page is full, the rows are exhausted, or a configured Scan_Limit of rows scanned is reached, mirroring `ArticleService`'s existing backfill loop for main Topic_Pages.
2. THE Reader SHALL read Scan_Limit from a configuration property with a default value, and IF the configured value is below 1, THEN THE Reader SHALL use the default and log a warning at startup.
3. IF the Scan_Limit is reached before the page is full, THEN THE Reader SHALL return the Output_Items found so far without an error.

### Requirement 7: Public feed link per My feeds topic (Phase 2)

**User Story:** As a Visitor, I want a public link to one of my My feeds topics, so that any feed reader can subscribe to my filtered view of it.

#### Acceptance Criteria

1. THE Reader SHALL give each of a Visitor's My_Feed_Topics a Public_Feed_Topic_Link, serving the same filtered output (Visitor_Rules, duplicate removal, per-source cap) as that topic's `/api/me` page, as an RSS_Document at `/f/{Feed_Token}.xml`, an Atom_Document at `/f/{Feed_Token}.atom`, and a JSON_Feed_Document at `/f/{Feed_Token}.json`.
2. THE Reader SHALL use a per-My_Feed_Topic Feed_Token as the recommended design; this is a decision the user can change in review, with "one link for all of the Visitor's My feeds" as the stated alternative.
3. THE My_Feeds panel SHALL let the Owner copy a topic's three Public_Feed_Topic_Link URLs.
4. WHEN the Owner regenerates a topic's Feed_Token after confirming, THE Reader SHALL stop serving the old Feed_Token's URLs with a 404 response and SHALL issue a new, different Feed_Token.
5. THE Reader SHALL generate each Feed_Token as 24 bytes from `SecureRandom`, encoded as 32 base64url characters without padding, unique among all issued tokens.
6. THE Reader SHALL serve each format with the correct content type (`application/rss+xml; charset=utf-8`, `application/atom+xml; charset=utf-8`, `application/feed+json; charset=utf-8`) and SHALL write valid, escaped XML or JSON, with no character disallowed by XML 1.0 left in an XML document.
7. THE Reader SHALL send `ETag` and `Last-Modified` on every 200 response and SHALL return 304 when the request's `If-None-Match` or `If-Modified-Since` matches.
8. THE Reader SHALL send `Cache-Control` with a configured max-age on 200 and 304 responses.
9. THE Reader SHALL allow CORS `GET` and `HEAD` for `/f/**` without credentials.
10. THE Reader SHALL rate-limit `/f/**` requests per client IP and per Feed_Token, returning 429 with `Retry-After` when a limit is exceeded.
11. THE Reader SHALL send `X-Robots-Tag: noindex, nofollow` on every `/f/**` response, SHALL add `Disallow: {context}/f/` to `robots.txt`, and SHALL NOT list a Public_Feed_Topic_Link in `sitemap.xml`.
12. THE Reader SHALL NOT include the Visitor's id, the Subscription's source feed URLs, or Visitor_Rules in a served document; a document SHALL expose only Output_Items.
13. THE Reader SHALL read Max_Items (the item count per document) from a configuration property, and IF a topic has no matching Output_Items, THEN THE Reader SHALL return status 200 with a valid, empty document.
14. WHEN a client fetches a Public_Feed_Topic_Link, THE Reader SHALL record that as Visitor activity for Visitor_Cleanup purposes, with at most one write per Visitor per hour.

## Compatibility

1. THE Reader SHALL start and run with the existing root Dockerfile and database on Render without new external services or required environment variables.
2. THE Reader SHALL document every new configuration property with its default value in `application.properties`.
3. WHEN the Reader starts with a database created before this feature, THE Reader SHALL add the new column and tables through Hibernate `ddl-auto=update`, and existing Subscriptions SHALL read back with default (unfiltered) Visitor_Rules.

# Requirements Document

> **Superseded by `my-feeds-rules`.** The user rejected the separate "Custom feeds" panel direction in favor of putting rules directly on the existing "My feeds" rows. This document is kept for reference only (analysis of `Date_From_Feed`, the renderer, public-URL security/caching/rate-limits, `VisitorCleanup` interaction and bounded backfill) and is not being implemented as written.

## Introduction

This feature is the first step of turning the Reader into a clone of https://rss.app/: a Visitor can define their own feeds. It adds a **Custom Feed Builder** and a **Public Feed URL**.

A Visitor creates one or more Custom_Feeds. Each Custom_Feed has a name, a set of sources (feed URLs, stored as the shared `Feed` rows that are fetched once for everybody) and its own rules. The rules are the same as the per-feed rules of the spec `feed-quality-filters` (Requirement 4): "Hide posts with" (require image, description, date, secure link), a Whitelist and a Blacklist with independent "Apply To" fields, and "Clean title". They are applied at **read time** to articles already stored, so they never change what other Visitors or the main feeds see. Cross-source duplicate removal (`feed-quality-filters` Requirement 1) and a per-source cap (Requirement 3) also apply to the output of a Custom_Feed.

Each Custom_Feed gets an unguessable public URL that serves the filtered items as RSS 2.0, Atom 1.0 or JSON Feed 1.1. Any feed reader can read it without the Visitor's cookie. The Visitor can regenerate the token (the old URL stops working) or delete the Custom_Feed. The Custom_Feeds also appear in the Visitor's "My feeds" area on the site, and a builder in the frontend (modelled on the rss.app feed bundle and Global Filter panel) lets the Visitor create, edit, preview and share them.

Existing My feeds subscriptions (`Subscription`, `/api/me/feeds`, `/api/me/sections`, `/api/me/articles`) are **unchanged**: duplicate removal, the per-source cap and rules apply to Custom_Feeds only, so Requirement 1.11 and Requirement 6 of `feed-quality-filters` stay true and their tests (`VisitorPrivacyRepositoryTest`, `VisitorPrivacyAndDefaultsTest`) stay valid.

### Out of scope (follow-ups)

These other rss.app capabilities are not part of this spec. Each is a candidate for its own spec:

1. Feeds from websites without an RSS feed (scraping, visual selector, social-to-RSS, email-to-RSS).
2. Accounts, login, and moving Custom_Feeds between browsers or devices (the Visitor is still the anonymous cookie).
3. Embeddable widgets (news wall, ticker, carousel) and CMS plug-ins.
4. "Hide duplicate descriptions" for Custom_Feeds. It needs fetch-time history per feed and is not offered here.
5. "Hide older content" (max age), translation, per-source renaming inside a Custom_Feed, a custom feed logo or description, OPML import and export, email digests, webhooks, bots and automation connectors.
6. Paid plans, API keys and usage analytics for public feeds.

## Glossary

- **Reader**: The RSS reader application (Spring Boot backend and React frontend).
- **Visitor**: An anonymous user identified by the `rss_vid` cookie (`VisitorService`, `Visitor`). A Visitor owns Custom_Feeds.
- **Owner**: The Visitor who created a Custom_Feed.
- **Custom_Feed**: A named, Owner-defined feed made of Custom_Feed_Sources and Custom_Rules, with a Feed_Token.
- **Custom_Feed_Source**: A link from a Custom_Feed to a shared `Feed` row. It is not a `Subscription`.
- **Custom_Rules**: The `FeedRules` of one Custom_Feed (same structure as the rules of a main feed). `hideDuplicateDescriptions` is not offered and is always stored as false.
- **Custom_Feed_Service**: The backend service that creates, changes, lists and deletes Custom_Feeds, their sources and their rules for an Owner.
- **Custom_Feed_Filter**: The pure read-time pipeline that turns stored articles into Output_Items: rules, title cleanup, duplicate removal, per-source cap.
- **Output_Item**: One article as it is shown in a Custom_Feed (cleaned title; all other fields as stored).
- **Public_Feed_Service**: The backend controller and service that serve a Custom_Feed at its Public_Feed_URL.
- **Feed_Renderer**: The component that writes Output_Items as an RSS_Document, Atom_Document or JSON_Feed_Document.
- **Feed_Token**: The random, unguessable part of a Public_Feed_URL. It is 24 random bytes from `SecureRandom`, encoded as 32 base64url characters without padding.
- **Public_Feed_URL**: `{base}/f/{Feed_Token}.xml` (RSS), `{base}/f/{Feed_Token}.atom` (Atom) or `{base}/f/{Feed_Token}.json` (JSON Feed), where `{base}` is `rss.site.base-url` or the request base URL including the context path.
- **RSS_Document**: An RSS 2.0 document. **Atom_Document**: An Atom 1.0 (RFC 4287) document. **JSON_Feed_Document**: A JSON Feed 1.1 document (https://www.jsonfeed.org/version/1.1/).
- **Builder**: The frontend panel for creating and editing Custom_Feeds.
- **Preview**: A Builder request that returns Output_Items for the draft (unsaved) rules of a Custom_Feed.
- **Date_From_Feed**: A nullable flag on `Article`. True when the feed entry had its own Published_Date, false when `publishedAt` was defaulted to the fetch time, null for articles stored before this feature (unknown).
- **Scan_Limit**: The configured maximum number of stored article rows read to build one result (`rss.custom.max-scan-rows`, default 2000).
- **Max_Items**: The configured number of Output_Items in a public document (`rss.custom.feed-items`, default 50).
- **Custom_Max_Per_Source**: The configured maximum number of Output_Items from one source in a Custom_Feed (`rss.custom.max-per-source`, default 10).
- **Activity_Window**: `rss.visitor.inactive-days` (default 180 days).
- **Feed_Service**, **Feed_Rules**, **Keyword_Fields**, **Whitelist**, **Blacklist**, **Cleanup_Pattern**, **Near_Duplicate**, **Duplicate_Threshold**, **Title_Key**, **Source**, **Published_Date**, **Secure_Link**: As defined in `feed-quality-filters`.
- **Visitor_Cleanup**: The daily cleanup job (`VisitorCleanup`).

## Requirements

### Requirement 1: Create, rename, list and delete Custom_Feeds

**User Story:** As a Visitor, I want to create and manage my own feeds, so that I can build a feed of the sources I care about.

#### Acceptance Criteria

1. WHEN a Visitor submits a name that is non-blank after trimming and at most 100 characters, THE Custom_Feed_Service SHALL create a Custom_Feed owned by that Visitor with no sources, default Custom_Rules and a new Feed_Token.
2. IF no Visitor exists for the request, THEN WHEN a Visitor creates the first Custom_Feed, THE Custom_Feed_Service SHALL create the Visitor and set the visitor cookie, in the same way as adding the first My feeds feed.
3. IF the submitted name is blank after trimming or longer than 100 characters, THEN THE Custom_Feed_Service SHALL reject the request with a validation error message.
4. IF the Visitor already owns `rss.custom.max-feeds-per-visitor` Custom_Feeds, THEN THE Custom_Feed_Service SHALL reject a create request with a message that names the limit.
5. WHEN the Owner renames a Custom_Feed with a valid name, THE Custom_Feed_Service SHALL store the new name and update the change time of the Custom_Feed.
6. WHEN the Owner deletes a Custom_Feed, THE Custom_Feed_Service SHALL delete the Custom_Feed, its Custom_Feed_Sources and its Custom_Rules.
7. WHEN a Custom_Feed is deleted, THE Public_Feed_Service SHALL answer requests for its Public_Feed_URLs with 404.
8. WHEN the Owner lists Custom_Feeds, THE Custom_Feed_Service SHALL return, for each Custom_Feed of that Owner only, the id, name, number of sources, the three Public_Feed_URLs, the creation time and the change time.
9. THE Custom_Feed_Service SHALL allow two Custom_Feeds of one Owner to have the same name.

### Requirement 2: Sources of a Custom_Feed

**User Story:** As a Visitor, I want to add feed URLs to a Custom_Feed, so that the Custom_Feed combines those sources.

#### Acceptance Criteria

1. WHEN the Owner adds a source URL, THE Custom_Feed_Service SHALL resolve it with `FeedService.findOrCreateVisitorFeed`, so that a URL already stored as a `Feed` row is reused and fetched only once, and SHALL create a Custom_Feed_Source linking the Custom_Feed to that `Feed`.
2. IF the URL is blank, is longer than 500 characters, or does not host a valid feed, THEN THE Custom_Feed_Service SHALL reject the request with the same error message that My feeds returns for that URL.
3. IF the Custom_Feed already has a source for the resolved `Feed`, THEN THE Custom_Feed_Service SHALL reject the request with a message that says the feed is already a source.
4. IF the Custom_Feed already has `rss.custom.max-sources-per-feed` sources, THEN THE Custom_Feed_Service SHALL reject an add request with a message that names the limit.
5. IF the Owner's Custom_Feeds together already have `rss.custom.max-sources-per-visitor` sources, THEN THE Custom_Feed_Service SHALL reject an add request with a message that names the limit.
6. WHEN the Owner adds a source, THE Custom_Feed_Service SHALL count the request in its own per-IP counter with the limit `rss.visitor.adds-per-hour-per-ip` per hour, and SHALL reject the request with 429 before any URL is fetched WHEN the limit is exceeded.
7. WHEN the Owner removes a source, THE Custom_Feed_Service SHALL delete the Custom_Feed_Source and SHALL leave the shared `Feed` row and its articles unchanged.
8. THE Custom_Feed_Service SHALL NOT create a `Subscription` for a Custom_Feed_Source, and SHALL NOT count Custom_Feed_Sources against `rss.visitor.max-feeds`.
9. THE Builder SHALL offer "Find feeds" for a website URL using the existing feed detection endpoint, and SHALL fill the URL field with the feed the Owner picks.
10. WHEN a source `Feed` is also a main feed, THE Custom_Feed_Filter SHALL read the articles that the main feed stored under its own admin rules, so that admin rules apply before Custom_Rules.
11. WHEN the Owner reads the sources of a Custom_Feed, THE Custom_Feed_Service SHALL return for each source the feed id, URL, title, last fetch time and last error.

### Requirement 3: Custom_Rules

**User Story:** As a Visitor, I want filtering and title-cleanup rules on my own feed, so that it only contains the posts I want.

#### Acceptance Criteria

1. THE Reader SHALL store the Custom_Rules of a Custom_Feed in the reusable `FeedRules` structure with the same defaults as a main feed: every flag off, every list empty, Keyword_Fields {Title, Description}.
2. THE Reader SHALL offer for Custom_Rules the "Hide posts with" options require image, require description, require date and require secure link.
3. THE Reader SHALL NOT offer "hide duplicate descriptions" for Custom_Rules, SHALL ignore a submitted value, and SHALL store and return false.
4. THE Reader SHALL offer a Whitelist and a Blacklist for Custom_Rules, each with its own Keyword_Fields chosen from Title, Description, Link and Image URL.
5. THE Reader SHALL offer "Clean title" for Custom_Rules: the auto-clean source name toggle and a list of Cleanup_Patterns.
6. THE Custom_Feed_Service SHALL validate Custom_Rules with the same code as the admin rules of a main feed: at most 50 entries per list, at most 100 characters per entry, blank entries dropped, and at least one Keyword_Field for every list that has at least one Keyword.
7. IF Custom_Rules fail validation, THEN THE Custom_Feed_Service SHALL reject the request with the same error message as the admin rules form and SHALL leave the stored Custom_Rules unchanged.
8. WHEN the Owner saves Custom_Rules, THE Custom_Feed_Service SHALL update the change time of the Custom_Feed, and THE Custom_Feed_Filter SHALL apply the new rules from the next read, including to articles already stored.
9. FOR ALL valid Custom_Rules, storing the Custom_Rules and reading them back SHALL return equivalent Custom_Rules (round-trip property), including the two Keyword_Fields sets.
10. THE Reader SHALL keep the stored format of the `Feed` rules unchanged.

### Requirement 4: Read-time filtering of Custom_Feed output

**User Story:** As a Visitor, I want my rules to apply to everything already stored, so that my feed is correct from the first request.

#### Acceptance Criteria

1. WHEN a Custom_Feed is read, THE Custom_Feed_Filter SHALL evaluate the Custom_Rules on stored articles of the Custom_Feed's sources, in the order: Hide posts with, Whitelist and Blacklist, title cleanup, duplicate removal, per-source cap, item limit.
2. THE Custom_Feed_Filter SHALL evaluate rules against the stored fields of the article: title as stored, summary as stored (at most 600 characters), link as stored (tracking parameters already removed), image URL as stored (only a valid http or https URL is stored) and Date_From_Feed.
3. WHERE "require image" is on, THE Custom_Feed_Filter SHALL omit an article that has no stored image URL.
4. WHERE "require description" is on, THE Custom_Feed_Filter SHALL omit an article whose stored summary is missing or blank after trimming.
5. WHERE "require secure link" is on, THE Custom_Feed_Filter SHALL omit an article whose stored link is not a Secure_Link.
6. WHERE "require date" is on, THE Custom_Feed_Filter SHALL omit an article whose Date_From_Feed is false and SHALL keep an article whose Date_From_Feed is true or null.
7. WHERE the Whitelist has at least one Keyword, THE Custom_Feed_Filter SHALL keep only articles in which at least one Whitelist Keyword occurs, as a case-insensitive plain-text substring, in at least one field selected in the Whitelist's Keyword_Fields.
8. WHERE the Blacklist has at least one Keyword, THE Custom_Feed_Filter SHALL omit an article in which a Blacklist Keyword occurs, as a case-insensitive plain-text substring, in a field selected in the Blacklist's Keyword_Fields.
9. IF an article matches both the Whitelist and the Blacklist, THEN THE Custom_Feed_Filter SHALL omit the article.
10. THE Custom_Feed_Filter SHALL evaluate Keywords against the title as stored, before the Custom_Rules title cleanup.
11. WHERE "auto-clean source name" is on or Cleanup_Patterns are set, THE Custom_Feed_Filter SHALL compute the Output_Item title from the stored title with the same function as the main feed rules, using the article's `sourceName` as the Source, and SHALL omit the article IF the cleaned title is blank.
12. THE Custom_Feed_Filter SHALL leave the summary, link, image URL, source name, source domain and publication time of an Output_Item equal to the stored values.
13. WHEN the Custom_Feed_Filter removes Near_Duplicates, THE Custom_Feed_Filter SHALL compare the Output_Item titles after title cleanup, using the Duplicate_Threshold, SHALL keep the article that comes first in the ordering and omit the later ones.
14. THE Custom_Feed_Filter SHALL keep at most Custom_Max_Per_Source Output_Items from one source, counted after duplicate removal, so that omitted duplicates do not count towards the limit.
15. THE Custom_Feed_Filter SHALL order Output_Items by `publishedAt` descending with the article id descending as tie-breaker, and SHALL NOT rank articles with an image first.
16. THE Reader SHALL read Custom_Max_Per_Source from `rss.custom.max-per-source` with the default 10, and IF the value is below 1, THEN THE Reader SHALL use 10 and log a warning at startup.
17. THE Custom_Feed_Filter SHALL leave stored articles, the results of other Custom_Feeds, the results of other Visitors, and the main-feed Sections, Topic_Pages and Source_Pages unchanged.
18. FOR ALL lists of articles and all Custom_Rules, the list of Output_Items SHALL be a subsequence of the input order in which no two items are Near_Duplicates and no source has more than Custom_Max_Per_Source items.
19. FOR ALL lists of articles with default Custom_Rules, the Custom_Feed_Filter SHALL return the same articles as `SourceCapSelector.capPerSource(Deduplicator.removeNearDuplicates(articles, threshold), Custom_Max_Per_Source)`.
20. FOR ALL lists of articles and all Custom_Rules, the filtered result of a prefix of the list SHALL be a prefix of the filtered result of the whole list (prefix stability).

### Requirement 5: Date_From_Feed flag for "require date"

**User Story:** As a Visitor, I want "require date" to hide posts that have no real date, so that posts are not shown with a made-up time.

#### Acceptance Criteria

1. WHEN Feed_Service stores a new article, THE Feed_Service SHALL set Date_From_Feed to true IF the feed entry has its own Published_Date, and to false otherwise.
2. THE Reader SHALL store Date_From_Feed in a new nullable column created by Hibernate `ddl-auto=update`, without a default, so that articles stored before this feature read back as null.
3. THE Custom_Feed_Filter SHALL treat null as "has a date", so that "require date" does not hide every existing article after deployment.
4. THE Reader SHALL leave the values of `publishedAt`, the `uid` and the main-feed queries and ordering unchanged by the new column.
5. THE Reader SHALL let articles with a null Date_From_Feed age out through the existing retention period (`rss.retention-days`), after which every stored article has a known value.

### Requirement 6: Paging, backfill and bounded scanning

**User Story:** As a Visitor, I want full pages of my filtered feed, so that a strict rule does not leave pages nearly empty.

#### Acceptance Criteria

1. WHEN a page of Output_Items with offset O and size N is requested, THE Custom_Feed_Service SHALL read stored rows of the sources newest first in chunks, apply the Custom_Feed_Filter to all rows read so far, and continue until O + N Output_Items exist, the rows are exhausted, or the Scan_Limit is reached.
2. THE Custom_Feed_Service SHALL evaluate duplicate removal and the per-source cap over all rows from the start of the stream, so that earlier pages affect later pages.
3. THE Custom_Feed_Service SHALL read at most Scan_Limit stored rows for one request.
4. IF the Scan_Limit is reached before the page is full, THEN THE Custom_Feed_Service SHALL return the Output_Items found so far without an error.
5. IF the rows are exhausted before the page is full, THEN THE Custom_Feed_Service SHALL return the remaining Output_Items, which can be fewer than N, or none.
6. IF the same article row is returned by two consecutive chunks because new articles were stored in between, THEN THE Custom_Feed_Service SHALL count the article once.
7. THE Reader SHALL read Scan_Limit from `rss.custom.max-scan-rows` with the default 2000, and IF the value is below 1, THEN THE Reader SHALL use 2000 and log a warning at startup.
8. THE Reader SHALL accept a page size from 1 to 100 and a page index from 0 to 1000 on paged Custom_Feed endpoints, and SHALL reject other values with a validation error.
9. FOR ALL row streams within the Scan_Limit, the concatenation of successive pages of size N SHALL equal one request for the combined size (no item twice, none lost).
10. FOR ALL row streams, THE Custom_Feed_Service SHALL return the same result as filtering the first `min(rows, Scan_Limit)` rows (bounded-scan property).

### Requirement 7: Public feed URLs

**User Story:** As a Visitor, I want a public link to my feed, so that any feed reader can subscribe to it.

#### Acceptance Criteria

1. THE Custom_Feed_Service SHALL give every Custom_Feed a Feed_Token of 24 bytes from `SecureRandom`, encoded as 32 base64url characters without padding, unique among all Custom_Feeds.
2. WHEN a client sends GET or HEAD to `/f/{Feed_Token}.xml`, THE Public_Feed_Service SHALL return an RSS_Document, to `/f/{Feed_Token}.atom` an Atom_Document, and to `/f/{Feed_Token}.json` a JSON_Feed_Document, in each case without requiring the visitor cookie.
3. THE Public_Feed_Service SHALL use the content types `application/rss+xml; charset=utf-8` for RSS, `application/atom+xml; charset=utf-8` for Atom and `application/feed+json; charset=utf-8` for JSON Feed.
4. THE Public_Feed_Service SHALL return the first Max_Items Output_Items of the Custom_Feed (Requirement 4 and Requirement 6), and THE Reader SHALL read Max_Items from `rss.custom.feed-items` with the default 50.
5. IF the Custom_Feed has no Output_Items, THEN THE Public_Feed_Service SHALL return status 200 with a valid document that contains no items.
6. IF the token is not 32 base64url characters or matches no Custom_Feed, THEN THE Public_Feed_Service SHALL return 404 without a database lookup for a malformed token.
7. THE Public_Feed_Service SHALL send a strong `ETag` and a `Last-Modified` header on every 200 response, where Last-Modified is the later of the newest Output_Item's `publishedAt` and the Custom_Feed's change time.
8. WHEN the request carries a matching `If-None-Match` or a not-older `If-Modified-Since`, THE Public_Feed_Service SHALL return 304 without a body.
9. THE Public_Feed_Service SHALL send `Cache-Control: public, max-age=N` with N from `rss.custom.public.max-age-seconds` (default 300) on 200 and 304 responses, and `Cache-Control: public, max-age=60` on 404 responses.
10. THE Public_Feed_Service SHALL send `Access-Control-Allow-Origin: *` for GET, HEAD and OPTIONS on `/f/**` and SHALL NOT allow credentials.
11. THE Public_Feed_Service SHALL send `X-Robots-Tag: noindex, nofollow` and `X-Content-Type-Options: nosniff` on every response.
12. THE Reader SHALL add `Disallow: {context}/f/` to `robots.txt`, and SHALL NOT list any Public_Feed_URL in `sitemap.xml`.
13. THE Public_Feed_Service SHALL NOT set a cookie and SHALL NOT create a Visitor.
14. THE Public_Feed_Service SHALL reuse the computed Output_Items of a Custom_Feed for up to `rss.custom.cache-seconds` (default 60) seconds, and SHALL stop using the cached items as soon as the Custom_Feed's change time or token changes.
15. IF a client IP exceeds `rss.custom.public.requests-per-minute-per-ip` (default 120) requests in a minute, or a token exceeds `rss.custom.public.requests-per-minute-per-token` (default 240), THEN THE Public_Feed_Service SHALL return 429 with a `Retry-After` header.
16. THE Public_Feed_Service SHALL check the per-IP limit before the token lookup and the per-token limit only for tokens that exist, so that random tokens cannot grow the per-token counters.
17. THE Public_Feed_Service SHALL answer a `.xml`, `.atom` or `.json` request with the same ordered list of Output_Items.

### Requirement 8: Correct feed documents

**User Story:** As a feed-reader user, I want a valid feed, so that my reader parses every item.

#### Acceptance Criteria

1. THE Feed_Renderer SHALL write RSS_Documents and Atom_Documents as well-formed UTF-8 XML, escaping `&`, `<`, `>`, `"` and `'` in text and attribute values, and replacing every character that is not allowed in XML 1.0 with nothing.
2. THE Feed_Renderer SHALL write for an RSS_Document the channel elements `title` (Custom_Feed name), `link` (site base URL), `description`, `lastBuildDate`, `ttl` and `atom:link rel="self"` with the document's own URL, and for each item `title`, `link`, `guid` with `isPermaLink="false"` and the article uid as value, `pubDate` in RFC 822 format with `GMT`, `description` (the stored summary), `source`, and an `enclosure` and a `media:content` element when the article has an image.
3. THE Feed_Renderer SHALL write for an Atom_Document the elements `id` (the document's own URL), `title`, `updated`, `link rel="self"`, `link rel="alternate"` and, for each entry, `id` (`urn:uuid:` of a name-based UUID of the article uid), `title`, `link`, `published`, `updated`, `summary`, `source` and an image `link rel="enclosure"` when the article has an image, with dates in RFC 3339 UTC.
4. THE Feed_Renderer SHALL write for a JSON_Feed_Document `version` = `https://jsonfeed.org/version/1.1`, `title`, `home_page_url`, `feed_url`, and for each item `id` (the article uid), `url`, `title`, `content_text`, `date_published` in RFC 3339 UTC, `image` when present, `authors` with the source name, and `_source` with the source name and domain.
5. THE Feed_Renderer SHALL write items in the order of the Output_Items and SHALL write an identical `guid` and `id` for an article in every format and on every request.
6. THE Feed_Renderer SHALL NOT write the Owner's visitor id, the Feed_Token of any other Custom_Feed, the URLs of the source feeds, the Custom_Rules or the Custom_Feed's database id into any document.
7. THE Reader SHALL treat the Feed_Renderer as a serializer and SHALL provide a parser-based check for it: FOR ALL lists of Output_Items, rendering a document in each format and parsing it with a standard XML or JSON parser SHALL return the same number of items, in the same order, with equal titles, links, ids, descriptions and publication times (to the second), apart from characters not allowed in XML (round-trip property).
8. FOR ALL strings, THE Feed_Renderer's XML text escaping SHALL produce text that a standard XML parser reads back as the input without its XML-invalid characters.
9. FOR ALL lists of Output_Items, the ETag of the rendered document SHALL be equal for equal input and SHALL differ WHEN any item title, link or publication time differs.

### Requirement 9: Regenerate the token

**User Story:** As an Owner, I want to replace the public link, so that I can stop people who have the old link.

#### Acceptance Criteria

1. WHEN the Owner regenerates the token of a Custom_Feed, THE Custom_Feed_Service SHALL store a new Feed_Token that differs from the old one and SHALL update the change time.
2. WHEN the token is regenerated, THE Public_Feed_Service SHALL answer requests for the old Public_Feed_URLs with 404 immediately, including while cached items for the old token exist.
3. WHEN the token is regenerated, THE Custom_Feed_Service SHALL keep the name, sources and Custom_Rules unchanged.
4. THE Builder SHALL ask the Owner for confirmation and SHALL say that the old links stop working before it regenerates a token.
5. FOR ALL generated tokens, the token SHALL be 32 base64url characters that decode to 24 bytes.

### Requirement 10: Access control and privacy

**User Story:** As a Visitor, I want only me to be able to see and change my feeds' setup, so that my sources and rules stay private.

#### Acceptance Criteria

1. THE Custom_Feed_Service SHALL identify the Owner from the visitor cookie for every configuration endpoint under `/api/me/custom-feeds`, and read endpoints SHALL NOT create a Visitor.
2. IF the request has no known Visitor, THEN THE Custom_Feed_Service SHALL return an empty list for list endpoints and 404 for endpoints that address one Custom_Feed.
3. IF the addressed Custom_Feed does not exist or belongs to another Visitor, THEN THE Custom_Feed_Service SHALL return the same 404 response in both cases.
4. THE Public_Feed_Service SHALL expose only the Output_Items (Requirement 8.6) of a Custom_Feed and no configuration.
5. THE Custom_Feed_Service SHALL return the Feed_Token and the Public_Feed_URLs only to the Owner.
6. THE Reader SHALL NOT write a full Feed_Token to any log line; a log line that needs to identify a Custom_Feed SHALL use the database id.
7. THE Custom_Feed_Service SHALL send `Cache-Control: no-store` on every configuration and Preview response.
8. THE Custom_Feed_Service SHALL limit Preview and paged reads to `rss.custom.preview-per-minute-per-visitor` (default 30) requests per Visitor per minute and SHALL reject further requests with 429.
9. THE Reader SHALL keep the main-feed queries (`MAIN_FEEDS`) unchanged, so that articles of visitor-only feeds stay out of main-feed Sections, Topic_Pages and Source_Pages (`feed-quality-filters` Requirement 6.1).
10. THE Reader SHALL load Custom_Rules and the source list of a Custom_Feed inside a transaction and use detached copies outside it, so that no lazy collection is read without a session (open-in-view is off).

### Requirement 11: Lifecycle and cleanup

**User Story:** As the site owner, I want unused data removed and used data kept, so that the database does not grow and readers do not lose a feed.

#### Acceptance Criteria

1. WHEN a Public_Feed_URL is fetched, THE Public_Feed_Service SHALL record the access time on the Custom_Feed, with at most one database write per Custom_Feed per hour.
2. THE Visitor_Cleanup SHALL delete a Visitor only WHEN the Visitor's last-seen time is older than the Activity_Window AND no Custom_Feed of that Visitor has an access time inside the Activity_Window.
3. WHEN the Visitor_Cleanup deletes a Visitor, THE Visitor_Cleanup SHALL also delete the Visitor's Custom_Feeds, their Custom_Feed_Sources and their Custom_Rules, including the element-collection rows of the rules.
4. THE Visitor_Cleanup SHALL treat a visitor-only `Feed` as orphaned only WHEN no `Subscription` and no Custom_Feed_Source refers to it.
5. WHEN the Admin deletes a main feed that a Custom_Feed_Source refers to, THE Feed_Service SHALL keep the feed as a visitor-only feed instead of deleting it, in the same way as for a `Subscription`.
6. WHEN a Custom_Feed or a Custom_Feed_Source is deleted, THE Reader SHALL leave a `Feed` that is no longer used to the next Visitor_Cleanup run.
7. WHEN the Visitor_Cleanup runs, THE Visitor_Cleanup SHALL log the number of deleted Visitors, Custom_Feeds and unused feeds.
8. FOR ALL combinations of Visitor last-seen time, Custom_Feed access times and cutoff, a Visitor SHALL be selected for deletion IF AND ONLY IF the last-seen time is before the cutoff and no access time is on or after the cutoff.

### Requirement 12: Custom_Feeds in the "My feeds" area

**User Story:** As a Visitor, I want to read my Custom_Feeds on the site, so that I can check the result without a feed reader.

#### Acceptance Criteria

1. WHEN the Visitor has Custom_Feeds, THE Reader SHALL show on the home page, in the Visitor's personal area, one section per Custom_Feed with up to 8 Output_Items, built with the same Custom_Feed_Filter, order and limits as the public output.
2. THE Reader SHALL link each such section to a page `/my/custom/{id}` that lists the Output_Items newest first, 24 per page, with "Load more" and with Requirement 6 paging.
3. IF a Custom_Feed has no sources or no Output_Items, THEN THE Reader SHALL show its section with a short hint instead of articles.
4. THE Reader SHALL keep the Custom_Feed sections and pages private: they are covered by `Disallow: /my/` in `robots.txt` and are not listed in `sitemap.xml`.
5. THE Reader SHALL leave the `/api/me/feeds`, `/api/me/sections` and `/api/me/articles` results unchanged: no duplicate removal, no per-source cap, no Custom_Rules.
6. THE Reader SHALL keep `VisitorPrivacyRepositoryTest` and `VisitorPrivacyAndDefaultsTest` valid without changes to their assertions.

### Requirement 13: The Builder

**User Story:** As a Visitor, I want a simple builder, so that I can set up a feed and copy its link without help.

#### Acceptance Criteria

1. THE Reader SHALL provide a "Custom feeds" panel in the header next to "My feeds" that lists the Visitor's Custom_Feeds and lets the Visitor create, rename and delete one, asking for confirmation before a delete.
2. WHEN the Visitor selects a Custom_Feed, THE Builder SHALL show these groups in this order: Sources, Filters, Preview, Share.
3. THE Builder SHALL show Sources with the URL field, "Find feeds" and "Add" actions, and a table of the sources with status (Active or Error) and a remove action.
4. THE Builder SHALL show Filters with the "Hide posts with" checkboxes (require image, description, date, secure link), the Whitelist and Blacklist chip inputs with independent "Apply to" groups, and the "Clean title" group, using the same form component as the admin "Manage feeds" rules form.
5. THE Builder SHALL NOT show "Hide duplicate descriptions" for a Custom_Feed.
6. WHEN the Visitor changes the draft rules or the sources, THE Builder SHALL request a Preview after 500 ms without further changes and SHALL show up to 20 Output_Items, a loading state, an empty state and an error state.
7. THE Builder SHALL save Custom_Rules only WHEN the Visitor presses "Save filters", and SHALL show the server validation message WHEN saving fails.
8. THE Builder SHALL show Share with the RSS, Atom and JSON Feed URLs, a "Copy" button for each, a confirmation text after a copy, and a "Regenerate link" action (Requirement 9.4).
9. THE Reader SHALL generalize the existing `FeedRulesForm` in `FeedManager.jsx` into a shared component that takes load and save functions and a list of hidden options, and the admin "Manage feeds" form SHALL look and behave as before.
10. THE Builder SHALL label every input and button and SHALL show errors in an element with `role="alert"`.

### Requirement 14: Compatibility, configuration and performance

**User Story:** As the site owner, I want the feature to fit the current deployment and stay fast, so that nothing existing breaks.

#### Acceptance Criteria

1. THE Reader SHALL document in `application.properties`, with a default and a comment, each new property: `rss.custom.max-feeds-per-visitor` (10), `rss.custom.max-sources-per-feed` (20, the default of `rss.combine.max-feeds`), `rss.custom.max-sources-per-visitor` (50), `rss.custom.feed-items` (50), `rss.custom.max-per-source` (10), `rss.custom.max-scan-rows` (2000), `rss.custom.cache-seconds` (60), `rss.custom.public.max-age-seconds` (300), `rss.custom.public.requests-per-minute-per-ip` (120), `rss.custom.public.requests-per-minute-per-token` (240) and `rss.custom.preview-per-minute-per-visitor` (30).
2. IF a numeric new property is below 1, THEN THE Reader SHALL use its default value and log a warning at startup.
3. WHEN the Reader starts with a database created before this feature, THE Reader SHALL create the new tables, the Date_From_Feed column and the new article index through Hibernate `ddl-auto=update` and SHALL treat existing rows as unchanged.
4. THE Reader SHALL start and run with the root Dockerfile on Render without new external services or environment variables.
5. THE Reader SHALL keep the admin `PUT /api/feeds/{id}/rules` behaviour, messages and validation unchanged when the validation code is shared with Custom_Rules.
6. WHEN a public feed request is answered from cached Output_Items, THE Public_Feed_Service SHALL complete server-side processing in at most 100 ms at the 95th percentile.
7. WHEN a public feed request is not served from cache, THE Public_Feed_Service SHALL complete server-side processing in at most 500 ms at the 95th percentile on a database with 5,000 stored articles and a Custom_Feed of 20 sources.
8. WHEN the Builder requests a Preview on the same dataset, THE Custom_Feed_Service SHALL answer within 1 second at the 95th percentile.
9. THE Reader SHALL NOT rewrite article descriptions or links with regular expressions.

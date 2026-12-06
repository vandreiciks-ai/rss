# Requirements Document

## Introduction

This feature makes the home page, topic pages and source pages of the RSS reader cleaner, inspired by the filters at https://rss.app/feed-filters. Requirements are listed in priority order:

1. Cross-source duplicate removal in section and topic pages.
2. Tracking-parameter cleanup of article links.
3. A per-source card limit in home sections.
4. Per-feed rules applied when articles are stored: a "Hide posts with" group (require image, require description, require date, require secure link, hide duplicate descriptions), a Whitelist (include keywords) and a Blacklist (exclude keywords), each with an "Apply To" choice of fields (title, description, link, image URL), and a "Clean title" group (auto-clean source name, cleanup patterns). The "Manage feeds" form follows the layout of the rss.app Global Filter panel and the Whitelist and Blacklist panels.
5. Keyword topics built from articles of other topics.

Today, duplicates are removed only within one feed (`Article.uid` per `feedId`). Main feeds are defined in `DefaultFeeds.java` and synced to the database by `RefreshScheduler.seed()`. Hibernate `ddl-auto=update` creates new columns. Visitor feeds (`Subscription`, `/api/me`) stay private. Regions and the 70/30 home mix keep working unchanged. Article retention is 7 days (`rss.retention-days`).

Out of scope: full regex rewriting of descriptions or links, and sharing or forwarding articles to external services such as Slack.

The "Product Direction" section after the Glossary describes how these requirements fit into the longer-term plan for the Reader.

## Glossary

- **Reader**: The RSS reader application (Spring Boot backend and React frontend).
- **Article_Service**: The backend service that builds home sections, topic pages and source pages (`ArticleService`).
- **Feed_Service**: The backend service that fetches feeds and stores articles (`FeedService`).
- **Refresh_Scheduler**: The backend component that seeds default feeds at startup and refreshes feeds periodically (`RefreshScheduler`).
- **Section**: A home page block showing the newest articles of one topic.
- **Topic_Page**: A page listing articles of one topic, newest first, paged.
- **Source_Page**: A page listing articles of one source name across all topics, newest first, paged.
- **Source**: A feed's display name (`Article.sourceName`), for example "BBC News".
- **Title_Key**: A normalized form of an article title used to compare titles: lower-cased, punctuation removed, whitespace collapsed, reduced to its main words (stop words and words shorter than 3 characters removed).
- **Near_Duplicate**: Two articles whose Title_Keys have a word-set similarity (Jaccard index) of at least the Duplicate_Threshold.
- **Duplicate_Threshold**: The configured minimum word-set similarity for Near_Duplicates. Default 0.8.
- **Tracking_Parameter**: A URL query parameter whose name starts with `utm_`, or equals `at_medium`, `at_campaign`, `fbclid` or `gclid` (case-insensitive).
- **Max_Per_Source**: The configured maximum number of cards from one Source in one Section. Default 2.
- **Feed_Rules**: The set of per-feed settings: require image, require description, require date, require secure link, hide duplicate descriptions, include keywords (Whitelist) with its Keyword_Fields, exclude keywords (Blacklist) with its Keyword_Fields, auto-clean source name, title cleanup patterns. All settings default to off or empty, except Keyword_Fields, which default to Title and Description.
- **Whitelist**: The name shown in the "Manage feeds" form for the include Keywords of a feed. Only entries that match at least one Whitelist Keyword are stored.
- **Blacklist**: The name shown in the "Manage feeds" form for the exclude Keywords of a feed. Entries that match at least one Blacklist Keyword are skipped.
- **Keyword_Fields**: The "Apply To" set of entry fields against which one keyword list is matched. Allowed members: Title, Description (the entry summary), Link (the original entry link) and Image_URL (the original entry image URL). Each of Whitelist and Blacklist has its own Keyword_Fields. Default: Title and Description.
- **Image_URL**: The image URL of a feed entry as received, before any validation or cleanup.
- **Hide_Posts_Group**: The group of checkboxes in the "Manage feeds" form for the Feed_Rules that skip entries: require image, require description, require date, require secure link, hide duplicate descriptions.
- **Clean_Title_Group**: The group of controls in the "Manage feeds" form for title cleanup: the auto-clean source name toggle and the Cleanup_Pattern list.
- **Normalized_Description**: An article summary lower-cased, with whitespace collapsed to single spaces and trimmed.
- **Title_Separator**: One of the plain-text strings " - ", " | ", " : ", " – " (en dash) and " — " (em dash).
- **Published_Date**: The publication date given by the feed entry itself, not a date assigned by the Reader at fetch time.
- **Secure_Link**: An entry link whose scheme is `https`.
- **Rule_Owner**: The party that sets Feed_Rules for a feed: the admin for main feeds, and a visitor for a feed in the visitor's own subscriptions (later phase).
- **Admin**: A user allowed to use "Manage feeds" (localhost or valid `X-Admin-Token`).
- **Visitor**: An anonymous user identified by a visitor id, with private subscriptions.
- **Keyword**: A case-insensitive plain-text word or phrase. In Feed_Rules, Keywords are matched as substrings of the entry fields selected in Keyword_Fields. In Keyword_Topics, Keywords are matched as substrings of the article title and summary.
- **Cleanup_Pattern**: A plain-text string (for example " - BBC News" or "Lenta.ru : ") removed from an article title. Cleanup_Pattern is not a regular expression.
- **Keyword_Topic**: A topic with no feeds of its own, defined by a list of source topics and a list of Keywords. Its articles are the articles of the source topics that match at least one Keyword.
- **Source_Topic**: A topic whose articles are searched by a Keyword_Topic.

## Product Direction

This section is context only. It contains no acceptance criteria. The direction is based on the four pillars of the rss.app feature overview. Requirements 1-6 below, and their priority order, are unchanged.

### Scope of this spec

This spec covers pillar 2 (Feed Intelligence and Curation) and one slice of pillar 1 (Feed Generation):

- Requirement 1, duplicate removal (pillar 2, smart filtering).
- Requirement 2, link cleanup (pillar 2, formatting).
- Requirement 3, per-source limit (pillar 2, post limits).
- Requirement 4, per-feed rules (pillar 2, smart filtering and formatting): a "Hide posts with" group (require image, description, date, secure link, hide duplicate descriptions), a Whitelist and a Blacklist of keyword chips with an "Apply To" choice of fields (title, description, link, image URL), and a "Clean title" group (auto-clean source name, cleanup patterns), modelled on the rss.app Global Filter panel. Cross-source duplicate and similar titles stay in Requirement 1 as a read-time rule, not a per-feed checkbox.
- Requirement 5, keyword topics (pillar 1, the topic and keyword monitoring idea).
- Requirement 6 keeps the existing site, data and deployment working.

### The four pillars

- Pillar 1, Feed Generation (input): URL and social-to-RSS, visual feed builder, keyword and topic monitoring, email-to-RSS. This spec touches only keyword and topic monitoring.
- Pillar 2, Feed Intelligence and Curation (processing): bundling of feeds, smart filtering (keywords, duplicates, hide older content), manual curation, translation and formatting. This spec covers the filtering and formatting parts.
- Pillar 3, Embeddable Widgets (display): layouts such as news wall, carousel, ticker, list, image board and magazine, mobile-responsive, CMS-compatible. Not covered.
- Pillar 4, Automation, Bots and API (distribution): messaging bots, email digests, webhooks, REST API, JSON/CSV/OPML export, Zapier/Make/n8n/IFTTT. Not covered.

### Later directions (out of scope, not to be built now)

The items below are candidates for separate specs, in a suggested order. Nothing in this list is part of this spec.

1. Visitor-set rules for private feeds. Already prepared by the reusable Feed_Rules structure (Requirement 4, criterion 20).
2. "Hide older content": a per-feed max-age rule.
3. OPML import/export and JSON export of topics.
4. Bundled or merged feeds published as outgoing RSS per topic.
5. Manual curation: pinned or hand-picked articles.
6. A simple embeddable widget (list or ticker) for a topic.
7. Translation of titles.
8. Email digest.
9. Free mini-tools for SEO: RSS finder, validator and viewer.
10. Visual feed builder and social-to-RSS, as long-term items.

### Boundaries that still apply

- The Out of scope list in the Introduction still applies to this spec: no regex rewriting of descriptions or links, and no sharing or forwarding to Slack or other messengers.
- Messaging bots and automation integrations from pillar 4 are noted only as a long-term direction owned by a future spec. They need a separate decision before any work starts.

### Product takeaways

- Lower the no-code bottleneck: filters and topics should be set up in the admin screen without code changes.
- Free mini-tools for SEO (RSS viewer, finder, validator) are a possible way to attract readers.
- Position by use case: brand monitoring, competitor tracking, market alerts.

### Target audience assumption

The current audience is general readers of regional news plus the site admin. The audience of any future pillar (for example site owners embedding widgets, or users of bots and APIs) is to be confirmed by the user before that pillar is specified.

## Requirements

### Requirement 1: Cross-source duplicate removal

**User Story:** As a reader, I want the same story from different outlets to appear once on a page, so that sections and topic pages show more distinct news.

#### Acceptance Criteria

1. WHEN Article_Service builds a Section, THE Article_Service SHALL omit an article that is a Near_Duplicate of an article already included earlier in the same Section.
2. WHEN Article_Service builds a Topic_Page, THE Article_Service SHALL omit an article that is a Near_Duplicate of an article already included earlier in the same page or in any earlier page of the same topic.
3. WHEN Article_Service finds Near_Duplicates, THE Article_Service SHALL keep the article that comes first in the page ordering and omit the later ones.
4. THE Article_Service SHALL compute each Title_Key by lower-casing the title, replacing punctuation with spaces, collapsing whitespace, and removing stop words and words shorter than 3 characters.
5. THE Article_Service SHALL treat two titles as Near_Duplicates WHEN the Jaccard similarity of their Title_Key word sets is at least the Duplicate_Threshold.
6. THE Reader SHALL read the Duplicate_Threshold from a configuration property with a default of 0.8.
7. IF a Title_Key contains fewer than 3 words, THEN THE Article_Service SHALL treat two articles as Near_Duplicates only WHEN their Title_Keys are identical.
8. WHEN Article_Service builds a Section or Topic_Page for a region, THE Article_Service SHALL compare titles only among articles of that Section or topic.
9. WHEN Article_Service builds a Topic_Page with page size N, THE Article_Service SHALL return up to N articles after duplicate removal, fetching further articles as needed, and SHALL return fewer than N only WHEN no more articles exist.
10. WHEN Article_Service builds a Source_Page, THE Article_Service SHALL apply the same Near_Duplicate removal across articles of that Source.
11. THE Article_Service SHALL apply duplicate removal to main-feed Sections, Topic_Pages and Source_Pages, and SHALL leave the private `/api/me` article lists of a Visitor unchanged.
12. FOR ALL lists of articles, applying duplicate removal to an already de-duplicated list SHALL return the same list (idempotence).
13. FOR ALL lists of articles, the result of duplicate removal SHALL contain no two articles that are Near_Duplicates, and SHALL preserve the relative order of the kept articles.

### Requirement 2: Tracking-parameter cleanup of article links

**User Story:** As a reader, I want article links without tracking parameters, so that links are shorter, cleaner and respect my privacy.

#### Acceptance Criteria

1. WHEN Feed_Service converts a feed entry into an Article, THE Feed_Service SHALL remove every Tracking_Parameter from the query string of the article link before the article is saved.
2. THE Feed_Service SHALL preserve all other query parameters, their values, their order, the URL scheme, host, path and fragment of the link.
3. WHEN removing Tracking_Parameters leaves the query string empty, THE Feed_Service SHALL remove the `?` separator from the link.
4. THE Feed_Service SHALL match Tracking_Parameter names case-insensitively.
5. IF a link cannot be parsed as a URL, THEN THE Feed_Service SHALL keep the original link unchanged.
6. THE Feed_Service SHALL compute `Article.uid` from the entry guid, or from the original, uncleaned link WHEN the entry has no guid, so that existing stored articles are not stored again after the cleanup is deployed.
7. THE Feed_Service SHALL store the cleaned link in `Article.link` and in the `Article.sourceDomain` calculation.
8. FOR ALL links, cleaning an already cleaned link SHALL return the same link (idempotence).
9. FOR ALL links without Tracking_Parameters, cleaning SHALL return the link unchanged.

### Requirement 3: Maximum cards per source in a home section

**User Story:** As a reader, I want no single outlet to fill a whole home section, so that each section shows a variety of sources.

#### Acceptance Criteria

1. WHEN Article_Service builds a Section, THE Article_Service SHALL include at most Max_Per_Source articles from each Source.
2. THE Reader SHALL read Max_Per_Source from a configuration property with a default of 2.
3. WHEN an article is excluded by the Max_Per_Source limit, THE Article_Service SHALL fill the freed slot with the next-ranked article from another Source that has not reached its limit.
4. THE Article_Service SHALL apply the Max_Per_Source limit after duplicate removal from Requirement 1, so that omitted duplicates do not count towards a Source's limit.
5. THE Article_Service SHALL keep the existing Section ranking (articles with an image first, then newest first) when selecting which articles are included.
6. IF a Section has fewer eligible articles than the requested limit because of the Max_Per_Source limit, THEN THE Article_Service SHALL return all eligible articles available and SHALL NOT exceed Max_Per_Source for any Source to fill the Section.
7. IF Max_Per_Source is configured below 1, THEN THE Reader SHALL use the default value 2 and log a warning at startup.
8. THE Article_Service SHALL NOT apply the Max_Per_Source limit to Topic_Pages and Source_Pages.
9. WHEN Article_Service builds Sections for a region, THE Article_Service SHALL keep the region ordering (country sections first) and the 70/30 home mix in `frontend/src/layout.js` unchanged.

### Requirement 4: Per-feed rules applied when articles are stored

**User Story:** As an admin, I want to set filtering and title-cleanup rules for each main feed, so that low-quality or off-topic items never reach the pages.

#### Acceptance Criteria

1. THE Reader SHALL store Feed_Rules per feed, as new columns on the feed table created by Hibernate `ddl-auto=update`, with defaults that apply no filtering and no cleanup.
2. WHERE the Admin enables "require image" on a feed, THE Feed_Service SHALL skip entries of that feed that have no valid http or https image URL.
3. WHERE the Admin sets include Keywords on a feed, THE Feed_Service SHALL store only entries whose title or summary contains at least one include Keyword.
4. WHERE the Admin sets exclude Keywords on a feed, THE Feed_Service SHALL skip entries whose title or summary contains at least one exclude Keyword.
5. IF an entry matches both an include Keyword and an exclude Keyword, THEN THE Feed_Service SHALL skip the entry.
6. WHERE the Admin sets Cleanup_Patterns on a feed, THE Feed_Service SHALL remove each occurrence of each Cleanup_Pattern from the entry title, trim the result, and store the cleaned title.
7. IF removing Cleanup_Patterns leaves a title that is blank, THEN THE Feed_Service SHALL skip the entry.
8. THE Feed_Service SHALL match include Keywords, exclude Keywords and Cleanup_Patterns as plain text, case-insensitively, without interpreting regular expressions.
9. THE Feed_Service SHALL evaluate include and exclude Keywords against the title before Cleanup_Patterns are applied and against the summary as received.
10. THE Feed_Service SHALL leave entry descriptions and links unchanged by Feed_Rules, apart from the link cleanup in Requirement 2.
11. THE Feed_Service SHALL apply Feed_Rules to newly fetched entries only, and SHALL leave articles already stored unchanged.
12. WHEN the Admin saves changed Feed_Rules, THE Reader SHALL apply them from the next refresh of that feed.
13. THE Reader SHALL provide a form for Feed_Rules in the "Manage feeds" screen, and an Admin-only API to read and update Feed_Rules of a main feed.
14. IF a non-Admin requests a change to Feed_Rules of a main feed, THEN THE Reader SHALL reject the request with the same response as other Admin-only feed changes.
15. IF a Keyword or Cleanup_Pattern is blank, THEN THE Reader SHALL ignore it and not store it.
16. IF the Admin submits more than 50 Keywords or Cleanup_Patterns for one rule list, or one entry longer than 100 characters, THEN THE Reader SHALL reject the request with a validation error message.
17. WHEN Refresh_Scheduler runs `seed()`, THE Refresh_Scheduler SHALL leave Feed_Rules set by the Admin unchanged.
18. WHERE a Seed in `DefaultFeeds.java` defines initial Feed_Rules, THE Refresh_Scheduler SHALL apply them to a newly created feed only.
19. WHERE a Visitor feed is also a main feed, THE Feed_Service SHALL apply the Feed_Rules of that feed to all its subscribers, because articles are stored once per feed.
20. THE Reader SHALL define Feed_Rules as a reusable structure so that a later phase can let a Visitor set rules for the Visitor's own private feeds without a change to the stored format.
21. FOR ALL Feed_Rules and entries, applying Feed_Rules to an entry whose title was already cleaned SHALL produce the same title (idempotence of title cleanup).
22. FOR ALL Feed_Rules, storing Feed_Rules and reading them back SHALL return an equivalent set of Feed_Rules (round-trip property).
23. WHERE the Admin enables "require description" on a feed, THE Feed_Service SHALL skip entries of that feed whose summary is missing or is blank after trimming.
24. WHERE the Admin enables "require date" on a feed, THE Feed_Service SHALL skip entries of that feed that have no Published_Date. Without this rule, the existing behaviour for entries with a missing date stays unchanged.
25. WHERE the Admin enables "require secure link" on a feed, THE Feed_Service SHALL skip entries of that feed whose original link is not a Secure_Link.
26. WHERE the Admin enables "hide duplicate descriptions" on a feed, THE Feed_Service SHALL skip an entry whose Normalized_Description is non-blank and equals the Normalized_Description of an article already stored for the same feed within the retention period. This rule compares for exact equality and does not use similarity.
27. WHERE the Admin enables "auto-clean source name" on a feed, THE Feed_Service SHALL remove the display name of that feed (Source) from the entry title WHEN the Source appears as the leading or trailing segment of the title, separated from the rest of the title by a Title_Separator, matching as plain text, case-insensitively and without regular expressions.
28. IF auto-clean source name leaves a blank title, THEN THE Feed_Service SHALL skip the entry.
29. WHERE both auto-clean source name and Cleanup_Patterns are set on a feed, THE Feed_Service SHALL apply the Cleanup_Patterns as described in criterion 6 in addition to auto-clean source name, and SHALL trim the final title.
30. THE Feed_Service SHALL evaluate require description, require date, require secure link and hide duplicate descriptions against the entry as received (original summary, Published_Date and original link, before link cleanup from Requirement 2 and before title cleanup), consistent with criterion 9.
31. THE Feed_Service SHALL store the new Feed_Rules in the same structure, with the same defaults (off), the same Admin-only form and API, the same validation, the same new-entries-only behaviour and the same reuse for a later Visitor phase as defined in criteria 1 and 11 to 20.
32. THE Reader SHALL present the "Manage feeds" Feed_Rules form with a "Hide posts with" checkbox group (require image, require description, require date, require secure link, hide duplicate descriptions) and a "Clean title" group (auto-clean source name toggle and the Cleanup_Pattern list), following the layout of the rss.app Global Filter panel.
33. THE Reader SHALL keep cross-source duplicate and similar title removal in Requirement 1 as a read-time rule, and SHALL NOT offer it as a per-feed checkbox in Feed_Rules.
34. FOR ALL titles and Sources, applying auto-clean source name to an already cleaned title SHALL produce the same title (idempotence).
35. THE Reader SHALL show the include Keywords of a feed in the "Manage feeds" form as the "Whitelist" and the exclude Keywords as the "Blacklist".
36. THE Reader SHALL let the Admin enter Whitelist and Blacklist Keywords as chips, adding a chip WHEN the Admin confirms an entry and removing a chip WHEN the Admin activates the chip's remove control.
37. THE Reader SHALL present an "Apply To" checkbox group with the options Title, Description, Link and Image URL for the Whitelist and, independently, for the Blacklist.
38. THE Reader SHALL store the Keyword_Fields of the Whitelist and the Keyword_Fields of the Blacklist as part of Feed_Rules, in the same structure, with the same Admin-only form and API as defined in criteria 1 and 13.
39. THE Reader SHALL default the Keyword_Fields of the Whitelist and of the Blacklist to Title and Description, including for feed rows that exist before this change, so that criteria 3, 4 and 9 behave as before.
40. WHERE the Admin selects Keyword_Fields for the Whitelist, THE Feed_Service SHALL match the include Keywords only against the selected fields of the entry.
41. WHERE the Admin selects Keyword_Fields for the Blacklist, THE Feed_Service SHALL match the exclude Keywords only against the selected fields of the entry.
42. THE Feed_Service SHALL evaluate Keyword_Fields against the entry as received: the original title before title cleanup, the summary as received, the original link before link cleanup from Requirement 2, and the Image_URL as received.
43. THE Feed_Service SHALL match Keywords against Keyword_Fields as case-insensitive plain-text substrings, without interpreting regular expressions.
44. IF a Whitelist or Blacklist has at least one Keyword and no Keyword_Field selected, THEN THE Reader SHALL reject the request with a validation error message naming the list.
45. WHEN a Keyword list has no Keywords, THE Reader SHALL accept an empty Keyword_Fields selection for that list and SHALL apply no filtering for that list.
46. THE Feed_Service SHALL leave the stored article link and image unchanged WHEN a Keyword is matched against Link or Image_URL.
47. THE Feed_Service SHALL apply Keyword_Fields to newly fetched entries only, and SHALL leave articles already stored unchanged, as defined in criteria 11 and 12.
48. THE Reader SHALL define Keyword_Fields in the reusable Feed_Rules structure so that a later phase can let a Visitor set them for the Visitor's own private feeds without a change to the stored format, as defined in criterion 20.
49. FOR ALL Feed_Rules, storing Keyword_Fields and reading them back SHALL return an equivalent selection for the Whitelist and for the Blacklist (round-trip property).

### Requirement 5: Keyword topics

**User Story:** As a reader, I want topics such as "Hockey" built from articles of other topics that match keywords, so that I can follow a subject without adding new feeds.

#### Acceptance Criteria

1. THE Reader SHALL support Keyword_Topics defined by a name, a list of Source_Topics, a list of Keywords, and an optional region.
2. THE Reader SHALL define Keyword_Topics in configuration code or data next to `DefaultFeeds.java`, and SHALL NOT require a feed row for a Keyword_Topic.
3. WHEN Article_Service builds a Topic_Page for a Keyword_Topic, THE Article_Service SHALL return articles of its Source_Topics whose title or summary contains at least one Keyword, newest first, paged.
4. WHEN Article_Service builds a Section for a Keyword_Topic, THE Article_Service SHALL apply the same ranking, duplicate removal and Max_Per_Source rules as for other Sections.
5. THE Article_Service SHALL include a Keyword_Topic in the topic list in the position defined by its definition, after the built-in topics it is not ordered before.
6. WHERE a Keyword_Topic has a region, THE Article_Service SHALL show the Keyword_Topic only to visitors of that region, using the same rule as regional topics.
7. THE Article_Service SHALL match Keywords as plain text, case-insensitively, without interpreting regular expressions.
8. THE Article_Service SHALL evaluate Keyword_Topics at read time, so that a change to Keywords applies to articles already stored.
9. IF a Keyword_Topic has no matching articles, THEN THE Article_Service SHALL omit its Section from the home page and return an empty Topic_Page.
10. IF a Keyword_Topic name equals the name of an existing feed topic, THEN THE Reader SHALL reject the definition at startup with an error message naming the topic.
11. IF a Keyword_Topic lists a Source_Topic that does not exist, THEN THE Reader SHALL log a warning naming the missing topic and continue with the remaining Source_Topics.
12. THE Reader SHALL include Keyword_Topics in the topic list returned to the frontend and in `sitemap.xml`, using the newest matching article date for the last-modified value.
13. THE Reader SHALL include a first Keyword_Topic "Hockey" in the Latvian region built from the topic "Latvija: Sports", with Latvian and English hockey Keywords.
14. FOR ALL Keyword_Topics, every article returned for the Keyword_Topic SHALL belong to one of its Source_Topics and SHALL contain at least one of its Keywords (invariant).

### Requirement 6: Compatibility and operations

**User Story:** As the site owner, I want the new filters to fit the current deployment and data, so that nothing existing breaks.

#### Acceptance Criteria

1. THE Reader SHALL keep Visitor feeds and the `/api/me` endpoints private, so that main-feed queries do not return Visitor-only feeds.
2. THE Reader SHALL keep region detection, `Regions.java`, `RegionService` and the 70/30 home mix in `frontend/src/layout.js` working as before.
3. WHEN the Reader starts with a database created before this feature, THE Reader SHALL add the new columns through Hibernate `ddl-auto=update` and treat existing rows as having default Feed_Rules.
4. THE Reader SHALL start and run with the root Dockerfile on Render without new external services or environment variables being required.
5. THE Reader SHALL document each new configuration property (Duplicate_Threshold, Max_Per_Source) with a default value in `application.properties`.
6. WHEN Article_Service builds a Section with the 7-day retention period in effect, THE Article_Service SHALL return the Section within a response time of no more than 2 times the baseline response time, where the baseline is measured before this feature on an equivalent 5,000-article dataset.
7. THE Reader SHALL NOT rewrite article descriptions or links with regular expressions, and SHALL NOT provide sharing or forwarding of articles to external services.

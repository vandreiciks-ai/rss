# Requirements Document

## Introduction

This feature is the first release of a public RSS-feed-generator site at rssfeedscreen.com, in the style of rss.app but limited to open RSS/Atom/JSON feeds (own wording and design, no copied text, icons or branding). A visitor pastes a website URL, a direct feed URL, a YouTube channel/playlist/handle URL, a subreddit reference, or a free-text keyword, and the site resolves it to a feed URL, fetches it with the existing safe fetcher, and shows a live preview with public RSS/Atom/JSON links. The existing news reader (home page, topics, sources, My feeds) keeps working, moved from "/" to "/reader".

This spec reuses existing building blocks: `FeedApiService` (`detect`), `FeedFetcher`/`UrlGuard` (safe fetch with SSRF protection), `FeedService.findOrCreateVisitorFeed` (shared, fetch-once `Feed` rows), `Subscription` (anonymous per-visitor follow), `TopicLinkService`/`PublicTopicController` (public `/f/{token}.xml|.atom|.json` links per topic), `FeedRulesForm` (the rules drawer), `ArticleCard`, and `RegionService`/`Regions` (default language/country for Google News). It adds no new storage beyond what "My feeds" already has: a generated or combined feed is stored as one or more `Subscription` rows under a topic, exactly like an entry a visitor adds today through "My feeds" — the new parts are the input resolver (classifying free-form input into a feed URL) and the landing/catalog/builder pages built on top of the existing APIs.

Out of scope for this spec (candidates for later specs): Instagram, TikTok, Facebook, LinkedIn, Threads, X (Twitter), Pinterest, Telegram; scraping of pages without a discoverable feed; email-to-RSS; user accounts/sign-in; paid plans; embeddable widgets; bots/automation integrations.

Update (November 2026): Reddit turned off its RSS feeds, so Subreddit and Reddit_User inputs are rejected with a clear message instead of being fetched, and Reddit is not shown in the Catalog or the landing page copy.

Update: keyword search (Google News) was removed from the first release; Keyword_Search inputs are rejected with a message asking for a website, feed URL or YouTube channel, and Requirement 2 is not shipped.

## Glossary

- **Reader**: The RSS reader application (Spring Boot backend and React frontend).
- **Site**: The whole rssfeedscreen.com deployment, including the Landing_Page, the Catalog and the existing Reader pages.
- **Landing_Page**: The page served at "/", containing the Hero, the Generator tab, the Builder tab, how-it-works, FAQ, the Catalog and the footer.
- **Hero**: The top section of the Landing_Page with the single input field and the "Create feed" button.
- **Generator**: The Landing_Page tab for turning one Input into one generated feed.
- **Builder**: The Landing_Page tab for combining several Inputs into one named feed with one public link.
- **Input**: The free-text or URL value a visitor types or pastes into the Hero or a Builder source row.
- **Input_Resolver**: The pure backend component that classifies an Input and produces a Resolved_Source or a list of Resolved_Source choices, without performing any network fetch itself.
- **Resolved_Source**: The outcome of resolving one Input: a Feed_URL plus the Input_Kind that produced it.
- **Input_Kind**: One of Direct_Feed_URL, Website_URL, YouTube_Channel, YouTube_Playlist, YouTube_Handle, Subreddit, Reddit_User, or Keyword_Search.
- **Feed_URL**: An http or https URL that the existing feed pipeline (`FeedApiService`, `FeedFetcher`, `UrlGuard`) can load as a feed.
- **Direct_Feed_URL**: An Input that is itself a Feed_URL (RSS, Atom or JSON Feed).
- **Website_URL**: An Input that is an http/https URL but not itself a feed; resolved through existing feed autodiscovery (`FeedService.detectFeeds` / `FeedApiService.detect`), which reads `<link rel="alternate" type="application/rss+xml|atom+xml|feed+json">` tags and, failing that, probes common feed paths. No other parsing of the page is performed.
- **YouTube_Channel**: An Input that is a YouTube URL containing `/channel/UC...`, resolved to `https://www.youtube.com/feeds/videos.xml?channel_id=...`.
- **YouTube_Playlist**: An Input that is a YouTube URL containing a `list=` query parameter, resolved to `https://www.youtube.com/feeds/videos.xml?playlist_id=...`.
- **YouTube_Handle**: An Input that is a YouTube URL containing `/@handle`, `/c/...` or `/user/...`, resolved as a Website_URL (feed autodiscovery on that page; YouTube channel pages expose an RSS alternate link).
- **Subreddit**: An Input naming a subreddit (`r/name`, `/r/name`, or a reddit.com URL ending in `/r/name` or `/r/name/`), resolved to `https://www.reddit.com/r/<name>/.rss`.
- **Reddit_User**: An Input naming a Reddit user (`u/name`, `/u/name`, or a reddit.com URL ending in `/user/name` or `/user/name/`), resolved to `https://www.reddit.com/user/<name>/.rss`.
- **Keyword_Search**: An Input that is not a URL and not a recognized Subreddit/Reddit_User form, resolved to a Google News search Feed_URL: `https://news.google.com/rss/search?q=<encoded>&hl=<lang>&gl=<country>&ceid=<country>:<lang>`.
- **Search_Region**: The `(country, lang)` pair used to build a Keyword_Search Feed_URL, chosen by the visitor from a selector or defaulted from `RegionService`/`Regions`.
- **Safe_Fetcher**: The existing `FeedFetcher` plus `UrlGuard`, used for every network fetch this feature performs (direct feed load, website autodiscovery, probing).
- **Generated_Feed**: A `Feed` row created or reused through `FeedService.findOrCreateVisitorFeed` from a Resolved_Source's Feed_URL, exactly like a feed added through My feeds today.
- **Visitor**: An anonymous user identified by the existing `rss_vid` cookie (`VisitorService`).
- **Result_Feed**: The outcome shown to the visitor after using the Generator: one Generated_Feed, under one Subscription, in its own Result_Topic.
- **Result_Topic**: The Subscription topic used for a Result_Feed, made unique per Visitor so its Public_Link contains only that Generated_Feed's articles (for example, the source title, de-duplicated against the Visitor's existing topics).
- **Combined_Feed**: The outcome of using the Builder: one named Subscription topic containing one Subscription per selected source, each with its own Feed_Rules, sharing one Public_Link.
- **Feed_Rules**: The existing per-feed rules structure (`FeedRules`, `FeedRulesForm`): Hide-posts-with group, Whitelist/Blacklist with Apply-To fields, Clean title group.
- **Public_Link**: The existing per-topic public feed document set at `/f/{token}.xml`, `/f/{token}.atom`, `/f/{token}.json` (`TopicLinkService`, `PublicTopicController`).
- **Catalog**: The Landing_Page section listing curated, verified-to-have-open-feeds sources, grouped by Category, with a search box.
- **Category**: One named grouping in the Catalog (for example News, Technology, Latvia/Russian-language news).
- **Catalog_Entry**: One curated source in the Catalog: a name, one or more Categories, a Feed_URL or an Input to resolve, and a site domain for its icon.
- **Reader_Area**: The existing topic/source/My-feeds reading experience, moved from "/" to "/reader"; its sub-paths `/topic/**`, `/source/**`, `/my/**` and its API keep their current paths.
- **Resolve_Limiter**: A per-IP rate limit on Input_Resolver and preview calls, reusing the existing `RateLimiter` component.

## Requirements

### Requirement 1: Input classification (pure logic)

**User Story:** As a visitor, I want to paste almost anything feed-like into one box, so that I don't have to know what a "feed URL" is.

#### Acceptance Criteria

1. WHEN the Input_Resolver classifies an Input that parses as an http or https URL whose path or query indicates a feed format recognizable by the existing feed parser, THE Input_Resolver SHALL classify it as a Direct_Feed_URL and SHALL return its trimmed form as the Feed_URL without a network fetch.
2. WHEN the Input_Resolver classifies an Input that is an http or https URL on a YouTube domain containing `/channel/` followed by a channel id, THE Input_Resolver SHALL classify it as a YouTube_Channel and SHALL return `https://www.youtube.com/feeds/videos.xml?channel_id=<id>` as the Feed_URL.
3. WHEN the Input_Resolver classifies an Input that is an http or https URL on a YouTube domain containing a `list` query parameter, THE Input_Resolver SHALL classify it as a YouTube_Playlist and SHALL return `https://www.youtube.com/feeds/videos.xml?playlist_id=<list>` as the Feed_URL.
4. WHEN the Input_Resolver classifies an Input that is an http or https URL on a YouTube domain containing `/@`, `/c/` or `/user/` and no `/channel/` or `list=`, THE Input_Resolver SHALL classify it as a YouTube_Handle and SHALL return the Input itself as the URL to run feed autodiscovery on.
5. WHEN the Input_Resolver classifies an Input matching `r/<name>`, `/r/<name>` or an http/https reddit.com URL whose path is `/r/<name>` or `/r/<name>/`, THE Input_Resolver SHALL classify it as a Subreddit and SHALL return `https://www.reddit.com/r/<name>/.rss` as the Feed_URL.
6. WHEN the Input_Resolver classifies an Input matching `u/<name>`, `/u/<name>`, or an http/https reddit.com URL whose path is `/user/<name>` or `/user/<name>/`, THE Input_Resolver SHALL classify it as a Reddit_User and SHALL return `https://www.reddit.com/user/<name>/.rss` as the Feed_URL.
7. WHEN the Input_Resolver classifies an Input that is an http or https URL not matched by criteria 1 through 6, THE Input_Resolver SHALL classify it as a Website_URL.
8. WHEN the Input_Resolver classifies an Input that does not parse as an http or https URL and does not match a Subreddit or Reddit_User pattern, THE Input_Resolver SHALL classify it as a Keyword_Search.
9. THE Input_Resolver SHALL match YouTube domains, Reddit domains, `/channel/`, `/@`, `/c/`, `/user/`, `r/`, `u/` and the `list` parameter name case-insensitively.
10. THE Input_Resolver SHALL trim leading and trailing whitespace from the Input before classification, and IF the trimmed Input is empty, THEN THE Input_Resolver SHALL reject it with a validation error.
11. IF the trimmed Input is longer than 500 characters, THEN THE Input_Resolver SHALL reject it with a validation error, without classifying it.
12. THE Input_Resolver SHALL percent-encode the subreddit name, the Reddit username, the YouTube channel id, the YouTube playlist id and the Keyword_Search query when building a Feed_URL, so that the result is a valid URL for any Input accepted by criteria 1 through 8.
13. FOR ALL Inputs accepted by the Input_Resolver, classifying the same Input twice SHALL produce the same Input_Kind and the same Feed_URL (determinism).
14. FOR ALL Inputs classified as YouTube_Channel, YouTube_Playlist, Subreddit, Reddit_User or Keyword_Search, the returned Feed_URL SHALL be a syntactically valid http or https URL whose host is `www.youtube.com`, `www.reddit.com` or `news.google.com` respectively.

### Requirement 2: Keyword search region selection

**User Story:** As a visitor searching by keyword, I want results in my language and country by default, so that I don't have to configure anything for the common case.

#### Acceptance Criteria

1. WHEN the Input_Resolver builds a Keyword_Search Feed_URL without an explicit Search_Region, THE Input_Resolver SHALL default the Search_Region's language and country from the same detection `RegionService`/`Regions` already use for the visitor's request.
2. WHERE the visitor selects a Search_Region in the Generator or Builder, THE Input_Resolver SHALL use the selected country and language instead of the default.
3. THE Input_Resolver SHALL build the Keyword_Search Feed_URL as `https://news.google.com/rss/search?q=<encoded query>&hl=<lang>&gl=<country>&ceid=<country>:<lang>`, with `<lang>` lower-case and `<country>` upper-case.
4. FOR ALL non-blank keyword queries and all supported Search_Regions, the Keyword_Search Feed_URL built by the Input_Resolver SHALL contain the exact query, country and language substituted into the template of criterion 3, with no other query parameter added or removed.

### Requirement 3: Resolving an Input into a feed (network)

**User Story:** As a visitor, I want my pasted input turned into a working feed, so that I can see articles without knowing the underlying feed URL.

#### Acceptance Criteria

1. WHEN a visitor submits an Input for resolution, THE Reader SHALL classify it with the Input_Resolver and THEN fetch or validate the resulting Feed_URL only through the Safe_Fetcher.
2. WHEN the Input is a Direct_Feed_URL, Subreddit, Reddit_User, YouTube_Channel, YouTube_Playlist or Keyword_Search, THE Reader SHALL load the Feed_URL with the Safe_Fetcher and treat a successful parse as the Resolved_Source.
3. WHEN the Input is a Website_URL or a YouTube_Handle, THE Reader SHALL call the existing feed detection (`FeedService.detectFeeds` / `FeedApiService.detect`) on the Input.
4. IF feed detection in criterion 3 finds exactly one feed, THEN THE Reader SHALL use it as the Resolved_Source without asking the visitor to choose.
5. IF feed detection in criterion 3 finds more than one feed, THEN THE Reader SHALL return the list of detected feeds to the frontend and SHALL let the visitor pick one before continuing.
6. IF feed detection in criterion 3 finds no feed, THEN THE Reader SHALL return a message stating that no feed was found on that site, and SHALL NOT attempt to scrape or parse the page's content beyond the existing autodiscovery.
7. IF loading or parsing a Feed_URL fails for any Input_Kind, THEN THE Reader SHALL return a descriptive error message naming the kind of problem (unreachable, not a feed, blocked address) without exposing internal exception details.
8. THE Safe_Fetcher SHALL reject any resolved Feed_URL whose scheme is not http or https, before any network connection is attempted.
9. THE Safe_Fetcher SHALL reject any resolved Feed_URL whose host resolves to a loopback, private, link-local, wildcard or multicast address, before any network connection is attempted.
10. THE Reader SHALL send a descriptive User-Agent header on every fetch performed by the Safe_Fetcher, including requests to `reddit.com` and `youtube.com`.
11. FOR ALL Resolved_Sources produced by the Input_Resolver for Input_Kinds other than Website_URL and YouTube_Handle, the Feed_URL SHALL be the same URL that the Safe_Fetcher is asked to load (no separate transformation between resolution and fetch).

### Requirement 4: Generator result (single source)

**User Story:** As a visitor, I want to see and use the feed I just created, so that I can confirm it works and get its public links.

#### Acceptance Criteria

1. WHEN the Generator successfully resolves an Input to one Resolved_Source, THE Reader SHALL create or reuse a Generated_Feed via `FeedService.findOrCreateVisitorFeed` with the Resolved_Source's Feed_URL.
2. WHEN a Generated_Feed is created for a Visitor who does not yet have a Subscription to that Feed, THE Reader SHALL create a Subscription for that Visitor under a Result_Topic that is unique among that Visitor's existing topics, derived from the source's title.
3. IF the Visitor already has a Subscription to the resulting Feed, THEN THE Reader SHALL reuse the existing Subscription and its topic rather than creating a duplicate.
4. WHEN the Result_Feed is shown, THE Reader SHALL display the source name, a live preview of its items using the existing article rendering (`ArticleCard`), and the Public_Link's RSS, Atom and JSON URLs with copy controls, all read through the existing My-feeds and topic-link APIs.
5. WHEN the Result_Feed is shown, THE Reader SHALL offer "Add filters" opening the existing Feed_Rules drawer (`FeedRulesForm`) for that Subscription's feed.
6. WHEN the Result_Feed is shown, THE Reader SHALL offer "Save to My feeds" that confirms the feed is already present in the Visitor's My feeds list (Requirement 4.2 already created the Subscription), without creating a second Subscription.
7. THE Reader SHALL make the Public_Link of a Result_Topic contain only the Result_Feed's own articles, by giving the Result_Feed a topic not shared with any other Subscription of that Visitor, unless the Visitor explicitly adds more sources to that topic through the Builder.
8. THE Reader SHALL show the Result_Feed on the Visitor's My feeds list and home sections using the existing `/api/me` endpoints, without a new endpoint.

### Requirement 5: Builder (combine sources into one feed)

**User Story:** As a visitor, I want to combine several sources under one name with one shareable link, so that my readers get everything in one place.

#### Acceptance Criteria

1. WHEN a visitor adds a source to the Builder, THE Reader SHALL resolve it with the same Input_Resolver and resolution flow as the Generator (Requirement 1 and Requirement 3).
2. WHEN the visitor names the Combined_Feed and confirms it with at least one resolved source, THE Reader SHALL create one Subscription per resolved source, all sharing one topic equal to the visitor-chosen name made unique among that Visitor's topics.
3. THE Reader SHALL let the visitor open the Feed_Rules drawer for each source of a Combined_Feed independently, using the same per-feed Feed_Rules mechanism as Requirement 4.5.
4. THE Reader SHALL expose one Public_Link for a Combined_Feed's topic, using the existing `TopicLinkService`/`PublicTopicController` mechanism unchanged.
5. WHEN the visitor adds a further source to an existing Combined_Feed, THE Reader SHALL create an additional Subscription under the same topic without changing the Public_Link's token.
6. WHEN the visitor removes a source from a Combined_Feed, THE Reader SHALL remove that Subscription and SHALL leave the remaining sources and the Public_Link unchanged.
7. THE Reader SHALL reuse `MyFeedsManager`'s existing list, rules and Public_Link UI for a Combined_Feed's topic rather than duplicating that UI.

### Requirement 6: Landing page

**User Story:** As a first-time visitor, I want to understand and use the feed generator from the home page, so that I don't need existing rss.app knowledge.

#### Acceptance Criteria

1. THE Landing_Page SHALL be served at "/" and SHALL present its own wording, icons and visual design, not copied from rss.app.
2. THE Hero SHALL contain one text input with placeholder guidance covering a website URL, a feed URL, a YouTube channel, a subreddit and a keyword, and one "Create feed" control.
3. THE Landing_Page SHALL present a "Generator" tab and a "Builder" tab as described in Requirement 4 and Requirement 5.
4. THE Landing_Page SHALL present a how-it-works section describing the resolve-preview-publish flow in plain language.
5. THE Landing_Page SHALL present a FAQ section.
6. THE Landing_Page SHALL present a footer containing the existing privacy note and the existing DB-IP attribution link unchanged.
7. THE Landing_Page SHALL render its layout without horizontal scrolling on viewport widths from 320 to 1920 pixels.
8. THE Landing_Page SHALL set the page title, a meta description, Open Graph tags, and a canonical link to `https://rssfeedscreen.com/`.
9. THE Landing_Page SHALL reach its largest contentful paint within a time budget consistent with the existing Reader pages, by not loading catalog icons or preview data before the visitor requests them.
10. THE Landing_Page SHALL provide text alternatives for icon-only controls and SHALL support keyboard operation of the Hero input, the tabs, the Catalog search box and every "Create feed" and "Copy" control.

### Requirement 7: Catalog

**User Story:** As a visitor without a specific source in mind, I want to browse known-good feeds by category, so that I can start from a working example.

#### Acceptance Criteria

1. THE Catalog SHALL present a list of Categories as a sidebar or equivalent control, including at least News, Business, Technology, Science, Sports, Entertainment, Music, Gaming, Finance, Health, Travel, Politics, Lifestyle, and the Reader's existing Latvia/Russian-language regional topics where they fit an existing Category.
2. THE Catalog SHALL present a search box that filters Catalog_Entries by name as the visitor types.
3. THE Catalog SHALL present each Catalog_Entry as a card showing its name, an icon (the site's favicon by the same mechanism `ArticleCard` uses, or a letter icon as fallback) and its Categories.
4. THE Catalog SHALL include helper Catalog_Entries for "YouTube channel", "Subreddit" and "Google News keyword" that open the Generator with the corresponding Input_Kind's guidance rather than a fixed Feed_URL.
5. WHEN a visitor selects a Catalog_Entry with a Feed_URL, THE Landing_Page SHALL pass that Feed_URL to the Generator as its Input and resolve it the same way as a pasted Input.
6. THE Reader SHALL store the Catalog as a static resource (JSON file or Java list) containing, for each source Catalog_Entry, its name, its Categories, its Feed_URL and its site domain.
7. THE Reader SHALL prefer reusing existing `DefaultFeeds` entries for a Catalog_Entry WHERE an equivalent main feed already exists, rather than duplicating the URL.
8. THE Catalog SHALL show only Catalog_Entries whose configured Feed_URL has been confirmed, as of the time it was added to the catalog resource, to load as a valid feed through the existing feed parser.

### Requirement 8: Reader area relocation and SEO housekeeping

**User Story:** As a returning reader, I want the existing news reader to keep working at a new address, so that the home path can become the generator's landing page.

#### Acceptance Criteria

1. THE Reader SHALL serve the existing home page (region-aware sections, topic follow/hide, My feeds panel) at "/reader" instead of "/".
2. THE Reader SHALL keep `/topic/**`, `/source/**` and `/my/**` resolving exactly as before this feature, unchanged in path shape.
3. THE Reader SHALL forward direct or reloaded browser requests to "/reader" and to its sub-paths to the single-page app, the same way `SpaController` forwards `/topic/**`, `/source/**` and `/my/**` today.
4. THE Reader SHALL update `sitemap.xml` to list "/", "/reader" and the existing topic and source page entries, and SHALL continue to omit private "/my/**" pages and article URLs.
5. THE Reader SHALL update `robots.txt` to keep its existing disallowed paths and SHALL NOT disallow "/", "/reader" or the Catalog.
6. THE Reader SHALL read the production base URL from `rss.site.base-url` (environment variable `RSS_SITE_BASE_URL`), and WHERE it is set to `https://rssfeedscreen.com`, THE Reader SHALL use that exact value in `sitemap.xml`, `robots.txt`, canonical links and Public_Link URLs.
7. THE Reader SHALL document the `RSS_SITE_BASE_URL` production value in the project's deployment documentation, without adding the value itself as a literal default in source code.
8. THE Reader SHALL keep every existing `/api/**` path unchanged in shape and behavior.

### Requirement 9: Abuse limits for the generator

**User Story:** As the site owner, I want generator usage bounded, so that one visitor or bot cannot overload the fetcher or the database.

#### Acceptance Criteria

1. THE Resolve_Limiter SHALL limit Input resolution and preview requests per client IP, reusing the existing `RateLimiter` component with its own configured limit and window.
2. IF a client IP exceeds the Resolve_Limiter's limit, THEN THE Reader SHALL reject further resolve or preview requests from that IP with an HTTP 429 response and a `Retry-After` header, before performing any fetch.
3. THE Reader SHALL cap the number of items shown in a Generator or Builder preview to the same bound already used for a topic's Public_Link (`rss.public.max-items`), or an equally small configured bound.
4. THE Reader SHALL validate that a submitted Input is no longer than 500 characters before classification, consistent with Requirement 1.11.
5. THE Reader SHALL count a Builder's added sources against the Visitor's existing `rss.visitor.max-feeds` limit and the existing `rss.visitor.adds-per-hour-per-ip` limit, reusing `MyFeedService.checkAddAllowed` without introducing a second limit for the same action.

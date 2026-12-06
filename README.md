# RSS Reader

A news reader laid out like the Firefox new tab topic sections (Music, World, Technology, ...),
plus a public feed API modelled on [docs.rssapi.net](https://docs.rssapi.net/). Everything runs in
this backend: no external service and no API key.

## Architecture

- Backend: Spring Boot 3.2 with Java 21, MySQL, deployed as `rss.war` on Tomcat 10
- Frontend: React 18 with Vite
- Feed parsing: built in (`com.rss.feed`), using the JDK XML parser and Jackson. No extra libraries.
  Supports RSS 0.9x/1.0/2.0, ATOM and JSON Feed, Media RSS images, enclosures and `<img>` in content.

## Run

```bash
cd backend
mvn spring-boot:run      # or deploy.bat for Tomcat
```

```bash
cd frontend
npm.cmd install
npm.cmd run dev          # http://localhost:3000, proxies /rss/api to :8080
```

MySQL database `rss_reader` is created automatically (override with `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`).

## Feed API (`/rss/api/v1`)

Disabled by default (`rss.public-api.enabled=false`). The endpoints return 404 unless it is set to `true`.

Same parameters and response shape as docs.rssapi.net, without the API key in the URL.
All endpoints accept GET query parameters or POST form parameters.

| Endpoint | Parameters | Result |
|----------|------------|--------|
| `/get` | `url` (required), `limit`, `search` (comma-separated), `sort` (`desc` default / `asc`) | `settings`, `info`, `entries` |
| `/validate` | `url` | `valid_feed`, `feed_type` (`rss`, `atom`, `json`) |
| `/feeds` | `url` of a website | `title`, `feeds`, `all_feeds` (from `<link rel="alternate">`, then common paths like `/feed`) |
| `/combine` | `url[]` (repeatable, max 20), `limit`, `search`, `sort` | `settings`, `info` (array), `entries` merged by date |

Success: `{"ok": true, "result": {...}}`. Error: `{"ok": false, "error": "Invalid Feed URL"}` with HTTP 400.

Examples:

```
GET /rss/api/v1/get?url=https://feeds.bbci.co.uk/news/world/rss.xml&limit=5
GET /rss/api/v1/get?url=https://feeds.bbci.co.uk/news/world/rss.xml&search=china,trade&sort=asc
GET /rss/api/v1/validate?url=https://www.nasa.gov/rss/dyn/breaking_news.rss
GET /rss/api/v1/feeds?url=https://www.theverge.com/
GET /rss/api/v1/combine?url[]=https://feeds.bbci.co.uk/news/world/rss.xml&url[]=https://www.theguardian.com/world/rss
```

Each entry has `title`, `link`, `description` (plain text), `content.text` / `content.html`, `guid`,
`image.url/width/height`, `additional_details` (categories, authors), `time` (RFC 822, UTC) and `timestamp` (Unix seconds).

Notes:
- On the external Tomcat, raw `[` `]` in a query string is rejected with HTTP 400 before reaching the app.
  Send `url%5B%5D=...` or repeat `url=...&url=...` instead, or add `relaxedQueryChars="[]"` to the
  `<Connector>` in Tomcat's `conf\server.xml`. (`mvn spring-boot:run` accepts raw `url[]`.)
- URLs pointing to localhost or private network addresses are refused, including via redirects.
- Some sites (e.g. nytimes.com) block non-browser clients and return HTTP 403.
- HTTPS uses Java's CA list plus the Windows certificate store, so it works behind antivirus/proxy
  software that re-signs HTTPS traffic.

## Reader API (`/rss/api`)

| Method | Path | Description |
|--------|------|-------------|
| GET | `/sections?limit=6` | One section per topic with its newest articles |
| GET | `/topics` | Topic names |
| GET | `/articles?topic=Music&limit=24` | Articles for a topic |
| GET | `/feeds` | Feeds the reader follows |
| POST | `/feeds` | Add a feed `{ "url", "topic", "title"? }` |
| GET | `/feeds/detect?url=...` | Detect feeds on a website (max 500 chars; limited per client IP, `rss.generate.resolves-per-hour-per-ip`, default 30 per hour, HTTP 429 beyond that; admin exempt) |
| PATCH | `/feeds/{id}` | Pause/resume `{ "enabled": false }` |
| DELETE | `/feeds/{id}` | Remove a feed and its articles |
| POST | `/feeds/{id}/refresh` | Refresh one feed now |
| POST | `/feeds/refresh` | Refresh all followed feeds now |

Feeds are refreshed every 15 minutes (`rss.refresh.interval-ms`); articles older than 30 days are deleted.
Only feeds that at least one visitor follows are fetched. Built-in feeds are not seeded
(`rss.seed-default-feeds=false`); set it to `true` to seed `DefaultFeeds` on start (they are still
only refreshed while someone follows them).

Reading is public. Every change to `/feeds` (POST, PATCH, DELETE, refresh) is **admin only**:
allowed from the server machine itself, or with header `X-Admin-Token: <RSS_ADMIN_TOKEN>`.
`GET /admin/status` returns `{ "admin": true|false }` so the UI can hide the admin buttons.
If the app runs behind a reverse proxy on the same machine, set `rss.admin.allow-localhost=false`
(every request would look local) and use the token.

## Visitor feeds (`/rss/api/me`, no login)

Any visitor can add their own feeds. The server sets an anonymous cookie `rss_vid` (random 256-bit
token, HttpOnly, SameSite=Lax, 1 year) and stores only its SHA-256 hash in `visitors`. Each feed URL
is stored and fetched once in `feeds`; `subscriptions` links visitors to feeds with their own name and topic.
Feeds added by visitors (`feeds.is_default = 0`) never appear in the public sections, topic or source
pages, or `/feeds`.

| Method | Path | Description |
|--------|------|-------------|
| GET | `/me/feeds` | The visitor's feeds |
| POST | `/me/feeds` | Follow a feed `{ "url", "topic"?, "title"? }` (creates the visitor on first use) |
| DELETE | `/me/feeds/{feedId}` | Stop following |
| GET | `/me/sections?limit=8` | One section per visitor topic |
| GET | `/me/articles?topic=&feedId=&page=0&limit=24` | Visitor's articles, newest first |

Free plan: up to 10 feeds per visitor (`rss.visitor.max-feeds`). Adding more returns 409 with
`code: "feed_limit"`; `GET /me/plan` returns `{ plan, maxFeeds, usedFeeds }`.
Limits (`application.properties`): `rss.visitor.max-feeds=10`, `rss.visitor.adds-per-hour-per-ip=10`.
A daily job deletes visitors not seen for `rss.visitor.inactive-days=180` days and visitor feeds nobody follows.
Feeds are tied to the browser: clearing cookies or using another device starts a new, empty visitor.

## Production on rssfeedscreen.com

- Set `RSS_SITE_BASE_URL=https://rssfeedscreen.com`. It is used for absolute URLs in `sitemap.xml`, `robots.txt`,
  the public feed links and the crawler User-Agent. Do not hardcode it in source. Empty = taken from each request.
- Leave `RSS_CONTEXT_PATH` empty so the site is served at the root (locally it defaults to `/rss`).
- Add `rssfeedscreen.com` as a custom domain in the Render service settings and point the domain's DNS at Render
  with the records Render shows. The HTTPS certificate is issued automatically. See `RENDER.md`.

Pages:
- `/` is the feed generator landing page (paste a website, feed URL or YouTube channel, get a feed).
- `/reader` is the news reader (topic sections, `/reader/topic/...`, `/reader/source/...`, `/reader/my/...`).
- Public feed links for a topic: `/f/{token}.xml` (RSS), `/f/{token}.atom` (Atom), `/f/{token}.json` (JSON Feed).

New properties (`application.properties`):
- `rss.generate.resolves-per-hour-per-ip` (default 30): limit of generator resolve/preview requests per IP per hour.
- `rss.generate.preview-items` (default 24): number of entries returned by the generator preview.

## Smoke test

With the backend running on port 8095 (`java -jar target\rss.war --server.port=8095`), run
`backend\apitest\run.bat`. Responses are written to `backend\apitest\out\`, HTTP codes to `status.txt`.

Visitor feeds and admin protection: run `backend\apitest\start-test-server.bat` (port 8095, separate
`rss_test` database), wait for it to start, then
`powershell -ExecutionPolicy Bypass -File backend\apitest\visitor-test.ps1`.
Results are written to `backend\apitest\visitor-test.txt`. Restart the test server before each run
(the add-feed rate limit is in memory).

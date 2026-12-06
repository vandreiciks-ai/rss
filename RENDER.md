# Deploying to Render (rssfeedscreen.com)

Two Render services in the **same region (Frankfurt)**, so they share a private network:

| Service | Type | Plan | Purpose |
|---|---|---|---|
| `rss-mysql` | Private service (Docker) + disk | Starter, 10 GB disk | MySQL 8, reachable only from your services |
| `rss-web` | Web service (Docker) | Starter ($7/month) | The site, from this repo's `Dockerfile` |

## 1. Put the project on GitHub

```powershell
cd C:\vlad\projects2025\rss
git init
git add .
git commit -m "RSS reader"
```

Create an empty **private** repository on github.com (no README), then:

```powershell
git branch -M main
git remote add origin https://github.com/<you>/rssfeedscreen.git
git push -u origin main
```

Check with `git status` that `backend/target` and `node_modules` were not committed (see `.gitignore`).

## 2. MySQL private service

Follow Render's guide <https://render.com/docs/deploy-mysql> (it uses their `render-examples/mysql` repo):

- Region: **Frankfurt**. Plan: Starter (upgrade if MySQL runs out of memory).
- Disk: mount path `/var/lib/mysql`, 10 GB.
- Environment:
  - `MYSQL_DATABASE` = `rss_reader`
  - `MYSQL_USER` = `rss`
  - `MYSQL_PASSWORD` = a long random value
  - `MYSQL_ROOT_PASSWORD` = another long random value

Note the service's **internal hostname** (shown on its page, e.g. `rss-mysql-abcd`).

## 3. Web service

New → Web Service → connect the GitHub repo.

- Runtime: **Docker** (uses `Dockerfile` at the repo root). Region: **Frankfurt**. Plan: Starter.
- Health check path: `/actuator/health`
- Environment variables:

| Key | Value |
|---|---|
| `DB_URL` | `jdbc:mysql://<mysql-internal-host>:3306/rss_reader?useUnicode=true&characterEncoding=UTF-8&allowPublicKeyRetrieval=true&useSSL=false` |
| `DB_USERNAME` | `rss` |
| `DB_PASSWORD` | the `MYSQL_PASSWORD` from step 2 |
| `RSS_ADMIN_TOKEN` | a long random value (below) |
| `RSS_SITE_BASE_URL` | `https://rssfeedscreen.com` |

Generate random values in PowerShell:

```powershell
$b = New-Object byte[] 32; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)
```

`useSSL=false` is acceptable because the database is only reachable on Render's private network.

The Docker image already sets: site at the root, real visitor IP from Render's proxy (`RSS_FORWARD_HEADERS=native`) and
admin only with the token (`RSS_ADMIN_ALLOW_LOCALHOST=false`).

On first start the app creates the tables, On first start the app creates the tables. Only feeds that visitors add are fetched.

## 4. Domain

Web service → Settings → Custom Domains → add `rssfeedscreen.com` and `www.rssfeedscreen.com`.
Add the DNS records Render shows at your domain registrar. Render issues the HTTPS certificate automatically.

## Production on rssfeedscreen.com

- `RSS_SITE_BASE_URL=https://rssfeedscreen.com` must be set (step 3). It drives the sitemap, robots.txt, public
  feed links and the crawler User-Agent; it is not hardcoded in source.
- `RSS_CONTEXT_PATH` stays empty (the Docker image does this), so the site is at the root.
- DNS: custom domain in Render settings (step 4); the HTTPS certificate is automatic.
- Pages: `/` generator landing page, `/reader` news reader, public feed links `/f/{token}.xml`, `.atom`, `.json`.
- New properties: `rss.generate.resolves-per-hour-per-ip` (default 30) and `rss.generate.preview-items` (default 24).

## 5. Check

- `https://rssfeedscreen.com/actuator/health` → `{"status":"UP"}`
- `https://rssfeedscreen.com/api/region` → your real country (if `country` is null and `ip` is a `10.x` address, the
  proxy IP is not being replaced; tell me)
- `https://rssfeedscreen.com/sitemap.xml` and `/robots.txt` use `https://rssfeedscreen.com`
- Footer → **Admin** → paste `RSS_ADMIN_TOKEN` → "Manage feeds" and "Refresh feeds" appear
- Submit `https://rssfeedscreen.com/sitemap.xml` in Google Search Console and Bing Webmaster Tools

## Keeping it up to date

- **Code:** push to `main`; Render rebuilds and redeploys.
- **Backups:** Render takes daily snapshots of the MySQL disk; for your own copy run `mysqldump` from a Render shell.

## Local development is unchanged

`deploy.bat` (Tomcat at `http://localhost:8080/rss/`) and `npm run dev` (`http://localhost:3000/rss/`) keep using `/rss/`.

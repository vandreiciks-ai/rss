# End-to-end test of visitor feeds against a test instance on :8095 (database rss_test).
$ErrorActionPreference = 'Stop'
$B = 'http://localhost:8095/rss/api'
$out = Join-Path $PSScriptRoot 'visitor-test.txt'
Set-Content $out '' -Encoding utf8
function Log($m) { Add-Content $out $m -Encoding utf8 }
function Call($method, $url, $body, $session, $headers) {
  $p2 = @{ Method = $method; Uri = $url; UseBasicParsing = $true; TimeoutSec = 60 }
  if ($session) { $p2.WebSession = $session }
  if ($headers) { $p2.Headers = $headers }
  if ($body) { $p2.Body = ($body | ConvertTo-Json); $p2.ContentType = 'application/json' }
  try {
    $r = Invoke-WebRequest @p2
    return @{ code = [int]$r.StatusCode; body = $r.Content; raw = $r }
  } catch {
    $code = if ($_.Exception.Response) { [int]$_.Exception.Response.StatusCode } else { -1 }
    return @{ code = $code; body = $_.ErrorDetails.Message }
  }
}
function Check($name, $cond, $detail) { Log ("{0} {1} {2}" -f ($(if ($cond) { 'PASS' } else { 'FAIL' })), $name, $detail) }

$admin = @{ 'X-Admin-Token' = 't3st-token' }
$anna = New-Object Microsoft.PowerShell.Commands.WebRequestSession
$ben = New-Object Microsoft.PowerShell.Commands.WebRequestSession
# (PowerShell variable names ignore case, so these must not clash with $verge / $bbcTech below)
$URL_VERGE = 'https://www.theverge.com/rss/index.xml'          # a main feed
$URL_BBCTECH = 'https://feeds.bbci.co.uk/news/technology/rss.xml' # not a main feed

# --- admin protection
$r = Call GET "$B/admin/status"; Check 'admin status without token is false' ($r.body -match '"admin":false') $r.body
$r = Call GET "$B/admin/status" $null $null $admin; Check 'admin status with token is true' ($r.body -match '"admin":true') $r.body
$r = Call POST "$B/feeds" @{ url = 'https://grist.org/feed/'; topic = 'X' }; Check 'non-admin cannot add main feed' ($r.code -eq 403) "$($r.code) $($r.body)"
$r = Call POST "$B/feeds/refresh"; Check 'non-admin cannot refresh all' ($r.code -eq 403) "$($r.code)"

# give two main feeds articles (admin refresh)
$feeds = (Call GET "$B/feeds").body | ConvertFrom-Json
$verge = $feeds | Where-Object { $_.url -eq $URL_VERGE }
$bbcWorld = $feeds | Where-Object { $_.url -eq 'https://feeds.bbci.co.uk/news/world/rss.xml' }
$r = Call POST "$B/feeds/$($verge.id)/refresh" $null $null $admin; Check 'admin can refresh one feed' ($r.code -eq 200) "$($r.code)"
Call POST "$B/feeds/$($bbcWorld.id)/refresh" $null $null $admin | Out-Null

# --- visitor without cookie
$r = Call GET "$B/me/feeds" $null $anna; Check 'new visitor has no feeds' ($r.body -eq '[]') $r.body
$r = Call GET "$B/me/sections" $null $anna; Check 'new visitor has no sections' ($r.body -eq '[]') $r.body

# --- Anna adds a private feed (creates visitor + cookie)
$r = Call POST "$B/me/feeds" @{ url = $URL_BBCTECH; title = 'BBC Tech'; topic = 'Gadgets' } $anna
$bbcTech = $r.body | ConvertFrom-Json
Check 'visitor adds private feed' ($r.code -eq 201) "$($r.code) feedId=$($bbcTech.feedId)"
$cookie = $r.raw.Headers['Set-Cookie']
Check 'cookie is HttpOnly + SameSite=Lax' ("$cookie" -match 'HttpOnly' -and "$cookie" -match 'SameSite=Lax') ("$cookie" -replace 'rss_vid=[^;]+', 'rss_vid=***')

$r = Call POST "$B/me/feeds" @{ url = $URL_BBCTECH } $anna; Check 'same feed twice is 409' ($r.code -eq 409) "$($r.code) $($r.body)"
$r = Call POST "$B/me/feeds" @{ url = $URL_VERGE } $anna
$mine = $r.body | ConvertFrom-Json
Check 'visitor follows a main feed (reused, not refetched)' ($r.code -eq 201 -and $mine.feedId -eq $verge.id) "$($r.code) feedId=$($mine.feedId) mainId=$($verge.id) topic=$($mine.topic)"

$r = Call GET "$B/me/feeds" $null $anna; $list = $r.body | ConvertFrom-Json
Check 'visitor lists 2 feeds' (@($list).Count -eq 2) "$(@($list).Count): $(($list | ForEach-Object { "$($_.title)/$($_.topic)" }) -join ', ')"

$r = Call GET "$B/me/sections" $null $anna; $secs = $r.body | ConvertFrom-Json
Check 'visitor sections are Gadgets + My feeds' ((($secs | ForEach-Object topic) -join ',') -eq 'Gadgets,My feeds') "$(($secs | ForEach-Object { "$($_.topic):$(@($_.articles).Count)" }) -join ', ')"
$g = $secs | Where-Object topic -eq 'Gadgets'
Check 'personal source name used' (@($g.articles).Count -gt 0 -and ($g.articles | Where-Object { $_.sourceName -ne 'BBC Tech' }).Count -eq 0) "first=$($g.articles[0].sourceName)"

$r = Call GET "$B/me/articles?feedId=$($bbcTech.feedId)&limit=5" $null $anna; $arts = $r.body | ConvertFrom-Json
Check 'visitor feed page returns only that feed' (@($arts).Count -gt 0 -and ($arts | Where-Object { $_.feedId -ne $bbcTech.feedId }).Count -eq 0) "$(@($arts).Count) articles"

# --- privacy: the private feed must not leak into public views or to other visitors
$pub = (Call GET "$B/sections?limit=50").body
Check 'private feed not in public sections' (-not ($pub -match ('"feedId":' + $bbcTech.feedId + ','))) ''
$pubFeeds = (Call GET "$B/feeds").body
Check 'private feed not in /api/feeds' (-not $pubFeeds.Contains('news/technology')) ''
$src = (Call GET "$B/articles?source=BBC%20Tech").body
Check 'private feed has no public source page' ($src -eq '[]') $src
$r = Call GET "$B/me/feeds" $null $ben; Check 'other visitor does not see Anna''s feeds' ($r.body -eq '[]') $r.body
$r = Call DELETE "$B/me/feeds/$($bbcTech.feedId)" $null $ben
$annaFeeds = (Call GET "$B/me/feeds" $null $anna).body | ConvertFrom-Json
Check 'other visitor cannot remove Anna''s feed' (@($annaFeeds).Count -eq 2) "ben delete=$($r.code), anna has $(@($annaFeeds).Count)"
$r = Call GET "$B/me/feeds" $null (New-Object Microsoft.PowerShell.Commands.WebRequestSession) ; Check 'forged/absent cookie sees nothing' ($r.body -eq '[]') ''

# --- remove
$r = Call DELETE "$B/me/feeds/$($bbcTech.feedId)" $null $anna; Check 'visitor removes feed' ($r.code -eq 204) "$($r.code)"
$left = (Call GET "$B/me/feeds" $null $anna).body | ConvertFrom-Json
Check 'visitor now has 1 feed' (@($left).Count -eq 1 -and $left[0].title -eq 'The Verge') "$(@($left).Count): $(($left | ForEach-Object title) -join ', ')"

# --- invalid input
$r = Call POST "$B/me/feeds" @{ url = 'http://localhost:3306/' } $anna; Check 'private address rejected' ($r.code -eq 400) "$($r.code) $($r.body)"

# --- rate limit (5 per hour in this test; 4 used so far from this IP)
$r = Call POST "$B/me/feeds" @{ url = 'https://grist.org/feed/' } $anna; Log "5th add: $($r.code) $($r.body)"
$r = Call POST "$B/me/feeds" @{ url = 'https://www.popsci.com/feed/' } $anna; Check '6th add within an hour is 429' ($r.code -eq 429) "$($r.code) $($r.body)"

Log 'DONE'


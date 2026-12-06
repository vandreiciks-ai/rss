# Checks region behaviour on the test server (:8095, database rss_test). Output: region-test.txt (UTF-8)
$out = Join-Path $PSScriptRoot 'region-test.txt'
Set-Content $out '' -Encoding utf8
function Log($m) { Add-Content $out $m -Encoding utf8 }
function GetJson($url, $headers) {
  $p = @{ Uri = $url; UseBasicParsing = $true; TimeoutSec = 60 }
  if ($headers) { $p.Headers = $headers }
  $r = Invoke-WebRequest @p
  $ms = New-Object System.IO.MemoryStream; $r.RawContentStream.CopyTo($ms)
  return [System.Text.Encoding]::UTF8.GetString($ms.ToArray()) | ConvertFrom-Json
}
$B = 'http://localhost:8095/rss/api'
$admin = @{ 'X-Admin-Token' = 't3st-token' }

foreach ($region in @('lv-ru', 'lv-lv', 'ru', 'intl')) {
  $h = GetJson "$B/home?limit=1&region=$region"
  $list = @($h.sections)
  $reg = @($list | Where-Object regional | ForEach-Object topic)
  Log "region=$region chosen=$($h.region.label) detected=$($h.detected) share=$($h.regionalShare)"
  Log "  first 3 sections: $((@($list | Select-Object -First 3 | ForEach-Object { "$($_.topic)$(if ($_.regional) {'*'})" })) -join ' | ')"
  Log "  country sections ($($reg.Count)): $($reg -join ', ')"
  $other = @($list | Where-Object { $_.topic -match '^(Latvia|Latvija|Латвия|Россия)' -and -not $_.regional } | ForEach-Object topic)
  Log "  leftover country-named international sections: $(if ($other.Count) { $other -join ', ' } else { 'none' })"
}

Log '--- detection (admin ?ip=)'
foreach ($ip in @('85.254.0.1', '95.68.0.1', '77.88.55.88', '8.8.8.8', '127.0.0.1')) {
  $r = GetJson "$B/region?ip=$ip" $admin
  Log "  $ip -> country=$($r.country) region=$($r.region.key)"
}
$r = GetJson "$B/region?ip=85.254.0.1" @{ 'X-Admin-Token' = 't3st-token'; 'Accept-Language' = 'ru-LV,ru;q=0.9' }
Log "  85.254.0.1 + ru browser -> region=$($r.region.key)"
$r = GetJson "$B/home?limit=1" @{ 'User-Agent' = 'Mozilla/5.0 (compatible; Googlebot/2.1)' }
Log "  Googlebot -> region=$($r.region.key)"
Log 'DONE'

@echo off
rem Temporary smoke test for /api/v1. Responses go to apitest\out\*.json, HTTP codes to status.txt
set B=http://localhost:8095/rss/api/v1
set O=%~dp0out
if not exist "%O%" mkdir "%O%"
del /q "%O%\*" 2>nul
call :t get-rss      "%B%/get?url=https://feeds.bbci.co.uk/news/world/rss.xml&limit=2"
call :t get-atom     "%B%/get?url=https://www.theverge.com/rss/index.xml&limit=1"
call :t get-json     "%B%/get?url=https://www.jsonfeed.org/feed.json&limit=1"
call :t get-search   "%B%/get?url=https://feeds.bbci.co.uk/news/world/rss.xml&search=trump,china&limit=3&sort=asc"
call :t validate-ok  "%B%/validate?url=https://www.nasa.gov/rss/dyn/breaking_news.rss"
call :t validate-no  "%B%/validate?url=https://example.com/"
call :t detect       "%B%/feeds?url=https://www.nytimes.com/"
call :t combine      "%B%/combine?url[]=https://feeds.bbci.co.uk/news/world/rss.xml&url[]=https://www.theguardian.com/world/rss&limit=3"
call :t combine-enc  "%B%/combine?url%%%%5B%%%%5D=https://feeds.bbci.co.uk/news/world/rss.xml&url%%%%5B%%%%5D=https://www.theguardian.com/world/rss&limit=3"
call :t combine-rep  "%B%/combine?url=https://feeds.bbci.co.uk/news/world/rss.xml&url=https://www.nasa.gov/rss/dyn/breaking_news.rss&limit=2&search=nasa"
call :t detect-guard "%B%/feeds?url=https://www.theguardian.com/world"
call :t detect-verge "%B%/feeds?url=https://www.theverge.com/"
call :t detect-feed  "%B%/feeds?url=https://feeds.bbci.co.uk/news/world/rss.xml"
call :t err-local    "%B%/get?url=http://localhost:3306/"
call :t err-missing  "%B%/get"
call :t err-sort     "%B%/get?url=https://example.com&sort=up"
curl.exe -s -g -m 60 -o "%O%\post-get.json" -w "post-get %%{http_code}\n" -X POST --data-urlencode "url=https://feeds.bbci.co.uk/news/world/rss.xml" --data-urlencode "limit=1" "%B%/get" >> "%O%\status.txt"
echo DONE>> "%O%\status.txt"
exit /b 0

:t
curl.exe -s -g -m 60 -o "%O%\%1.json" -w "%1 %%{http_code}\n" %2 >> "%O%\status.txt"
exit /b 0

@echo off
rem Test instance on :8095 with its own database (rss_test) so real data is untouched.
cd /d "%~dp0.."
java -jar target\rss.war --server.port=8095 "--spring.datasource.url=jdbc:mysql://localhost:3306/rss_test?createDatabaseIfNotExist=true&useUnicode=true&characterEncoding=UTF-8" --rss.refresh.initial-delay-ms=999999999 --rss.admin.allow-localhost=false --rss.admin.token=t3st-token --rss.visitor.adds-per-hour-per-ip=5 > apitest\test-server.log 2>&1

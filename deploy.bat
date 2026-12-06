@echo off
REM ============================================================================
REM Build and deploy the RSS Reader backend (rss.war) to Tomcat
REM ============================================================================

set FRONTEND_DIR=C:\vlad\projects2025\rss\frontend
set BACKEND_DIR=C:\vlad\projects2025\rss\backend
set TARGET_DIR=%BACKEND_DIR%\target
set TOMCAT_DIR=C:\vlad\projects2025\apache-tomcat-10.1.49
set WEBAPPS_DIR=%TOMCAT_DIR%\webapps
set TOMCAT_BIN=%TOMCAT_DIR%\bin

echo Step 0: Building frontend into the WAR (backend\src\main\resources\static)...
cd /d "%FRONTEND_DIR%"
if not exist node_modules call npm.cmd install --no-audit --no-fund
call npm.cmd run build
if %ERRORLEVEL% NEQ 0 (
    echo ERROR: Frontend build failed!
    pause
    exit /b 1
)

echo Step 1: Building backend with Maven...
rem Use the Windows certificate store so Maven can download from Maven Central on this machine
set MAVEN_OPTS=-Djavax.net.ssl.trustStoreType=Windows-ROOT
cd /d "%BACKEND_DIR%"
call mvn clean install
if %ERRORLEVEL% NEQ 0 (
    echo ERROR: Maven build failed!
    pause
    exit /b 1
)

if not exist "%TARGET_DIR%\rss.war" (
    echo ERROR: rss.war not found in %TARGET_DIR%
    pause
    exit /b 1
)

echo Step 2: Stopping Tomcat (if running)...
cd /d "%TOMCAT_BIN%"
call shutdown.bat 2>nul
timeout /t 5 /nobreak >nul

echo Step 3: Removing old deployment...
if exist "%WEBAPPS_DIR%\rss" rmdir /s /q "%WEBAPPS_DIR%\rss"
if exist "%WEBAPPS_DIR%\rss.war" del /f /q "%WEBAPPS_DIR%\rss.war"

echo Step 4: Copying rss.war to Tomcat...
copy /y "%TARGET_DIR%\rss.war" "%WEBAPPS_DIR%\rss.war"
if %ERRORLEVEL% NEQ 0 (
    echo ERROR: Failed to copy rss.war
    pause
    exit /b 1
)

echo Step 5: Starting Tomcat...
cd /d "%TOMCAT_BIN%"
start "Tomcat Server" cmd /k "startup.bat"

echo.
echo Deployment complete.
echo   Site:       http://localhost:8080/rss/
echo   Sitemap:    http://localhost:8080/rss/sitemap.xml
echo   Reader API: http://localhost:8080/rss/api/sections
echo   Feed API:   http://localhost:8080/rss/api/v1/get?url=https://feeds.bbci.co.uk/news/world/rss.xml
pause

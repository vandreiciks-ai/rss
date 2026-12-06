@echo off
rem Builds backend and frontend; results in apitest\build.log
cd /d "%~dp0.."
call mvn -B -o -q -DskipTests clean package > apitest\build.log 2>&1
if %ERRORLEVEL% EQU 0 (echo BACK_OK>> apitest\build.log) else (echo BACK_FAILED>> apitest\build.log)
cd /d "%~dp0..\..\frontend"
call npx.cmd vite build --outDir ..\backend\apitest\vite-check --emptyOutDir >> ..\backend\apitest\build.log 2>&1
if %ERRORLEVEL% EQU 0 (echo FRONT_OK>> ..\backend\apitest\build.log) else (echo FRONT_FAILED>> ..\backend\apitest\build.log)

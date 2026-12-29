@echo off
rem JFile launcher: silent start with javaw (no console window).
rem Builds with Maven first if no JAR is found. Extra args are passed through,
rem e.g. start.bat --server.port=9000 --jfile.pin=123456
setlocal
cd /d "%~dp0"

set "JAR="
for %%f in (JFile-*.jar) do set "JAR=%%f"
if "%JAR%"=="" for %%f in (target\JFile-*.jar) do set "JAR=%%f"
if "%JAR%"=="" (
  echo [JFile] No JAR found, packaging with Maven ^(tests skipped^)...
  call mvn -q -DskipTests package
  for %%f in (target\JFile-*.jar) do set "JAR=%%f"
)
if "%JAR%"=="" (
  echo [JFile] Packaging failed. Make sure Maven and Java 17 are installed.
  pause
  exit /b 1
)

set "JAVAW="
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\javaw.exe" set "JAVAW=%JAVA_HOME%\bin\javaw.exe"
if "%JAVAW%"=="" for /f "delims=" %%p in ('where javaw.exe 2^>nul') do if "%JAVAW%"=="" set "JAVAW=%%p"
if "%JAVAW%"=="" (
  echo [JFile] javaw.exe not found. Install Java 17 and set JAVA_HOME or PATH.
  pause
  exit /b 1
)

echo [JFile] Starting %JAR% silently. The browser will open automatically;
echo         use the tray icon to open the page again or exit.
start "" "%JAVAW%" -jar "%JAR%" %*
endlocal

@echo off
chcp 65001 >nul
rem JFile 一键启动：没有 JAR 时先用 Maven 打包，再启动。
rem 用法: start.bat [--jfile.pin=123456] [--server.port=9000] ...
cd /d %~dp0

set JAR=
for %%f in (target\JFile-*.jar) do set JAR=%%f
if "%JAR%"=="" (
  echo [JFile] 未找到 JAR，正在打包（跳过测试）...
  call mvn -q -DskipTests package
  for %%f in (target\JFile-*.jar) do set JAR=%%f
)

echo [JFile] 启动 %JAR%
java -jar "%JAR%" %*
pause

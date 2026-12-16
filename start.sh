#!/usr/bin/env bash
# JFile 一键启动：没有 JAR 时先用 Maven 打包，再启动。
# 用法: ./start.sh [--jfile.pin=123456] [--server.port=9000] ...
set -e
cd "$(dirname "$0")"

JAR=$(ls target/JFile-*.jar 2>/dev/null | head -n 1 || true)
if [ -z "$JAR" ]; then
  echo "[JFile] 未找到 JAR，正在打包（跳过测试）..."
  mvn -q -DskipTests package
  JAR=$(ls target/JFile-*.jar | head -n 1)
fi

echo "[JFile] 启动 $JAR"
exec java -jar "$JAR" "$@"

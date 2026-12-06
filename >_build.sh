#!/usr/bin/env bash
set -euo pipefail

OUT_DIR="out"
JAR_NAME="StarVanguardGame.jar"
MAIN_CLASS="com.starvanguard.Main"

rm -rf "$OUT_DIR"
mkdir -p "$OUT_DIR"

javac -d "$OUT_DIR" src/com/starvanguard/*.java
if [ -d "resources" ]; then
  cp -R resources/. "$OUT_DIR"/
fi

jar cfe "$JAR_NAME" "$MAIN_CLASS" -C "$OUT_DIR" .
echo "Build complete! Run with: java -jar $JAR_NAME"

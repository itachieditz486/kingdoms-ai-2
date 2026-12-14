#!/bin/sh
# Compiles the mod's Java sources against test stand-ins and runs the logic tests.
# Works with a normal JDK (javac) or a JRE that ships the jdk.compiler module.
# The stand-ins live in ONE file (stubs.bundle, "//// FILE: path" markers) to keep the repository under GitHub's 100-file upload limit.
set -e
unset OPENROUTER_API_KEY   # the main suite assumes it is NOT set; EnvTests sets it on purpose
cd "$(dirname "$0")"
OUT=build; rm -rf "$OUT"; mkdir -p "$OUT/classes" "$OUT/gen"
awk -v dir="$OUT/gen" '/^\/\/\/\/ FILE: /{ if (out) close(out); out = dir "/" substr($0, 13); d = out; sub(/\/[^\/]*$/, "", d); system("mkdir -p \"" d "\""); next } { if (out) print > out }' stubs.bundle
if command -v javac >/dev/null 2>&1; then JAVAC="javac --release 21"; else JAVAC="java -m jdk.compiler/com.sun.tools.javac.Main"; fi   # JRE-only: no ct.sym, so no --release
find ../src/main/java ../src/modmenuStub/java "$OUT/gen" tests -name '*.java' > "$OUT/sources.txt"
$JAVAC -Xlint:-options -encoding UTF-8 -d "$OUT/classes" @"$OUT/sources.txt"
echo "== compiled OK =="
[ "$1" = "--compile-only" ] && exit 0
java -cp "$OUT/classes" tests.Tests
OPENROUTER_API_KEY=env-key-xyz java -cp "$OUT/classes" tests.EnvTests

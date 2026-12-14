#!/bin/sh
# JVM unit tests for client logic (keyboard layouts, pointer gating, resize, uploads, windows).
# Needs a prior `./gradlew build` so classes and Loom's runtime classpath exist.
set -eu
cd "$(dirname "$0")/.."
args=build/loom-cache/argFiles/runClient
[ -f "$args" ] || { echo "Run ./gradlew build (and once ./gradlew runClient) first"; exit 1; }
cp=$(tail -1 "$args" | tr ':' '\n' | grep -v "$(pwd)/build/" | paste -sd: -)
classes=$(ls -d build/classes/kotlin/client build/classes/kotlin/main build/classes/java/client \
    build/classes/java/main build/resources/client build/resources/main 2>/dev/null | paste -sd: -)
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
javac -proc:none -cp "$cp:$classes" -d "$out" tests/client/*.java
for test in tests/client/*.java; do
    name=$(basename "$test" .java)
    java -cp "$out:$cp:$classes" "$name"
    echo "$name passed"
done

#!/bin/sh
# Use only the two windows created by this test. No input permissions required.
set -eu
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
a=""
b=""
cleanup() {
    if [ -n "$a" ]; then kill "$a" 2>/dev/null || true; fi
    if [ -n "$b" ]; then kill "$b" 2>/dev/null || true; fi
    wait 2>/dev/null || true
    rm -rf "$tmp"
}
trap cleanup EXIT
xcrun swiftc native/macos/Frame*.swift tests/frame-transfer/main.swift -o "$tmp/transfer"
"$tmp/transfer"
if [ "${1:-}" != "--live" ]; then exit 0; fi
xcrun swiftc tests/native/Fixture.swift -o "$tmp/Fixture"
xcrun swiftc native/macos/*.swift tests/native/main.swift -o "$tmp/capture"
"$tmp/Fixture" Aqua 50 resize &
a=$!
"$tmp/Fixture" Indigo 620 fast &
b=$!
sleep 1
"$tmp/capture" "$a" "$b"

#!/bin/sh
# Use only the two windows created by this test. No input permissions required.
set -eu
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
a=""
b=""
c=""
cleanup() {
    if [ -n "$c" ]; then kill "$c" 2>/dev/null || true; fi
    if [ -n "$a" ]; then kill "$a" 2>/dev/null || true; fi
    if [ -n "$b" ]; then kill "$b" 2>/dev/null || true; fi
    wait 2>/dev/null || true
    rm -rf "$tmp"
}
trap cleanup EXIT
xcrun swiftc native/macos/Frame*.swift tests/frame-transfer/main.swift -o "$tmp/transfer"
"$tmp/transfer"
# VM framebuffer reader (no guest or capture permission needed).
xcrun swiftc native/macos/*.swift tests/native/shared/main.swift -o "$tmp/shared"
"$tmp/shared"
if [ "${1:-}" != "--live" ]; then exit 0; fi
xcrun swiftc tests/native/Fixture.swift -o "$tmp/Fixture"
xcrun swiftc native/macos/*.swift tests/native/capture/main.swift -o "$tmp/capture"
xcrun swiftc native/macos/*.swift tests/native/display/main.swift -o "$tmp/display"
xcrun swiftc native/macos/*.swift tests/native/control/main.swift -o "$tmp/control"
"$tmp/Fixture" Aqua 50 resize &
a=$!
"$tmp/Fixture" Indigo 620 fast &
b=$!
sleep 1
"$tmp/capture" "$a" "$b"
# Display capture: the test process's own window must be excluded from its capture.
"$tmp/display"
# Window management needs Accessibility for the launching app; skip when not granted.
if [ "${UNICRAFT_SKIP_AX:-}" != 1 ]; then
    "$tmp/Fixture" Control 900 &
    c=$!
    sleep 1
    "$tmp/control" "$c"
fi

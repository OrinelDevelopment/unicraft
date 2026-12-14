#!/bin/sh
set -eu
cd "$(dirname "$0")"
jdk="${JAVA_HOME:-$(/usr/libexec/java_home)}"
mkdir -p build
tmp=$(mktemp -d build/native.XXXXXX)
trap 'rm -rf "$tmp"' EXIT
xcrun clang -O2 -Wall -Iinclude -I"$jdk/include" -I"$jdk/include/darwin" \
    -c bridge/jni_bridge.c -o "$tmp/jni_bridge.o"
xcrun swiftc -O -emit-library -module-name UnicraftNative macos/*.swift \
    "$tmp/jni_bridge.o" -Xlinker -install_name -Xlinker @rpath/libunicraft.dylib \
    -o "$tmp/libunicraft.dylib"
mv "$tmp/jni_bridge.o" "$tmp/libunicraft.dylib" build/

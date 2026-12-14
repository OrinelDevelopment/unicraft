#!/bin/sh
set -eu
cd "$(dirname "$0")"
jdk="${JAVA_HOME:-$(/usr/libexec/java_home)}"
mkdir -p build
tmp=$(mktemp -d build/native.XXXXXX)
trap 'rm -rf "$tmp"' EXIT
for arch in arm64 x86_64; do
    target="$arch-apple-macosx14.0"
    xcrun --sdk macosx clang -target "$target" -O2 -Wall -Iinclude \
        -I"$jdk/include" -I"$jdk/include/darwin" -c bridge/jni_bridge.c -o "$tmp/$arch.o"
    xcrun --sdk macosx swiftc -target "$target" -O -emit-library -module-name UnicraftNative \
        macos/*.swift "$tmp/$arch.o" -Xlinker -install_name -Xlinker @rpath/libunicraft.dylib \
        -o "$tmp/$arch.dylib"
done
xcrun lipo -create "$tmp/arm64.dylib" "$tmp/x86_64.dylib" -output "$tmp/libunicraft.dylib"
codesign --force --sign - "$tmp/libunicraft.dylib"
mv "$tmp/libunicraft.dylib" build/
# VM helper: a separate signed executable carrying the virtualization entitlement.
for arch in arm64 x86_64; do
    xcrun --sdk macosx swiftc -target "$arch-apple-macosx13.0" -O vm/main.swift vm/qemu.swift -o "$tmp/vm-$arch"
done
xcrun lipo -create "$tmp/vm-arm64" "$tmp/vm-x86_64" -output "$tmp/UnicraftVM"
codesign --force --sign - --entitlements vm/entitlements.plist "$tmp/UnicraftVM"
mv "$tmp/UnicraftVM" build/

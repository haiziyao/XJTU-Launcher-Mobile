#!/bin/bash
# Device archive for the App Store / TestFlight build. No signing materials.
set -euo pipefail
cd "$(dirname "$0")"
export DEVELOPER_DIR="${DEVELOPER_DIR:-/Applications/Xcode.app/Contents/Developer}"
export CARGO_TARGET_DIR="$PWD/../target"
export IPHONEOS_DEPLOYMENT_TARGET=16.0
export CARGO_PROFILE_RELEASE_DEBUG=0 CARGO_PROFILE_RELEASE_STRIP=debuginfo
export CARGO_PROFILE_RELEASE_OPT_LEVEL=s
export CARGO_INCREMENTAL=0
export CFLAGS_aarch64_apple_ios="-ffile-prefix-map=$HOME=/build -ffile-prefix-map=$DEVELOPER_DIR=/sdk -ffile-prefix-map=/private/var=/tmp"
export CARGO_TARGET_AARCH64_APPLE_IOS_RUSTFLAGS="--remap-path-prefix=$HOME=/build --remap-path-prefix=$DEVELOPER_DIR=/sdk --remap-path-prefix=/private/var=/tmp"
cargo rustc --locked --lib --release --target aarch64-apple-ios --crate-type staticlib
lib="$CARGO_TARGET_DIR/aarch64-apple-ios/release/liblauncher_apple.a"
# Remove DWARF from prebuilt dependencies, including Rust's compiler builtins.
# Work on a copy so the Cargo cache's original hard link stays untouched.
staging="$(mktemp -d "$CARGO_TARGET_DIR/.strip.XXXXXXXX")"
trap 'rm -f "$staging/library.a"; rmdir "$staging"' EXIT
cp "$lib" "$staging/library.a"
xcrun strip -S "$staging/library.a"
if LC_ALL=C grep -aqE '/Users/|/private/var/|/Applications/|/Volumes/|/opt/homebrew/' "$staging/library.a"; then
    echo 'Unexpected host paths in release library' >&2
    exit 1
fi
mv -f "$staging/library.a" "$lib"
du -h "$lib"

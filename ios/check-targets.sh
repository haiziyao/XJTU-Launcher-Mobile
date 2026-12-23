#!/bin/bash
# Build the offline probe for Apple Silicon simulators and ARM64 devices.
set -euo pipefail
cd "$(dirname "$0")"
export DEVELOPER_DIR="${DEVELOPER_DIR:-/Applications/Xcode.app/Contents/Developer}"
xcodebuild -checkFirstLaunchStatus
./check.sh

export CARGO_TARGET_DIR="$PWD/target"
export CARGO_PROFILE_DEV_DEBUG=0 CARGO_INCREMENTAL=0
# ContinuousClock in OfflineCheck requires iOS 16. This is a test-only minimum.
export IPHONEOS_DEPLOYMENT_TARGET=16.0
build_probe() {
    local target="$1" sdk="$2" triple="$3"
    cargo rustc --manifest-path rust/Cargo.toml --locked --lib --target "$target" --crate-type staticlib
    xcrun --sdk "$sdk" swiftc -target "$triple" -sdk "$(xcrun --sdk "$sdk" --show-sdk-path)" \
        -swift-version 6 -parse-as-library -Xcc -fmodule-map-file="$PWD/build/launcher_appleFFI.modulemap" \
        build/launcher_apple.swift Sources/*.swift App/CalendarModel.swift App/CourseEdits.swift Tests/OfflineCheck.swift \
        "$CARGO_TARGET_DIR/$target/debug/liblauncher_apple.a" -o "build/Check-$target"
    xcrun vtool -show-build "build/Check-$target"
}
build_probe aarch64-apple-ios iphoneos arm64-apple-ios16.0
build_probe aarch64-apple-ios-sim iphonesimulator arm64-apple-ios16.0-simulator
if [[ -n "${SIMULATOR_UDID:-}" ]]; then
    xcrun simctl spawn "$SIMULATOR_UDID" "$PWD/build/Check-aarch64-apple-ios-sim"
fi

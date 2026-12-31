#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
export CARGO_TARGET_DIR="$PWD/target"
lib="$CARGO_TARGET_DIR/debug"
mkdir -p build
(
    cd rust
    cargo build --locked --features cli --bin bindgen
    cargo build --locked --lib
    "$lib/bindgen" generate "$lib/liblauncher_apple.dylib" --language swift --no-format --out-dir ../build
)
swiftc -target "$(uname -m)-apple-macosx$(sw_vers -productVersion)" -swift-version 6 -parse-as-library -Xcc -fmodule-map-file="$PWD/build/launcher_appleFFI.modulemap" \
    build/launcher_apple.swift Sources/*.swift App/CalendarModel.swift App/CourseEdits.swift Tests/OfflineCheck.swift \
    "$lib/liblauncher_apple.a" -o build/OfflineCheck
build/OfflineCheck

swiftc -target "$(uname -m)-apple-macosx$(sw_vers -productVersion)" -swift-version 6 -parse-as-library -Xcc -fmodule-map-file="$PWD/build/launcher_appleFFI.modulemap" \
    build/launcher_apple.swift Sources/*.swift App/CalendarModel.swift App/CourseEdits.swift App/Session*.swift App/CampusData.swift App/CampusRecords.swift Tests/SessionCheck.swift \
    "$lib/liblauncher_apple.a" -o build/SessionCheck
build/SessionCheck

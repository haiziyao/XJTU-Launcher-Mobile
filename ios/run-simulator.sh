#!/bin/bash
# Run against a booted iPhone, or pass SIMULATOR_UDID to select one.
set -euo pipefail
cd "$(dirname "$0")"
python3 prepare-map.py
export DEVELOPER_DIR="${DEVELOPER_DIR:-/Applications/Xcode.app/Contents/Developer}"
device="${SIMULATOR_UDID:-booted}"
if [[ "$device" == booted ]]; then
    xcrun simctl list devices booted | grep -q 'iPhone.*(Booted)' || {
        echo "Start an iPhone simulator or set SIMULATOR_UDID." >&2
        exit 1
    }
fi
xcrun simctl bootstatus "$device" -b
SIMULATOR_UDID="$device" ./check-targets.sh
derived="$PWD/build/DerivedData"
xcodebuild -project Launcher.xcodeproj -scheme Launcher -configuration Debug \
    -destination 'generic/platform=iOS Simulator' -sdk iphonesimulator \
    -derivedDataPath "$derived" build
xcrun simctl install "$device" "$derived/Build/Products/Debug-iphonesimulator/Launcher.app"
xcrun simctl launch --terminate-running-process "$device" cn.xjtu.launcher.ios.preview "$@"
open "$DEVELOPER_DIR/Applications/Simulator.app"

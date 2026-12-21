#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
export DEVELOPER_DIR="${DEVELOPER_DIR:-/Applications/Xcode.app/Contents/Developer}"
: "${SIMULATOR_UDID:?Set SIMULATOR_UDID to a booted iPhone simulator UUID}"
python3 prepare-map.py
./check-targets.sh
python3 Tests/qa-project.py
xcodebuild -project build/QA.xcodeproj -scheme LauncherUITests -configuration Release \
    -destination "platform=iOS Simulator,id=$SIMULATOR_UDID" -derivedDataPath "$PWD/build/QAData" \
    -parallel-testing-enabled NO -jobs 4 test

#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
export DEVELOPER_DIR="${DEVELOPER_DIR:-/Applications/Xcode.app/Contents/Developer}"
: "${SIMULATOR_UDID:?Set SIMULATOR_UDID to a booted iPhone simulator UUID}"
python3 prepare-map.py
./check-targets.sh
python3 Tests/qa-project.py
set -- test
if [[ "${VERIFY_PREVIEW:-0}" != 1 ]]; then
    set -- "$@" -skip-testing:LauncherUITests/DeviceQA/testPublishedUpdate
fi
if [[ ! -f build/seat-plugin/index.html ]]; then
    echo 'Map UI tests skipped because no verified local map was supplied.'
    set -- "$@" -skip-testing:LauncherUITests/DeviceQA/testMap -skip-testing:LauncherUITests/DeviceQA/testCrossFloor \
        -skip-testing:LauncherUITests/DeviceQA/testLandscapeMap
fi
xcodebuild -project build/QA.xcodeproj -scheme LauncherUITests -configuration Release \
    -destination "platform=iOS Simulator,id=$SIMULATOR_UDID" -derivedDataPath "$PWD/build/QAData" \
    -parallel-testing-enabled NO -jobs 4 "$@"

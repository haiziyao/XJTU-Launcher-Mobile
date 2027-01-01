#!/bin/bash
# Build the device-only archive for testers who provide their own signing profile.
set -euo pipefail
cd "$(dirname "$0")"
python3 prepare-map.py
test -s build/seat-plugin/index.html || { echo "Preview packaging requires a local map package (LAUNCHER_MAP_APK)."; exit 1; }
export DEVELOPER_DIR="${DEVELOPER_DIR:-/Applications/Xcode.app/Contents/Developer}"
./check.sh
./rust/build-release.sh
derived="$PWD/build/DerivedData"
xcodebuild -project Launcher.xcodeproj -scheme Launcher -configuration Release \
    -sdk iphoneos -destination 'generic/platform=iOS' -derivedDataPath "$derived" \
    CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO -jobs 3 build
app="$derived/Build/Products/Release-iphoneos/Launcher.app"
xcrun vtool -show-build "$app/Launcher" | grep -E 'platform IOS$'
test "$(xcrun lipo -archs "$app/Launcher")" = arm64
test ! -e "$app/embedded.mobileprovision"
test ! -e "$app/_CodeSignature"
cmp ../android/app/src/main/assets/openlife/NOTICE.txt "$app/NOTICE.txt"
cmp OpenSource.txt "$app/OpenSource.txt"
if LC_ALL=C grep -aqE 'fixtureCampus|selectionSample|UITestSession|cn\.xjtu\.launcher\.ios\.localqa' "$app/Launcher"; then
    echo 'Unexpected test fixture in device build' >&2
    exit 1
fi
python3 - "$app/Launcher" <<'PYTHON'
from pathlib import Path
import sys
binary = Path(sys.argv[1]).read_bytes()
for filename in ("writer.html","writer.js"):
    if (Path("../android/app/src/main/assets/openlife") / filename).read_bytes() not in binary:
        raise SystemExit(f"Missing bundled editor file {filename}")
PYTHON
diff -qr build/seat-plugin "$app/seat-plugin"
diff -qr ../android/app/src/main/assets/selection "$app/selection"
test -s "$app/seat-plugin/vendor/three/three.min.js"
stage=$(mktemp -d "$PWD/build/preview.XXXXXXXX")
mkdir "$stage/Payload"
ditto --norsrc --noextattr "$app" "$stage/Payload/Launcher.app"
xcrun strip -S -x "$stage/Payload/Launcher.app/Launcher"
if LC_ALL=C grep -aqE '/Users/|/private/var/folders/|/Volumes/|/opt/homebrew/' "$stage/Payload/Launcher.app/Launcher"; then
    echo 'Unexpected host path in device build' >&2
    exit 1
fi
version=$(plutil -extract CFBundleShortVersionString raw "$app/Info.plist")-preview.$(plutil -extract CFBundleVersion raw "$app/Info.plist")
name="Launcher-$version-unsigned.ipa"
(cd "$stage" && /usr/bin/zip -qry "$name" Payload && unzip -tq "$name")
python3 -I preview-manifests.py "$stage/$name"

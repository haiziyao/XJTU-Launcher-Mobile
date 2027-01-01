#!/bin/bash
# Build the device-only archive for testers who provide their own signing profile.
set -euo pipefail
cd "$(dirname "$0")"
case "${1:-}" in
    --public) mkdir -p build/seat-plugin build/room-plugin ;;
    "")
        python3 prepare-map.py
        test -s build/seat-plugin/index.html || { echo "Preview packaging requires a local map package (LAUNCHER_MAP_APK)."; exit 1; }
        ;;
    *) echo 'Usage: package-preview.sh [--public]' >&2; exit 2 ;;
esac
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
diff -qr ../android/app/src/main/assets/selection "$app/selection"
if [[ "${1:-}" == --public ]]; then
    # Exclude maps even if a previous local release build staged private assets.
    stage=$(mktemp -d "$PWD/build/public.XXXXXXXX")
    trap 'rm -rf "$stage"' EXIT
    mkdir "$stage/Payload"
    rsync -a --exclude=/seat-plugin --exclude=/room-plugin "$app/" "$stage/Payload/Launcher.app/"
    (cd "$stage" && /usr/bin/zip -qry test.ipa Payload && unzip -tq test.ipa)
    mv "$stage/test.ipa" build/Launcher-test-unsigned.ipa
    exit 0
fi
diff -qr build/seat-plugin "$app/seat-plugin"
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

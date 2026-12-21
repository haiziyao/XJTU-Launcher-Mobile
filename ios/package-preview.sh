#!/bin/bash
# Build the device-only archive for testers who provide their own signing profile.
set -euo pipefail
cd "$(dirname "$0")"
python3 prepare-map.py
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
test -s "$app/NOTICE.txt"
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
cd "$stage"
version=$(plutil -extract CFBundleShortVersionString raw "$app/Info.plist")-preview.$(plutil -extract CFBundleVersion raw "$app/Info.plist")
name="Launcher-$version-unsigned.ipa"
/usr/bin/zip -qry "$name" Payload
unzip -tq "$name"
python3 - "$name" "$version" <<'PY'
import hashlib,json,plistlib,sys
from pathlib import Path
ipa = Path(sys.argv[1])
with open("Payload/Launcher.app/Info.plist","rb") as f:
    app = plistlib.load(f)
assert app["CFBundleSupportedPlatforms"] == ["iPhoneOS"]
manifest = dict(platform="ios", channel="preview", applicationId=app["CFBundleIdentifier"],
    versionName=sys.argv[2], versionCode=int(app["CFBundleVersion"]),
    minimumOSVersion=app["MinimumOSVersion"], architecture="arm64", signed=False,
    notes="加入钱学森图书馆 2D/3D 地图、选座推荐、写作草稿、字体分区与壁纸调节。离线空座为示例，不会提交预约。未签名 IPA，需自行签名后安装，暂未通过真机校园账号验证。",
    url="https://xjtu-launcher.cn/mobile/ios/preview/"+ipa.name,
    bytes=ipa.stat().st_size, sha256=hashlib.sha256(ipa.read_bytes()).hexdigest())
Path("latest.json").write_text(json.dumps(manifest,ensure_ascii=False,indent=2)+"\n")
print(ipa.resolve(), manifest["sha256"])
PY

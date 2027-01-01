#!/usr/bin/env bash
# Build local test packages only. Never use the release signing or upload tasks.
set -euo pipefail
cd "$(dirname "$0")/.."
platform=${1:-}
if [[ -z "$platform" && -t 0 ]]; then
    read -r -p '选择平台 [1 Android / 2 iOS / 3 双端] ' platform
fi
case "$platform" in
    1|android) platform=android ;;
    2|ios) platform=ios ;;
    3|both) platform=both ;;
    *) echo '用法：./dev-tools/build.sh android|ios|both' >&2; exit 2 ;;
esac
if [[ "$platform" != android && "$(uname -s)" != Darwin ]]; then
    echo 'iOS 需要安装 Xcode 的 macOS。' >&2
    exit 1
fi
if [[ "$platform" != ios ]]; then
    (cd android && LAUNCHER_ROOM_PLUGIN=/dev/null ./gradlew :app:assembleDebug)
    echo 'Android: android/app/build/outputs/apk/debug/app-debug.apk'
fi
if [[ "$platform" != android ]]; then
    ./ios/package-preview.sh --public
    echo 'iOS: ios/build/Launcher-test-unsigned.ipa'
fi

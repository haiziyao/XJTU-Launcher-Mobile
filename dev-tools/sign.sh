#!/usr/bin/env bash
set -euo pipefail
umask 077
[[ "$ANDROID_CODE" =~ ^[1-9][0-9]*$ ]]
key=$(mktemp "$RUNNER_TEMP/preview.XXXXXXXX")
trap 'rm -f "$key"' EXIT
printf '%s' "$KEYSTORE_B64" | base64 --decode > "$key"
unset KEYSTORE_B64
"$ANDROID_HOME/build-tools/35.0.0/apksigner" sign --ks "$key" --ks-key-alias "$KEY_ALIAS" \
  --ks-pass env:STORE_PASSWORD --key-pass env:KEY_PASSWORD \
  --out "$OUT/Launcher-0.1.0-preview.$ANDROID_CODE-arm64.apk" android/app/build/outputs/apk/debug/app-debug.apk

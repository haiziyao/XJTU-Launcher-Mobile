#!/usr/bin/env bash
# The SSH key is forced to the restricted mobile receiver. Never use a personal SSH key here.
set -euo pipefail
umask 077
[[ "$GITHUB_SHA" =~ ^[0-9a-f]{40}$ && "$SITE_HOST" =~ ^[a-zA-Z0-9][a-zA-Z0-9.-]+$ ]]
dir=$(mktemp -d "$RUNNER_TEMP/receiver.XXXXXXXX")
trap 'rm -rf "$dir"' EXIT
printf '%s\n' "$SITE_KEY" > "$dir/key"
printf '%s\n' "$SITE_KNOWN_HOSTS" > "$dir/hosts"
unset SITE_KEY SITE_KNOWN_HOSTS
receiver() {
  ssh -F /dev/null -T -o BatchMode=yes -o IdentitiesOnly=yes -o StrictHostKeyChecking=yes \
    -o ConnectTimeout=15 -o ServerAliveInterval=20 -o UserKnownHostsFile="$dir/hosts" \
    -i "$dir/key" "mobile-preview@$SITE_HOST" "$1 ${2:-$GITHUB_SHA}"
}
case "$1" in
  lookup)
    digest=$(cat dev-tools/maps.sha256)
    [[ "$digest" =~ ^[0-9a-f]{64}$ ]]
    receiver maps "$digest" </dev/null > "$LAUNCHER_MAP_APK"
    receiver lookup </dev/null > "$dir/archive"
    if [[ -s "$dir/archive" ]]; then
      mv "$dir/archive" "$OUT/release.zip"
      echo 'resume=true' >> "$GITHUB_OUTPUT"
    fi
    ;;
  publish) receiver publish < "$OUT/release.zip" ;;
  *) exit 2 ;;
esac

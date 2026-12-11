#!/usr/bin/env bash
set -euo pipefail

# Run only after the offline suite, with Modify and its test APK installed.
# Upstream release/source: https://github.com/RikkaApps/Shizuku/releases/tag/v13.6.0
# The release API has no published digest. This SHA-256 was computed from the
# official 2,571,773-byte release asset; every CI download must match those bytes.
readonly shizuku_url='https://github.com/RikkaApps/Shizuku/releases/download/v13.6.0/shizuku-v13.6.0.r1086.2650830c-release.apk'
readonly shizuku_sha256='6e273ab0e991c4e79bc8b1bbb9b9dd739ccac1a8712a541a214078886b7b790f'

if [ "$#" -ne 0 ]; then
  printf 'Usage: bash tools/start_ci_shizuku.sh\n' >&2
  exit 2
fi

mkdir -p smoke-results
exec > >(tee smoke-results/shizuku-start.txt) 2>&1

shizuku_temp="$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/modify-ci-shizuku.XXXXXX")"
trap 'rm -rf "$shizuku_temp"' EXIT
readonly shizuku_apk="$shizuku_temp/Shizuku.apk"

printf 'Preparing official Shizuku v13.6.0 for emulator shell-UID integration tests.\n'
# -e prevents this helper from selecting a connected physical Android device.
shizuku_emulator="$(timeout 15s adb -e shell getprop ro.kernel.qemu | tr -d '\r')"
if [ "$shizuku_emulator" != '1' ]; then
  printf 'Refusing to start Shizuku: the selected device is not an Android emulator.\n' >&2
  exit 1
fi
timeout 20s adb -e unroot
timeout 30s adb -e wait-for-device
shizuku_uid="$(timeout 15s adb -e shell id -u | tr -d '\r')"
if [ "$shizuku_uid" != '2000' ]; then
  printf 'Refusing to test with a non-shell ADB UID: %s\n' "$shizuku_uid" >&2
  exit 1
fi
printf 'Verified emulator ADB UID: 2000.\n'

timeout 150s curl -fL --silent --show-error \
  --proto '=https' --proto-redir '=https' \
  --retry 2 --retry-delay 2 --retry-max-time 90 \
  --connect-timeout 15 --max-time 45 \
  --output "$shizuku_apk" "$shizuku_url"
printf '%s  %s\n' "$shizuku_sha256" "$shizuku_apk" | sha256sum -c -
timeout 90s adb -e install -r "$shizuku_apk"

# Grant before starting/restarting the server: ShizukuConfigManager's constructor
# imports the runtime permission into its client config. A live server need not
# observe a later external pm grant until it is restarted.
# Source: v13.6.0/server/src/main/java/rikka/shizuku/server/ShizukuConfigManager.java
timeout 15s adb -e shell am force-stop com.often591.modify
timeout 15s adb -e shell pm grant --user 0 \
  com.often591.modify moe.shizuku.manager.permission.API_V23

# v13.6.0's official launcher accepts UID 2000 and forks shizuku_server; it also
# replaces a previous server. No root, UI authorization, or legacy start.sh is used.
timeout 45s adb -e shell 'pm_path=$(pm path moe.shizuku.privileged.api) &&
  apk_path=${pm_path#package:} &&
  "$(dirname "$apk_path")"/lib/*/libshizuku.so'

printf 'Official starter returned. Binder permission, server UID, and UserService readiness must pass the live instrumentation assertions.\n'

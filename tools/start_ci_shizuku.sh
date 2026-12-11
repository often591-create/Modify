#!/usr/bin/env bash
set -euo pipefail

# Run only after the offline suite, with Modify and its test APK installed.
# Upstream release/source: https://github.com/RikkaApps/Shizuku/releases/tag/v13.6.0
# The release API has no published digest. This SHA-256 was computed from the
# official 2,571,773-byte release asset; every CI download must match those bytes.
readonly shizuku_url='https://github.com/RikkaApps/Shizuku/releases/download/v13.6.0/shizuku-v13.6.0.r1086.2650830c-release.apk'
readonly shizuku_sha256='6e273ab0e991c4e79bc8b1bbb9b9dd739ccac1a8712a541a214078886b7b790f'

shizuku_delivery_complete() {
  # threadtime fields 3/4 are PID/TID. Requiring this server's main thread
  # excludes old logs and the concurrent BinderSender UID-observer callback.
  awk -v server_pid="$1" '
    { sub(/\r$/, "") }
    $3 == server_pid && $4 == server_pid && $5 == "I" {
      if ($0 ~ / Service[[:space:]]*:[[:space:]]*send binder to user app com\.often591\.modify in user 0$/) client = 1
      if ($0 ~ / Service[[:space:]]*:[[:space:]]*send binder to user app moe\.shizuku\.privileged\.api in user 0$/) manager = 1
    }
    END { exit !(client && manager) }
  ' "$2"
}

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
shizuku_emulator="$(timeout --kill-after=5s 15s adb -e shell getprop ro.kernel.qemu | tr -d '\r')"
if [ "$shizuku_emulator" != '1' ]; then
  printf 'Refusing to start Shizuku: the selected device is not an Android emulator.\n' >&2
  exit 1
fi
timeout --kill-after=5s 20s adb -e unroot
timeout --kill-after=5s 30s adb -e wait-for-device
shizuku_uid="$(timeout --kill-after=5s 15s adb -e shell id -u | tr -d '\r')"
if [ "$shizuku_uid" != '2000' ]; then
  printf 'Refusing to test with a non-shell ADB UID: %s\n' "$shizuku_uid" >&2
  exit 1
fi
printf 'Verified emulator ADB UID: 2000.\n'

timeout --kill-after=5s 150s curl -fL --silent --show-error \
  --proto '=https' --proto-redir '=https' \
  --retry 2 --retry-delay 2 --retry-max-time 90 \
  --connect-timeout 15 --max-time 45 \
  --output "$shizuku_apk" "$shizuku_url"
printf '%s  %s\n' "$shizuku_sha256" "$shizuku_apk" | sha256sum -c -
timeout --kill-after=5s 90s adb -e install -r "$shizuku_apk"

# Grant before starting/restarting the server: ShizukuConfigManager's constructor
# imports the runtime permission into its client config. A live server need not
# observe a later external pm grant until it is restarted.
# Source: v13.6.0/server/src/main/java/rikka/shizuku/server/ShizukuConfigManager.java
timeout --kill-after=5s 15s adb -e shell am force-stop com.often591.modify
timeout --kill-after=5s 15s adb -e shell pm grant --user 0 \
  com.often591.modify moe.shizuku.manager.permission.API_V23

# v13.6.0's official launcher accepts UID 2000 and forks shizuku_server; it also
# replaces a previous server. No root, UI authorization, or legacy start.sh is used.
shizuku_starter_code=0
shizuku_starter_output="$(timeout --kill-after=5s 45s adb -e shell 'pm_path=$(pm path moe.shizuku.privileged.api) &&
  apk_path=${pm_path#package:} &&
  "$(dirname "$apk_path")"/lib/*/libshizuku.so')" || shizuku_starter_code=$?
printf '%s\n' "$shizuku_starter_output"
if [ "$shizuku_starter_code" -ne 0 ]; then exit "$shizuku_starter_code"; fi
shizuku_server_pid="$(printf '%s\n' "$shizuku_starter_output" | tr -d '\r' |
  sed -n 's/^info: shizuku_server pid is \([0-9][0-9]*\)$/\1/p')"
if ! [[ "$shizuku_server_pid" =~ ^[1-9][0-9]{0,9}$ ]] || [ "$shizuku_server_pid" = '1' ]; then
  printf 'Official starter did not report one valid server PID.\n' >&2
  exit 1
fi

# Starter exit only means fork succeeded. Starting instrumentation while its
# initial provider launch is pending caused an ActivityManager startSeq race.
# In pinned v13.6.0, ShizukuService's startup mainHandler first sends to clients,
# then to the manager; each success line is emitted AFTER provider.call returns
# a non-null reply. Wait for both deliveries before am instrument may restart
# Modify. This is an initialization barrier, not a substitute for live tests.
# Source: server/src/main/java/rikka/shizuku/server/ShizukuService.java, v13.6.0.
shizuku_delivery_log="$shizuku_temp/provider-delivery.txt"
shizuku_delivery_deadline=$((SECONDS + 45))
shizuku_delivered=0
while [ "$SECONDS" -lt "$shizuku_delivery_deadline" ]; do
  shizuku_query_seconds=$((shizuku_delivery_deadline - SECONDS))
  if [ "$shizuku_query_seconds" -le 0 ]; then break; fi
  if [ "$shizuku_query_seconds" -gt 5 ]; then shizuku_query_seconds=5; fi
  if timeout --kill-after=5s "${shizuku_query_seconds}s" adb -e logcat -d -v threadtime -s 'Service:I' '*:S' > "$shizuku_delivery_log" &&
      shizuku_delivery_complete "$shizuku_server_pid" "$shizuku_delivery_log"; then
    shizuku_delivered=1
    break
  fi
  sleep 0.25
done
if [ "$shizuku_delivered" != '1' ]; then
  printf 'Timed out waiting for this server to finish initial Modify/manager Binder delivery.\n' >&2
  # Restrict diagnostics to this test server, with a bounded amount of output.
  awk -v server_pid="$shizuku_server_pid" '$3 == server_pid' "$shizuku_delivery_log" | tail -n 40
  exit 1
fi
shizuku_current_pid="$(timeout --kill-after=5s 5s adb -e shell pidof shizuku_server | tr -d '\r')"
if [ "$shizuku_current_pid" != "$shizuku_server_pid" ]; then
  printf 'Shizuku server exited or changed during the initialization barrier.\n' >&2
  exit 1
fi
awk -v server_pid="$shizuku_server_pid" '$3 == server_pid && $4 == server_pid && /send binder to user app/' "$shizuku_delivery_log"

printf 'Initial provider Binder delivery completed. Binder permission, server UID, and UserService readiness must still pass the live instrumentation assertions.\n'

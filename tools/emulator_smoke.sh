#!/usr/bin/env bash
set -euo pipefail
api="$1"
mkdir -p smoke-results
sdk_root="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$sdk_root" ] || [ ! -d "$sdk_root" ]; then
  printf 'Android SDK directory is unavailable on this runner.\n' >&2
  exit 1
fi
sdk_bin="$sdk_root/cmdline-tools/latest/bin"
if [ ! -x "$sdk_bin/sdkmanager" ]; then
  for candidate in "$sdk_root"/cmdline-tools/*/bin/sdkmanager; do
    if [ -x "$candidate" ]; then sdk_bin="$(dirname "$candidate")"; break; fi
  done
fi
if [ ! -x "$sdk_bin/sdkmanager" ] || [ ! -x "$sdk_bin/avdmanager" ]; then
  printf 'Android command-line tools are unavailable under the SDK directory.\n' >&2
  exit 1
fi
export ANDROID_HOME="$sdk_root"
export PATH="$sdk_bin:$sdk_root/platform-tools:$sdk_root/emulator:$PATH"
image="system-images;android-${api};google_apis;x86_64"
sdkmanager --install "$image" 'platform-tools' 'emulator'
export ANDROID_USER_HOME="${RUNNER_TEMP:-/tmp}/modify-android-$api"
export ANDROID_EMULATOR_HOME="$ANDROID_USER_HOME"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
mkdir -p "$ANDROID_AVD_HOME"
avd_path="$ANDROID_AVD_HOME/modify-smoke.avd"
printf 'no\n' | avdmanager create avd --force --name modify-smoke --package "$image" --device pixel --path "$avd_path"
test -s "$avd_path/config.ini"
# Pin the index to the same directory for command-line-tools and emulator versions
# that otherwise choose different default user configuration locations.
printf 'avd.ini.encoding=UTF-8\npath=%s\ntarget=android-%s\n' "$avd_path" "$api" > "$ANDROID_AVD_HOME/modify-smoke.ini"
"$ANDROID_HOME/emulator/emulator" -list-avds
if [ -e /dev/kvm ]; then sudo chmod a+rw /dev/kvm; fi
"$ANDROID_HOME/emulator/emulator" -avd modify-smoke -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -camera-back none -camera-front none >smoke-results/emulator.log 2>&1 &
emulator_pid=$!
trap 'adb emu kill >/dev/null 2>&1 || true; kill "$emulator_pid" >/dev/null 2>&1 || true' EXIT
booted=0
for attempt in $(seq 1 72); do
  if [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = '1' ]; then booted=1; break; fi
  if ! kill -0 "$emulator_pid" 2>/dev/null; then cat smoke-results/emulator.log; exit 1; fi
  sleep 5
done
if [ "$booted" != 1 ]; then cat smoke-results/emulator.log; exit 1; fi
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb shell input keyevent 82
apk_files=(ci-apks/Modify-v*.apk)
test "${#apk_files[@]}" -eq 1
adb install -r "${apk_files[0]}"
adb install -r ci-apks/Modify-tests.apk
run_suite() {
  local result_name="$1"
  shift
  # Some older images cannot clear logd during first-boot initialization.
  # Keep their existing diagnostics and still execute every functional assertion.
  timeout 20s adb -e logcat -c || true
  set +e
  timeout 360s adb -e shell am instrument -w -r "$@" com.often591.modify.test/androidx.test.runner.AndroidJUnitRunner | tee "smoke-results/$result_name.txt"
  local code=${PIPESTATUS[0]}
  set -e
  timeout 20s adb -e logcat -d -v threadtime > "smoke-results/$result_name-logcat.txt" || true
  if [ "$code" -ne 0 ]; then return "$code"; fi
  python3 - "smoke-results/$result_name.txt" <<'PY'
from pathlib import Path
import re, sys
text = Path(sys.argv[1]).read_text()
if not re.search(r'OK \([1-9][0-9]* tests?\)', text) or 'FAILURES!!!' in text or 'INSTRUMENTATION_FAILED' in text:
    raise SystemExit('Android instrumentation did not report a passing test suite')
if re.search(r'INSTRUMENTATION_STATUS_CODE: -[34](?:\s|$)', text):
    raise SystemExit('Unexpected skipped instrumentation test; the configured checks must execute')
PY
}
run_suite instrumentation -e class 'com.often591.modify.OfflineSmokeTest,com.often591.modify.NativeSmokeTest,com.often591.modify.InstallerCacheTest'
bash tools/start_ci_shizuku.sh
run_suite shizuku-instrumentation -e class com.often591.modify.ShizukuInstallTest -e shizuku true
adb shell am force-stop com.often591.modify
adb shell am start -W -n com.often591.modify/.MainActivity > smoke-results/home-launch.txt
sleep 1
adb exec-out screencap -p > smoke-results/home.png
adb shell am start -W -n com.often591.modify/.InstallActivity > smoke-results/installer-launch.txt
sleep 1
adb exec-out screencap -p > smoke-results/installer.png

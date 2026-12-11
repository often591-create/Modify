#!/usr/bin/env bash
set -euo pipefail
api="$1"
image="system-images;android-${api};google_apis;x86_64"
sdkmanager --install "$image" 'platform-tools' 'emulator'
printf 'no\n' | avdmanager create avd --force --name modify-smoke --package "$image" --device pixel
if [ -e /dev/kvm ]; then sudo chmod a+rw /dev/kvm; fi
mkdir -p smoke-results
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
adb logcat -c
set +e
adb shell am instrument -w -r com.often591.modify.test/androidx.test.runner.AndroidJUnitRunner | tee smoke-results/instrumentation.txt
code=${PIPESTATUS[0]}
set -e
adb logcat -d -v threadtime > smoke-results/logcat.txt
if [ "$code" -ne 0 ]; then exit "$code"; fi
python3 - <<'PY'
from pathlib import Path
import re
text = Path('smoke-results/instrumentation.txt').read_text()
if not re.search(r'OK \([1-9][0-9]* tests?\)', text) or 'FAILURES!!!' in text or 'INSTRUMENTATION_FAILED' in text:
    raise SystemExit('Android instrumentation did not report a passing test suite')
PY
adb shell am force-stop com.often591.modify
adb shell am start -W -n com.often591.modify/.MainActivity > smoke-results/home-launch.txt
sleep 1
adb exec-out screencap -p > smoke-results/home.png
adb shell am start -W -n com.often591.modify/.InstallActivity > smoke-results/installer-launch.txt
sleep 1
adb exec-out screencap -p > smoke-results/installer.png

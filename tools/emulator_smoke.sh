#!/usr/bin/env bash
set -euo pipefail
api="$1"
timeout --kill-after=5s 20s mkdir -p smoke-results
smoke_started=$SECONDS
emulator_pid=''
stage() {
  local entry
  printf -v entry '[%ss] %s' "$((SECONDS - smoke_started))" "$*"
  printf '%s\n' "$entry" >&2
  printf '%s\n' "$entry" >> smoke-results/stages.log
}
run_stage() {
  local label="$1" duration="$2" stage_code=0
  shift 2
  stage "$label: start"
  timeout --kill-after=5s "$duration" "$@" || stage_code=$?
  stage "$label: finished (exit $stage_code)"
  return "$stage_code"
}
capture_failure_diagnostic() {
  local label="$1" output="$2" diagnostic_code=0
  shift 2
  stage "$label: start"
  timeout --kill-after=1s 5s "$@" > "smoke-results/$output" 2>&1 || diagnostic_code=$?
  stage "$label: finished (exit $diagnostic_code)"
}
cleanup() {
  local original_code=$?
  trap - EXIT INT TERM
  set +e
  stage "Cleanup: start (original exit $original_code)"
  if [ -n "$emulator_pid" ]; then
    if [ "$original_code" -ne 0 ]; then
      # Suite snapshots precede the final activity launches. Keep the failure
      # window before stopping the device, even when ADB or system_server hangs.
      capture_failure_diagnostic 'Final device logcat' final-logcat.txt adb -e logcat -d -v threadtime -b main -b system -b crash
      capture_failure_diagnostic 'Final device uptime' final-uptime.txt adb -e shell cat /proc/uptime
      capture_failure_diagnostic 'Final process IDs' final-pids.txt adb -e shell pidof com.often591.modify system_server
      capture_failure_diagnostic 'Final activity state' final-activities.txt adb -e shell dumpsys activity activities
    fi
    timeout --kill-after=2s 8s adb -e emu kill >/dev/null 2>&1
    kill "$emulator_pid" >/dev/null 2>&1
  fi
  printf '%s\n' "$original_code" > smoke-results/exit-code.txt
  stage "Cleanup: finished (original exit $original_code)"
  exit "$original_code"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
stage "Android API $api smoke validation: start"
sdk_root="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$sdk_root" ] || [ ! -d "$sdk_root" ]; then
  printf 'Android SDK directory is unavailable on this runner.\n' >&2
  exit 1
fi
sdk_bin="$sdk_root/cmdline-tools/latest/bin"
if [ ! -x "$sdk_bin/sdkmanager" ]; then
  for candidate in "$sdk_root"/cmdline-tools/*/bin/sdkmanager; do
    if [ -x "$candidate" ]; then sdk_bin="${candidate%/sdkmanager}"; break; fi
  done
fi
if [ ! -x "$sdk_bin/sdkmanager" ] || [ ! -x "$sdk_bin/avdmanager" ]; then
  printf 'Android command-line tools are unavailable under the SDK directory.\n' >&2
  exit 1
fi
export ANDROID_HOME="$sdk_root"
export PATH="$sdk_bin:$sdk_root/platform-tools:$sdk_root/emulator:$PATH"
image="system-images;android-${api};google_apis;x86_64"
run_stage 'Install SDK image and emulator tools' 480s sdkmanager --install "$image" 'platform-tools' 'emulator'
export ANDROID_USER_HOME="${RUNNER_TEMP:-/tmp}/modify-android-$api"
export ANDROID_EMULATOR_HOME="$ANDROID_USER_HOME"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
run_stage 'Prepare AVD directory' 20s mkdir -p "$ANDROID_AVD_HOME"
avd_path="$ANDROID_AVD_HOME/modify-smoke.avd"
run_stage 'Create AVD' 90s avdmanager create avd --force --name modify-smoke --package "$image" --device pixel --path "$avd_path" <<< 'no'
test -s "$avd_path/config.ini"
if [ "$api" = 35 ]; then
  # Keep the phone width at 411 dp while reducing first-boot software rendering cost.
  sed -i -E '/^hw\.lcd\.(width|height|density) *=/d' "$avd_path/config.ini"
  printf 'hw.lcd.width=720\nhw.lcd.height=1280\nhw.lcd.density=280\n' >> "$avd_path/config.ini"
fi
# Pin the index to the same directory for command-line-tools and emulator versions
# that otherwise choose different default user configuration locations.
printf 'avd.ini.encoding=UTF-8\npath=%s\ntarget=android-%s\n' "$avd_path" "$api" > "$ANDROID_AVD_HOME/modify-smoke.ini"
run_stage 'List configured AVDs' 20s "$ANDROID_HOME/emulator/emulator" -list-avds
if [ -e /dev/kvm ]; then run_stage 'Enable KVM access' 15s sudo -n chmod a+rw /dev/kvm; fi
stage 'Launch emulator: start'
# The supervisor also bounds the intentional long-lived background process.
timeout --kill-after=5s 20m "$ANDROID_HOME/emulator/emulator" -avd modify-smoke -memory 4096 -cores 2 -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -camera-back none -camera-front none >smoke-results/emulator.log 2>&1 &
emulator_pid=$!
stage "Wait for Android boot: start (360s total; supervisor PID $emulator_pid)"
booted=0
boot_deadline=$((SECONDS + 360))
while [ "$SECONDS" -lt "$boot_deadline" ]; do
  boot_remaining=$((boot_deadline - SECONDS))
  if [ "$boot_remaining" -le 1 ]; then break; fi
  boot_query_seconds=$((boot_remaining - 1))
  if [ "$boot_query_seconds" -gt 5 ]; then boot_query_seconds=5; fi
  boot_value=''
  if boot_value="$(timeout --kill-after=1s "${boot_query_seconds}s" adb -e shell getprop sys.boot_completed 2>/dev/null)"; then
    boot_value="${boot_value//$'\r'/}"
    if [ "$boot_value" = '1' ]; then booted=1; break; fi
  fi
  if ! kill -0 "$emulator_pid" 2>/dev/null; then
    stage 'Wait for Android boot: emulator exited'
    timeout --kill-after=2s 5s cat smoke-results/emulator.log || true
    exit 1
  fi
  boot_remaining=$((boot_deadline - SECONDS))
  if [ "$boot_remaining" -le 0 ]; then break; fi
  if [ "$boot_remaining" -gt 5 ]; then boot_remaining=5; fi
  sleep "$boot_remaining"
done
if [ "$booted" != 1 ]; then
  stage 'Wait for Android boot: deadline expired'
  timeout --kill-after=2s 5s cat smoke-results/emulator.log || true
  exit 1
fi
stage 'Wait for Android boot: completed'
run_stage 'Disable window animations' 20s adb -e shell settings put global window_animation_scale 0
run_stage 'Disable transition animations' 20s adb -e shell settings put global transition_animation_scale 0
run_stage 'Disable animator animations' 20s adb -e shell settings put global animator_duration_scale 0
run_stage 'Unlock emulator' 20s adb -e shell input keyevent 82
if [ "$api" = 35 ]; then
  # Avoid launching test activities during package and launcher initialization.
  run_stage 'Wait for boot broadcasts' 120s adb -e shell am wait-for-broadcast-idle
fi
apk_files=(ci-apks/Modify-v*.apk)
test "${#apk_files[@]}" -eq 1
# Fresh install of a copy signed by an unrelated test-only key must fail at startup.
signer="$(find "$ANDROID_HOME/build-tools" -type f -name apksigner | sort -V | tail -n 1)"
test -x "$signer"
wrong_dir="$(mktemp -d)"
keytool -genkeypair -keystore "$wrong_dir/wrong.jks" -storepass testonly -keypass testonly -alias wrong -keyalg RSA -keysize 2048 -validity 2 -dname 'CN=CI wrong signer' >/dev/null 2>&1
"$signer" sign --ks "$wrong_dir/wrong.jks" --ks-pass pass:testonly --key-pass pass:testonly --out "$wrong_dir/wrong.apk" "${apk_files[0]}"
run_stage 'Install deliberately re-signed APK' 120s adb -e install "$wrong_dir/wrong.apk"
for component in MainActivity ConvertActivity InstallActivity; do
  run_stage 'Clear log before signature denial' 20s adb -e shell am force-stop com.often591.modify
  timeout --kill-after=2s 10s adb -e logcat -c || true
  timeout --kill-after=2s 20s adb -e shell am start -W -n "com.often591.modify/.$component" || true
  sleep 2
  timeout --kill-after=2s 15s adb -e logcat -d -b crash > "smoke-results/wrong-signer-$component.txt"
  grep -Fq 'Modify: official signing certificate required' "smoke-results/wrong-signer-$component.txt"
done
run_stage 'Remove deliberately re-signed APK' 30s adb -e uninstall com.often591.modify
rm -rf "$wrong_dir"
run_stage 'Install release APK' 120s adb -e install -r "${apk_files[0]}"
run_stage 'Install instrumentation APK' 120s adb -e install -r ci-apks/Modify-tests.apk
run_suite() {
  local result_name="$1"
  shift
  # Some older images cannot clear logd during first-boot initialization.
  # Keep their existing diagnostics and still execute every functional assertion.
  stage "$result_name: start (360s instrumentation budget)"
  timeout --kill-after=5s 20s adb -e logcat -c || true
  set +e
  timeout --kill-after=5s 360s adb -e shell am instrument -w -r -e listener com.often591.modify.CostListener "$@" com.often591.modify.test/androidx.test.runner.AndroidJUnitRunner |
    timeout --kill-after=5s 375s tee "smoke-results/$result_name.txt"
  local pipeline_codes=("${PIPESTATUS[@]}")
  local code=${pipeline_codes[0]}
  set -e
  stage "$result_name: instrumentation returned (exit $code; capture ${pipeline_codes[1]})"
  timeout --kill-after=5s 20s adb -e logcat -d -v threadtime > "smoke-results/$result_name-logcat.txt" || true
  if [ "$code" -ne 0 ]; then return "$code"; fi
  if [ "${pipeline_codes[1]}" -ne 0 ]; then return "${pipeline_codes[1]}"; fi
  timeout --kill-after=5s 30s python3 - "smoke-results/$result_name.txt" "smoke-results/$result_name-logcat.txt" <<'PY'
from pathlib import Path
import re, sys
text = Path(sys.argv[1]).read_text()
if not re.search(r'OK \([1-9][0-9]* tests?\)', text) or 'FAILURES!!!' in text or 'INSTRUMENTATION_FAILED' in text:
    raise SystemExit('Android instrumentation did not report a passing test suite')
if re.search(r'INSTRUMENTATION_STATUS_CODE: -[34](?:\s|$)', text):
    raise SystemExit('Unexpected skipped instrumentation test; the configured checks must execute')
log = Path(sys.argv[2]).read_text(errors='replace')
if not log.strip():
    raise SystemExit('Device logcat was not captured; crash/lifecycle verification is incomplete')
if re.search(r'WindowLeaked:[^\n]*com\.often591\.modify\.', log):
    raise SystemExit('Modify leaked an Activity window during the device checks')
if re.search(r'ANR in com\.often591\.modify(?:\s|:)', log):
    raise SystemExit('Modify reported an ANR during the device checks')
lines = log.splitlines()
for i, line in enumerate(lines):
    if 'FATAL EXCEPTION' in line and re.search(r'Process: com\.often591\.modify(?:,|:)', '\n'.join(lines[i:i+8])):
        raise SystemExit('Modify reported an uncaught exception during the device checks')
PY
  stage "$result_name: all configured assertions passed"
}
run_suite instrumentation -e class 'com.often591.modify.OfficialSignatureTest,com.often591.modify.OfflineSmokeTest,com.often591.modify.NativeSmokeTest,com.often591.modify.InstallerCacheTest,com.often591.modify.ExtendedArchiveTest,com.often591.modify.ArchiveCompressionTest,com.often591.modify.ConvertDeviceTest,com.often591.modify.ExtendedConvertDeviceTest,com.often591.modify.PublicSampleTest,com.often591.modify.PhotoGradeDeviceTest'
# A busy first boot can leave a launcher or system ANR above the entire test app.
# Only use the visible Wait action on these two known emulator windows.
# Preserve all diagnostics and never dismiss errors belonging to Modify.
timeout --kill-after=5s 80s python3 - <<'PY'
import re, subprocess, time, xml.etree.ElementTree as ET

def shell(*args):
    return subprocess.check_output(['adb','-e','shell',*args], text=True, timeout=15)

def focus():
    return next((line.strip() for line in shell('dumpsys','activity','activities').splitlines()
                 if 'mCurrentFocus=' in line), '')

for attempt in range(3):
    before=focus()
    print('Emulator focus before depth suite', before, flush=True)
    if not re.search(r'Application Not Responding: (?:com\.google\.android\.apps\.nexuslauncher|system)\}',before):
        break
    shell('uiautomator','dump','/data/local/tmp/modify-boot.xml')
    xml=ET.fromstring(shell('cat','/data/local/tmp/modify-boot.xml'))
    wait=[n for n in xml.iter('node') if n.get('package')=='android' and
          (n.get('resource-id')=='android:id/aerr_wait' or n.get('text','').lower()=='wait')]
    if len(wait)!=1 or focus()!=before:
        time.sleep(2)
        continue
    x,y,r,b=map(int,re.findall(r'\d+',wait[0].get('bounds')))
    shell('input','tap',str((x+r)//2),str((y+b)//2))
    time.sleep(3)
if 'Application Not Responding:' in focus():
    raise SystemExit('An unresponsive window is blocking the device test')
PY
run_suite depth-instrumentation -e class com.often591.modify.DepthDeviceTest,com.often591.modify.UpgradeDeviceTest
run_suite download-instrumentation -e class 'com.often591.modify.wifi.ui.DownloadActivityProbeTest,com.often591.modify.wifi.service.DownloadRecoveryTest'
run_stage 'Initialize official Shizuku' 600s bash tools/start_ci_shizuku.sh
run_suite shizuku-instrumentation -e class com.often591.modify.ShizukuInstallTest -e shizuku true
run_suite screen-tour -e class com.often591.modify.ScreenTourTest
run_stage 'Collect screen tour' 120s adb -e pull /sdcard/Android/data/com.often591.modify/files/tour smoke-results/tour
run_stage 'Collect live monitoring screenshot' 20s adb -e exec-out cat /sdcard/Android/data/com.often591.modify/files/monitor.png > smoke-results/monitor.png
run_stage 'Prepare delivery screenshots' 20s adb -e shell am force-stop com.often591.modify
run_stage 'Open home screen' 30s adb -e shell am start -W -n com.often591.modify/.MainActivity > smoke-results/home-launch.txt
sleep 1
run_stage 'Capture home screen' 30s adb -e exec-out screencap -p > smoke-results/home.png
run_stage 'Open installer screen' 30s adb -e shell am start -W -n com.often591.modify/.InstallActivity > smoke-results/installer-launch.txt
sleep 1
run_stage 'Capture installer screen' 30s adb -e exec-out screencap -p > smoke-results/installer.png
# Run after release checks so the probe cannot affect any shipped-app assertion.
run_stage 'Install test-only lifecycle host' 90s adb -e install -t -r ci-apks/Permission-probe.apk
run_suite permission-lifecycle -e class com.often591.modify.wifi.ui.PermissionLifecycleTest
stage "Android API $api smoke validation: completed"

#!/usr/bin/env bash
set -euo pipefail

sdk_bin="$ANDROID_HOME/cmdline-tools/latest/bin"
image="system-images;android-35;google_apis;x86_64"
export ANDROID_AVD_HOME="$RUNNER_TEMP/ink-reader-avds"
test_output="$RUNNER_TEMP/ink-reader-test"
timing_file="$test_output/timings.txt"
prep_log="$test_output/emulator-prepare.log"
pid_file="$test_output/emulator.pid"
prep_pid=""
adb_bin="$ANDROID_HOME/platform-tools/adb"

mkdir -p "$ANDROID_AVD_HOME" "$test_output"
: > "$timing_file"
rm -f "$pid_file"

now() {
  date +%s
}

record_timing() {
  local name=$1 start=$2 end elapsed
  end=$(now)
  elapsed=$((end - start))
  printf '[timing] %s=%ss\n' "$name" "$elapsed" | tee -a "$timing_file"
}

cleanup() {
  local status=$?
  trap - EXIT
  if [[ -n "${prep_pid:-}" ]] && kill -0 "$prep_pid" 2>/dev/null; then
    kill "$prep_pid" 2>/dev/null || true
    wait "$prep_pid" 2>/dev/null || true
  fi
  if [[ -f "$pid_file" ]]; then
    local emulator_pid
    emulator_pid=$(cat "$pid_file" 2>/dev/null || true)
    if [[ -n "$emulator_pid" ]]; then
      kill "$emulator_pid" 2>/dev/null || true
      wait "$emulator_pid" 2>/dev/null || true
    fi
  fi
  exit "$status"
}
trap cleanup EXIT

sdk_packages_present() {
  [[ -x "$ANDROID_HOME/emulator/emulator" ]] || return 1
  [[ -x "$adb_bin" ]] || return 1
  [[ -d "$ANDROID_HOME/system-images/android-35/google_apis/x86_64" ]] || return 1
  [[ -f "$ANDROID_HOME/system-images/android-35/google_apis/x86_64/package.xml" ]] ||
    [[ -f "$ANDROID_HOME/system-images/android-35/google_apis/x86_64/source.properties" ]]
}

prepare_emulator() {
  local start
  start=$(now)
  if ! sdk_packages_present; then
    if ! "$sdk_bin/sdkmanager" --install emulator platform-tools "$image"; then
      "$sdk_bin/sdkmanager" --install emulator platform-tools "$image"
    fi
  fi
  record_timing sdk_install "$start"
  test -x "$adb_bin"
  sudo chown "$UID" /dev/kvm
  "$ANDROID_HOME/emulator/emulator" -accel-check

  start=$(now)
  echo no | "$sdk_bin/avdmanager" create avd --name ink_reader_ci --package "$image" --device pixel_6 \
    --path "$ANDROID_AVD_HOME/ink_reader_ci.avd"
  "$ANDROID_HOME/emulator/emulator" -list-avds | grep -Fx ink_reader_ci
  record_timing avd_create "$start"

  start=$(now)
  "$ANDROID_HOME/emulator/emulator" -avd ink_reader_ci -accel on -memory 4096 -cores 2 \
    -gpu swiftshader_indirect -no-window -no-snapshot -no-boot-anim -no-audio \
    > "$test_output/emulator.log" 2>&1 &
  local emulator_pid=$!
  printf '%s\n' "$emulator_pid" > "$pid_file"
  timeout 150 bash -c 'until "$1" get-state 2>/dev/null | grep -qx device; do
    kill -0 "$2" || exit 1
    sleep 2
  done' _ "$adb_bin" "$emulator_pid"
  timeout 150 bash -c 'until "$1" shell getprop sys.boot_completed | tr -d "\r" | grep -qx 1; do sleep 2; done' _ "$adb_bin"
  "$adb_bin" shell settings put global device_provisioned 1
  "$adb_bin" shell settings put secure user_setup_complete 1
  # Keep the virtual display awake while a cold build/test-APK assembly runs.
  # svc power stayon only applies while the emulator reports an external charger.
  "$adb_bin" shell settings put system screen_off_timeout 2147483647
  "$adb_bin" shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural
  "$adb_bin" shell settings put secure navigation_mode 2
  "$adb_bin" shell svc power stayon true
  "$adb_bin" shell input keyevent KEYCODE_WAKEUP
  "$adb_bin" shell wm dismiss-keyguard
  "$adb_bin" shell wm size 720x1600
  "$adb_bin" shell wm density 280
  record_timing boot "$start"
}

run_suite() {
  local feature=$1 suite=$2 expected=$3
  local package="net.igng.ink.feature.$feature.test"
  local result="$test_output/$feature.txt"
  local start status
  start=$(now)
  "$adb_bin" install -t "features/ink/$feature/build/outputs/apk/androidTest/debug/$feature-debug-androidTest.apk"
  record_timing "install_$feature" "$start"
  "$adb_bin" shell input keyevent KEYCODE_WAKEUP
  "$adb_bin" shell wm dismiss-keyguard
  "$adb_bin" logcat -c 2>/dev/null || true
  start=$(now)
  status=0
  timeout 480 "$adb_bin" shell am instrument -w -r -e class "$suite" \
    "$package/androidx.test.runner.AndroidJUnitRunner" | tee "$result" || status=$?
  record_timing "suite_$feature" "$start"
  if [[ $status -ne 0 ]]; then
    "$adb_bin" logcat -d -b all -v threadtime > "$test_output/logcat-$feature.txt" 2>&1 || true
    echo "$feature instrumentation exited with status $status" >&2
    return 1
  fi
  if ! grep -Eq "^OK \($expected tests?\)" "$result"; then
    "$adb_bin" logcat -d -b all -v threadtime > "$test_output/logcat-$feature.txt" 2>&1 || true
    echo "$feature instrumentation did not report the expected passing tests" >&2
    return 1
  fi
}

# Emulator setup/warm-up overlaps with test APK assembly in the same runner.
prepare_emulator > "$prep_log" 2>&1 &
prep_pid=$!

tasks=()
if [[ "${READER:-off}" != off ]]; then tasks+=(:features:ink:reader:assembleDebugAndroidTest); fi
if [[ "${CREATOR:-false}" == true ]]; then tasks+=(:features:ink:creator:assembleDebugAndroidTest); fi
assemble_status=0
if [[ ${#tasks[@]} -gt 0 ]]; then
  assemble_start=$(now)
  if ! sh ./gradlew "${tasks[@]}" --no-daemon; then
    assemble_status=1
  fi
  record_timing assembly "$assemble_start"
fi

if [[ $assemble_status -ne 0 ]]; then
  if kill -0 "$prep_pid" 2>/dev/null; then kill "$prep_pid" 2>/dev/null || true; fi
  wait "$prep_pid" 2>/dev/null || true
  prep_pid=""
  echo "Test APK assembly failed; emulator preparation stopped" >&2
  exit 1
fi

if ! wait "$prep_pid"; then
  prep_pid=""
  echo "Emulator preparation failed" >&2
  tail -n 80 "$prep_log" >&2 || true
  exit 1
fi
prep_pid=""

if [[ "${CREATOR:-false}" == true ]]; then
  run_suite creator net.igng.ink.feature.creator.CreatorDeviceTest '[1-9][0-9]*'
fi
if [[ "${READER:-off}" != off ]]; then
  suite=net.igng.ink.feature.reader.ReaderChapterDeviceTest
  expected='[1-9][0-9]*'
  if [[ "${READER:-off}" == smoke ]]; then
    suite="$suite#simulationModeTurnsForwardAndBackwardWith360DragAndTap,$suite#leftSystemEdgeReturnsDuringChapterLoad,$suite#rightSystemEdgeReturnsDuringChapterLoad"
    expected=3
  fi
  run_suite reader "$suite" "$expected"
fi

if [[ -n "${GITHUB_STEP_SUMMARY:-}" && -f "$timing_file" ]]; then
  {
    printf '### Ink 设备测试时序\n\n| 阶段 | 秒 |\n|---|---:|\n'
    sed -n 's/^\[timing\] \([^=]*\)=\([0-9][0-9]*\)s$/\1|\2/p' "$timing_file" |
      while IFS='|' read -r name seconds; do
        printf '| %s | %s |\n' "$name" "$seconds"
      done
  } >> "$GITHUB_STEP_SUMMARY"
fi

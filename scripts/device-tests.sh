#!/usr/bin/env bash
set -euo pipefail

sdk_bin="$ANDROID_HOME/cmdline-tools/latest/bin"
image="system-images;android-35;google_apis;x86_64"
if ! "$sdk_bin/sdkmanager" --install emulator platform-tools "$image"; then
  "$sdk_bin/sdkmanager" --install emulator platform-tools "$image"
fi
adb_bin="$ANDROID_HOME/platform-tools/adb"
test -x "$adb_bin"
sudo chown "$UID" /dev/kvm
"$ANDROID_HOME/emulator/emulator" -accel-check
export ANDROID_AVD_HOME="$RUNNER_TEMP/ink-reader-avds"
test_output="$RUNNER_TEMP/ink-reader-test"
mkdir -p "$ANDROID_AVD_HOME" "$test_output"
echo no | "$sdk_bin/avdmanager" create avd --name ink_reader_ci --package "$image" --device pixel_6 \
  --path "$ANDROID_AVD_HOME/ink_reader_ci.avd"
"$ANDROID_HOME/emulator/emulator" -list-avds | grep -Fx ink_reader_ci
"$ANDROID_HOME/emulator/emulator" -avd ink_reader_ci -accel on -memory 4096 -cores 2 \
  -gpu swiftshader_indirect -no-window -no-snapshot -no-boot-anim -no-audio \
  > "$test_output/emulator.log" 2>&1 &
emulator_pid=$!
trap 'kill "$emulator_pid" 2>/dev/null || true' EXIT
timeout 150 bash -c 'until "$1" get-state 2>/dev/null | grep -qx device; do
  kill -0 "$2" || exit 1
  sleep 2
done' _ "$adb_bin" "$emulator_pid"
timeout 150 bash -c 'until "$1" shell getprop sys.boot_completed | tr -d "\r" | grep -qx 1; do sleep 2; done' _ "$adb_bin"
"$adb_bin" shell settings put global device_provisioned 1
"$adb_bin" shell settings put secure user_setup_complete 1
"$adb_bin" shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural
"$adb_bin" shell settings put secure navigation_mode 2
"$adb_bin" shell svc power stayon true
"$adb_bin" shell input keyevent KEYCODE_WAKEUP
"$adb_bin" shell wm dismiss-keyguard
"$adb_bin" shell wm size 720x1600
"$adb_bin" shell wm density 280

run_suite() {
  local feature=$1 suite=$2 expected=$3
  local package="net.igng.ink.feature.$feature.test"
  local result="$test_output/$feature.txt"
  "$adb_bin" install -t "features/ink/$feature/build/outputs/apk/androidTest/debug/$feature-debug-androidTest.apk"
  timeout 480 "$adb_bin" shell am instrument -w -r -e class "$suite" \
    "$package/androidx.test.runner.AndroidJUnitRunner" | tee "$result"
  grep -Eq "^OK \($expected tests?\)" "$result"
}

if [[ "$CREATOR" == true ]]; then
  run_suite creator net.igng.ink.feature.creator.CreatorDeviceTest '[1-9][0-9]*'
fi
if [[ "$READER" != off ]]; then
  suite=net.igng.ink.feature.reader.ReaderChapterDeviceTest
  expected='[1-9][0-9]*'
  if [[ "$READER" == smoke ]]; then
    suite="$suite#simulationModeTurnsForwardAndBackwardWith360DragAndTap,$suite#leftSystemEdgeReturnsDuringChapterLoad,$suite#rightSystemEdgeReturnsDuringChapterLoad"
    expected=3
  fi
  run_suite reader "$suite" "$expected"
fi

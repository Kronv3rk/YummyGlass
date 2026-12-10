#!/usr/bin/env bash
set -euo pipefail
api=${CI_ANDROID_API:-36}
case "$api" in 26|33|36) ;; *) exit 2 ;; esac
export ANDROID_USER_HOME="$RUNNER_TEMP/yummyglass-android"
export ANDROID_EMULATOR_HOME="$ANDROID_USER_HOME"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
mkdir -p "$ANDROID_AVD_HOME"
printf 'no\n' | avdmanager create avd --name yummyglass_ci --package "system-images;android-$api;google_apis;x86_64" --path "$ANDROID_AVD_HOME/yummyglass_ci.avd" --force
test -s "$ANDROID_AVD_HOME/yummyglass_ci.ini"
emulator -list-avds | grep -Fxq yummyglass_ci
emulator -version
emulator -accel-check
adb start-server
emulator -avd yummyglass_ci -port 5554 -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -accel on -memory 3072 > "$RUNNER_TEMP/emulator.log" 2>&1 &
emulator_pid=$!
cleanup() {
  rc=$?
  trap - EXIT
  if [[ "$rc" -ne 0 ]]; then
    echo '::group::Emulator diagnostics'
    adb devices -l || true
    tail -n 150 "$RUNNER_TEMP/emulator.log" || true
    echo '::endgroup::'
  fi
  adb -s emulator-5554 emu kill || true
  kill "$emulator_pid" 2>/dev/null || true
  exit "$rc"
}
trap cleanup EXIT
booted=false
for i in {1..150}; do
  if ! kill -0 "$emulator_pid" 2>/dev/null; then
    echo '::error::Android emulator exited during startup'
    exit 1
  fi
  if [[ "$(timeout 8 adb -s emulator-5554 shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)" == 1 ]]; then
    booted=true
    break
  fi
  sleep 2
done
if [[ "$booted" != true ]]; then
  echo '::error::Android emulator did not finish booting'
  exit 1
fi
export ANDROID_SERIAL=emulator-5554
[[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
[[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" == "$api" ]]
"$@"

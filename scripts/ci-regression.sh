#!/usr/bin/env bash
set -euo pipefail
[[ "${ANDROID_SERIAL:-}" == emulator-* ]]
[[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
directory=${1:-build/ci-test-apks}
mkdir -p build/ci-results
(cd "$directory" && sha256sum -c SHA256SUMS)
adb install -r "$directory/app-debug.apk"
adb install -r "$directory/app-debug-androidTest.apk"
adb shell am instrument -w -e notAnnotation dev.yummyglass.app.RequiresExternalSetup dev.yummyglass.app.test/androidx.test.runner.AndroidJUnitRunner | tee build/ci-results/android-regression.log
count=$(python3 -B scripts/ci_checks.py instrumentation build/ci-results/android-regression.log)
printf 'Android regression: %s tests\n' "$count"
if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
  printf 'Android API %s: %s regression tests passed.\n' "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" "$count" >> "$GITHUB_STEP_SUMMARY"
fi

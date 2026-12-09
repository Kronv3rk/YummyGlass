#!/usr/bin/env bash
set -euo pipefail
mode=${1:?Expected build or emulator}
api=${2:-36}
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}"
tools="$sdk/cmdline-tools/latest/bin"
manager="$tools/sdkmanager"
test -x "$manager"
packages=()
[[ -f "$sdk/platforms/android-37.0/android.jar" ]] || packages+=("platforms;android-37.0")
[[ -x "$sdk/build-tools/36.0.0/aapt2" && -x "$sdk/build-tools/36.0.0/apksigner" ]] || packages+=("build-tools;36.0.0")
case "$mode" in
  build) ;;
  emulator)
    case "$api" in 26|33|36) ;; *) echo "Unsupported emulator API"; exit 2 ;; esac
    if ! ldconfig -p | grep -F 'libpulse.so.0' >/dev/null; then
      sudo apt-get update
      sudo apt-get install -y --no-install-recommends libpulse0
    fi
    [[ -x "$sdk/platform-tools/adb" ]] || packages+=("platform-tools")
    [[ -x "$sdk/emulator/emulator" ]] || packages+=("emulator")
    [[ -f "$sdk/system-images/android-$api/google_apis/x86_64/package.xml" ]] || packages+=("system-images;android-$api;google_apis;x86_64")
    test -c /dev/kvm
    sudo chown "$(id -u):$(id -g)" /dev/kvm
    test -r /dev/kvm && test -w /dev/kvm
    ;;
  *) exit 2 ;;
esac
if (( ${#packages[@]} )); then "$manager" --sdk_root="$sdk" --install "${packages[@]}"; fi
test -f "$sdk/platforms/android-37.0/android.jar"
echo "ANDROID_HOME=$sdk" >> "$GITHUB_ENV"
echo "$tools" >> "$GITHUB_PATH"
if [[ "$mode" == emulator ]]; then
  echo "$sdk/emulator" >> "$GITHUB_PATH"
  echo "$sdk/platform-tools" >> "$GITHUB_PATH"
fi

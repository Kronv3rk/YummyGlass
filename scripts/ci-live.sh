#!/usr/bin/env bash
set -euo pipefail
if [[ "$RUN_REGRESSION" == true ]]; then
  bash scripts/ci-regression.sh
fi
if [[ "$RUN_LIVE_CATALOG" == true || "$RUN_LIVE_PLAYER" == true || "$RUN_ALPHA_SMOKE" == true ]]; then
  if [[ -z "$YUMMY_APPLICATION_TOKEN" ]]; then
    echo '::error::Set the YUMMY_APPLICATION_TOKEN repository variable before running live checks.'
    exit 1
  fi
  ./gradlew --no-daemon --no-build-cache :app:assembleDebug :app:assembleDebugAndroidTest
  if [[ "$RUN_REGRESSION" == true ]]; then
    # Offline APKs were signed by another CI runner. Remove only the two disposable test packages.
    adb uninstall dev.yummyglass.app.test
    adb uninstall dev.yummyglass.app
  fi
  adb install -r app/build/outputs/apk/debug/app-debug.apk
  adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
  if [[ "$RUN_LIVE_CATALOG" == true ]]; then
    adb shell am instrument -w -e class dev.yummyglass.app.LiveCatalogInstrumentedTest dev.yummyglass.app.test/androidx.test.runner.AndroidJUnitRunner | tee "$RUNNER_TEMP/live-catalog.log"
    test "$(python3 -B scripts/ci_checks.py instrumentation "$RUNNER_TEMP/live-catalog.log")" = 2
  fi
  if [[ "$RUN_LIVE_PLAYER" == true ]]; then
    [[ "$PLAYER_ANIME" == auto || "$PLAYER_ANIME" =~ ^[1-9][0-9]{0,9}$ ]]
    case "$PLAYER_HOST" in
      all) hosts=(player.aksor.tv alloha.yani.tv kodikplayer.com) ;;
      player.aksor.tv|alloha.yani.tv|kodikplayer.com) hosts=("$PLAYER_HOST") ;;
      *) echo '::error::Unsupported provider'; exit 1 ;;
    esac
    failed=0
    for host in "${hosts[@]}"; do
      log="$RUNNER_TEMP/live-player-$host.log"
      if adb shell am instrument -w -e class dev.yummyglass.app.LiveEmbeddedPlayerInstrumentedTest -e testLivePlayer true -e testAnime "$PLAYER_ANIME" -e testHost "$host" dev.yummyglass.app.test/androidx.test.runner.AndroidJUnitRunner | tee "$log" && test "$(python3 -B scripts/ci_checks.py instrumentation "$log")" = 1; then
        echo "Live player passed: $host"
      else
        echo "::error::Live player check failed: $host"
        failed=1
      fi
    done
    test "$failed" = 0
  fi
fi
if [[ "$RUN_ALPHA_SMOKE" == true ]]; then
  if [[ -z "$YUMMY_APPLICATION_TOKEN" ]]; then
    echo '::error::Set the YUMMY_APPLICATION_TOKEN repository variable before running alpha checks.'
    exit 1
  fi
  if [[ "$PERSISTENT_SIGNING" == true ]]; then
    apk=build/ci-alpha-signed/Yammi-beta.apk
  else
    apk=app/build/outputs/apk/alpha/app-alpha.apk
  fi
  sdk="$ANDROID_HOME/build-tools/36.0.0"
  test -s "$apk"
  "$sdk/apksigner" verify --verbose --print-certs "$apk" > "$RUNNER_TEMP/alpha-signature.txt"
  grep -Eq '^Verified using v[23].*scheme.*: true$' "$RUNNER_TEMP/alpha-signature.txt"
  "$sdk/aapt2" dump badging "$apk" > "$RUNNER_TEMP/alpha-package.txt"
  release=$(python3 -B scripts/ci_checks.py version app/build/outputs/apk/alpha/output-metadata.json "$RUNNER_TEMP/alpha-package.txt")
  read -r version code <<< "$release"
  printf '%s\n' "$version" > "$RUNNER_TEMP/yammi-version.txt"
  printf 'Checked APK version: %s (%s)\n' "$version" "$code"
  if grep -q '^application-debuggable' "$RUNNER_TEMP/alpha-package.txt"; then
    echo '::error::Alpha APK must not be debuggable'
    exit 1
  fi
  sha256sum "$apk"
  if [[ "$RUN_DRAFT_RELEASE" == true ]]; then
    previous=build/ci-alpha-signed/Yammi-previous.apk
    "$sdk/aapt2" dump badging "$previous" > "$RUNNER_TEMP/previous-package.txt"
    python3 -B scripts/ci_checks.py upgrade "$RUNNER_TEMP/previous-package.txt" "$RUNNER_TEMP/alpha-package.txt" "$PREVIOUS_RELEASE"
    "$sdk/apksigner" verify --verbose --print-certs "$previous" > "$RUNNER_TEMP/previous-signature.txt"
    previous_cert=$(sed -n 's/^Signer #1 certificate SHA-256 digest: //p' "$RUNNER_TEMP/previous-signature.txt")
    current_cert=$(sed -n 's/^Signer #1 certificate SHA-256 digest: //p' "$RUNNER_TEMP/alpha-signature.txt")
    [[ "$previous_cert" =~ ^[0-9a-f]{64}$ && "$previous_cert" == "$current_cert" ]]
    python3 -B scripts/alpha-upgrade.py "$previous" "$apk"
  else
    adb install -r "$apk"
    python3 -B scripts/alpha-smoke.py
  fi
  adb shell am instrument -w -e class dev.yummyglass.app.SignedPlayerSmokeInstrumentedTest -e testSignedPlayer true dev.yummyglass.app.test/androidx.test.runner.AndroidJUnitRunner | tee "$RUNNER_TEMP/signed-player.log"
  test "$(python3 -B scripts/ci_checks.py instrumentation "$RUNNER_TEMP/signed-player.log")" = 1
fi

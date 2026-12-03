#!/usr/bin/env bash
set -uo pipefail

adb wait-for-device
adb shell "rm -rf /data/local/tmp/oculi_e2e && mkdir -p /data/local/tmp/oculi_e2e" || true
adb shell "svc wifi enable && svc data enable && cmd connectivity airplane-mode disable" || true
adb logcat -c || true

E2E_EXIT=0
timeout 12m gradle --no-daemon connectedReleaseAndroidTest -Poculi.abiFilters=x86_64 -Poculi.testBuildType=release || E2E_EXIT=$?

mkdir -p e2e_screenshots
adb pull /data/local/tmp/oculi_e2e e2e_screenshots_tmp && mv e2e_screenshots_tmp/* e2e_screenshots/ || true
rm -rf e2e_screenshots_tmp

if [ "$E2E_EXIT" -eq 0 ]; then
  echo "=== Running E2E pass 2 with locale es-CO ==="
  adb shell "rm -rf /data/local/tmp/oculi_e2e && mkdir -p /data/local/tmp/oculi_e2e" || true
  adb shell "rm -f /sdcard/Download/barranquero_test* /sdcard/Pictures/guayacan_e2e*" || true
  adb shell "svc wifi enable && svc data enable && cmd connectivity airplane-mode disable" || true
  gradle --no-daemon installRelease installReleaseAndroidTest -Poculi.abiFilters=x86_64 -Poculi.testBuildType=release || E2E_EXIT=$?
  adb shell "pm grant org.gallelab.oculi android.permission.CAMERA || true"
  adb shell "cmd locale set-app-locales org.gallelab.oculi --locales es-CO" || true
  sleep 2
  INST_OUT=$(timeout 10m adb shell am instrument -w -r -e class org.gallelab.oculi.OculiE2ETest org.gallelab.oculi.test/androidx.test.runner.AndroidJUnitRunner 2>&1) || E2E_EXIT=$?
  echo "$INST_OUT"
  if ! echo "$INST_OUT" | grep -q "OK (1 test)"; then
    E2E_EXIT=1
  fi
  mkdir -p e2e_screenshots/es-CO
  adb pull /data/local/tmp/oculi_e2e e2e_screenshots_es_tmp && mv e2e_screenshots_es_tmp/* e2e_screenshots/es-CO/ || true
  rm -rf e2e_screenshots_es_tmp
fi

ls -laR e2e_screenshots/ || true
adb logcat -d > e2e_screenshots/logcat.txt || true

if [ "$E2E_EXIT" -ne 0 ]; then
  echo "=== LOGCAT CRASH / FATAL ==="
  grep -E "FATAL EXCEPTION|AndroidRuntime|SIGSEGV|SIGABRT|Process.*died|OculiE2ETest" e2e_screenshots/logcat.txt | tail -n 80 || true
  echo "connectedDebugAndroidTest failed with exit code $E2E_EXIT"
  exit "$E2E_EXIT"
fi

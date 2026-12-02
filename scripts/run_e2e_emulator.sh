#!/usr/bin/env bash
set -uo pipefail

adb wait-for-device
adb logcat -c || true

E2E_EXIT=0
gradle --no-daemon connectedDebugAndroidTest -Poculi.abiFilters=x86_64 || E2E_EXIT=$?

mkdir -p e2e_screenshots
adb exec-out run-as org.gallelab.oculi tar -C files/e2e_screenshots -cf - . 2>/dev/null | tar -C e2e_screenshots -xf - || true
ls -la e2e_screenshots/ || true
adb logcat -d > e2e_screenshots/logcat.txt || true

if [ "$E2E_EXIT" -ne 0 ]; then
  echo "=== LOGCAT CRASH / FATAL ==="
  grep -E "FATAL EXCEPTION|AndroidRuntime|SIGSEGV|SIGABRT|Process.*died|OculiE2ETest" e2e_screenshots/logcat.txt | tail -n 80 || true
  echo "connectedDebugAndroidTest failed with exit code $E2E_EXIT"
  exit "$E2E_EXIT"
fi

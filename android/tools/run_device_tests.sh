#!/usr/bin/env bash
# Install and run the actual artifacts from the build job; no Gradle/Maven here.
set -euo pipefail
apks="${1:?APK directory required}"
reports="${2:?report directory required}"
mkdir -p "$reports"
trap 'adb logcat -d -t 2000 > "$reports/logcat.txt" 2>&1 || true' EXIT
adb wait-for-device
adb install -t "$apks/app-debug.apk" | tee "$reports/install-app.log"
grep -Fxq Success "$reports/install-app.log"
adb install -t "$apks/app-debug-androidTest.apk" | tee "$reports/install-test.log"
grep -Fxq Success "$reports/install-test.log"
# am instrument may exit zero on a JUnit failure; validate every result and final status.
adb shell am instrument -w -r com.enaclee.enaverse.test/androidx.test.runner.AndroidJUnitRunner | tee "$reports/instrumentation.log"
python3 android/tools/check_instrumentation.py "$reports/instrumentation.log" --json "$reports/summary.json"

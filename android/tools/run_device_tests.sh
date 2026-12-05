#!/usr/bin/env bash
# Install and run the actual artifacts from the build job; no Gradle/Maven here.
set -euo pipefail
apks="${1:?APK directory required}"
reports="${2:?report directory required}"
mkdir -p "$reports"
trap 'adb logcat -d -s ENA_BENCH:I > "$reports/performance-fixture.txt" 2>&1 || true; adb logcat -d -t 2000 > "$reports/logcat.txt" 2>&1 || true' EXIT
adb wait-for-device
# Some older emulator images refuse logcat -c even after boot; preserve the run and collect bounded logs on exit.
if ! adb logcat -c 2>/dev/null; then echo "WARNING: could not clear logcat buffer; report may include emulator boot records." >&2; fi
pkg=com.enaclee.enaverse
if [[ "${GITHUB_REF:-}" == refs/heads/android-field-audit-r09-focused-terminal ]]; then
  pkg=com.enaclee.enaverse.preview
  original=previous-70010/ENAVERSE-70010-TEST.apk
  echo "82be84f55e4733ed8261e6dfb6fca6ea5605eab411367c563eaf9b3f3d9d7779  $original" | sha256sum -c -
  adb install -t "$original" | tee "$reports/install-original.log"
  grep -Fxq Success "$reports/install-original.log"
  adb shell run-as com.enaclee.enaverse mkdir -p files
  printf '%s' 'original-70010-preserved' | adb exec-in run-as com.enaclee.enaverse tee files/preview-coexist-marker.txt >/dev/null
fi
upgrade=false
if [[ -n "${3:-}" ]]; then
  bash android/tools/check_upgrade.sh "$3/app-debug.apk" "$apks/app-debug.apk" "$reports"
  upgrade=true
else
  adb install -t "$apks/app-debug.apk" | tee "$reports/install-app.log"
fi
grep -Fxq Success "$reports/install-app.log"
if [[ "$pkg" == com.enaclee.enaverse.preview ]]; then
  test "$(adb exec-out run-as com.enaclee.enaverse cat files/preview-coexist-marker.txt)" = original-70010-preserved
  adb shell run-as "$pkg" test ! -f files/preview-coexist-marker.txt
fi
adb install -t "$apks/app-debug-androidTest.apk" | tee "$reports/install-test.log"
grep -Fxq Success "$reports/install-test.log"
# am instrument may exit zero on a JUnit failure; validate every result and final status.
expected_sha="${GITHUB_SHA:?Expected checked-out commit is required}"
[[ "$expected_sha" =~ ^[0-9a-f]{40}$ ]]
adb shell am instrument -w -r -e expected_sha "$expected_sha" -e upgrade_fixture "$upgrade" "$pkg.test/androidx.test.runner.AndroidJUnitRunner" | tee "$reports/instrumentation.log"
python3 android/tools/check_instrumentation.py "$reports/instrumentation.log" --json "$reports/summary.json"
mkdir -p "$reports/workspace-screens"
for screen in market-offline market-chart-offline cscalp-offline export settings; do
  adb exec-out run-as "$pkg" cat "files/workspace-screens/$screen.png" > "$reports/workspace-screens/$screen.png"
  test -s "$reports/workspace-screens/$screen.png"
done

if [[ "$pkg" == com.enaclee.enaverse.preview ]]; then
  test "$(adb exec-out run-as com.enaclee.enaverse cat files/preview-coexist-marker.txt)" = original-70010-preserved
  echo "Original installed package and data marker retained through preview tests." > "$reports/coexistence.txt"
fi

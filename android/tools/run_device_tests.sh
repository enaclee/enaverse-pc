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
if [[ "${GITHUB_REF:-}" == refs/heads/android-field-audit-r09-focused-terminal || "${GITHUB_BASE_REF:-}" == android-field-audit-r09-focused-terminal ]]; then
  pkg=com.enaclee.enaverse.studio
  original=previous-70010/ENAVERSE-70010-TEST.apk
  echo "82be84f55e4733ed8261e6dfb6fca6ea5605eab411367c563eaf9b3f3d9d7779  $original" | sha256sum -c -
  adb install -t "$original" | tee "$reports/install-original.log"
  grep -Fxq Success "$reports/install-original.log"
  # Execute shell builtins inside the original app sandbox on both legacy and modern Android.
  adb shell -T "run-as com.enaclee.enaverse sh -c 'mkdir -p files && printf %s original-70010-preserved > files/preview-coexist-marker.txt'"
  check_original_marker() {
    local actual
    actual=$(adb shell -T "run-as com.enaclee.enaverse sh -c 'cat files/preview-coexist-marker.txt'" | tr -d '\r')
    if [[ "$actual" != original-70010-preserved ]]; then
      printf 'ERROR: original app data marker mismatch: %q\n' "$actual" >&2
      return 1
    fi
    echo "Original app data marker verified."
  }
  check_original_marker
fi
preview_coexist=false
if [[ "$pkg" == com.enaclee.enaverse.studio ]]; then
  legacy_pkg=com.enaclee.enaverse.preview
  previous_preview=previous-preview/ENAVERSE-70033-TEST.apk
  echo "75b31b76b88caf9a10227e2431f139b32f648267769fd991abb5ac90f5c905e1  $previous_preview" | sha256sum -c -
  adb install -t "$previous_preview" | tee "$reports/install-previous-preview.log"
  grep -Fxq Success "$reports/install-previous-preview.log"
  adb shell -T "run-as $legacy_pkg sh -c 'mkdir -p files databases && printf %s preview-70033-preserved > files/studio-upgrade-marker.txt'"
  fixture="$reports/studio-upgrade-fixture.db"
  python3 - "$fixture" <<'PYFIXTURE'
import sqlite3,sys
with sqlite3.connect(sys.argv[1]) as db:
    db.executescript("CREATE TABLE retained(m TEXT PRIMARY KEY, value TEXT); INSERT INTO retained VALUES ('linear:ETHUSDT','preserve existing evidence');")
PYFIXTURE
  fixture_sha=$(sha256sum "$fixture" | cut -d' ' -f1)
  # Use shell-v2 with PTY explicitly disabled for a byte-preserving stdin transfer.
  adb shell -T "run-as $legacy_pkg sh -c 'cat > databases/studio-upgrade-fixture.db'" < "$fixture"
  check_preview_data() {
    local marker actual
    marker=$(adb shell -T "run-as $legacy_pkg sh -c 'cat files/studio-upgrade-marker.txt'" | tr -d '\r')
    test "$marker" = preview-70033-preserved || { echo "ERROR: legacy preview marker mismatch" >&2; return 1; }
    actual=$(adb exec-out run-as "$legacy_pkg" cat databases/studio-upgrade-fixture.db | sha256sum | cut -d' ' -f1)
    test "$actual" = "$fixture_sha" || { echo "ERROR: legacy fixture checksum $actual differs from $fixture_sha" >&2; return 1; }
    echo "Legacy preview marker and SQLite bytes verified."
  }
  check_preview_data
  previous_studio=previous-studio/ENAVERSE-70034-STUDIO.apk
  echo "46745bebaab66171b10a4d4dc54124a7603e3a7a52eeff0a66922072a8e4ce5e  $previous_studio" | sha256sum -c -
  adb install -t "$previous_studio" | tee "$reports/install-70034.log"
  grep -Fxq Success "$reports/install-70034.log"
  adb shell -T "run-as $pkg sh -c 'mkdir -p files databases && printf %s live-70034-preserved > files/live35-upgrade-marker.txt'"
  adb shell -T "run-as $pkg sh -c 'cat > databases/live35-upgrade-fixture.db'" < "$fixture"
  check_studio_data() {
    local marker actual
    marker=$(adb shell -T "run-as $pkg sh -c 'cat files/live35-upgrade-marker.txt'" | tr -d '\r')
    test "$marker" = live-70034-preserved
    actual=$(adb exec-out run-as "$pkg" cat databases/live35-upgrade-fixture.db | sha256sum | cut -d' ' -f1)
    test "$actual" = "$fixture_sha"
    echo "70034 in-place upgrade marker and SQLite bytes verified."
  }
  check_studio_data
  previous_live=previous-live/ENAVERSE-70035-LIVE.apk
  echo "365f3850ba2cd385d3454283f8d825cfbaa22a6e0aba91069b664a1ed3cc9788  $previous_live" | sha256sum -c -
  adb install -r -t "$previous_live" | tee "$reports/install-70035.log"
  grep -Fxq Success "$reports/install-70035.log"
  check_studio_data > "$reports/70035-upgrade-preservation.txt"
  preview_coexist=true
fi
upgrade=false
if [[ -n "${3:-}" ]]; then
  bash android/tools/check_upgrade.sh "$3/app-debug.apk" "$apks/app-debug.apk" "$reports"
  upgrade=true
else
  adb install -r -t "$apks/app-debug.apk" | tee "$reports/install-app.log"
fi
grep -Fxq Success "$reports/install-app.log"
if [[ "$pkg" == com.enaclee.enaverse.studio ]]; then
  check_original_marker
  check_preview_data
  check_studio_data
  isolated=$(adb shell -T "run-as $pkg sh -c 'if [ -e files/preview-coexist-marker.txt ] || [ -e files/studio-upgrade-marker.txt ] || [ -e databases/studio-upgrade-fixture.db ]; then echo PRESENT; else echo ABSENT; fi'" | tr -d '\r')
  if [[ "$isolated" != ABSENT ]]; then
    printf 'ERROR: preview app sandbox isolation check: %q\n' "$isolated" >&2
    exit 1
  fi
  echo "Preview sandbox is separate from original app data."
fi
adb install -t "$apks/app-debug-androidTest.apk" | tee "$reports/install-test.log"
grep -Fxq Success "$reports/install-test.log"
# am instrument may exit zero on a JUnit failure; validate every result and final status.
expected_sha="${GITHUB_SHA:?Expected checked-out commit is required}"
[[ "$expected_sha" =~ ^[0-9a-f]{40}$ ]]
adb shell am instrument -w -r -e expected_sha "$expected_sha" -e upgrade_fixture "$upgrade" "$pkg.test/androidx.test.runner.AndroidJUnitRunner" | tee "$reports/instrumentation.log"
python3 android/tools/check_instrumentation.py "$reports/instrumentation.log" --json "$reports/summary.json"
mkdir -p "$reports/workspace-screens"
for screen in market-offline market-chart-offline cscalp-offline export settings design-dark design-light design-fullscreen gold-cfd mt5-setup; do
  adb exec-out run-as "$pkg" cat "files/workspace-screens/$screen.png" > "$reports/workspace-screens/$screen.png"
  test -s "$reports/workspace-screens/$screen.png"
done

if [[ "$pkg" == com.enaclee.enaverse.studio ]]; then
  check_original_marker
  echo "Original installed package and data marker retained through preview tests." > "$reports/coexistence.txt"
fi

if [[ "$preview_coexist" == true ]]; then
  check_studio_data > "$reports/70034-upgrade-preservation.txt"
  check_preview_data
  echo "Exact preview 70033 retained alongside Studio; marker and SQLite fixture bytes preserved through tests. No automatic history import." > "$reports/preview-coexistence-preservation.txt"
fi

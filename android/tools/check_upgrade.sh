#!/usr/bin/env bash
# Exact previous CI APK -> candidate debug upgrade. Only disposable emulator data is written.
set -euo pipefail
old="${1:?previous APK}"
new="${2:?candidate APK}"
reports="${3:?reports}"
pkg=com.enaclee.enaverse
case "${4:-70008}" in
  70008) prior=70008; next=70009; hash=b1379f7114fc31a46b5ac2c2503813330c5375e8e811a92f183af3c7e791c67e ;;
  70010) prior=70010; next=70011; hash=82be84f55e4733ed8261e6dfb6fca6ea5605eab411367c563eaf9b3f3d9d7779 ;;
  *) echo "Unsupported upgrade route"; exit 1 ;;
esac
echo "$hash  $old" | sha256sum -c -
adb install -t "$old" | tee "$reports/install-previous.log"
grep -Fxq Success "$reports/install-previous.log"
adb shell dumpsys package "$pkg" | grep -F "versionCode=$prior " > "$reports/previous-version.txt"
adb shell run-as "$pkg" mkdir -p databases files
printf '%s' "R06-old-$prior-data" | adb exec-in run-as "$pkg" tee files/r06-upgrade-marker.txt >/dev/null
fixture="$(mktemp)"
trap 'rm -f "$fixture"' EXIT
python3 - "$fixture" <<'PY'
import sqlite3,sys
with sqlite3.connect(sys.argv[1]) as db:
    db.executescript("""
    CREATE TABLE bars(m TEXT NOT NULL,t INTEGER NOT NULL,o REAL,h REAL,l REAL,c REAL,v REAL,PRIMARY KEY(m,t)) WITHOUT ROWID;
    CREATE TABLE forecasts(m TEXT NOT NULL,origin INTEGER NOT NULL,created INTEGER NOT NULL,path TEXT NOT NULL,lo TEXT,hi TEXT,expected REAL,actual REAL,actual_at INTEGER,PRIMARY KEY(m,origin)) WITHOUT ROWID;
    INSERT INTO bars VALUES ('linear:BTCUSDT',1800000000000,123,124,122,123.25,1);
    INSERT INTO forecasts(m,origin,created,path) VALUES ('linear:BTCUSDT',1800000060000,1800000060001,'124,125,126,127,128');
    PRAGMA user_version=1;
    """)
PY
adb exec-in run-as "$pkg" tee databases/r06-upgrade-fixture.db < "$fixture" >/dev/null
before="$(sha256sum "$fixture" | cut -d' ' -f1)"
test "$(adb exec-out run-as "$pkg" cat databases/r06-upgrade-fixture.db | sha256sum | cut -d' ' -f1)" = "$before"
# No uninstall, no pm clear, no downgrade.
adb install -r -t "$new" | tee "$reports/install-app.log"
grep -Fxq Success "$reports/install-app.log"
adb shell dumpsys package "$pkg" | grep -F "versionCode=$next " > "$reports/candidate-version.txt"
test "$(adb exec-out run-as "$pkg" cat files/r06-upgrade-marker.txt)" = "R06-old-$prior-data"
test "$(adb exec-out run-as "$pkg" cat databases/r06-upgrade-fixture.db | sha256sum | cut -d' ' -f1)" = "$before"
printf 'Previous exact APK installed; package update and fixture bytes preserved; migration follows in instrumentation.\n' > "$reports/upgrade-preservation.txt"

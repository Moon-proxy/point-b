#!/usr/bin/env bash
# Emulator smoke test: install the app, let it download the data pack, and take
# screenshots of the map, a search and a place card. Runs inside
# reactivecircus/android-emulator-runner.
set -uo pipefail
mkdir -p work/report
APK="${SMOKE_APK:-work/smoke/point-b-smoke-opengl.apk}"
PKG=app.pointb
shot() { adb exec-out screencap -p > "work/report/$1.png"; echo "screenshot $1: $(stat -c %s "work/report/$1.png") bytes"; }
# One string on purpose: the device shell re-parses it, so quotes inside survive.
launch() { adb shell "am start -n $PKG/.MainActivity $1" >/dev/null; }

if ! curl -fsSL -o /dev/null --max-time 60 "https://github.com/$GITHUB_REPOSITORY/releases/download/data/manifest.json"; then
  echo "SKIP: no data pack has been published yet, nothing to show on the map"
  exit 0
fi

adb install -r "$APK" || exit 1
adb shell pm grant "$PKG" android.permission.ACCESS_FINE_LOCATION || true
adb shell pm grant "$PKG" android.permission.ACCESS_COARSE_LOCATION || true
adb logcat -G 16M || true
adb logcat -c
adb shell am start -W -n "$PKG/.MainActivity"
sleep 8
shot 00-download

ready=0
for i in $(seq 1 100); do
  if adb logcat -d -s PointB:I | grep -q "map ready"; then ready=1; echo "map ready after ~$((i*5 + 8)) s"; break; fi
  sleep 5
done
if [ "$ready" != "1" ]; then
  echo "ERROR: the map never became ready"
  shot 99-not-ready
  adb logcat -d > work/report/logcat.txt
  exit 1
fi

sleep 15; shot 01-start-3d
launch "--es cam '51.0461,-114.0652,11.2,0'";    sleep 10; shot 02-city-overview
launch "--es cam '51.0440,-114.0700,14.2,0'";    sleep 10; shot 03-district-2d
launch "--es cam '51.0465,-114.0650,17.2,55'";   sleep 12; shot 04-streets-3d
launch "--es cam '50.9000,-113.9600,16.6,0'";    sleep 12; shot 05-suburb-housenumbers
launch "--es q 'tim hortons'";                   sleep 6;  shot 06-search-name
launch "--es q 'аптека'";                        sleep 6;  shot 07-search-category-ru
launch "--es q '800 macleod'";                   sleep 6;  shot 08-search-address
launch "--es q 'calgary tower' --ez pick true";  sleep 12; shot 09-place-card

# Control: the engine's own demo style with labels from the network. If its labels are
# missing too, the emulator's graphics stack cannot draw map text and the screenshots
# above say nothing about labels.
launch "--es style demo";                        sleep 25; shot 10-control-demo-style

applog() { adb logcat -d --pid="$(adb shell pidof -s $PKG | tr -d '\r')" > "work/report/$1" 2>/dev/null || adb logcat -d > "work/report/$1"; }
applog logcat.txt

grep -h -E "PointB|Mbgl" work/report/logcat.txt | tail -40
if grep -q "FATAL EXCEPTION" work/report/logcat.txt; then echo "ERROR: the app crashed"; exit 1; fi
echo "smoke test finished"

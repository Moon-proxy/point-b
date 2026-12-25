#!/usr/bin/env bash
# Emulator smoke test: install the app, let it download the data pack, and take
# screenshots of the map, searches, a place with its entrance, and routes. Runs inside
# reactivecircus/android-emulator-runner.
set -uo pipefail
mkdir -p work/report
APK=work/smoke/point-b-smoke.apk
PKG=app.pointb
shot() { adb exec-out screencap -p > "work/report/$1.png"; echo "screenshot $1: $(stat -c %s "work/report/$1.png") bytes"; }
# One string on purpose: the device shell re-parses it, so quotes inside survive.
launch() { adb shell "am start -n $PKG/.MainActivity $1" >/dev/null; }

if ! curl -fsSL -o work/manifest.json --max-time 60 "https://github.com/$GITHUB_REPOSITORY/releases/download/data/manifest.json"; then
  echo "SKIP: no data pack has been published yet, nothing to show on the map"
  exit 0
fi
echo "data pack: $(grep -o '"version": *"[^"]*"' work/manifest.json)"
HAS_ROUTING=0; grep -q "routing.tar.gz" work/manifest.json && HAS_ROUTING=1

adb install -r "$APK" || exit 1
adb shell pm grant "$PKG" android.permission.ACCESS_FINE_LOCATION || true
adb shell pm grant "$PKG" android.permission.ACCESS_COARSE_LOCATION || true
adb logcat -G 16M || true
adb logcat -c
# The emulator's own launcher sometimes stops answering, and Android then puts its "isn't
# responding" window over everything: it would cover every screenshot and take every key press.
adb shell settings put global hide_error_dialogs 1 || true
# A freshly booted emulator needs a moment before its network resolves names; the app's
# first start downloads the data pack, so wait for that rather than test an offline start.
for i in $(seq 1 45); do
  if adb shell ping -c 1 -W 2 github.com >/dev/null 2>&1; then echo "emulator network is up after ~$((i*2)) s"; break; fi
  sleep 2
done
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
# the line that names the sources of the map: on the map for a few seconds, then off it
launch "--es demo credits";                      sleep 2;  shot 01a-credits-shown
sleep 7;                                                   shot 01b-credits-gone
launch "--es cam '51.0461,-114.0652,11.2,0'";    sleep 10; shot 02-city-overview
launch "--es cam '51.0440,-114.0700,14.2,0'";    sleep 10; shot 03-district-2d
launch "--es cam '51.0465,-114.0650,17.2,55'";   sleep 12; shot 04-streets-3d
launch "--es cam '50.9000,-113.9600,16.6,0'";    sleep 12; shot 05-suburb-housenumbers
launch "--es q 'tim hortons'";                   sleep 6;  shot 06-search-name
launch "--es q 'аптека'";                        sleep 6;  shot 07-search-category-ru
launch "--es q '800 macleod'";                   sleep 6;  shot 08-search-address
launch "--es q 'calgary tower' --ez pick true";  sleep 12; shot 09-place-card
launch "--es q 't2g 2m3'";                       sleep 6;  shot 10-search-postal-code
launch "--es q '6455 macleod' --ez pick true";   sleep 10; shot 11-address-card
launch "--es cam '51.0440,-114.0700,15.5,0' --es chip fuel";            sleep 8;  shot 12-category-fuel
launch "--es q 'x'";                             sleep 3
launch "--es cam '51.0455,-114.0640,17.3,0' --es demo entrance";        sleep 9;  shot 13-entrance
sleep 1; shot 14-entrance-next-frame
launch "--es cam '50.9985,-114.0737,16.4,0' --es demo entrance";        sleep 9;  shot 14a-entrance-mall
launch "--es cam '51.0455,-114.0640,17.3,55' --es demo entrance";       sleep 9;  shot 14b-entrance-3d
launch "--es pin '51.0390,-114.0705'";           sleep 6;  shot 15-point-on-map
launch "--es route '51.0461,-114.0652;50.9020,-114.0660;auto'";         sleep 25; shot 16-route-car
launch "--es route '51.0461,-114.0652;51.0380,-114.0790;pedestrian'";   sleep 15; shot 17-route-walk
launch "--es route '51.0461,-114.0652;51.2920,-114.0140;bicycle'";      sleep 20; shot 18-route-bike-airdrie
launch "--es route '50.9390,-114.0560;50.8780,-114.0510;auto'";         sleep 14; shot 18a-route-alternatives
launch "--es demo alternative";                  sleep 6;  shot 18b-route-other-chosen
launch "--es route '51.0461,-114.0652;50.9020,-114.0660;auto'";         sleep 12
launch "--es cam '50.9560,-114.0710,14.6,0'";    sleep 9;  shot 19-route-traffic-lights
launch "--es cam '51.0100,-114.0700,12.4,0'";    sleep 9;  shot 20-cameras-and-incidents
launch "--es cam '50.9940,-114.0716,15.2,0' --es demo camera";          sleep 12; shot 21-camera-card
launch "--es demo incident";                     sleep 8;  shot 22-incident-card
launch "--es q 'x'";                             sleep 2
MOCK="https://raw.githubusercontent.com/$GITHUB_REPOSITORY/$GITHUB_SHA/ci/mock511/"
launch "--es key511 TEST --es base511 '$MOCK' --es cam '51.0500,-114.1200,9.6,0'";   sleep 14; shot 23-511-sample-data
# road works off (closures and incidents stay) and on again
launch "--es demo works";                        sleep 3;  shot 23b-511-no-road-works
launch "--es demo works";                        sleep 3
launch "--es route '51.0461,-114.0652;50.9020,-114.0660;auto'";         sleep 12
launch "--es demo trip";                         sleep 7;  shot 24-trip-start
sleep 9;  shot 25-trip-later
launch "--es demo lanes";                        sleep 3;  shot 25b-trip-lanes
sleep 25; shot 26-trip-further
launch "--es demo endtrip";                      sleep 4;  shot 27-trip-ended

# every place of a name on the map; the compass sits under the quick searches
launch "--es q 'x'";                             sleep 2
launch "--es cam '51.0461,-114.0652,15.5,0' --es q 'td bank'";          sleep 7;  shot 28-search-show-all-row
launch "--es demo showall";                      sleep 10; shot 29-all-found-on-map
adb shell input keyevent KEYCODE_BACK;           sleep 2
# house numbers of a small town (Carstairs) come from the address database
launch "--es cam '51.5600,-114.0974,17.0,0'";    sleep 11; shot 30-housenumbers-small-town
echo "small town: $(adb logcat -d -s PointB:I | grep -o 'house numbers on the screen: [0-9]*' | tail -1)"
# the night theme
launch "--es theme dark --es cam '51.0440,-114.0700,14.6,0'";           sleep 13; shot 31-dark-district
launch "--es cam '51.0465,-114.0650,17.0,55'";   sleep 11; shot 32-dark-streets-3d
launch "--es q 'tim hortons'";                   sleep 6;  shot 33-dark-search
launch "--es q 'x'";                             sleep 2
launch "--es demo settings";                     sleep 6;  shot 34-settings
sw=$(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1); sx=$(( ${sw%x*} / 2 )); sy=${sw#*x}
adb shell input swipe $sx $(( sy * 62 / 100 )) $sx $(( sy * 30 / 100 )) 500; sleep 2; shot 34a-settings-middle
adb shell input swipe $sx $(( sy * 62 / 100 )) $sx $(( sy * 20 / 100 )) 300; sleep 1
adb shell input swipe $sx $(( sy * 62 / 100 )) $sx $(( sy * 20 / 100 )) 300; sleep 2; shot 34b-settings-bottom
adb shell input keyevent KEYCODE_BACK;           sleep 2
# a trip past enforcement cameras, driven at 90 km/h
launch "--es route '50.9985,-114.0738;51.0462,-114.0577;auto'";         sleep 15; shot 35-route-past-cameras
launch "--es demo trip --ef speed 25";           sleep 9;  shot 36-trip-speeding
sleep 9;  shot 37-trip-camera
sleep 16
launch "--es demo endtrip";                      sleep 3
# the same watch without a route, in the light theme again
launch "--es theme light --es route '51.0672,-114.1050;51.0672,-114.0700;auto'";       sleep 15
launch "--es demo drive --ef speed 25";          sleep 14; shot 38-free-drive
sleep 12
adb shell input keyevent KEYCODE_BACK;           sleep 2

# a starred place, the list of favourites
launch "--es q 'calgary tower' --ez pick true";  sleep 7
launch "--es demo fav";                          sleep 3;  shot 39-place-starred
launch "--es demo favlist";                      sleep 4;  shot 40-favourites
launch "--es q 'x'";                             sleep 2
# who is in a building
launch "--es q '500 4 Avenue SW' --ez pick true"; sleep 8; shot 41-building-card
launch "--es demo orgs";                         sleep 5;  shot 42-building-organisations
launch "--es q 'x'";                             sleep 2
adb shell input keyevent KEYCODE_BACK;           sleep 2
# a category shows the places of the district on the screen, then of a wider area
launch "--es cam '51.0440,-114.0700,14.6,0' --es chip cafe";            sleep 8;  shot 43-category-district
adb shell input keyevent KEYCODE_BACK;           sleep 2   # closes the list, the category stays on the map
launch "--es cam '51.0440,-114.0700,11.5,0'";    sleep 9;  shot 44-category-wider
launch "--es q 'x'";                             sleep 2
# roofs and trees in 3D by day (a wooded park), lit windows by night
launch "--es cam '51.0105,-114.2075,16.8,60'";   sleep 13; shot 45-trees-3d
launch "--es cam '50.9080,-114.0150,16.8,60'";   sleep 13; shot 45a-trees-3d-fish-creek
launch "--es cam '51.0375,-114.1310,17.3,60'";   sleep 10; shot 46-roofs-3d
launch "--es theme dark --es cam '51.0465,-114.0650,16.9,60'";          sleep 13; shot 47-night-windows
launch "--es cam '51.0105,-114.2075,16.8,60'";   sleep 13; shot 48-night-trees
# a route through side streets: stop signs on it; then a trip, to see the line behind the car go
launch "--es theme light --es route '51.0372,-114.1318;51.0262,-114.1085;auto'";       sleep 16; shot 49-route-stop-signs
launch "--es demo trip";                         sleep 9;  shot 50-trip-tail-erased
sleep 6;  shot 51-trip-tail-erased-later
launch "--es demo endtrip";                      sleep 3
adb shell input keyevent KEYCODE_BACK;           sleep 2
# a clean map by default; chosen groups of places on demand
launch "--es cam '51.0440,-114.0700,15.6,0'";    sleep 9;  shot 53-clean-map
launch "--es layers 'food,cafe'";                sleep 7;  shot 54-map-with-chosen-groups
launch "--es layers ''";                         sleep 3
# a tapped building: its outline on the flat map, a glowing block in 3D
launch "--es cam '51.04430,-114.06310,17.4,0'";  sleep 9
launch "--es demo tapcentre";                    sleep 6;  shot 55-building-outline
adb shell input keyevent KEYCODE_BACK;           sleep 2
launch "--es cam '51.04430,-114.06310,17.0,55'"; sleep 10
launch "--es demo tapcentre";                    sleep 6;  shot 56-building-outline-3d
adb shell input keyevent KEYCODE_BACK;           sleep 2
# a residential street: pitched roofs and the city's trees in 3D, the same trees as dots on the flat map
launch "--es cam '51.0375,-114.1310,17.6,60'";   sleep 13; shot 57-roofs-and-trees-3d
# a tap on a house among houses that the map keeps as one shape: only that house is outlined
launch "--es cam '51.03738,-114.13162,17.8,45'"; sleep 9
launch "--es demo tapcentre";                    sleep 6;  shot 57b-house-card-3d
adb shell input keyevent KEYCODE_BACK;           sleep 2
launch "--es cam '51.0375,-114.1310,16.6,60'";   sleep 12; shot 57c-roofs-trip-zoom
# the trees from close by; then zooming out and in a few times, as fingers do: how long the map
# and the screen's thread made anyone wait is written to the log
launch "--es cam '51.0105,-114.2075,18.6,58'";   sleep 13; shot 57k-trees-close-up
launch "--es cam '51.0375,-114.1310,18.6,55'";   sleep 12
launch "--es demo zoomtest";                     sleep 14
# downtown from afar and from close by: the towers keep their height, they only fade in
launch "--es cam '51.0468,-114.0665,15.15,55'";  sleep 10; shot 57g-downtown-fading-in
launch "--es cam '51.0468,-114.0665,15.9,55'";   sleep 10; shot 57h-downtown-solid
# a tap on a small shop: the card is the shop, not "a house", with its address and the way by car
launch "--es cam '50.963673,-114.059267,17.5,0'"; sleep 10
launch "--es demo tapcentre";                    sleep 8;  shot 57i-shop-card
adb shell input keyevent KEYCODE_BACK;           sleep 2
# a tap on a mall: the card says which building it is
launch "--es cam '50.9982,-114.0735,16.0,0'";    sleep 10
launch "--es demo tapcentre";                    sleep 7;  shot 57f-mall-card
adb shell input keyevent KEYCODE_BACK;           sleep 2
# the floors of Chinook Centre, mapped room by room
launch "--es cam '50.9982,-114.0735,17.2,0'";    sleep 10
launch "--es pin '50.9982,-114.0735'";           sleep 5
launch "--es demo plan";                         sleep 8;  shot 57d-floor-plan
launch "--es demo floorup";                      sleep 4;  shot 57e-floor-plan-upper
launch "--es demo planclose";                    sleep 4
launch "--es cam '51.0375,-114.1310,17.4,0'";    sleep 9;  shot 58-trees-flat-map
# aerial imagery with the roads and labels over it
launch "--es sat on --es cam '51.0466,-114.0649,16.6,0'";               sleep 18; shot 59-satellite-streets
launch "--es cam '51.0440,-114.0900,12.0,0'";    sleep 14; shot 60-satellite-city

# The home: a place becomes the home from its card, and the "Дом" button routes there at once.
launch "--es sat off --es theme light --es pin '51.0375,-114.1310'";       sleep 6
launch "--es demo sethome";                      sleep 3;  shot 61-home-set
adb emu geo fix -114.0652 51.0461 >/dev/null 2>&1 || true
launch "--es demo home";                         sleep 4
adb emu geo fix -114.0652 51.0462 >/dev/null 2>&1 || true
sleep 14; shot 62-route-home

# The trip history: two trips to places found by the search; after that the empty search box
# offers them, the latest first, and a tap on one builds the route to it at once.
launch "--es q 'calgary tower' --ez pick true";  sleep 10
launch "--es demo routehere";                    sleep 12
launch "--es demo trip";                         sleep 5
launch "--es demo endtrip";                      sleep 3
# the same place on two more days: a place visited often, which gets its mark on the map
launch "--es demo nextday";                      sleep 1
launch "--es demo trip";                         sleep 5
launch "--es demo endtrip";                      sleep 3
launch "--es demo nextday";                      sleep 1
launch "--es demo trip";                         sleep 5
launch "--es demo endtrip";                      sleep 3
launch "--es q '6455 macleod' --ez pick true";   sleep 10
launch "--es demo routehere";                    sleep 12
launch "--es demo trip";                         sleep 5
launch "--es demo endtrip";                      sleep 3
launch "--es demo noroute";                      sleep 3
launch "--es q 'x'";                             sleep 2
adb shell input keyevent KEYCODE_BACK;           sleep 2
launch "--es demo history";                      sleep 4;  shot 62a-trip-history
launch "--es demo historygo";                    sleep 12; shot 62b-route-from-history
launch "--es demo noroute";                      sleep 3
launch "--es cam '51.0443,-114.0631,16.3,0'";    sleep 9;  shot 62f-often-visited-mark
# The settings in the light theme, from the top to the bottom
launch "--es demo noroute";                      sleep 3
launch "--es demo settings";                     sleep 5;  shot 62c-settings-light
sw=$(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1); sx=$(( ${sw%x*} / 2 )); sy=${sw#*x}
adb shell input swipe $sx $(( sy * 62 / 100 )) $sx $(( sy * 30 / 100 )) 500; sleep 2; shot 62d-settings-light-middle
adb shell input swipe $sx $(( sy * 62 / 100 )) $sx $(( sy * 20 / 100 )) 300; sleep 1
adb shell input swipe $sx $(( sy * 62 / 100 )) $sx $(( sy * 20 / 100 )) 300; sleep 2; shot 62e-settings-light-bottom
adb shell input keyevent KEYCODE_BACK;           sleep 2

# A window half as tall, as in a split screen: the position stays in the free part of the map.
size=$(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1)
w=${size%x*}; h=${size#*x}
adb shell input keyevent KEYCODE_BACK;           sleep 2
launch "--es demo locate";                       sleep 6;  shot 63-locate-full
adb shell wm size "${w}x$((h / 2))";             sleep 5
adb emu geo fix -114.0652 51.0461 >/dev/null 2>&1 || true
launch "--es demo locate";                       sleep 6;  shot 64-locate-half
launch "--es route '51.0461,-114.0652;50.9020,-114.0660;auto'";          sleep 14
launch "--es demo trip";                         sleep 9;  shot 65-trip-half
launch "--es demo endtrip";                      sleep 3;  shot 66-after-trip-half
adb shell wm size reset;                         sleep 4
launch "--es sat off";                           sleep 8
# the recorded voice says two warnings; TomTom: a key that is not valid, then the flow layer
launch "--es demo sayrec";                       sleep 14
launch "--es demo keycheck";                     sleep 12
# The traffic of a route comes from tiles the app asks for itself, with the traffic switched
# off for the map: made-up tiles in TomTom's shape (ci/mockflow) stand in for TomTom here.
MOCKFLOW="https://raw.githubusercontent.com/$GITHUB_REPOSITORY/$GITHUB_SHA/ci/mockflow/"
launch "--es flowtiles '$MOCKFLOW' --es route '51.0461,-114.0652;51.0380,-114.0900;auto'"; sleep 18; shot 66a-route-traffic-of-its-own
launch "--es cam '51.0425,-114.0770,15.6,0'";    sleep 8;  shot 66b-route-traffic-closer
launch "--es flowtiles ''";                      sleep 2
launch "--es demo noroute";                      sleep 3
# with a route on the map the traffic lines stay under it: the route is always seen whole
launch "--es route '51.0461,-114.0652;51.0380,-114.0900;auto'";          sleep 12
launch "--es demo flowtest";                     sleep 8;  shot 67-flow-layer
# traffic made up along the route: the slow stretches are painted on the route's own line
launch "--es demo jamtest";                      sleep 6;  shot 67c-route-jams
# the end of the route is said aloud
launch "--es demo arrive";                       sleep 6
launch "--es demo noroute";                      sleep 5
# the app's own update: as if this were version 0.1.0, find the newest release, download it,
# check it and hand it to the installer (its confirmation is cancelled: the release is for arm64)
adb shell appops set $PKG REQUEST_INSTALL_PACKAGES allow || true
launch "--es demo updatecheck";                  sleep 12; shot 68-update-offer
adb shell input keyevent KEYCODE_BACK;           sleep 2
launch "--es demo updateget"
for i in $(seq 1 36); do
  sleep 5
  if adb logcat -d -s PointB:I PointB:W | grep -q -E "app update: (waiting for the user|failed|installer answered)"; then break; fi
done
sleep 3; shot 69-update-confirm
adb shell input keyevent KEYCODE_BACK;           sleep 3
# the offline voice: download the model, load the engine, say a phrase
launch "--es demo voice";                        sleep 100; shot 52-after-voice
# the three languages: the screen is made again in each; the settings, a building's card, a spoken warning
launch "--es lang en";                           sleep 16
launch "--es demo settings";                     sleep 5;  shot 70-settings-en
adb shell input keyevent KEYCODE_BACK;           sleep 2
launch "--es cam '50.9982,-114.0735,16.0,0'";    sleep 9
launch "--es demo tapcentre";                    sleep 7;  shot 71-mall-card-en
adb shell input keyevent KEYCODE_BACK;           sleep 2
launch "--es demo saysample";                    sleep 8
launch "--es lang uk";                           sleep 16
launch "--es demo settings";                     sleep 5;  shot 72-settings-uk
adb shell input keyevent KEYCODE_BACK;           sleep 2
launch "--es demo saysample";                    sleep 8
launch "--es route '51.0461,-114.0652;50.9020,-114.0660;auto'";          sleep 14; shot 73-route-uk
launch "--es lang ru";                           sleep 14; shot 74-back-to-russian

# the map of the whole province: asked for, it comes down behind the map of Calgary, then it is
# shown; an address and a route far from Calgary; then back to Calgary's map, and the big one is deleted
launch "--es area alberta";                      sleep 8;  shot 75-alberta-downloading
for i in $(seq 1 100); do
  sleep 5
  if adb logcat -d -s PointB:I PointB:W | grep -q -E "map area: alberta(, shown from now on| did not come)"; then break; fi
done
sleep 25;                                                  shot 76-alberta-first-look
launch "--es cam '54.6,-114.8,4.7,0'";           sleep 14; shot 77-alberta-whole
launch "--es cam '53.5461,-113.4938,13.5,0'";    sleep 14; shot 78-edmonton
launch "--es q '10220 104 avenue'";              sleep 8;  shot 79-edmonton-address
launch "--es q 'x'";                             sleep 2
launch "--es route '51.0461,-114.0652;53.5461,-113.4938;auto'";          sleep 45; shot 80-route-to-edmonton
launch "--es demo noroute";                      sleep 4
launch "--es area calgary";                      sleep 22; shot 81-back-to-calgary
launch "--es area delete";                       sleep 6

# Public transport: the stops of the data pack on the map and the timetable of one of them; then
# the live data (made-up feeds in the city's shape, ci/mocktransit, made for a moment the app is
# told): live times at the stop, buses and trains on the map, the card of one, the settings.
MOCKTRANSIT="https://raw.githubusercontent.com/$GITHUB_REPOSITORY/$GITHUB_SHA/ci/mocktransit/"
launch "--es theme light --es cam '51.0455,-114.0655,16.8,0'";            sleep 12; shot 90-transit-stops
launch "--es demo stop";                         sleep 6;  shot 91-stop-card-timetable
launch "--es transitfeeds '$MOCKTRANSIT' --el transittime 1798300000 --es demo transiton"; sleep 14; shot 92-stop-card-live
adb shell input keyevent KEYCODE_BACK;           sleep 2
launch "--es cam '51.0455,-114.0655,14.7,0'";    sleep 9;  shot 93-buses-on-the-map
launch "--es cam '51.0455,-114.0655,15.6,50'";   sleep 10; shot 93a-buses-3d
launch "--es demo bus";                          sleep 5;  shot 94-bus-card
adb shell input keyevent KEYCODE_BACK;           sleep 2
launch "--es demo transitoff";                   sleep 3;  shot 95-buses-off

applog() { adb logcat -d --pid="$(adb shell pidof -s $PKG | tr -d '\r')" > "work/report/$1" 2>/dev/null || adb logcat -d > "work/report/$1"; }
applog logcat.txt
# a crash leaves its story in the crash buffer, whatever process it was
adb logcat -d -b crash > work/report/crash.txt 2>/dev/null || true
if [ -s work/report/crash.txt ]; then echo "--- crash buffer:"; head -60 work/report/crash.txt; fi

grep -h "PointB" work/report/logcat.txt | tail -20
if grep -q "FATAL EXCEPTION" work/report/logcat.txt; then echo "ERROR: the app crashed"; exit 1; fi
# The engine reports how many labels it placed; zero means fonts or label layers are broken.
if ! grep -q -E "diag: labels placed=[1-9]" work/report/logcat.txt; then echo "ERROR: no map labels were placed"; exit 1; fi
if [ "$HAS_ROUTING" = "1" ]; then
  routes=$(grep -c "PointB.*route: " work/report/logcat.txt)
  echo "routes built: $routes"
  if [ "$routes" -lt 3 ]; then echo "ERROR: expected 3 routes"; grep -h "PointB.*rout" work/report/logcat.txt | tail -20; exit 1; fi
  grep -q "entrance shown" work/report/logcat.txt || echo "WARNING: no entrance was shown"
  grep -q -E "route: .* lights [0-9]+" work/report/logcat.txt || echo "WARNING: traffic lights were not counted (data pack without them?)"
else
  echo "NOTE: the published data pack has no routing graph yet; routes were not checked"
fi
grep -q -E "traffic: [0-9]+ incidents, [1-9][0-9]* cameras" work/report/logcat.txt || echo "WARNING: the live incidents and cameras did not load"
grep -q "camera picture [0-9]" work/report/logcat.txt || echo "WARNING: no camera picture was shown"
grep -q "511: 3 events, 3 road conditions, 2 cameras" work/report/logcat.txt || { echo "ERROR: the 511 sample data was not read as expected"; grep -h "PointB.*511" work/report/logcat.txt | tail -5; exit 1; }
grep -q "trip started" work/report/logcat.txt || { echo "ERROR: the trip did not start"; exit 1; }
grep -q "alternative 1:" work/report/logcat.txt || echo "WARNING: the engine offered no alternative route in the test"
grep -q -E "show all 'td bank': [1-9][0-9]+ places" work/report/logcat.txt || { echo "ERROR: 'show all on the map' found nothing"; exit 1; }
grep -q -E "house numbers on the screen: [1-9]" work/report/logcat.txt || { echo "ERROR: no house numbers were drawn"; exit 1; }
grep -q "theme: dark" work/report/logcat.txt && grep -q -E "map ready, data .*, dark" work/report/logcat.txt || { echo "ERROR: the dark theme was not applied"; exit 1; }
grep -h -o "PointB.*speech engine.*" work/report/logcat.txt | tail -1
grep -h -o "enforcement cameras in the data pack: [0-9]*" work/report/logcat.txt | tail -1
grep -h -o "limits: .*" work/report/logcat.txt | tail -2
grep -h -o "drive: .*" work/report/logcat.txt | sort | uniq -c | sort -rn | head -12
grep -h -o "say: .*" work/report/logcat.txt | sort -u | head -8
grep -h -o "free drive: .*" work/report/logcat.txt | sort -u | head -8
if grep -q -E "enforcement cameras in the data pack: [1-9]" work/report/logcat.txt; then
  grep -q "drive: camera ahead" work/report/logcat.txt || { echo "ERROR: no camera warning on a route that passes cameras"; exit 1; }
  grep -q "say: Камера на" work/report/logcat.txt || { echo "ERROR: the camera warning was not spoken"; exit 1; }
  grep -q "say: Вы едете быстрее" work/report/logcat.txt || { echo "ERROR: speeding towards a speed camera was not announced"; exit 1; }
else
  echo "WARNING: the published data pack has no enforcement cameras yet"
fi
if [ "$HAS_ROUTING" = "1" ]; then
  grep -q -E "limits: [0-9.]+ of" work/report/logcat.txt || { echo "ERROR: the speed limits of the route were not read"; exit 1; }
  grep -q "drive: speeding" work/report/logcat.txt || { echo "ERROR: no speeding signal at 90 km/h in the city"; exit 1; }
  grep -q "free drive: the limit here is [1-9]" work/report/logcat.txt || echo "WARNING: no speed limit was found while driving without a route"
fi
grep -h -o "favourites: [0-9]*" work/report/logcat.txt | tail -1
grep -h -o "building of .*" work/report/logcat.txt | tail -2
grep -h -o "route signs: .*" work/report/logcat.txt | sort | uniq -c | tail -6
grep -h -o "trees: .*" work/report/logcat.txt | tail -3
grep -q -E "trees: .* KB, close-up" work/report/logcat.txt || { echo "ERROR: the trees were not made for a close look"; exit 1; }
grep -h -o "zoom test: .*" work/report/logcat.txt | head -3
grep -h -o "slow: .*" work/report/logcat.txt | sort | uniq -c | sort -rn | head -8
grep -q "zoom test: " work/report/logcat.txt || echo "WARNING: the zoom test did not finish"
grep -h -o "neural voice: .*" work/report/logcat.txt | tail -6
grep -h -o "voice download: .*\|voice pack.*" work/report/logcat.txt | tail -3
grep -q "favourites: 1" work/report/logcat.txt || { echo "ERROR: a place was not added to favourites"; exit 1; }
grep -h -o "home: .*\|locate: .*\|trip camera: .*" work/report/logcat.txt | sort | uniq -c | head -20
grep -h -o "window [0-9x]* dp: .*" work/report/logcat.txt | uniq | head -6
grep -q "dp: compact panels" work/report/logcat.txt || { echo "ERROR: a half-height window did not get the compact panels"; exit 1; }
grep -q "home: set" work/report/logcat.txt || { echo "ERROR: a place was not made the home"; exit 1; }
grep -q "home: route asked" work/report/logcat.txt || { echo "ERROR: the home button did not ask for a route"; exit 1; }
grep -h -o "buttons: .*" work/report/logcat.txt | sort | uniq -c
grep -q "buttons: 6 round ones over the map, dark with a rim" work/report/logcat.txt || { echo "ERROR: the round buttons got no rim in the dark theme"; exit 1; }
grep -h -o "rims: .*" work/report/logcat.txt | sort | uniq -c
grep -q -E "rims: on \\(the search box [1-9][0-9]* px, [1-9][0-9]* of [0-9]+ chips, dark\\)" work/report/logcat.txt || { echo "ERROR: the search box and the chips got no rim in the dark theme"; exit 1; }
if grep -q -E "rims: (mixed|on .*light|off .*[1-9][0-9]* chips, dark)" work/report/logcat.txt; then echo "ERROR: the rims of the search box and the chips do not follow the theme"; exit 1; fi
grep -h -o "credits: .*" work/report/logcat.txt | head -6
grep -q "credits: on the map for [5-9] s: © OpenStreetMap" work/report/logcat.txt || { echo "ERROR: the sources of the map were not named on it when it opened"; exit 1; }
grep -q "credits: off the map" work/report/logcat.txt || { echo "ERROR: the line of the sources stayed on the map"; exit 1; }
grep -h -o "transit: .*" work/report/logcat.txt | head -24
if grep -q "transit: [1-9][0-9]* stops on the map" work/report/logcat.txt; then
  grep -q "transit: stop 5299 " work/report/logcat.txt || echo "WARNING: the stop nearest to the test's place is not 5299 any more"
  grep -q -E "transit: departures at [0-9]+: [0-9]+ lines, [1-9] of them live" work/report/logcat.txt || { echo "ERROR: the stop did not show the live times of its buses"; exit 1; }
  grep -q -E "transit: [1-9][0-9]* buses and trains on the road, [1-9][0-9]* of them on the map" work/report/logcat.txt || { echo "ERROR: no buses were drawn on the map from the live feed"; exit 1; }
  grep -q "transit: card of '" work/report/logcat.txt || { echo "ERROR: the card of a bus did not open"; exit 1; }
else
  echo "ERROR: no stops of public transport were drawn (does the data pack have them?)"; exit 1
fi
grep -h -o "history: .*" work/report/logcat.txt | head -8
grep -q -i -E "history: 1 places, the latest: calgary tower.*, visited on 3 days" work/report/logcat.txt || { echo "ERROR: three trips to a place on three days were not counted as three visits"; exit 1; }
grep -h -o "often: .*" work/report/logcat.txt | head -4
grep -q "often: 1 places visited often are marked on the map" work/report/logcat.txt || { echo "ERROR: the place visited often did not get its mark on the map"; exit 1; }
grep -q "history: 2 places, the latest: 6455 " work/report/logcat.txt || { echo "ERROR: the two trips were not kept in the trip history"; exit 1; }
grep -q -E "history: shown, 2 places, the first: 6455 " work/report/logcat.txt || { echo "ERROR: the trip history was not shown under the search box, the latest trip first"; exit 1; }
grep -q -i "history: route to 'calgary tower" work/report/logcat.txt || { echo "ERROR: a tap on a place of the history did not ask for the route to it"; exit 1; }
if grep -q "history: [0-9]* places, the latest: B, visited" work/report/logcat.txt; then echo "ERROR: a route of the tests got into the trip history"; exit 1; fi
grep -q -E "building of .*: [0-9]+ organisations" work/report/logcat.txt || { echo "ERROR: no organisations were found for a downtown address"; exit 1; }
grep -q -E "trees: .* [1-9][0-9]* KB" work/report/logcat.txt || { echo "ERROR: no trees were planted"; exit 1; }
grep -q -E "trees: [1-9][0-9]* of the city" work/report/logcat.txt || echo "WARNING: the data pack has no city trees yet"
grep -h -o "houses: .*" work/report/logcat.txt | head -12
grep -h -o "route cameras: .*" work/report/logcat.txt | sort | uniq -c | sort -rn | head -6
grep -h -o "lanes shown: .*" work/report/logcat.txt | sort | uniq -c | head -4
grep -h -o "building outline: .*\|building card: .*" work/report/logcat.txt | head -8
grep -q "building card: " work/report/logcat.txt || { echo "ERROR: a tapped house did not get its card"; exit 1; }
grep -h -o "buildings described in the data pack: .*" work/report/logcat.txt | tail -1
grep -q -E "building card: '[^']*Chinook" work/report/logcat.txt || echo "WARNING: the tapped mall was not called by its name"
grep -h -o "plan: .*\|plan of .*\|plan floor .*\|organisations by floor: .*" work/report/logcat.txt | head -10
grep -q -E "plan of '.*': [1-9][0-9]* parts on [1-9] floors" work/report/logcat.txt || { echo "ERROR: the floor plan of the mall did not open"; exit 1; }
grep -q -E "plan floor [0-9.-]+: [1-9][0-9]* rooms" work/report/logcat.txt || { echo "ERROR: no rooms were drawn on the floor plan"; exit 1; }
grep -q "lanes shown: 4, to follow 2" work/report/logcat.txt || { echo "ERROR: the lanes row was not shown"; exit 1; }
grep -q "route cameras: [1-9]" work/report/logcat.txt || { echo "ERROR: no route counted its enforcement cameras"; exit 1; }
grep -h -o "building outline: .*" work/report/logcat.txt | tail -3
grep -q "houses: source and 2 layers added" work/report/logcat.txt || { echo "ERROR: the houses source was not added"; exit 1; }
grep -q -E "houses: tile at zoom 1[56], [1-9][0-9]* houses" work/report/logcat.txt || { echo "ERROR: no houses were built for the tiles of a residential street"; exit 1; }
grep -q "building outline:" work/report/logcat.txt || { echo "ERROR: a tapped building was not outlined"; exit 1; }
grep -q "satellite: true" work/report/logcat.txt || { echo "ERROR: the satellite view was not switched on"; exit 1; }
grep -h -o "recorded voice: .*\|TomTom key check: .*\|traffic flow: .*" work/report/logcat.txt | sort | uniq -c | sort -rn | head -12
grep -q -E "recorded voices: f1:115 f2:115 m1:115 m2:115; uk f1:92 f2:92 m1:92 m2:92" work/report/logcat.txt || { echo "ERROR: the recorded voices are not all in the app"; exit 1; }
grep -q -E "recorded voice: 4 pieces, [0-9.]+ s: Камера контролю швидкості, обмеження шістдесят, через чотириста метрів, знімає ззаду" work/report/logcat.txt || { echo "ERROR: the recorded Ukrainian voice did not say a camera warning"; exit 1; }
grep -q -E "recorded voice: 3 pieces, [0-9.]+ s: Камера на шестьдесят" work/report/logcat.txt || { echo "ERROR: the recorded voice did not say a camera warning"; exit 1; }
grep -q -E "recorded voice: 2 pieces, [0-9.]+ s: Вы едете быстрее" work/report/logcat.txt || { echo "ERROR: the recorded voice did not say the speeding warning"; exit 1; }
grep -q "TomTom key check: refused" work/report/logcat.txt || echo "WARNING: TomTom did not refuse a made-up key (no network?)"
grep -q "traffic flow: on, classic" work/report/logcat.txt || { echo "ERROR: the TomTom flow layer was not added"; exit 1; }
if grep -q "traffic flow: .*over the route" work/report/logcat.txt; then echo "ERROR: the traffic lines were put over the route and hide it"; exit 1; fi
grep -q "traffic flow: on, classic, our own lines, under the buildings" work/report/logcat.txt || { echo "ERROR: the traffic lines of our own were not switched on"; exit 1; }
grep -h -o "route jams: .*" work/report/logcat.txt | head -8
grep -q -E "route jams: [1-9][0-9]* slow stretches on the route, [0-9]+ m of [0-9]+; [0-9]+ routes looked at with [1-9][0-9]* traffic lines, [1-9][0-9]+ steps matched; traffic of [1-9][0-9]* tiles at zoom 14 \([0-9]+ asked, [1-9][0-9]* came" work/report/logcat.txt || { echo "ERROR: the route did not find its slow stretches in traffic tiles it asked for itself"; exit 1; }
grep -q -E "route jams: [1-9] slow stretches on the route" work/report/logcat.txt || { echo "ERROR: the made-up jams were not painted on the route"; exit 1; }
grep -q -E "recorded voice: 1 pieces, [0-9.]+ s: Вы у места назначения" work/report/logcat.txt || { echo "ERROR: the end of the route was not said by the recorded voice"; exit 1; }
grep -q -E "building card: '[^']*Chinook.*, address of its" work/report/logcat.txt || { echo "ERROR: the mall's card has no address"; exit 1; }
grep -q -E "building card: 'Circle K' \(Продукты.*, address of its" work/report/logcat.txt || { echo "ERROR: the small shop was not called by its name, kind and address"; exit 1; }
grep -h -o "place card: by car .*" work/report/logcat.txt | head -3
grep -q "place card: by car " work/report/logcat.txt || echo "WARNING: no card showed the way by car"
grep -h -o "map area: .*\|map ready, data .*\|data update: .*" work/report/logcat.txt | tail -16
grep -q -E "map area: alberta is [0-9]+ MB to download" work/report/logcat.txt || { echo "ERROR: the size of the map of Alberta was not learnt"; exit 1; }
grep -q -E "map ready, data [0-9.-]+ \(alberta\)" work/report/logcat.txt || { echo "ERROR: the map of Alberta was not downloaded and shown"; exit 1; }
grep -h -o "route: [0-9.]* km, .*" work/report/logcat.txt | tail -3
grep -q -E "route: (2[5-9][0-9]|3[0-9][0-9])\.[0-9] km" work/report/logcat.txt || { echo "ERROR: no route from Calgary to Edmonton with the map of Alberta"; exit 1; }
grep -h -o "search: [0-9]* found, the first: 10220 104 .*" work/report/logcat.txt | tail -2
grep -q -E "search: [0-9]+ found, the first: 10220 104 Avenue.*Edmonton" work/report/logcat.txt || echo "WARNING: the Edmonton address was not the first one found"
grep -q "map area: calgary, already on the phone" work/report/logcat.txt || { echo "ERROR: the app did not go back to the map of Calgary"; exit 1; }
grep -q -E "map area: alberta taken off the phone, [1-9][0-9]+ MB freed" work/report/logcat.txt || { echo "ERROR: the map of Alberta was not deleted"; exit 1; }
grep -h -o "language: .*\|voice sample .*\|road works: .*" work/report/logcat.txt | head -14
grep -q "road works: hidden, 0 drawn" work/report/logcat.txt || { echo "ERROR: road works were not hidden"; exit 1; }
grep -q -E "road works: shown, [1-9] drawn" work/report/logcat.txt || { echo "ERROR: road works did not come back"; exit 1; }
grep -q "language: en (Settings)" work/report/logcat.txt || { echo "ERROR: the screen was not made again in English"; exit 1; }
grep -q "language: uk (Налаштування)" work/report/logcat.txt || { echo "ERROR: the screen was not made again in Ukrainian"; exit 1; }
grep -q "voice sample (uk): Камера контролю швидкості, обмеження шістдесят" work/report/logcat.txt || { echo "ERROR: the Ukrainian warning was not said"; exit 1; }
[ "$(grep -c "language: ru (Настройки)" work/report/logcat.txt)" -ge 2 ] || { echo "ERROR: the screen did not come back to Russian"; exit 1; }
grep -h -o "app update: .*" work/report/logcat.txt | head -8
if grep -q -E "app update: [0-9.]+ available" work/report/logcat.txt; then
  grep -q -E "app update: downloaded [0-9.]+, [0-9]+ MB, checked" work/report/logcat.txt || { echo "ERROR: the new version was not downloaded and checked"; exit 1; }
  grep -q -E "app update: (waiting for the user to confirm|installer answered)" work/report/logcat.txt || { echo "ERROR: the installer did not answer"; exit 1; }
else
  echo "WARNING: GitHub could not be asked for the newest version (no network or its limit)"
fi
if grep -q "voice pack installed" work/report/logcat.txt; then
  grep -q "neural voice: engine loaded" work/report/logcat.txt || { echo "ERROR: the offline voice engine did not load"; exit 1; }
  grep -q -E "neural voice: [0-9.]+ s of speech" work/report/logcat.txt || { echo "ERROR: the offline voice did not speak"; exit 1; }
else
  echo "WARNING: the voice pack was not downloaded in time"
fi
echo "smoke test finished"

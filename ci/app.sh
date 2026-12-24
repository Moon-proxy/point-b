#!/usr/bin/env bash
# Builds the APK, publishes it as a GitHub release and prepares an x86_64 build
# for the emulator smoke test. Runs in the "app" workflow.
set -euo pipefail
VER="0.1.${GITHUB_RUN_NUMBER:-0}"
mkdir -p work/report work/smoke

# Private signing key from repository secrets when configured, otherwise the
# development key in ci/ (see ci/README.md).
if [ -n "${POINTB_KEYSTORE_B64:-}" ]; then
  echo "$POINTB_KEYSTORE_B64" | base64 -d > "$RUNNER_TEMP/pointb.p12"
  export POINTB_KEYSTORE="$RUNNER_TEMP/pointb.p12"
  echo "signing with the private key from secrets"
else
  unset POINTB_KEYSTORE POINTB_KEYSTORE_PASSWORD POINTB_KEY_ALIAS
  echo "signing with the development key"
fi

echo "=== every text is there in Russian, English and Ukrainian"
python3 tools/check_strings.py app/src/main/res

echo "=== style is generated from tools/make_style.py; fail if the committed copy is stale"
python3 tools/make_style.py /tmp/style.json >/dev/null
cmp /tmp/style.json app/src/main/assets/style.json
cmp /tmp/style-dark.json app/src/main/assets/style-dark.json
cmp /tmp/style-sat.json app/src/main/assets/style-sat.json

# Stripping the native libraries needs an NDK; use the newest one installed on the runner.
NDK_VER="$(ls "${ANDROID_HOME:-/usr/local/lib/android/sdk}/ndk" 2>/dev/null | sort -V | tail -1 || true)"
echo "NDK for stripping: ${NDK_VER:-none}"
GRADLE_NDK=""; [ -n "$NDK_VER" ] && GRADLE_NDK="-PpointbNdk=$NDK_VER"

echo "=== release build (arm64-v8a)"
# the offline speech engine
SHERPA="2.0.3"
mkdir -p app/libs
[ -s "app/libs/sherpa-onnx-$SHERPA.aar" ] || curl -fL --retry 4 --retry-delay 10 -sS \
  -o "app/libs/sherpa-onnx-$SHERPA.aar" \
  "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$SHERPA/sherpa-onnx-$SHERPA.aar"
ls -la app/libs

./gradlew --no-daemon --console=plain :app:assembleRelease $GRADLE_NDK
APK="$(ls app/build/outputs/apk/release/*.apk | head -1)"
cp "$APK" "work/point-b-$VER.apk"
ls -la "work/point-b-$VER.apk"
unzip -l "work/point-b-$VER.apk" | grep -E "\.so$" || true
if [ "$(stat -c %s "work/point-b-$VER.apk")" -gt 90000000 ]; then
  echo "ERROR: the APK is far too big; native libraries were probably not stripped"
  exit 1
fi

echo "=== emulator build (x86_64)"
./gradlew --no-daemon --console=plain :app:assembleDebug -PpointbAbis=x86_64 $GRADLE_NDK
cp app/build/outputs/apk/debug/*.apk work/smoke/point-b-smoke.apk
ls -la work/smoke/

if [ "${PUBLISH:-true}" = "true" ]; then
  echo "=== publish release v$VER"
  # whatsnew.txt: what is new in this version, in the user's words; the app shows it before updating
  if [ -s whatsnew.txt ]; then NOTES=(--notes-file whatsnew.txt); else NOTES=(--notes "Исправления и улучшения."); fi
  # update.json describes the release to the app itself: it reads this file to learn of a new version
  python3 - "$VER" "work/point-b-$VER.apk" > work/update.json <<'PYEOF'
import json, os, sys
ver, apk = sys.argv[1], sys.argv[2]
notes = open("whatsnew.txt", encoding="utf-8").read().strip() if os.path.exists("whatsnew.txt") else ""
print(json.dumps({"version": ver, "apk": os.path.basename(apk), "size": os.path.getsize(apk), "notes": notes},
                 ensure_ascii=False, indent=1))
PYEOF
  cat work/update.json
  gh release create "v$VER" "work/point-b-$VER.apk" work/update.json --title "Point B $VER" --latest "${NOTES[@]}"
  # keep the last 5 app releases (tags like v0.1.47 only: "voice" and "data" hold what the app downloads)
  gh release list --limit 100 --json tagName,createdAt \
      --jq '[.[] | select(.tagName | test("^v[0-9]"))] | sort_by(.createdAt) | reverse | .[5:] | .[].tagName' \
    | while read -r old; do [ -n "$old" ] && gh release delete "$old" --yes --cleanup-tag || true; done
fi
echo "version=$VER" > work/report/version.txt

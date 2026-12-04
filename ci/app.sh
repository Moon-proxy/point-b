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

echo "=== style is generated from tools/make_style.py; fail if the committed copy is stale"
python3 tools/make_style.py /tmp/style.json >/dev/null
cmp /tmp/style.json app/src/main/assets/style.json

echo "=== release build (arm64-v8a)"
./gradlew --no-daemon --console=plain :app:assembleRelease
APK="$(ls app/build/outputs/apk/release/*.apk | head -1)"
cp "$APK" "work/point-b-$VER.apk"
ls -la "work/point-b-$VER.apk"

echo "=== emulator builds (x86_64), one per map engine backend"
./gradlew --no-daemon --console=plain :app:assembleDebug -PpointbAbis=x86_64
cp app/build/outputs/apk/debug/*.apk work/smoke/point-b-smoke-opengl.apk
./gradlew --no-daemon --console=plain :app:assembleDebug -PpointbAbis=x86_64 -PpointbRenderer=vulkan
cp app/build/outputs/apk/debug/*.apk work/smoke/point-b-smoke-vulkan.apk
ls -la work/smoke/

if [ "${PUBLISH:-true}" = "true" ]; then
  echo "=== publish release v$VER"
  gh release create "v$VER" "work/point-b-$VER.apk" --title "Point B $VER" --latest \
    --notes "Android APK (arm64). Install the file on the phone; map data downloads on first start."
  # keep the last 5 app releases
  gh release list --limit 100 --json tagName,createdAt \
      --jq '[.[] | select(.tagName | startswith("v"))] | sort_by(.createdAt) | reverse | .[5:] | .[].tagName' \
    | while read -r old; do [ -n "$old" ] && gh release delete "$old" --yes --cleanup-tag || true; done
fi
echo "version=$VER" > work/report/version.txt

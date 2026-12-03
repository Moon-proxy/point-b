# CI helpers

- `data.sh` — builds the offline data pack (workflow `data`).
- `app.sh` — builds the APK and publishes a release (workflow `app`).
- `smoke.sh` — emulator smoke test with screenshots.
- `report.sh` — pushes the log tail and small artefacts of a run to the `ci-*` branches.

## Signing

`pointb-dev.p12` is a **development** signing key and is public on purpose
(password `pointb-dev`). It only exists so that every build is signed with the same
key and updates install over each other.

To sign with a private key instead, add these repository secrets; the `app`
workflow picks them up automatically:

- `POINTB_KEYSTORE_B64` — base64 of a PKCS12 keystore
- `POINTB_KEYSTORE_PASSWORD`
- `POINTB_KEY_ALIAS`

Switching keys means uninstalling the app once (Android refuses an update signed
with a different key).

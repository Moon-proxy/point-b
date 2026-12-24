#!/usr/bin/env bash
# Mirrors the offline voice model into this repository's "voice" release, file by file, with a
# manifest the app reads. The app downloads it once and speaks without a network afterwards.
#
# Model: Supertonic 3 (Supertone Inc.), the int8 ONNX export published by the sherpa-onnx project.
# Its weights are under the OpenRAIL-M licence; the licence text is published next to the files.
set -euo pipefail

MODEL="sherpa-onnx-supertonic-3-tts-int8-2026-05-11"
SRC="https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/$MODEL.tar.bz2"
W="${RUNNER_TEMP:-/tmp}/voice"
mkdir -p "$W" && cd "$W"

curl -fL --retry 4 --retry-delay 10 -sS -o model.tar.bz2 "$SRC"
tar xjf model.tar.bz2
cd "$MODEL"
FILES="duration_predictor.int8.onnx text_encoder.int8.onnx vector_estimator.int8.onnx vocoder.int8.onnx tts.json unicode_indexer.bin voice.bin"
python3 - $FILES <<'PY'
import hashlib, json, os, sys
files = []
for name in sys.argv[1:]:
    h = hashlib.sha256()
    with open(name, "rb") as fh:
        for chunk in iter(lambda: fh.read(1 << 20), b""):
            h.update(chunk)
    files.append({"name": name, "size": os.path.getsize(name), "sha256": h.hexdigest()})
manifest = {"version": "supertonic-3-int8-2026-05-11", "engine": "supertonic", "voices": 10,
            "female": [0, 1, 2, 3, 4], "male": [5, 6, 7, 8, 9], "languages": ["ru", "en"], "files": files}
json.dump(manifest, open("voice.json", "w"), indent=1)
print(json.dumps(manifest, indent=1))
PY
cat > NOTES.md <<'TXT'
Offline voice for Point B: Supertonic 3 by Supertone Inc. (https://github.com/supertone-inc/supertonic),
int8 ONNX export from the sherpa-onnx project (https://github.com/k2-fsa/sherpa-onnx).
The model weights are released under the OpenRAIL-M licence (see MODEL-LICENSE.txt and
https://huggingface.co/Supertone/supertonic-3/blob/main/LICENSE); the sample code is MIT.
TXT
cp LICENSE MODEL-LICENSE.txt
REPO="${GITHUB_REPOSITORY:-Moon-proxy/point-b}"
# never the "latest" release: the app looks for its own updates under that name
gh release view voice -R "$REPO" >/dev/null 2>&1 || gh release create voice -R "$REPO" --title "Offline voice" --notes-file NOTES.md --latest=false
gh release upload voice -R "$REPO" --clobber $FILES voice.json MODEL-LICENSE.txt
gh release edit voice -R "$REPO" --notes-file NOTES.md --latest=false >/dev/null
echo "voice pack published"

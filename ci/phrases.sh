#!/usr/bin/env bash
# Records the voice assistant's phrases with open Russian voices, rates the voices and keeps the
# best ones (tools/make_phrases.py). The result goes to the report branch ci-phrases; the chosen
# packs are then copied into app/src/main/assets/phrases by hand, after listening to the sample.
set -euo pipefail
sudo apt-get -qq update >/dev/null && sudo apt-get -qq install -y ffmpeg >/dev/null
python3 -m pip install -q --upgrade pip
python3 -m pip install -q torch torchaudio --index-url https://download.pytorch.org/whl/cpu
python3 -m pip install -q numpy pyyaml librosa soundfile vosk vosk-tts
mkdir -p work/report
python3 tools/make_phrases.py work/report

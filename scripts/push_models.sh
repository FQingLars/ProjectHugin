#!/usr/bin/env bash
# Push T-One, Supertonic and Piper model files into a debuggable Hugin build on a connected device.
#
# Usage:
#   ANDROID_SERIAL=<serial> scripts/push_models.sh
#
# Override local asset locations with TONE_MODEL, SUPERTONIC_DIR, PIPER_ROOT and PIPER_VOICE if needed.
set -euo pipefail

ADB="${ADB:-adb}"
if [[ -n "${ANDROID_SERIAL:-}" ]]; then
  ADB="$ADB -s $ANDROID_SERIAL"
fi

PKG="${HUGIN_PACKAGE:-dev.fqinglars.hugin}"
TONE_MODEL="${TONE_MODEL:-$HOME/Xtend/Projects/Sirin-Voice-Assistant/models/t-one/tone_model.onnx}"
SUPERTONIC_DIR="${SUPERTONIC_DIR:-$HOME/Xtend/Projects/supertonic/assets}"
PIPER_VOICE="${PIPER_VOICE:-ru_RU-irina-medium}"
PIPER_ROOT="${PIPER_ROOT:-$HOME/.cache/hugin/models/piper}"
PIPER_DIR="$PIPER_ROOT/$PIPER_VOICE"
TMP="/data/local/tmp/hugin-models"

if [[ ! -f "$TONE_MODEL" ]]; then
  echo "T-One model not found: $TONE_MODEL" >&2
  exit 1
fi
if [[ ! -f "$SUPERTONIC_DIR/onnx/tts.json" ]]; then
  echo "Supertonic assets not found in: $SUPERTONIC_DIR/onnx" >&2
  exit 1
fi

fetch_piper() {
  python3 - "$PIPER_VOICE" "$PIPER_DIR" <<'PY'
import concurrent.futures
import json
import pathlib
import sys
import urllib.parse
import urllib.request

voice, outdir = sys.argv[1], pathlib.Path(sys.argv[2])
repo = "csukuangfj/vits-piper-" + voice
outdir.mkdir(parents=True, exist_ok=True)
api = "https://huggingface.co/api/models/" + repo + "/tree/main?recursive=true"
request = urllib.request.Request(api, headers={"User-Agent": "hugin"})
data = json.load(urllib.request.urlopen(request, timeout=30))
wanted = [
    item["path"]
    for item in data
    if item["type"] == "file"
    and (
        item["path"].endswith(".onnx")
        or item["path"] == "tokens.txt"
        or item["path"].endswith(".onnx.json")
        or item["path"].startswith("espeak-ng-data/")
    )
]

def download(path):
    dest = outdir / path
    dest.parent.mkdir(parents=True, exist_ok=True)
    if dest.is_file() and dest.stat().st_size > 0:
        return
    url = "https://huggingface.co/" + repo + "/resolve/main/" + urllib.parse.quote(path)
    request = urllib.request.Request(url, headers={"User-Agent": "hugin"})
    with urllib.request.urlopen(request, timeout=120) as response, open(dest, "wb") as output:
        while True:
            block = response.read(131072)
            if not block:
                break
            output.write(block)

with concurrent.futures.ThreadPoolExecutor(max_workers=8) as executor:
    list(executor.map(download, wanted))
print("Piper model ready:", outdir)
PY
}

if [[ ! -f "$PIPER_DIR/$PIPER_VOICE.onnx" || ! -f "$PIPER_DIR/tokens.txt" || ! -f "$PIPER_DIR/espeak-ng-data/phondata" ]]; then
  echo "Piper model missing, downloading $PIPER_VOICE..."
  fetch_piper
fi

$ADB shell "rm -rf $TMP && mkdir -p $TMP/t-one $TMP/supertonic/onnx $TMP/supertonic/voice_styles"
$ADB push "$TONE_MODEL" "$TMP/t-one/tone_model.onnx"
$ADB push "$SUPERTONIC_DIR/onnx/." "$TMP/supertonic/onnx/"
$ADB push "$SUPERTONIC_DIR/voice_styles/M1.json" "$TMP/supertonic/voice_styles/M1.json"

$ADB shell "run-as $PKG sh -c 'mkdir -p files/models/t-one files/models/supertonic/onnx files/models/supertonic/voice_styles && cp $TMP/t-one/tone_model.onnx files/models/t-one/ && cp $TMP/supertonic/onnx/* files/models/supertonic/onnx/ && cp $TMP/supertonic/voice_styles/* files/models/supertonic/voice_styles/'"

tar -C "$PIPER_ROOT" -czf /tmp/hugin-piper.tar.gz "$PIPER_VOICE"
$ADB push /tmp/hugin-piper.tar.gz /data/local/tmp/hugin-piper.tar.gz
$ADB shell run-as $PKG mkdir -p files/models/piper
$ADB shell run-as $PKG tar -xzf /data/local/tmp/hugin-piper.tar.gz -C files/models/piper
$ADB shell rm -f /data/local/tmp/hugin-piper.tar.gz
$ADB shell "rm -rf $TMP"
$ADB shell "run-as $PKG ls -lh files/models/piper/$PIPER_VOICE | head"

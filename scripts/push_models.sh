#!/usr/bin/env bash
# Push T-One and Supertonic model files into a debuggable Hugin build on a connected device.
#
# Usage:
#   ANDROID_SERIAL=<serial> scripts/push_models.sh
#
# Override local asset locations with TONE_MODEL and SUPERTONIC_DIR if needed.
set -euo pipefail

ADB="${ADB:-adb}"
if [[ -n "${ANDROID_SERIAL:-}" ]]; then
  ADB="$ADB -s $ANDROID_SERIAL"
fi

PKG="${HUGIN_PACKAGE:-dev.fqinglars.hugin}"
TONE_MODEL="${TONE_MODEL:-$HOME/Xtend/Projects/Sirin-Voice-Assistant/models/t-one/tone_model.onnx}"
SUPERTONIC_DIR="${SUPERTONIC_DIR:-$HOME/Xtend/Projects/supertonic/assets}"
TMP="/data/local/tmp/hugin-models"

if [[ ! -f "$TONE_MODEL" ]]; then
  echo "T-One model not found: $TONE_MODEL" >&2
  exit 1
fi
if [[ ! -f "$SUPERTONIC_DIR/onnx/tts.json" ]]; then
  echo "Supertonic assets not found in: $SUPERTONIC_DIR/onnx" >&2
  exit 1
fi

$ADB shell "rm -rf $TMP && mkdir -p $TMP/t-one $TMP/supertonic/onnx $TMP/supertonic/voice_styles"
$ADB push "$TONE_MODEL" "$TMP/t-one/tone_model.onnx"
$ADB push "$SUPERTONIC_DIR/onnx/." "$TMP/supertonic/onnx/"
$ADB push "$SUPERTONIC_DIR/voice_styles/M1.json" "$TMP/supertonic/voice_styles/M1.json"

$ADB shell "run-as $PKG sh -c 'mkdir -p files/models/t-one files/models/supertonic/onnx files/models/supertonic/voice_styles && cp $TMP/t-one/tone_model.onnx files/models/t-one/ && cp $TMP/supertonic/onnx/* files/models/supertonic/onnx/ && cp $TMP/supertonic/voice_styles/* files/models/supertonic/voice_styles/ && rm -rf $TMP && ls -lh files/models/t-one files/models/supertonic/onnx'"

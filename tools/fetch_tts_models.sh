#!/usr/bin/env bash
# Fetch the sherpa-onnx Android engine + Kokoro/Piper models for Callion's neural voice.
# Run ONCE on a developer / CI machine. The app itself never downloads anything (no INTERNET).
#
#   tools/fetch_tts_models.sh            # engine + Kokoro (int8, multi-lang v1.0) + Piper (VCTK, 109 speakers)
#   KOKORO=kokoro-int8-en-v0_19 tools/fetch_tts_models.sh   # smaller Kokoro (11 voices, no af_heart)
#
# Produces:
#   third_party/sherpa-onnx/sherpa-onnx.aar          (or kotlin-api/ + jniLibs/ if no AAR is published)
#   tts_assets/src/main/assets/tts/{kokoro,piper}/   (+ manifest.json with SHA-256 per file)
#   build/tts-import/{kokoro,piper}.zip               (for Rules › Import voice model on test phones)
#
# Hosts used: github.com + its release-asset CDN (objects/release-assets.githubusercontent.com),
# and raw.githubusercontent.com only for the no-AAR fallback.
set -euo pipefail
cd "$(dirname "$0")/.."

SHERPA_VERSION="${SHERPA_VERSION:-1.12.40}"
KOKORO="${KOKORO:-kokoro-int8-multi-lang-v1_0}"
PIPER="${PIPER:-vits-piper-en_GB-vctk-medium}"
REL="https://github.com/k2-fsa/sherpa-onnx/releases/download"
WORK="build/tts-download"
mkdir -p "$WORK" third_party/sherpa-onnx tts_assets/src/main/assets/tts build/tts-import

fetch() { # url dest
  [ -s "$2" ] && { echo "  cached $(basename "$2")"; return 0; }
  echo "  GET $1"
  curl -fL --retry 3 --retry-delay 2 -o "$2.part" "$1" && mv "$2.part" "$2"
}

echo "== sherpa-onnx $SHERPA_VERSION (Android)"
if ! fetch "$REL/v$SHERPA_VERSION/sherpa-onnx-$SHERPA_VERSION.aar" third_party/sherpa-onnx/sherpa-onnx.aar 2>/dev/null; then
  rm -f third_party/sherpa-onnx/sherpa-onnx.aar.part
  echo "  no AAR asset for v$SHERPA_VERSION; using jniLibs tarball + Kotlin API source"
  fetch "$REL/v$SHERPA_VERSION/sherpa-onnx-v$SHERPA_VERSION-android.tar.bz2" "$WORK/android.tar.bz2"
  rm -rf third_party/sherpa-onnx/jniLibs && mkdir -p third_party/sherpa-onnx/jniLibs
  tar -xjf "$WORK/android.tar.bz2" -C "$WORK"
  cp -r "$(find "$WORK" -type d -name jniLibs | head -1)"/* third_party/sherpa-onnx/jniLibs/
  mkdir -p third_party/sherpa-onnx/kotlin-api
  fetch "https://raw.githubusercontent.com/k2-fsa/sherpa-onnx/v$SHERPA_VERSION/sherpa-onnx/kotlin-api/Tts.kt" third_party/sherpa-onnx/kotlin-api/Tts.kt
fi

model() { # tarball-name family
  local name="$1" family="$2" dest="tts_assets/src/main/assets/tts/$2"
  echo "== $family: $name"
  fetch "$REL/tts-models/$name.tar.bz2" "$WORK/$name.tar.bz2"
  rm -rf "$WORK/$name" "$dest"
  tar -xjf "$WORK/$name.tar.bz2" -C "$WORK"
  mkdir -p "$(dirname "$dest")" && mv "$WORK/$name" "$dest"
  python3 -I tools/make_tts_manifest.py "$dest" "$family" "$name"
  (cd "$dest/.." && rm -f "../../../../../build/tts-import/$family.zip" && zip -qr "../../../../../build/tts-import/$family.zip" "$family")
}

if ! model "$KOKORO" kokoro; then
  echo "  $KOKORO unavailable, falling back to kokoro-int8-en-v0_19"; model kokoro-int8-en-v0_19 kokoro
fi
model "$PIPER" piper

echo
du -sh tts_assets/src/main/assets/tts/* third_party/sherpa-onnx 2>/dev/null || true
echo "Done. Build with:"
echo "  ./gradlew :app:assembleDebug -PbundleTtsModels=true -Pabis=arm64-v8a   # sideload APK with models inside"
echo "  ./gradlew :app:bundleRelease                                         # AAB: models in the tts_assets install-time pack"

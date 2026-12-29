#!/usr/bin/env bash
set -euo pipefail

# Build libtinyasr.a for Android arm64-v8a and download English + Hindi model packs.
# Requires: Rust toolchain + `rustup target add aarch64-linux-android` + Android NDK.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ANDROID_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
TINYASR_DIR="${TINYASR_DIR:-$ANDROID_DIR/../../tinyasr}"
OUT_DIR="$ANDROID_DIR/app/src/main/cpp/prebuilt/arm64-v8a"
MODELS_OUT="$ANDROID_DIR/app/src/main/assets/tinyasr"

if ! command -v cargo >/dev/null 2>&1; then
  echo "error: cargo not found" >&2
  exit 1
fi

if [[ ! -d "$TINYASR_DIR" ]]; then
  echo "error: tinyasr repo not found at $TINYASR_DIR (set TINYASR_DIR)" >&2
  exit 1
fi

echo "Building tinyasr staticlib (c-api) for aarch64-linux-android..."
rustup target add aarch64-linux-android
cargo build --manifest-path "$TINYASR_DIR/Cargo.toml" \
  --target aarch64-linux-android \
  --release \
  --features c-api \
  --lib

mkdir -p "$OUT_DIR" "$MODELS_OUT"
cp "$TINYASR_DIR/target/aarch64-linux-android/release/libtinyasr.a" "$OUT_DIR/libtinyasr.a"
cp "$TINYASR_DIR/include/tinyasr.h" "$OUT_DIR/tinyasr.h"

echo "Downloading English + Hindi TinyASR model packs..."
for pack in en-es-it-pt.tzf hi-mr-ur.tzf silero_vad.onnx tinypar.tpar tinylid.bin; do
  if [[ ! -f "$MODELS_OUT/$pack" ]]; then
    curl -fsSL "https://raw.githubusercontent.com/dkaraush/tinyasr/main/models/${pack}.gz" -o "$MODELS_OUT/${pack}.gz"
    gunzip -f "$MODELS_OUT/${pack}.gz"
  fi
done

echo "Done:"
ls -lh "$OUT_DIR/libtinyasr.a" "$MODELS_OUT/"

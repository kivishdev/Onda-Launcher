#!/bin/sh
set -eu

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
OUT_DIR="$ROOT_DIR/app/src/main/jniLibs"
NDK_DIR="${ANDROID_NDK_HOME:-${ANDROID_SDK_ROOT:-/opt/android/sdk}/ndk/28.2.13676358}"
TOOLCHAIN="$NDK_DIR/toolchains/llvm/prebuilt/linux-x86_64/bin"
API_LEVEL=24

export PATH="$HOME/.cargo/bin:$PATH"

build_target() {
  RUST_TARGET="$1"
  ABI="$2"
  LINKER="$TOOLCHAIN/$3"
  AR_BIN="$TOOLCHAIN/llvm-ar"

  echo "==> Building libonda_engine.so for $ABI ($RUST_TARGET)"
  ENV_TARGET=$(echo "$RUST_TARGET" | tr '[:lower:]-' '[:upper:]_')
  export "CARGO_TARGET_${ENV_TARGET}_LINKER=$LINKER"
  export "RUSTFLAGS=-C link-arg=-Wl,-z,max-page-size=16384"

  cargo build --manifest-path "$SCRIPT_DIR/Cargo.toml" --release --target "$RUST_TARGET"

  mkdir -p "$OUT_DIR/$ABI"
  cp "$SCRIPT_DIR/target/$RUST_TARGET/release/libonda_engine.so" "$OUT_DIR/$ABI/libonda_engine.so"
}

build_target "aarch64-linux-android" "arm64-v8a" "aarch64-linux-android${API_LEVEL}-clang"

echo "==> Compiled .so library:"
ls -lh "$OUT_DIR"/arm64-v8a/libonda_engine.so

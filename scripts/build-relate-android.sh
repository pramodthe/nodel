#!/usr/bin/env bash
# Builds Relate by Neo4j's C ABI (relate-ffi, Apache-2.0) for Android arm64 and copies librelate_ffi.so into
# app/src/main/jniLibs/arm64-v8a/. Brain2's context graph runs on this engine through the vendored Java client
# (app/src/main/java/ai/relatedb, with third_party/relate/android-nativeloader.patch applied).
#
# Relate needs no source changes for Android: the Rust workspace cross-compiles as-is with cargo-ndk.
# Requirements: Android NDK r30 (sdkmanager "ndk;30.0.16248370"), rustup, git.
# Usage: scripts/build-relate-android.sh [work_dir]
set -euo pipefail

RELATE_REF="${RELATE_REF:-main}"   # verified at 0f70589 (1.2.1)
NDK="${ANDROID_NDK_HOME:-$HOME/Library/Android/sdk/ndk/30.0.16248370}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="${1:-$ROOT/build/relate}"
OUT="$ROOT/app/src/main/jniLibs"

mkdir -p "$WORK"
if [ ! -d "$WORK/src" ]; then
  git clone --depth 1 --branch "$RELATE_REF" https://github.com/relatedb/relate.git "$WORK/src"
fi
cd "$WORK/src"
rustup target add aarch64-linux-android            # the toolchain itself is pinned by rust-toolchain.toml
command -v cargo-ndk >/dev/null || cargo install cargo-ndk --locked
# Remap local paths out of the binary (no home directory or build path in panic locations), then strip symbols.
export RUSTFLAGS="${RUSTFLAGS:-} --remap-path-prefix=$HOME=/home --remap-path-prefix=$WORK=/build"
ANDROID_NDK_HOME="$NDK" cargo ndk -t arm64-v8a -P 31 -o "$OUT" build -p relate-ffi --release
"$NDK/toolchains/llvm/prebuilt/$(ls "$NDK/toolchains/llvm/prebuilt" | head -1)/bin/llvm-strip" --strip-unneeded "$OUT/arm64-v8a/librelate_ffi.so"
ls -lh "$OUT/arm64-v8a/librelate_ffi.so"

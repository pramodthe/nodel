#!/bin/bash
# Builds Nodel's bridge to gliner-rs (GLiNER2.5 entity extraction on the phone's CPU, native/nodel-gliner) for arm64
# Android, and puts libnodel_gliner.so next to llama.cpp's libraries in app/src/main/jniLibs/arm64-v8a/ (not in git).
# Without it Nodel still runs: LFM3 lists the entities when learning, as before.
#
# Needs rustup with the aarch64-linux-android target (rustup target add aarch64-linux-android), cargo-ndk
# (cargo install cargo-ndk) and an Android NDK: ANDROID_NDK_HOME, or the newest one in ~/Library/Android/sdk/ndk.
set -euo pipefail
cd "$(dirname "$0")/.."
ndk=${ANDROID_NDK_HOME:-$(ls -d "$HOME"/Library/Android/sdk/ndk/* 2>/dev/null | sort -V | tail -1)}
[ -d "$ndk" ] || { echo "No Android NDK: set ANDROID_NDK_HOME" >&2; exit 1; }
export ANDROID_NDK_HOME=$ndk PATH="$HOME/.cargo/bin:$PATH"
(cd native/nodel-gliner && cargo ndk -t arm64-v8a -P 31 build --release)
mkdir -p app/src/main/jniLibs/arm64-v8a
cp native/nodel-gliner/target/aarch64-linux-android/release/libnodel_gliner.so app/src/main/jniLibs/arm64-v8a/
echo "libnodel_gliner.so: $(du -h app/src/main/jniLibs/arm64-v8a/libnodel_gliner.so | cut -f1)"

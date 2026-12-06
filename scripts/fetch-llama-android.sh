#!/bin/bash
# Put llama.cpp's Snapdragon Android build (the engine that runs Nodel's models) into app/src/main/jniLibs/arm64-v8a,
# stripped of debug symbols (the release's 241 MB of libraries become about 38 MB). Only what the server needs: its
# library and dependencies, and the NPU (Hexagon) part for each Snapdragon generation (libggml-htp-v73 to v85).
# The libraries are not in git: run this once before building.
set -eu
REL=b13024   # LFM3 needs b11960 or later; this release was tested on the phone
HERE=$(cd "$(dirname "$0")/.." && pwd)
OUT=$HERE/app/src/main/jniLibs/arm64-v8a
STRIP=$(ls -d "$HOME"/Library/Android/sdk/ndk/*/toolchains/llvm/prebuilt/*/bin/llvm-strip | tail -1)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
curl -fsSL -o "$work/llama.tgz" \
  "https://github.com/ggml-org/llama.cpp/releases/download/$REL/llama-$REL-bin-android-arm64-snapdragon.tar.gz"
tar xzf "$work/llama.tgz" -C "$work"
mkdir -p "$OUT"
for f in libllama-server-impl.so libllama-common.so libmtmd.so libllama.so libggml.so libggml-cpu.so libggml-rpc.so \
         libggml-opencl.so libggml-hexagon.so libggml-base.so \
         libggml-htp-v73.so libggml-htp-v75.so libggml-htp-v79.so libggml-htp-v81.so libggml-htp-v85.so; do
  cp "$work/llama-$REL/lib/$f" "$OUT/"
done
for f in "$OUT"/*.so; do
  case "$f" in *htp-v*) ;; *) "$STRIP" --strip-unneeded "$f" ;; esac   # the NPU parts are loaded by the DSP: as shipped
done
du -ch "$OUT"/*.so | tail -1

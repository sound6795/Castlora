#!/usr/bin/env bash
# Builds Stockfish 19 for Android (static musl binaries, network loaded from a file) into engine-bin/,
# and copies the network into app assets. Needs: git, curl, make, python3 with the "ziglang" pip package.
set -euo pipefail
cd "$(dirname "$0")/.."
W=$(mktemp -d)
git clone -q --depth 1 --branch sf_19 https://github.com/official-stockfish/Stockfish "$W/sf"
NET=$(grep -o 'nn-[0-9a-f]*\.nnue' "$W/sf/src/evaluate.h" | head -1)
curl -fL -o "app/src/main/assets/$NET" "https://media.githubusercontent.com/media/official-stockfish/networks/master/$NET"
sed -i 's/-latomic//g' "$W/sf/src/Makefile"   # zig's runtime already provides atomics
ZIG=$(python3 -c "import ziglang,os;print(os.path.join(os.path.dirname(ziglang.__file__),'zig'))")
mkdir -p engine-bin
build() { # zig target, Stockfish ARCH, Android ABI, extra flags
  printf '#!/bin/sh\nexec %s c++ -target %s %s "$@"\n' "$ZIG" "$1" "$4" > "$W/cxx"; chmod +x "$W/cxx"
  make -C "$W/sf/src" clean >/dev/null
  make -C "$W/sf/src" -j"$(nproc)" build ARCH="$2" COMP=clang CXX="$W/cxx" \
    EXTRACXXFLAGS=-DNNUE_EMBEDDING_OFF EXTRALDFLAGS="-static -s" >/dev/null
  cp "$W/sf/src/stockfish" "engine-bin/$3"
}
build aarch64-linux-musl armv8 arm64-v8a ""
build arm-linux-musleabihf armv7-neon armeabi-v7a "-mcpu=cortex_a7 -mfpu=neon"
build x86_64-linux-musl x86-64-sse41-popcnt x86_64 ""
echo "Built engine-bin/* and app/src/main/assets/$NET"

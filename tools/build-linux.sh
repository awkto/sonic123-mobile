#!/bin/bash
# SPDX-License-Identifier: MIT
# Build the RSDKv4 decomp (engines/rsdkv4) for Linux: build/linux/RSDKv4.
# Needs: cmake, a C++17 compiler, pkg-config, SDL2, GLEW, libogg, libvorbis dev packages
#   (Ubuntu: apt install build-essential cmake pkg-config libsdl2-dev libglew-dev libogg-dev libvorbis-dev)
# Env: BUILD_TYPE (Release), JOBS (nproc)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
B="$ROOT/build/linux"
# RETRO_DISABLE_PLUS=ON as for every shared build (engine README / LICENSE)
cmake -S "$ROOT/engines/rsdkv4" -B "$B" -DCMAKE_BUILD_TYPE="${BUILD_TYPE:-Release}" -DRETRO_DISABLE_PLUS=ON >/dev/null
cmake --build "$B" -j"${JOBS:-$(nproc)}"
echo "OK: $B/RSDKv4"

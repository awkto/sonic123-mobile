#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Build Sonic 3 A.I.R. for Linux (upstream CMake project) -> engines/air/Oxygen/sonic3air/sonic3air_linux
# Needs: g++ cmake libgl1-mesa-dev libglu1-mesa-dev libasound2-dev libpulse-dev libxcomposite-dev
#        libxxf86vm-dev libcurl4-openssl-dev (see build/_cmake/how-to-build.txt)
# Env: JOBS (default nproc), AIR_BUILD_TYPE (default Release)
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
"$ROOT/tools/fetch-air-audio.sh"

B="$ROOT/engines/air/Oxygen/sonic3air/build/_cmake/build"
mkdir -p "$B"
cmake -S "$B/.." -B "$B" -DCMAKE_BUILD_TYPE="${AIR_BUILD_TYPE:-Release}" \
      -DUSE_DISCORD=OFF -DBUILD_OXYGEN_ENGINEAPP=OFF
nice -n 10 cmake --build "$B" -j "${JOBS:-$(nproc)}"
ls -l "$ROOT/engines/air/Oxygen/sonic3air/sonic3air_linux"

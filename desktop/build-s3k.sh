#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Build Sonic 3 A.I.R. for the web and put the engine files next to desktop/app/engine/s3k/embed.html.
# Needs what tools/air/build-web.sh needs (emsdk 4.0.23; a Linux build for the packed data, or AIR_PACKED=<dir with the .bin files>).
# No ROM and no remastered soundtrack go into the app folder: both come from the player's game data folder.
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
AIR_REMASTER=0 "$ROOT/tools/air/build-web.sh"
for f in sonic3air_web.js sonic3air_web.wasm loader.js sonic3air.data s3map.js; do
    cp "$ROOT/dist-web/$f" "$ROOT/desktop/app/engine/s3k/"
done
ls -l "$ROOT/desktop/app/engine/s3k"

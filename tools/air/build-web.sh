#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Build the Sonic 3 A.I.R. WebAssembly version (upstream build/_emscripten project) into dist-web/.
#
# Steps: Linux build + pack-data.sh (packages, compiled scripts) -> emscripten build ->
#        file_packager (end-user data, without the remastered soundtrack) -> dist-web/
#
# dist-web/ layout (serve it as static files; .wasm must be served as application/wasm):
#   index.html, sonic3air_web.html   page (index.html is a copy), s3map.js (level map view, #10)
#   sonic3air_web.js/.wasm, loader.js, sonic3air.data
#   audioremaster.bin                remastered soundtrack, installed by the page on first visit
#   data/s3/Sonic_Knuckles_wSonic3.bin   NOT included: the deployer puts the ROM there, or the
#                                    page asks the player to pick it (URL: ?rom=<url>)
#
# Env: EMSDK (default /opt/emsdk, upstream pins emsdk 4.0.23), JOBS (default nproc)
#      AIR_PACKED=<dir>: packed data to use (as tools/build-apk.sh), skips the Linux build + packing
#      AIR_REMASTER=0: leave audioremaster.bin out of dist-web/ (default 1)
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
S="$ROOT/engines/air/Oxygen/sonic3air"
E="$S/build/_emscripten"
M="${AIR_PACKED:-$S/_master_image_template/data}"
OUT="$ROOT/dist-web"

if [[ -z "${AIR_PACKED:-}" ]]; then
    "$ROOT/tools/air/build-linux.sh"
    "$ROOT/tools/air/pack-data.sh"
fi

EMSDK=${EMSDK:-/opt/emsdk}
# shellcheck disable=SC1091
source "$EMSDK/emsdk_env.sh" >/dev/null
emcc --version | head -n1

# The CMake project puts its output in ../dist relative to build/, so the build dir must be _emscripten/build
mkdir -p "$E/build"
(cd "$E/build" && emcmake cmake -DCMAKE_BUILD_TYPE=Release .. >/dev/null && nice -n 10 cmake --build . -j "${JOBS:-$(nproc)}")

rm -rf "$OUT"; mkdir -p "$OUT"
(cd "$S" && python3 "$EMSDK/upstream/emscripten/tools/file_packager.py" "$OUT/sonic3air.data" \
    --js-output="$OUT/loader.js" --use-preload-cache --preload \
    _master_image_template/config.json@/sonic3air/config.json \
    "$M/audiodata.bin@/sonic3air/data/audiodata.bin" \
    "$M/enginedata.bin@/sonic3air/data/enginedata.bin" \
    "$M/gamedata.bin@/sonic3air/data/gamedata.bin" \
    "$M/metadata.json@/sonic3air/data/metadata.json" \
    "$M/scripts.bin@/sonic3air/data/scripts.bin" \
    data/font@/sonic3air/data/font)

cp "$E/dist/sonic3air_web.js" "$E/dist/sonic3air_web.wasm" "$E/dist/sonic3air_web.html" \
   "$E/dist/sonic123-icon.png" "$E/dist/manifest.json" "$E/dist/s3map.js" "$OUT/"
cp "$E/dist/sonic3air_web.html" "$OUT/index.html"
[[ "${AIR_REMASTER:-1}" == 1 ]] && cp "$M/audioremaster.bin" "$OUT/"
mkdir -p "$OUT/data/s3"
du -sh "$OUT"; ls -l "$OUT"

#!/bin/bash
# SPDX-License-Identifier: MIT
# Build the WebAssembly version of Sonic 1 & 2 (RSDKv4) into dist-web/ (static files, no game data):
#   index.html, map.html (level maps, #10), s123map.js, object-groups.json, config.js, RSDKv4.js, RSDKv4.wasm
# The page downloads <DATA_BASE>s1/Data.rsdk or <DATA_BASE>s2/Data.rsdk (relative to the page) and falls back to a
# file picker. Env: EMSDK (default /opt/emsdk, must already be installed and activated), DATA_BASE (default data/).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
EMSDK="${EMSDK:-/opt/emsdk}"
# shellcheck disable=SC1091
source "$EMSDK/emsdk_env.sh" >/dev/null 2>&1
B="$ROOT/build/web"
emcmake cmake -S "$ROOT/engines/rsdkv4" -B "$B" -DCMAKE_BUILD_TYPE=Release \
  -DRETRO_DISABLE_PLUS=ON -DRETRO_NETWORKING=OFF >/dev/null
cmake --build "$B" -j"$(nproc)"
OUT="${OUT:-$ROOT/dist-web}" # OUT: another output dir
rm -rf "$OUT"; mkdir -p "$OUT"
cp "$B"/RSDKv4.js "$B"/RSDKv4.wasm "$OUT/"
BUILD=$(git -C "$ROOT" rev-parse --short HEAD 2>/dev/null || date +%Y%m%d%H%M)
for f in index.html map.html; do sed "s/__BUILD__/$BUILD/g" "$ROOT/web/$f" > "$OUT/$f"; done
cp "$ROOT/web/s123map.js" "$ROOT/web/object-groups.json" "$OUT/"
sed "s|dataBase: \"data/\"|dataBase: \"${DATA_BASE:-data/}\"|" "$ROOT/web/config.js" > "$OUT/config.js"
echo "$BUILD" > "$OUT/BUILD"
echo "OK: $OUT ($(du -sh "$OUT" | cut -f1))"

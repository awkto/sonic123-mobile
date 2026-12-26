#!/bin/bash
# SPDX-License-Identifier: MIT
# Build the WebAssembly version of Sonic CD (TimeFlash, RSDKv3) into dist-web-cd/ (static files, no game data): the pinned
# engines/timeflash commit with engines/timeflash-patches/ applied, in a copy (the submodule's working tree is not touched).
# The page downloads Data.rsdk from next to index.html; BUNDLED=0 makes the bring-your-own-file page instead.
# DESKTOP=1 also puts the engine files next to desktop/app/engine/cd/embed.html, for the desktop app (the same build).
# Env: EMSDK_VERSION, EMSDK_DIR (TimeFlash's tools/build-wasm.sh installs emsdk there when it is missing), OUT, TF_VERSION (shown on
# the page), TIMEFLASH_GIT (a TimeFlash clone to export the pin from; default the submodule).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="${OUT:-$ROOT/dist-web-cd}"
TF="${TIMEFLASH_GIT:-$ROOT/engines/timeflash}"
if [ -z "${TIMEFLASH_GIT:-}" ] && [ ! -e "$TF/.git" ]; then git -C "$ROOT" submodule update --init engines/timeflash; fi
PIN="$(git -C "$ROOT" rev-parse HEAD:engines/timeflash)"
B="$ROOT/build/web-cd"
rm -rf "$B"; mkdir -p "$B"
git -C "$TF" archive "$PIN" | tar -x -C "$B"
for p in "$ROOT"/engines/timeflash-patches/*.patch; do
  (cd "$B" && GIT_CEILING_DIRECTORIES="$ROOT/build" git apply "$p")
done
export TF_VERSION="${TF_VERSION:-$(git -C "$TF" describe --tags --always "$PIN")}"
"$B/tools/build-wasm.sh"
rm -rf "$OUT"; cp -r "$B/dist/web" "$OUT"
[ "${BUNDLED:-1}" = 0 ] || sed -i 's/bundled: false/bundled: true, dataUrl: "Data.rsdk"/' "$OUT/config.js"
echo "OK: $OUT ($(du -sh "$OUT" | cut -f1))"
if [ "${DESKTOP:-0}" = 1 ]; then
  D="$ROOT/desktop/app/engine/cd"
  cp "$OUT"/RSDKv3.{js,wasm,data} "$OUT/tfmap.js" "$OUT/object-groups.json" "$OUT/LICENSE.md" "$OUT/THIRD-PARTY-NOTICES.txt" "$D/"
  echo "OK: $D"
fi

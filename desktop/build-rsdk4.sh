#!/bin/bash
# SPDX-License-Identifier: MIT
# Builds the Sonic 1 / 2 engine for the desktop app: tools/build-web.sh, then the engine and the map view into app/engine/rsdk4/.
set -euo pipefail
D="$(cd "$(dirname "$0")" && pwd)"
export OUT="$D/../build/web-desktop"
"$D/../tools/build-web.sh"
cp "$OUT/RSDKv4.js" "$OUT/RSDKv4.wasm" "$OUT/s123map.js" "$OUT/object-groups.json" "$D/app/engine/rsdk4/"
echo "OK: $D/app/engine/rsdk4"

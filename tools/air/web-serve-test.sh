#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Serve dist-web/ plus the ROM (from game/s3/ or AIR_ROM) on localhost and run tools/air/web-test.mjs.
# The ROM is linked into a separate test dir (out/web-test), never into dist-web/.
# Env: DIST (the build to serve, default dist-web/), AIR_SHOTS (screenshot dir, default shots/issue2), AIR_TEST (test script, default tools/air/web-test.mjs;
#      tests/air-map-test.mjs for the level map), PORT (default 8611), EMSDK (node from emsdk), CHROME (Chrome binary), PUPPETEER_DIR (dir with
#      node_modules/puppeteer-core; installed into out/node on first use)
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
PORT=${PORT:-8611}
ROM=${AIR_ROM:-$ROOT/game/s3/Sonic_Knuckles_wSonic3.bin}
EMSDK=${EMSDK:-/opt/emsdk}
NODE=$(ls -d "$EMSDK"/node/*/bin | head -n1)
export PATH="$NODE:$PATH"
CHROME=${CHROME:-$(ls -d "$HOME"/.cache/puppeteer/chrome/*/chrome-linux64/chrome | head -n1)}
PDIR=${PUPPETEER_DIR:-$ROOT/out/node}
[[ -d "$PDIR/node_modules/puppeteer-core" ]] || (mkdir -p "$PDIR" && cd "$PDIR" && npm init -y >/dev/null && npm i -s puppeteer-core >/dev/null)

T="$ROOT/out/web-test"
rm -rf "$T"; mkdir -p "$T/data/s3"
for f in "${DIST:-$ROOT/dist-web}"/*; do [[ "$(basename "$f")" == data ]] || ln -s "$f" "$T/"; done
ln -s "$(readlink -f "$ROM")" "$T/data/s3/Sonic_Knuckles_wSonic3.bin"
(cd "$T" && exec python3 -m http.server "$PORT" --bind 127.0.0.1) >"$ROOT/out/web-serve.log" 2>&1 &
SRV=$!; trap 'kill $SRV' EXIT
sleep 1
TEST=${AIR_TEST:-$ROOT/tools/air/web-test.mjs}
cp "$TEST" "$PDIR/"
nice -n 5 node "$PDIR/$(basename "$TEST")" "http://127.0.0.1:$PORT/${1:-}" "${AIR_SHOTS:-$ROOT/shots/issue2}" "$CHROME"

#!/bin/bash
# SPDX-License-Identifier: MIT
# Serve dist-web/ locally with game data and run the headless Chrome check (tests/web-test.js).
# usage: tools/web-test.sh <s1|s2> <path/to/Data.rsdk> <outdir> [seconds=30] [query, e.g. "list=1&pos=0"] [keys]
# DIST=<dir> serves another copy of the build (default dist-web/). WEB_TEST=web-scale-test.js runs the scaling check (#20) instead (it takes only <url> <outdir>); WEB_PAGE=map.html opens
# another page of dist-web/ (the level maps, #10).
# Needs node + puppeteer (installed once into build/web-test/ by this script) and Chrome's system libraries.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
GAME=$1 DATA=$(realpath "$2") OUT=$(realpath -m "$3") SECS=${4:-30} Q=${5:-} KEYS=${6:-}
SITE="$ROOT/build/web-site"
rm -rf "$SITE"; mkdir -p "$SITE/data/$GAME"
cp "${DIST:-$ROOT/dist-web}"/* "$SITE/"  # DIST: another copy of the build
ln -s "$DATA" "$SITE/data/$GAME/Data.rsdk"
command -v node >/dev/null || source "${EMSDK:-/opt/emsdk}/emsdk_env.sh" >/dev/null 2>&1
T="$ROOT/build/web-test"
if [ ! -d "$T/node_modules/puppeteer" ]; then mkdir -p "$T"; (cd "$T" && npm init -y >/dev/null && npm i puppeteer >/dev/null); fi
PORT=${PORT:-8765}
(cd "$SITE" && exec python3 -m http.server "$PORT" --bind 127.0.0.1 >/dev/null 2>&1) & SPID=$!
trap 'kill $SPID 2>/dev/null || true' EXIT
sleep 1
NODE_PATH="$T/node_modules" node "$ROOT/tests/${WEB_TEST:-web-test.js}" "http://127.0.0.1:$PORT/${WEB_PAGE:-}?game=$GAME${Q:+&$Q}" "$OUT" "$SECS" "$KEYS"

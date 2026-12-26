#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Package the desktop app on Linux: dist/*.AppImage and dist/*-win.zip (no wine needed). Build the engines first (build-*.sh); a game
# whose engine is missing is left out and says so in the app. No game data and no art is packaged.
#   desktop/package.sh [linux] [win]     (default: both; needs Node 20+, JDK 11+, curl, unzip)
set -euo pipefail
cd "$(dirname "$0")"
for g in rsdk4/RSDKv4.wasm cd mania s3k/sonic3air_web.wasm; do
    f="app/engine/$g"; { [ -f "$f" ] || { [ -d "$f" ] && [ -n "$(find "$f" -name '*.wasm' -print -quit)" ]; }; } || echo "warning: no engine in $f" >&2
done
[ -d node_modules/electron-builder ] || npm install --no-audit --no-fund
bash art/build.sh; bash art/jre.sh
T=("$@"); [ ${#T[@]} -gt 0 ] || T=(linux win)
A=(); for t in "${T[@]}"; do A+=("--$t"); done
npx electron-builder "${A[@]}" --x64 --publish never
# what must never be in a package
for d in dist/linux-unpacked dist/win-unpacked; do
    [ -d "$d" ] || continue
    ! npx asar list "$d/resources/app.asar" | grep -iE '\.rsdk$|wSonic3|^/app/(art|data)/' || { echo "game data in $d" >&2; exit 1; }
done
ls -l dist/*.AppImage dist/*.zip

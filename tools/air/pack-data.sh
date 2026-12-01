#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Pack A.I.R. game data like upstream's ___internal/mastering/mastering_linux.sh:
#   enginedata.bin gamedata.bin audiodata.bin audioremaster.bin metadata.json scripts.bin
#   -> engines/air/Oxygen/sonic3air/_master_image_template/data/
# Needs a Linux build (tools/air/build-linux.sh). Compiling the scripts starts the engine once,
# so it runs under xvfb-run when there is no $DISPLAY.
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
S="$ROOT/engines/air/Oxygen/sonic3air"
cd "$S"
M=_master_image_template/data
mkdir -p "$M"

./sonic3air_linux -pack
# This engine version writes changed packages straight to $M; older ones wrote to the cwd
for f in enginedata.bin gamedata.bin audiodata.bin audioremaster.bin; do
    [[ -f "$f" ]] && mv "$f" "$M/"
    [[ -f "$M/$f" ]] || { echo "error: $f was not packed" >&2; exit 1; }
done
cp data/metadata.json "$M/"
git -C "$ROOT" checkout -q -- "$S/data/metadata.json" 2>/dev/null || true   # -pack rewrites it

# Compile the lemonscript sources into saves/scripts.bin (engine exits after script loading).
# With a ROM (AIR_ROM, default game/s3/...) it is copied in for the run and removed again. Without one the
# engine compiles against a blank ROM (compile-only runs do not read ROM content; GameLoader, sonic123), so
# CI builds need no game data. scripts.bin contains no ROM data either way.
ROM=${AIR_ROM:-$ROOT/game/s3/Sonic_Knuckles_wSonic3.bin}
if [[ -f "$ROM" ]]; then
    cp "$ROM" ___internal/Sonic_Knuckles_wSonic3.bin
    trap 'rm -f "$S/___internal/Sonic_Knuckles_wSonic3.bin"' EXIT
else
    echo "no ROM at $ROM: compiling scripts without one"
fi
rm -f saves/scripts.bin
RUN=(); [[ -z "${DISPLAY:-}" ]] && RUN=(xvfb-run -a -s "-screen 0 1280x720x24")
SDL_AUDIODRIVER=dummy timeout 300 "${RUN[@]}" ./sonic3air_linux -dumpcppdefinitions
cp saves/scripts.bin "$M/"
ls -l "$M"

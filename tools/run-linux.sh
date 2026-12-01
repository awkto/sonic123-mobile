#!/bin/bash
# SPDX-License-Identifier: MIT
# Run the Linux build headless (Xvfb) with a game's Data.rsdk and take screenshots.
# usage: tools/run-linux.sh <name> <path/to/Data.rsdk> <outdir> [seconds=20] [category scene]
#   category/scene: optional dev start stage (settings.ini StartingCategory/StartingScene),
#   e.g. "1 0" = first regular stage (Green Hill 1 in Sonic 1, Emerald Hill 1 in Sonic 2).
#   Without them the game starts normally (Sega logo -> title). KEYS="t:key ..." presses keys at t seconds (xdotool).
#   ARGS="s123stage=3 s123player=1" are engine arguments (quick start, see docs/rsdkv4.md).
# Writes <outdir>/shot-NN.png every SHOT_EVERY (2) seconds, <outdir>/log.txt. The run dir is build/run-<name>.
# Needs: xvfb, imagemagick (import), xdotool for KEYS.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NAME=$1 DATA=$(realpath "$2") OUT=$3 SECS=${4:-20} CAT=${5:-} SCENE=${6:-}
BIN="$ROOT/build/linux/RSDKv4"
[ -x "$BIN" ] || { echo "build first: tools/build-linux.sh" >&2; exit 1; }
RUN="$ROOT/build/run-$NAME"
mkdir -p "$RUN" "$OUT"; OUT=$(realpath "$OUT")
ln -sf "$DATA" "$RUN/Data.rsdk"
if [ -n "$CAT" ]; then START="StartingCategory=$CAT
StartingScene=$SCENE"; else START="StartingCategory=255
StartingScene=255"; fi
cat > "$RUN/settings.ini" <<INI
[Dev]
DevMenu=false
EngineDebugMode=false
$START
DataFile=Data.rsdk
[Game]
Language=0
GameType=0
[Window]
FullScreen=false
VSync=false
WindowScale=2
ScreenWidth=424
RefreshRate=60
INI
DISP=:${DISPLAY_NUM:-77}
Xvfb $DISP -screen 0 848x480x24 >/dev/null 2>&1 & XPID=$!
sleep 1
cd "$RUN"
DISPLAY=$DISP S123_TEST_WIDTH=${S123_TEST_WIDTH:-} SDL_AUDIODRIVER=${SDL_AUDIODRIVER:-dummy} "$BIN" ${ARGS:-} > "$OUT/log.txt" 2>&1 & GPID=$!
cleanup() { kill $GPID 2>/dev/null || true; sleep 0.5; kill -9 $GPID 2>/dev/null || true; kill $XPID 2>/dev/null || true; }
trap cleanup EXIT
EVERY=${SHOT_EVERY:-2}
t=0; n=0
while [ $t -lt "$SECS" ]; do
  sleep 1; t=$((t+1))
  for k in ${KEYS:-}; do
    [ "${k%%:*}" = "$t" ] && DISPLAY=$DISP xdotool key --delay 120 "${k#*:}" || true
  done
  if [ $((t % EVERY)) -eq 0 ]; then
    n=$((n+1)); DISPLAY=$DISP import -window root "$OUT/shot-$(printf %02d $n).png" 2>/dev/null || true
  fi
  kill -0 $GPID 2>/dev/null || { echo "engine exited early" | tee -a "$OUT/log.txt"; break; }
done
echo "OK: $OUT ($n shots)"

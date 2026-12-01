#!/bin/bash
# SPDX-License-Identifier: MIT
# Level map (#10) engine self test on the Linux build, every zone act of a game: quick start into the act, after FRAMES normal
# frames open the map, draw every object with its own script, render the foreground at every mip level and the backdrop, close
# (engine argument s123maptest=, S123Map.cpp). Fails unless the engine state hash is the same before and after in every act.
# usage: tests/map-selftest.sh <s1|s2> <path/to/Data.rsdk> <outdir> [stage indexes, default all regular zone acts]
# Env: FRAMES (default 240), S123_MAP_DUMP=<dir> also writes each backdrop as raw RGBA. Needs: xvfb (the GL context).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
GAME=$1 DATA=$(realpath "$2") OUT=$(realpath -m "$3")
BIN="$ROOT/build/linux/RSDKv4"
[ -x "$BIN" ] || { echo "build first: tools/build-linux.sh" >&2; exit 1; }
case "$GAME" in
  s1) ALL=$(seq 0 18) ;;  # GHZ1 .. Final Zone (19 = the stage menu)
  s2) ALL=$(seq 0 20) ;;  # EHZ1 .. Hidden Palace (21 = the stage menu)
  *) echo "game s1 or s2" >&2; exit 2 ;;
esac
STAGES=${4:-$ALL}
RUN="$ROOT/build/run-maptest-$GAME"
mkdir -p "$RUN" "$OUT"
ln -sf "$DATA" "$RUN/Data.rsdk"
printf '[Dev]\nDevMenu=false\nEngineDebugMode=false\nDataFile=Data.rsdk\n[Window]\nFullScreen=false\nVSync=false\nScreenWidth=424\nRefreshRate=60\n' > "$RUN/settings.ini"
DISP=:${DISPLAY_NUM:-78}
Xvfb $DISP -screen 0 848x480x24 >/dev/null 2>&1 & XPID=$!
trap 'kill $XPID 2>/dev/null || true' EXIT
sleep 1
fail=0
for s in $STAGES; do
  log="$OUT/$GAME-stage$s.log"
  (cd "$RUN" && DISPLAY=$DISP SDL_AUDIODRIVER=dummy timeout 90 "$BIN" "s123stage=$s" "s123maptest=${FRAMES:-240}:exit" > "$log" 2>&1) || true
  line=$(grep "map selftest" "$log" || true)
  echo "$GAME stage $s: $(grep -o 'map open [0-9.]* ms, [0-9]* objects' "$log" || true); $(grep -o 'capture .*' "$log" || true)"
  echo "    ${line#*sonic123: }"
  case "$line" in *SAME*) ;; *) fail=1 ;; esac
done
[ $fail = 0 ] && echo "PASS: state unchanged in every act" || { echo "FAIL"; exit 1; }

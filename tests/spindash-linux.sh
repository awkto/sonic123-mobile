#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Sonic 1 spin dash option, end to end on the Linux build (headless, xdotool input): Down held + the jump key pressed in Green Hill 1.
#   spin dash on  (s123spindash=1): Down + jump charges a spin dash, the player does not jump (no big upward yvel)
#   spin dash off (s123spindash=0): Down + jump is a plain jump (yvel about -6.5 px/step = -0x68000 right after the press)
# Run on a build host: tools/build-linux.sh first; tests/spindash-linux.sh <path/to/Sonic1 Data.rsdk>. Exit 0 = both cases behave.
# Needs xvfb, xdotool. The trace is the engine's S123_TRACE_STATE=2 output (one line per step).
set -uo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
DATA=$(realpath "${1:?Sonic 1 Data.rsdk}")
BIN="$ROOT/build/linux/RSDKv4"
[ -x "$BIN" ] || { echo "build first: tools/build-linux.sh" >&2; exit 2; }
fail=0
run_case() { # sd [extra engine args]
  local sd=$1 EXTRA="${2:-}" RUN="$ROOT/build/run-spindash-$1$3" LOG="$ROOT/out/spindash-$1$3.log" D=:${DISPLAY_NUM:-78}
  rm -rf "$RUN"; mkdir -p "$RUN" "$ROOT/out"; ln -sf "$DATA" "$RUN/Data.rsdk"
  cat > "$RUN/settings.ini" <<INI
[Dev]
DevMenu=false
StartingCategory=255
StartingScene=255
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
  Xvfb $D -screen 0 848x480x24 >/dev/null 2>&1 & local XP=$!
  sleep 1
  ( cd "$RUN"; DISPLAY=$D S123_TEST_SPINDASH_AT="${LIVE_AT:-}" S123_TRACE_STATE=2 SDL_AUDIODRIVER=dummy "$BIN" s123stage=0 s123player=0 s123spindash=$sd $EXTRA > "$LOG" 2>&1 ) & local GP=$!
  # wait for the player to stand in the stage (the trace prints its position), then Down + jump (the trace shows down / jump per step)
  for _ in $(seq 1 60); do grep -q "sonic123: state" "$LOG" 2>/dev/null && break; sleep 1; done
  sleep 12
  DISPLAY=$D xdotool keydown Down; sleep 0.6; 
  DISPLAY=$D xdotool keydown z; sleep 0.25; DISPLAY=$D xdotool keyup z; sleep 0.6; DISPLAY=$D xdotool keyup Down
  sleep 1
  kill $GP 2>/dev/null; sleep 0.5; kill -9 $GP 2>/dev/null; kill $XP 2>/dev/null
  # the lowest yvel (most upward) in the 40 steps after the press
  # the first step with the jump pressed (and Down held), then the lowest yvel (most upward) in the next 40 steps
  awk '/sonic123: state/{ for(i=1;i<=NF;i++){ if($i=="yvel")y=$(i+1); if($i=="down")d=$(i+1); if($i=="jump")j=$(i+1) } if(!p&&j==1&&d==1)p=1; else if(p&&n<40){n++; if(y<min)min=y} } END{print min+0}' min=0 "$LOG"
}
# no save (quick start) and a new game in a save slot (the slot's save RAM is read at the stage start)
for mode in "nosave:" "slot:s123slot=0 s123new=0"; do
  name=${mode%%:*} extra=${mode#*:}
  for sd in 1 0; do
    up=$(run_case $sd "$extra" "-$name")
    if [ "$sd" = 1 ]; then
      [ "$up" -gt -200000 ] && echo "PASS $name, spin dash on: no jump (min yvel $up)" || { echo "FAIL $name, spin dash on: jumped (min yvel $up)"; fail=1; }
    else
      [ "$up" -lt -300000 ] && echo "PASS $name, spin dash off: plain jump (min yvel $up)" || { echo "FAIL $name, spin dash off: no jump (min yvel $up)"; fail=1; }
    fi
  done
done
# live change (the pause tile / Options): the option is flipped 300 steps in, while the act runs
for sd in 0 1; do
  start=$((1-sd))
  LIVE_AT="300:$sd" up=$(run_case $start "" "-live$sd")
  if [ "$sd" = 0 ]; then
    [ "$up" -lt -300000 ] && echo "PASS live off: plain jump (min yvel $up)" || { echo "FAIL live off: no jump (min yvel $up)"; fail=1; }
  else
    [ "$up" -gt -200000 ] && echo "PASS live on: no jump (min yvel $up)" || { echo "FAIL live on: jumped (min yvel $up)"; fail=1; }
  fi
done
exit $fail

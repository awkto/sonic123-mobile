#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# #22: S3&K levels always render 224 lines (no zoom), in the wide and the portrait shape, and the object collision list
# right after the per-line scroll buffer stays intact (a 240-line screen overwrote it: hang, frozen bottom lines).
# Web build, headless Chrome, on the build host (as tools/air/web-serve-test.sh):
#
#   tests/air-screen-test.sh [stage:char ...]     (default: one act of every zone)
#
# Per act: quick start, V (the old zoom key) changes nothing, run right for 6 s while reading the collision list size
# (sonic123_debugInfo(39): even, below 0x80), game speed (60 frames/s), screenshots; then the portrait shape
# (setScreenShape 1: 320 x 224) the same way. Screenshots in shots/issue22/. Fails on console errors or failed checks.
#
# ZOOM=125 (#79, zoom "margin view"): all 26 acts (aiz1 .. ddz2, characters rotating) in the zoom shape instead:
#   frame rate at 1.0, then sonic123_setZoom(125) (live setter): render height 280, width 400, run right, collision list
#   size even and below 0x80 (sonic123_debugInfo(39)), frame rate, screenshots at two positions; then the act is ended
#   with sonic123_debugNextZone (act transition: results, next act or zone) and the same checks run again; then
#   setZoom(100) restores 224. Screenshots in shots/issue79/ (AIR_SHOTS), logs per act next to them.
#   ZOOM=125 tests/air-screen-test.sh aiz1:sonic hcz1:sonic    runs only those acts
set -uo pipefail
export AIR_IGNORE_404=${AIR_IGNORE_404:-1}
ROOT=$(cd "$(dirname "$0")/.." && pwd)
CASES=("$@"); NARGS=$#
[ ${#CASES[@]} -gt 0 ] || CASES=(aiz1:sonic aiz2:knuckles hcz1:sonic hcz2:tails mgz1:sonic cnz1:knuckles icz1:sonic icz2:sonic
  lbz1:knuckles lbz2:sonic mhz1:sonic fbz1:sonic soz1:knuckles lrz1:sonic ssz1:sonic dez1:sonic ddz1:sonic)
if [ -n "${ZOOM:-}" ]; then export AIR_SHOTS=${AIR_SHOTS:-$ROOT/shots/issue79}; else export AIR_SHOTS=${AIR_SHOTS:-$ROOT/shots/issue22}; fi
mkdir -p "$AIR_SHOTS"

if [ -n "${ZOOM:-}" ]; then
  [ $NARGS -gt 0 ] || { CASES=(); CHARS=(sonic knuckles tails sonic); n=0
    for z in aiz hcz mgz cnz fbz icz lbz mhz soz lrz ssz dez ddz; do for a in 1 2; do CASES+=("$z$a:${CHARS[$((n % 4))]}"); n=$((n+1)); done; done; }
  zrun() { # tag
    local t=$1 h=$2
    echo "dbg:39:colsize,expect:colsize:even:128,wait:1500,shot:$t-a,down:ArrowRight,wait:2500,dbg:39:colsize,expect:colsize:even:128,wait:2500,"\
"dbg:39:colsize,expect:colsize:even:128,shot:$t-b,up:ArrowRight,rate:$t-zoom:5000,expect:framerate:gt:50,info:$t,expect:height:eq:$h,expect:width:eq:400"
  }
  declare -A ZONES=([aiz]=0 [hcz]=1 [mgz]=2 [cnz]=3 [fbz]=4 [icz]=5 [lbz]=6 [mhz]=7 [soz]=8 [lrz]=9 [ssz]=10 [dez]=11 [ddz]=12)
  fail=0
  for c in "${CASES[@]}"; do
    stage=${c%%:*} char=${c#*:}
    # Act transition aid: sonic123_debugNextZone(zone * 256 + act) goes on as the game does after an act / zone (the act-end hook
    # debugAction 1 traps in the web build also without zoom, so it is not used)
    # The Doomsday Zone is not a normal level for the zoom (setLevelContext is never set there): it stays 224 high
    hz=280; [ "${stage%?}" = ddz ] && hz=224
    zn=${ZONES[${stage%?}]}; an=$(( ${stage: -1} - 1 ))
    if [ "$an" -eq 0 ]; then next=$(( zn * 256 + 1 )); else next=$(( (zn + 1) * 256 )); fi
    steps="wait:25000,rate:$stage-off:4000,info:$stage-off,expect:height:eq:224,call:setZoom:$ZOOM,wait:2500,$(zrun "$stage-$char-z" $hz),"\
"call:debugNextZone:$next,wait:20000,dbg:39:colsize,expect:colsize:even:128,info:$stage-after,expect:height:gt:223,shot:$stage-$char-after,wait:6000,$(zrun "$stage-$char-z2" $hz),"\
"call:setZoom:100,wait:2500,info:$stage-end,expect:height:eq:224,shot:$stage-$char-restored"
    log=$(AIR_STEPS="$steps" AIR_TEST="$ROOT/tools/air/web-test.mjs" timeout 600 "$ROOT/tools/air/web-serve-test.sh" "?stage=$stage&char=$char" 2>&1)
    code=$?
    echo "$log" > "$AIR_SHOTS/$stage-$char.log"
    rates=$(echo "$log" | grep -o "simulation [0-9]* frames/s" | awk '{print $2}' | tr '\n' ' ')
    sizes=$(echo "$log" | grep -o "dbg colsize (39): [0-9]*" | awk '{print $4}' | tr '\n' ' ')
    if [ $code -eq 0 ]; then echo "PASS $stage $char zoom $ZOOM: sim fps (off, on, after) $rates collision list sizes $sizes"
    else echo "FAIL $stage $char (exit $code): fps $rates sizes $sizes"; echo "$log" | grep -E "FAIL|TIMEOUT|error|WATCHDOG" | head -5; fail=1; fi
  done
  exit $fail
fi

run() { # tag width
  local t=$1 w=$2
  echo "wait:1000,info:$t,expect:height:eq:224,expect:width:eq:$w,key:v,wait:1500,info:$t-v,expect:height:eq:224,expect:width:eq:$w,"\
"down:ArrowRight,wait:1500,dbg:39:colsize,expect:colsize:even:128,wait:1500,dbg:39:colsize,expect:colsize:even:128,"\
"shot:$t-run,wait:1500,dbg:39:colsize,expect:colsize:even:128,wait:1500,dbg:39:colsize,expect:colsize:even:128,up:ArrowRight,"\
"rate:$t:5000,expect:framerate:gt:55,info:$t-end,expect:height:eq:224,shot:$t-end"
}

fail=0
for c in "${CASES[@]}"; do
  stage=${c%%:*} char=${c#*:}
  steps="wait:25000,shot:$stage-$char-start,$(run "$stage-$char-wide" 400),call:setScreenShape:1,wait:2000,$(run "$stage-$char-portrait" 320)"
  log=$(AIR_STEPS="$steps" AIR_TEST="$ROOT/tools/air/web-test.mjs" timeout 600 "$ROOT/tools/air/web-serve-test.sh" "?stage=$stage&char=$char&remaster=0" 2>&1)
  code=$?
  echo "$log" > "$AIR_SHOTS/$stage-$char.log"
  rates=$(echo "$log" | grep -o "simulation [0-9]* frames/s" | awk '{print $2}' | tr '\n' ' ')
  sizes=$(echo "$log" | grep -o "dbg colsize (39): [0-9]*" | awk '{print $4}' | tr '\n' ' ')
  if [ $code -eq 0 ]; then echo "PASS $stage $char: fps $rates collision list sizes $sizes"
  else echo "FAIL $stage $char (exit $code): fps $rates sizes $sizes"; echo "$log" | grep -E "FAIL|TIMEOUT|error|WATCHDOG" | head -5; fail=1; fi
done
exit $fail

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
set -uo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
CASES=("$@")
[ ${#CASES[@]} -gt 0 ] || CASES=(aiz1:sonic aiz2:knuckles hcz1:sonic hcz2:tails mgz1:sonic cnz1:knuckles icz1:sonic icz2:sonic
  lbz1:knuckles lbz2:sonic mhz1:sonic fbz1:sonic soz1:knuckles lrz1:sonic ssz1:sonic dez1:sonic ddz1:sonic)
export AIR_SHOTS=${AIR_SHOTS:-$ROOT/shots/issue22}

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

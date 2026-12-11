#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# T1 (#84): one script for the A.I.R. web regression net. Runs the air-modes, air-sidekick, air-map and air-screen
# tests one scenario at a time (web build, headless Chrome, on the build host: as tools/air/web-serve-test.sh needs
# dist-web/ and the ROM in game/s3/) and prints PASS / FAIL per scenario plus a summary. Exit code 0 = all passed.
#
#   tests/air-baseline.sh                 default set (about 40-60 minutes on 8 vCPUs; the screen walk is most of it)
#   SET=quick tests/air-baseline.sh       modes + sidekick + map only (no screen walk, no ending runs)
#   SET=full tests/air-baseline.sh        default set plus the ending runs of the three game modes (long)
#   ONLY=emeralds,basic tests/air-baseline.sh    only the named scenarios (names as printed)
#   SCREEN_CASES="aiz1:sonic hcz1:sonic" tests/air-baseline.sh    limit the screen walk (default: one act of every zone)
#
# Results: out/baseline/<name>.log and the screenshots / results.json of each scenario in shots/baseline/<name>/;
# the summary in out/baseline/summary.txt.
set -uo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
SET=${SET:-default}
OUT="$ROOT/out/baseline"
mkdir -p "$OUT"
: > "$OUT/summary.txt"

declare -a NAMES=()
declare -A FILE QUERY ENVS

add() { # name test-file query [ENV=val ...]
  local n=$1 f=$2 q=$3; shift 3
  NAMES+=("$n"); FILE[$n]=$f; QUERY[$n]=$q; ENVS[$n]="$*"
}

M=tests/air-modes-test.mjs
K=tests/air-sidekick-test.mjs
S3K='?args=-s123game=s3k,-s123slot=-1,-s123chars=1'

# air-modes-test
add sk-knuckles   $M '?game=sk&char=knuckles'                 SCENARIO=sk-knuckles
add sk-slot       $M '?args=-s123game=sk,-s123slot=0,-s123chars=1,-s123zone=6' SCENARIO=sk-slot
add s3            $M '?game=s3&stage=hcz1&char=sonic'         SCENARIO=s3
add s3k           $M '?stage=hcz1&char=sonic'                 SCENARIO=s3k
add sk-hpz        $M '?args=-s123game=sk,-s123slot=0,-s123chars=1,-s123zone=6' SCENARIO=sk-hpz
add noflightassist $M '?args=-s123game=s3k,-s123slot=0,-s123chars=0,-s123opt=noflightassist' SCENARIO=noflightassist
add noflightassist-control $M '?args=-s123game=s3k,-s123slot=0,-s123chars=0' SCENARIO=noflightassist EXPECT_ASSIST=1
add jumpvol       $M "${S3K},-s123jumpvol=50"                 SCENARIO=jumpvol WANT_VOL=50
add emeralds      $M "$S3K"                                   SCENARIO=emeralds
add liveassist    $M '?args=-s123game=s3k,-s123slot=0,-s123chars=0' SCENARIO=liveassist
if [ "$SET" = full ]; then
  add s3-end      $M '?args=-s123game=s3,-s123slot=2,-s123chars=0,-s123testfinish=120' SCENARIO=s3-end
  add sk-end      $M '?args=-s123game=sk,-s123slot=1,-s123chars=1,-s123zone=12' SCENARIO=sk-end
  add s3k-end     $M '?args=-s123game=s3k,-s123slot=1,-s123chars=1,-s123zone=12' SCENARIO=s3k-end
fi

# air-sidekick-test (Sonic & Tails). Hydrocity 1's quick start is a poor place for the scenarios that need Tails to run far away
# (a wall about 130 px to the right, the start is under water and Tails drowns after 25 s): they run in Launch Base 1 (flat, dry),
# the fall-in in Angel Island 2 (no moving platforms where Sonic lands).
SK='?stage=hcz1&char=sonictails'
LB='?stage=lbz1&char=sonictails'
add sidekick-basic $K "$SK" SCENARIO=basic
add sidekick-still $K "$LB" SCENARIO=still
add sidekick-fallin $K '?stage=aiz2&char=sonictails' SCENARIO=fallin
add sidekick-carry $K "$LB" SCENARIO=carry
add sidekick-water $K "$SK" SCENARIO=water
add sidekick-death $K "$LB" SCENARIO=death
add sidekick-bonus-gumball $K "$SK" SCENARIO=bonus BONUS=gumball
add sidekick-kt-basic $K '?stage=hcz1&char=knucklestails' SCENARIO=basic LEAD=knuckles
add sidekick-kt-still $K '?stage=lbz1&char=knucklestails' SCENARIO=still LEAD=knuckles

# air-map-test
add map-aiz1 tests/air-map-test.mjs '?stage=aiz1&char=sonic'     AIR_FAKEPAD=1
add map-hcz1 tests/air-map-test.mjs '?stage=hcz1&char=knuckles'  AIR_FAKEPAD=1

mkdir -p "$ROOT/shots/baseline/screen"
want() { [ -z "${ONLY:-}" ] && return 0; [[ ",$ONLY," == *",$1,"* ]]; }

fail=0
export PATH="$PATH"
for n in "${NAMES[@]}"; do
  want "$n" || continue
  shots="$ROOT/shots/baseline/$n"; mkdir -p "$shots"
  # shellcheck disable=SC2086
  env ${ENVS[$n]} AIR_TEST="$ROOT/${FILE[$n]}" AIR_SHOTS="$shots" TIMEOUT_MIN=15 \
    timeout 1500 "$ROOT/tools/air/web-serve-test.sh" "${QUERY[$n]}&remaster=0" > "$OUT/$n.log" 2>&1
  code=$?
  nfail=$(grep -c '^FAIL' "$OUT/$n.log" || true)
  npass=$(grep -c '^PASS' "$OUT/$n.log" || true)
  # the helper script can end with a harmless "kill: No such process" from its cleanup trap: judge by the checks
  if [ $nfail -eq 0 ] && { [ "$npass" -gt 0 ] && [ $code -le 1 ] || [ $code -eq 0 ]; }; then line="PASS $n ($npass checks)"; else line="FAIL $n (exit $code, $npass passed, $nfail failed)"; fail=1; fi
  echo "$line" | tee -a "$OUT/summary.txt"
done

# air-screen-test (its own loop: two shapes per act)
if [ "$SET" != quick ] && want screen; then
  AIR_SHOTS="$ROOT/shots/baseline/screen" "$ROOT/tests/air-screen-test.sh" ${SCREEN_CASES:-} 2>&1 | tee "$OUT/screen.log" | grep -E '^(PASS|FAIL)' | tee -a "$OUT/summary.txt"
  [ "${PIPESTATUS[0]}" -eq 0 ] || fail=1
fi

echo "---- $(grep -c '^PASS' "$OUT/summary.txt") passed, $(grep -c '^FAIL' "$OUT/summary.txt") failed" | tee -a "$OUT/summary.txt"
exit $fail

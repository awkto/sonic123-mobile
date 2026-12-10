#!/bin/bash
# SPDX-License-Identifier: MIT
# Sonic Classics menu (#9) and one APK (#3) on the Android emulator. Run on the build host with an emulator running.
#
#   tests/emu-menu-test.sh <apk> <out dir> <step> [...]
#
# ANDROID_SERIAL picks the emulator (default emulator-5554). Game data: GAME_DIR (default ~/game: s1/Data.rsdk, s2/Data.rsdk,
# s3/Sonic_Knuckles_wSonic3.bin), pushed to the emulator's Download folder for the file picker. Steps (any order, repeatable):
#   install            fresh install of the APK (uninstalls first), pushes the game data to Download
#   import <s1|s2|s3|cd|mania>  Settings > Game data > the game > system file picker > the file
#   shot <name>        screenshot <out>/<name>.png
#   tap <regex>        tap the view whose "text|content description" matches (tools/emu.sh tap-text)
#   wait <regex> [s]   wait for such a view
#   back | home        Back key / the home tab
#   sleep <s>
#   upgrade            install the APK over the current one (keeps the app's files: an update from 1.1.2)
#   seed-s3k-old       1.1.2 saves in all three old Sonic 3 & Knuckles cards: slot 1 in all three, slot 2 in two, slot 3 in one, and
#                      a slot 6 save (slot 1 collides in all three). Run after "install", before "upgrade".
#   state              print the files the menu and the engines keep (slot files, records)
# e.g. a new game: tap 'Sonic the Hedgehog 2' tap 'Slot 1, new game' tap 'Knuckles' tap 'Start' sleep 40 shot s2-new
set -euo pipefail
APK=$1 OUT=$2
shift 2
export ANDROID_SERIAL="${ANDROID_SERIAL:-emulator-5554}"
PATH="${ANDROID_HOME:-/opt/android-sdk}/platform-tools:$PATH"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
EMU="$ROOT/tools/emu.sh"
export TAP_MS="${TAP_MS:-120}" # short taps: a long press holds a save slot
GAME_DIR="${GAME_DIR:-$HOME/game}"
PKG=dev.awkto.sonic123
mkdir -p "$OUT"

while [ $# -gt 0 ]; do
  step=$1; shift
  case "$step" in
    install)
      adb uninstall $PKG >/dev/null 2>&1 || true
      adb install -r "$APK" >/dev/null
      adb shell mkdir -p /sdcard/Download
      for f in s1/Data.rsdk:S1-Data.rsdk s2/Data.rsdk:S2-Data.rsdk s3/Sonic_Knuckles_wSonic3.bin:Sonic_Knuckles_wSonic3.bin cd/Data.rsdk:CD-Data.rsdk mania/Data.rsdk:Mania-Data.rsdk; do
        [ -f "$GAME_DIR/${f%%:*}" ] || continue
        adb shell ls "/sdcard/Download/${f#*:}" >/dev/null 2>&1 || adb push "$GAME_DIR/${f%%:*}" "/sdcard/Download/${f#*:}" >/dev/null
      done
      adb shell am start -W -n $PKG/.LauncherActivity >/dev/null
      sleep 3 ;;
    import)
      g=$1; shift
      case $g in s1) row='Sonic 1 Data.rsdk'; file='S1-Data.rsdk' ;; s2) row='Sonic 2 Data.rsdk'; file='S2-Data.rsdk' ;;
                  s3) row='Sonic 3 .* Knuckles ROM'; file='Sonic_Knuckles_wSonic3.bin' ;;
                  cd) row='Sonic CD Data.rsdk'; file='CD-Data.rsdk' ;; mania) row='Sonic Mania Data.rsdk'; file='Mania-Data.rsdk' ;; esac
      "$EMU" tap-text '\|Settings$'; sleep 2
      for _ in 1 2 3 4 5 6 7 8; do # the Settings list is long (it grows with every wave): scroll until the row is on screen
        "$EMU" wait-text "\\|$row\$" 1 >/dev/null 2>&1 && break
        adb shell input swipe 540 1900 540 500 300; sleep 1
      done
      "$EMU" tap-text "\\|$row\$"; sleep 4
      # the system picker: open Downloads if it starts elsewhere, then the file
      "$EMU" wait-text "$file" 10 || { "$EMU" tap-text 'Show roots|Open navigation drawer' || true; sleep 2; "$EMU" tap-text '^Downloads\|' || true; sleep 3; }
      TAP_MS=60 "$EMU" tap-text "^$file\\|"; sleep 2
      "$EMU" tap-text '^Select\|' 2>/dev/null || true # a long press selects instead of opening
      sleep 20 ;;
    upgrade) adb install -r "$APK" >/dev/null; adb shell am start -W -n $PKG/.LauncherActivity >/dev/null; sleep 3 ;;
    seed-s3k-old)
      T=$(mktemp -d)
      python3 - "$T" <<'PY'
import sys, os
t = sys.argv[1]
def rec(zone, ch, lives):  # 10 bytes: status, ?, char << 4, zone index, ..., lives; then a 0x20 score block
    d = bytearray(10); d[2] = ch << 4; d[3] = zone; d[8] = lives
    return bytes(d)
def f(name, used):
    b = bytearray(0x150)
    for i in range(8): b[i*10] = 0x80
    for i, (zone, ch, lives) in used.items():
        b[i*10:i*10+10] = rec(zone, ch, lives)
        b[0x50+i*0x20:0x50+i*0x20+4] = (1000*(i+1)).to_bytes(4, 'big')
    open(os.path.join(t, 'slots-%s.bin' % name), 'wb').write(b)
f('s3k', {0: (0, 0, 3), 1: (1, 1, 4)})
f('s3',  {0: (3, 1, 5), 1: (2, 0, 6), 5: (5, 2, 7)})
f('sk',  {0: (7, 3, 8), 2: (8, 1, 9)})
PY
      adb shell mkdir -p /sdcard/Android/data/$PKG/files/sonic123
      for v in s3k s3 sk; do adb push "$T/slots-$v.bin" /sdcard/Android/data/$PKG/files/sonic123/ >/dev/null; done
      rm -rf "$T"
      # the menu's records (debug build: run-as): who was played last, so the collision has a winner; last.txt names an old slot
      for m in s3k-0:100 s3-0:300 sk-0:200 s3k-1:500 s3-1:400; do
        adb shell "run-as $PKG sh -c 'mkdir -p files/meta; echo \"{\\\"played\\\":60000,\\\"last\\\":${m#*:}}\" > files/meta/${m%%:*}.json'"
      done
      adb shell "run-as $PKG sh -c 'echo -n sk:0 > files/meta/last.txt'"
      echo "seeded: s3k {1,2}  s3 {1,2,6}  sk {1,3}: after the update 7 saves must be reachable" ;;
    shot) "$EMU" shot "$OUT/$1.png"; echo "shot $1"; shift ;;
    tap) "$EMU" tap-text "$1"; shift; sleep 1.5 ;;
    wait) "$EMU" wait-text "$1" "${2:-60}"; shift; [ $# -gt 0 ] && [[ "$1" =~ ^[0-9]+$ ]] && shift || true ;;
    back) adb shell input keyevent KEYCODE_BACK; sleep 1.5 ;;
    home) "$EMU" tap-text '\|Games$'; sleep 1.5 ;;
    sleep) sleep "$1"; shift ;;
    state)
      adb shell "ls -l /sdcard/Android/data/$PKG/files/sonic123/ 2>/dev/null; run-as $PKG ls 2>/dev/null" || true
      adb shell "su 0 sh -c 'ls -l /data/data/$PKG/files/meta /data/data/$PKG/files/s1 /data/data/$PKG/files/s2; cat /data/data/$PKG/files/meta/*.json'" 2>/dev/null || true
      echo ;;
    *) echo "unknown step $step" >&2; exit 2 ;;
  esac
done

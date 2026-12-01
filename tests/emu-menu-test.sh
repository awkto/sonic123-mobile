#!/bin/bash
# SPDX-License-Identifier: MIT
# Sonic Classics menu (#9) and one APK (#3) on the Android emulator. Run on the build host with an emulator running.
#
#   tests/emu-menu-test.sh <apk> <out dir> <step> [...]
#
# ANDROID_SERIAL picks the emulator (default emulator-5554). Game data: GAME_DIR (default ~/game: s1/Data.rsdk, s2/Data.rsdk,
# s3/Sonic_Knuckles_wSonic3.bin), pushed to the emulator's Download folder for the file picker. Steps (any order, repeatable):
#   install            fresh install of the APK (uninstalls first), pushes the game data to Download
#   import <s1|s2|s3>  Settings > Game data > the game > system file picker > the file
#   shot <name>        screenshot <out>/<name>.png
#   tap <regex>        tap the view whose "text|content description" matches (tools/emu.sh tap-text)
#   wait <regex> [s]   wait for such a view
#   back | home        Back key / the home tab
#   sleep <s>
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
      for f in s1/Data.rsdk:S1-Data.rsdk s2/Data.rsdk:S2-Data.rsdk s3/Sonic_Knuckles_wSonic3.bin:Sonic_Knuckles_wSonic3.bin; do
        adb shell ls "/sdcard/Download/${f#*:}" >/dev/null 2>&1 || adb push "$GAME_DIR/${f%%:*}" "/sdcard/Download/${f#*:}" >/dev/null
      done
      adb shell am start -W -n $PKG/.LauncherActivity >/dev/null
      sleep 3 ;;
    import)
      g=$1; shift
      case $g in s1) row='Sonic 1 Data.rsdk'; file='S1-Data.rsdk' ;; s2) row='Sonic 2 Data.rsdk'; file='S2-Data.rsdk' ;;
                  s3) row='Sonic 3 .* Knuckles ROM'; file='Sonic_Knuckles_wSonic3.bin' ;; esac
      "$EMU" tap-text '\|Settings$'; sleep 2
      adb shell input swipe 540 1800 540 600 300; sleep 1
      "$EMU" tap-text "\\|$row\$"; sleep 4
      # the system picker: open Downloads if it starts elsewhere, then the file
      "$EMU" wait-text "$file" 10 || { "$EMU" tap-text 'Show roots|Open navigation drawer' || true; sleep 2; "$EMU" tap-text '^Downloads$' || true; sleep 3; }
      TAP_MS=60 "$EMU" tap-text "$file"; sleep 2
      "$EMU" tap-text '^Select\|' 2>/dev/null || true # a long press selects instead of opening
      sleep 20 ;;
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

#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Android emulator check that S3&K act starts survive in portrait (#26: Tails alone died right after the start of AIZ 1).
# Run on the build host with the Sonic Classics APK:
#
#   tests/air-start-android.sh <apk> <out dir> [stage:char ...]      (default aiz1:tails aiz1:sonic aiz1:knuckles aiz1:sonictails
#                                                                    mhz1:tails mhz1:sonic mhz1:knuckles mhz1:sonictails)
#
# Starts an x86_64 emulator (AVD $AVD, default wmenu; port 5554, software GL, killed at the end), installs the APK, puts the
# ROM where the menu's import puts it, then quick-starts each act in portrait the way the menu's "start at any act"
# does (GameActivity with the menu's arguments) and leaves the player standing for $SECS seconds (default 60). The engine logs
# the player's lives, position and routine every 2 seconds in levels ("sonic123: level" lines in logcat, Features.cpp); the
# check fails if a life was lost or the player was dead (routine 6) at any point. Screenshots <out>/<stage>-<char>-*.png.
# GAME_DIR as for emu-menu-test.sh (default ~/game).
set -euo pipefail
APK=$1 OUT=$2
shift 2
ROOT=$(cd "$(dirname "$0")/.." && pwd)
export ANDROID_HOME=${ANDROID_HOME:-/opt/android-sdk}
export ANDROID_SERIAL=emulator-5554
PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
AVD=${AVD:-wmenu}
SECS=${SECS:-60}
PKG=dev.awkto.sonic123
CASES=("$@")
[ ${#CASES[@]} -gt 0 ] || CASES=(aiz1:tails aiz1:sonic aiz1:knuckles aiz1:sonictails mhz1:tails mhz1:sonic mhz1:knuckles mhz1:sonictails)
mkdir -p "$OUT"

if adb devices | grep -q emulator-5554; then echo "emulator-5554 is already in use" >&2; exit 1; fi
nice -n 5 emulator -avd "$AVD" -port 5554 -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot \
  -memory 4096 >"$OUT/emulator.log" 2>&1 &
EMU=$!
trap 'adb emu kill >/dev/null 2>&1 || true; sleep 3; kill $EMU 2>/dev/null || true' EXIT
adb wait-for-device
until [[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; do sleep 3; done
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 0
adb shell settings put secure immersive_mode_confirmations confirmed
sleep 20
adb uninstall $PKG >/dev/null 2>&1 || true
adb install "$APK" >/dev/null
# The ROM where the menu's import puts it (the app's external files dir), owned by the app; the game activity is not
# exported: start it as root (emulator images allow adb root)
adb shell am start -W -n $PKG/.LauncherActivity >/dev/null; sleep 10
adb root >/dev/null 2>&1; sleep 3; adb wait-for-device
adb shell mkdir -p /sdcard/Android/data/$PKG/files
adb push "${GAME_DIR:-$HOME/game}/s3/Sonic_Knuckles_wSonic3.bin" /sdcard/Android/data/$PKG/files/ >/dev/null
U=$(adb shell stat -c %u /data/data/$PKG | tr -d '\r'); G=$(adb shell stat -c %g /data/media/0/Android/data/$PKG | tr -d '\r')
adb shell chown -R "$U:$G" /data/media/0/Android/data/$PKG

fail=0
for c in "${CASES[@]}"; do
  stage=${c%%:*} char=${c#*:}
  adb shell am force-stop $PKG; sleep 2
  adb logcat -c
  adb shell am start -n $PKG/org.eukaryot.sonic3air.GameActivity --es game s3 --es s123game s3k --ei s123slot -1 \
    --esa s123menuArgs "-s123game=s3k,-s123slot=-1,-stage=$stage,-char=$char" >/dev/null
  # wait for the level (first log line), then watch
  for _ in $(seq 1 90); do adb logcat -d 2>/dev/null | grep -q "sonic123: level" && break; sleep 2; done
  "$ROOT/tools/emu.sh" tap-text '^Wait$' 2>/dev/null || true		# "System UI isn't responding" on a slow software-GL emulator
  sleep "$SECS"
  adb exec-out screencap -p > "$OUT/$stage-$char.png"
  log=$(adb logcat -d 2>/dev/null | grep "sonic123: level" || true)
  echo "$log" > "$OUT/$stage-$char.log"
  n=$(echo "$log" | grep -c "sonic123: level" || true)
  first=$(echo "$log" | head -n1 | sed -n 's/.*lives \([0-9]*\).*/\1/p')
  last=$(echo "$log" | tail -n1 | sed -n 's/.*lives \([0-9]*\).*/\1/p')
  dead=$(echo "$log" | grep -c "routine 6" || true)
  width=$(echo "$log" | tail -n1 | sed -n 's/.*screen \([0-9x]*\).*/\1/p')
  if [ "$n" -lt 5 ] || [ -z "$first" ] || [ "$first" != "$last" ] || [ "$dead" -gt 0 ]; then
    echo "FAIL $stage $char: $n samples, lives $first -> $last, dead in $dead samples, screen $width"; fail=1
  else
    echo "PASS $stage $char: $n samples, lives $first -> $last, screen $width"
  fi
done
exit $fail

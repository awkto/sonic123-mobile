#!/bin/bash
# SPDX-License-Identifier: MIT
# Level map (#10) on the Android emulator: install the APK, quick start a stage (portrait, ORIENT=2 landscape), tap the map
# button, screenshots of the game and the map, pan, close it (the X), then a gamepad's Select opens it and B closes it.
# Prints the map's own timings from logcat (park, open, objects drawn, view frame rate at close).
# usage: tests/emu-map-test.sh <apk> <s1|s2> <Data.rsdk> <outdir> [stage name in the launcher's Start at list, default the first]
# Run on the host with the emulator (ANDROID_SERIAL, default emulator-5554). Env: WAIT (seconds for the stage, default 30).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
APK=$1 GAME=$2 DATA=$3 OUT=$4 STAGE=${5:-}
export ANDROID_SERIAL="${ANDROID_SERIAL:-emulator-5554}"
PATH="${ANDROID_HOME:-/opt/android-sdk}/platform-tools:$PATH"
EMU="$ROOT/tools/emu.sh"
PKG=dev.awkto.sonic123
mkdir -p "$OUT"
ORIENTATION=$([ "${ORIENT:-1}" = 2 ] && echo landscape || echo portrait)
adb install -r "$APK" | tail -1
adb push "$DATA" /data/local/tmp/$GAME.rsdk >/dev/null
adb shell run-as $PKG mkdir -p files/$GAME
adb shell run-as $PKG cp /data/local/tmp/$GAME.rsdk files/$GAME/Data.rsdk
adb shell settings put system accelerometer_rotation 0
adb shell am force-stop $PKG
# settings: ORIENT=1 portrait (default) or 2 landscape, no zoom
printf '<?xml version="1.0" encoding="utf-8" standalone="yes" ?>\n<map>\n<int name="orientation" value="%s" />\n</map>\n' "${ORIENT:-1}" > /tmp/s123-sp.xml
adb push /tmp/s123-sp.xml /data/local/tmp/sp.xml >/dev/null
adb shell run-as $PKG mkdir -p shared_prefs
adb shell run-as $PKG cp /data/local/tmp/sp.xml shared_prefs/settings.xml
adb logcat -c
# the launcher's "Start at…" of that game's row (the game activity is not exported)
adb shell am start -n $PKG/.LauncherActivity >/dev/null
sleep 4
$EMU tap-text '(?i)^start at' "$([ "$GAME" = s2 ] && echo 2 || echo 1)"
SEL=${STAGE:-(Green Hill|Emerald Hill) 1}
# (emu.sh matches "<text>|<content-desc>")
$EMU wait-text "^$SEL\|" 20 && $EMU tap-text "^$SEL\|"
$EMU wait-text '(?i)^sonic\|' 20 && $EMU tap-text '(?i)^sonic\|'
sleep "${WAIT:-30}"
log() { adb logcat -d -s sonic123 | grep -E "map|fast-forward" | cut -c 33- | tail -${1:-6}; }

# the map button: third in FeatureButtonsView's row (its radius r = min(h * 0.425, w / 7.2), centre at 5.95 r from the left)
map_button() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb shell cat /sdcard/ui.xml | python3 -c '
import re, sys
for n in re.findall(r"<node [^>]*>", sys.stdin.read()):
    if "Fast-forward, zoom and map" in n:
        l, t, r, b = map(int, re.findall(r"\d+", re.search(r"bounds=\"([^\"]*)\"", n).group(1)))
        rad = min((b - t) * 0.425, (r - l) / 7.2)
        print(int(l + 5.95 * rad), (t + b) // 2); break'
}

# portrait: the row at the top left of the control area; landscape: at the top of the picture, right of centre
$EMU shot "$OUT/$ORIENTATION-game.png"
TAP_MS=120 $EMU tap $(map_button)
sleep 8
$EMU shot "$OUT/$ORIENTATION-map.png"
log
adb shell input swipe 700 1200 300 1300 400; sleep 2
$EMU shot "$OUT/$ORIENTATION-map-panned.png"
$EMU tap-text 'Back to the game' && sleep 3
$EMU shot "$OUT/$ORIENTATION-closed.png"
log 3

# gamepad: Select opens, B closes
adb shell input gamepad keyevent KEYCODE_BUTTON_SELECT; sleep 8
$EMU shot "$OUT/$ORIENTATION-gamepad-map.png"
adb shell input gamepad keyevent KEYCODE_BUTTON_B; sleep 3
$EMU shot "$OUT/$ORIENTATION-gamepad-closed.png"
log 12 | tee "$OUT/logcat.txt"

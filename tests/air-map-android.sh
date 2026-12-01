#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Android emulator check of the S3&K level map (#10). Run on the build host after tools/air/build-apk.sh:
#
#   tests/air-map-android.sh [stage] [char]       (default hcz1 knuckles; screenshots in shots/issue10-android/)
#
# Starts an x86_64 API 34 emulator (AVD $AVD, created if missing, port 5554, software GL), installs out/sonic3air-*.apk,
# puts the ROM (game/s3/) into the app's files dir, quick-starts the level in portrait, taps MAP in the pad's top bar
# (map screenshots, logcat line with the snapshot timing), Back closes it, switches to landscape (SCREEN > Landscape) and
# taps the MAP pill over the game, then gamepad Select (key event) opens it and B closes it. The emulator is killed at the end.
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
export ANDROID_HOME=${ANDROID_HOME:-/opt/android-sdk}
export ANDROID_SERIAL=emulator-5554
PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
STAGE=${1:-hcz1}; CHAR=${2:-knuckles}
AVD=${AVD:-tma}
OUT="$ROOT/shots/issue10-android"; mkdir -p "$OUT"
APK=$(ls -t "$ROOT"/out/sonic3air-*.apk | head -n1)
PKG=dev.awkto.sonic3air

if adb devices | grep -q emulator-5554; then echo "emulator-5554 is already in use" >&2; exit 1; fi
if [[ ! -d "$HOME/.android/avd/$AVD.avd" ]]; then
  echo no | avdmanager create avd -n "$AVD" -k "system-images;android-34;google_apis;x86_64" -d pixel_6 >/dev/null
fi
nice -n 5 emulator -avd "$AVD" -port 5554 -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot \
  -memory 4096 >"$ROOT/out/emu-map.log" 2>&1 &
EMU=$!
trap 'adb emu kill >/dev/null 2>&1 || true; sleep 3; kill $EMU 2>/dev/null || true' EXIT
adb wait-for-device
until [[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; do sleep 3; done
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 0
adb shell settings put secure immersive_mode_confirmations confirmed
adb uninstall $PKG >/dev/null 2>&1 || true		# fresh app (the landscape step below saves the orientation setting)
adb install "$APK" >/dev/null
# Let the app create its files dir (it then asks for the ROM), then put the ROM copy there like the ROM import does
adb shell am start -n $PKG/org.eukaryot.sonic3air.GameActivity >/dev/null; sleep 20
adb shell am force-stop $PKG; sleep 2
adb push "$ROOT/game/s3/Sonic_Knuckles_wSonic3.bin" /sdcard/Android/data/$PKG/files/ >/dev/null
# Files pushed by adb belong to the shell user; hand the app's external dir back to the app (emulator images allow root)
adb root >/dev/null 2>&1 && sleep 3
U=$(adb shell stat -c %u /data/data/$PKG | tr -d '\r'); G=$(adb shell stat -c %g /data/media/0/Android/data/$PKG | tr -d '\r')
adb shell chown -R "$U:$G" /data/media/0/Android/data/$PKG
adb unroot >/dev/null 2>&1 || true; sleep 3; adb wait-for-device
shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "shot $1"; }
tap() { adb shell input tap "$1" "$2"; }
read -r W H < <(adb shell wm size | sed -n 's/.*: \([0-9]*\)x\([0-9]*\).*/\1 \2/p' | tail -n1)
DENS=$(adb shell wm density | sed -n 's/.*: \([0-9]*\).*/\1/p' | tail -n1)
echo "screen ${W}x${H} density $DENS"

# A freshly booted emulator sends a config change or two shortly after boot; A.I.R. closes when its activity is recreated
# twice in a row (see docs/air.md, known problems), so give it a moment and start again if that happened
sleep 30
adb logcat -c
front() { adb shell dumpsys activity activities | grep -q "topResumedActivity.*$PKG"; }
for attempt in 1 2; do
  adb shell am start -n $PKG/org.eukaryot.sonic3air.GameActivity --es stage "$STAGE" --es char "$CHAR" >/dev/null
  sleep 60
  "$ROOT/tools/emu.sh" tap-text '^Wait$' 2>/dev/null || true		# "System UI isn't responding" on a slow software-GL emulator
  front && break
  echo "game closed after start (attempt $attempt), starting again"
done
# a slow software-GL emulator often shows "System UI isn't responding": wait it out
dismiss() { "$ROOT/tools/emu.sh" tap-text '^Wait$' 2>/dev/null || true; adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1 || true; }
dismiss; sleep 2
shot "$STAGE-$CHAR-1-game-portrait"
if ! front; then
  echo "game not in front:"; adb logcat -d | grep -E "FATAL|AndroidRuntime|oxygen|SDL|ActivityTaskManager" | tail -n 40; exit 1
fi

# Pills in the portrait pad's top bar (same layout maths as Sonic123TouchControls.onSizeChanged); the pad's top edge is
# found in the screenshot (first row of the pad background colour below the game band). Prints SCREEN x y, MAP x y.
cat > "$ROOT/out/pills.py" <<'PY'
import sys
from PIL import Image
w, h, dens = map(float, sys.argv[1:4]); d = dens / 160
im = Image.open(sys.argv[4]).convert('RGB')
band = round(w * 9 / 16)
pad_top = next(y for y in range(band, int(h)) if all(sum(abs(a - b) for a, b in zip(im.getpixel((x, y)), (18, 19, 28))) < 8 for x in (2, int(w) // 2, int(w) - 3)))
ch = h - pad_top
area_top = min(56 * d, ch * 0.18); pill_h = min(36 * d, area_top * 0.7); pill_w = pill_h * 2.6; m = 12 * d
pause_r = pill_h * 0.6; pause_x = w - m - pause_r; gap = 8 * d
sl = m + pill_w + gap; sr = pause_x - pause_r - gap
fw = min(pill_w, (sr - sl - 2 * gap) / 3); fl = (sl + sr) / 2 - 1.5 * fw - gap
y = pad_top + m + pill_h / 2
print(int(m + pill_w / 2), int(y), int(fl + 2 * (fw + gap) + fw / 2), int(y))
PY
read -r SX SY MX MY < <(python3 "$ROOT/out/pills.py" "$W" "$H" "$DENS" "$OUT/$STAGE-$CHAR-1-game-portrait.png")
echo "SCREEN at $SX,$SY, MAP at $MX,$MY"
dismiss; tap "$MX" "$MY"; sleep 10
shot "$STAGE-$CHAR-2-map-portrait"
adb shell input swipe 700 1500 300 1300 300; sleep 3
shot "$STAGE-$CHAR-3-map-portrait-panned"
adb shell input keyevent KEYCODE_BACK; sleep 5
shot "$STAGE-$CHAR-4-closed"

# Landscape (SCREEN > Landscape): MAP is the third pill at the top centre
dismiss; tap "$SX" "$SY"; sleep 4
"$ROOT/tools/emu.sh" tap-text '^Landscape' || true
sleep 3
"$ROOT/tools/emu.sh" tap-text '^(OK|Close|Done)$' 2>/dev/null || true
sleep 10
shot "$STAGE-$CHAR-5-game-landscape"
read -r LW LH < <(python3 -c "from PIL import Image; im=Image.open('$OUT/$STAGE-$CHAR-5-game-landscape.png'); print(*im.size)")
read -r LX LY < <(python3 -c "
d = $DENS / 160; w = $LW
pw = round(3 * 76 * d + 40 * d); ph = round(44 * d); m = 6 * d; gap = 10 * d
left = (w - pw) // 2; pill = (pw - 2 * m - 2 * gap) / 3
print(int(left + m + 2 * (pill + gap) + pill / 2), int(ph / 2))")
echo "landscape ${LW}x${LH}, MAP pill at $LX,$LY"
dismiss; tap "$LX" "$LY"; sleep 10
shot "$STAGE-$CHAR-6-map-landscape"
adb shell input keyevent KEYCODE_BACK; sleep 5
dismiss; adb shell input keyevent KEYCODE_BUTTON_SELECT; sleep 10
shot "$STAGE-$CHAR-7-map-gamepad-select"
adb shell input keyevent KEYCODE_BUTTON_B; sleep 5
shot "$STAGE-$CHAR-8-closed-landscape"
echo "map log:"; adb logcat -d -s sonic123:I | grep "map:" || true
adb logcat -d | grep -E "sonic123 map|FATAL|AndroidRuntime: |ANR in" | head -n 20 || true

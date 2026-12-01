#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Android emulator check of the S3&K level map (#10). Run on the build host after tools/air/build-apk.sh:
#
#   tests/air-map-android.sh [stage] [char]       (default hcz1 knuckles; screenshots in shots/issue10-android/)
#
# Starts an x86_64 API 34 emulator (AVD $AVD, created if missing, port 5554, software GL), installs out/sonic3air-*.apk,
# puts the ROM (game/s3/) into the app's files dir, quick-starts the level in portrait, taps MAP in the pad's top bar
# (map screenshot, logcat line with the snapshot timing), Back closes it, then the same in landscape with the MAP pill
# over the game, and gamepad Select (key event) opens it once more. The emulator is killed at the end.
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
adb install -r "$APK" >/dev/null
adb shell mkdir -p /sdcard/Android/data/$PKG/files
adb push "$ROOT/game/s3/Sonic_Knuckles_wSonic3.bin" /sdcard/Android/data/$PKG/files/ >/dev/null
shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "shot $1"; }
tap() { adb shell input tap "$1" "$2"; }
read -r W H < <(adb shell wm size | sed -n 's/.*: \([0-9]*\)x\([0-9]*\).*/\1 \2/p' | tail -n1)
DENS=$(adb shell wm density | sed -n 's/.*: \([0-9]*\).*/\1/p' | tail -n1)
echo "screen ${W}x${H} density $DENS"

adb logcat -c
adb shell am start -n $PKG/org.eukaryot.sonic3air.GameActivity --es stage "$STAGE" --es char "$CHAR" >/dev/null
sleep 75
shot "$STAGE-$CHAR-1-game-portrait"

# MAP pill in the portrait pad (same layout maths as Sonic123TouchControls.onSizeChanged, status bar inset from dumpsys)
TOP=$(adb shell dumpsys window | sed -n 's/.*mStableInsets=Rect(0, \([0-9]*\).*/\1/p' | head -n1); TOP=${TOP:-0}
read -r MX MY < <(python3 - "$W" "$H" "$DENS" "$TOP" <<'EOF'
import sys
w, h, dens, top = map(float, sys.argv[1:5]); d = dens / 160
band = round(w * 9 / 16); ch = h - top - band
area_top = min(56 * d, ch * 0.18); pill_h = min(36 * d, area_top * 0.7); pill_w = pill_h * 2.6; m = 12 * d
pause_r = pill_h * 0.6; pause_x = w - m - pause_r; gap = 8 * d
sl = m + pill_w + gap; sr = pause_x - pause_r - gap
fw = min(pill_w, (sr - sl - 2 * gap) / 3); fl = (sl + sr) / 2 - 1.5 * fw - gap
x = fl + 2 * (fw + gap) + fw / 2; y = top + band + m + pill_h / 2
print(int(x), int(y))
EOF
)
echo "MAP pill at $MX,$MY"
tap "$MX" "$MY"; sleep 12
shot "$STAGE-$CHAR-2-map-portrait"
adb shell input swipe 700 1400 300 1200 300; sleep 3
shot "$STAGE-$CHAR-3-map-portrait-panned"
adb logcat -d -s sonic123:I | tail -n 3
adb shell input keyevent KEYCODE_BACK; sleep 5
shot "$STAGE-$CHAR-4-closed"

# Landscape: MAP is the third pill at the top centre
adb shell settings put system user_rotation 1; sleep 12
read -r LW LH <<<"$H $W"
python3 - "$LW" "$DENS" > "$ROOT/out/pill.txt" <<'EOF'
import sys
w, dens = float(sys.argv[1]), float(sys.argv[2]); d = dens / 160
pw = round(3 * 76 * d + 40 * d); ph = round(44 * d); m = 6 * d; gap = 10 * d
left = (w - pw) / 2; pill = (pw - 2 * m - 2 * gap) / 3
print(int(left + m + 2 * (pill + gap) + pill / 2), int(m + (ph - 2 * m) / 2))
EOF
read -r LX LY < "$ROOT/out/pill.txt"
shot "$STAGE-$CHAR-5-game-landscape"
tap "$LX" "$LY"; sleep 12
shot "$STAGE-$CHAR-6-map-landscape"
adb shell input keyevent KEYCODE_BACK; sleep 5
adb shell input keyevent KEYCODE_BUTTON_SELECT; sleep 12
shot "$STAGE-$CHAR-7-map-gamepad-select"
adb shell input keyevent KEYCODE_BUTTON_B; sleep 5
shot "$STAGE-$CHAR-8-closed-landscape"
echo "map log:"; adb logcat -d -s sonic123:I | grep "map:" || true
adb logcat -d | grep -E "FATAL|AndroidRuntime: |ANR in" | head -n 20 || true

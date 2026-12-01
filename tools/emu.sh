#!/bin/bash
# SPDX-License-Identifier: MIT
# Small adb helpers for emulator tests (run on the host with the emulator). ANDROID_SERIAL picks the device
# (default emulator-5554). The emulator is slow (software GL, a few fps in the engine), so taps are long presses: input swipe x y x y $TAP_MS (400).
#   tools/emu.sh tap-text '<regex on text or content-desc>' [n]   tap the centre of the n-th (default 1st) matching view
#   tools/emu.sh wait-text '<regex>' [secs=30]                 wait until such a view is on screen
#   tools/emu.sh tap x y                                       tap screen coordinates
#   tools/emu.sh shot out.png                                  screenshot
set -euo pipefail
export ANDROID_SERIAL="${ANDROID_SERIAL:-emulator-5554}"
PATH="${ANDROID_HOME:-/opt/android-sdk}/platform-tools:$PATH"
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml; }
find_bounds() { # regex [n] -> "x y" centre of the n-th node whose text or content-desc matches
  dump | python3 -c '
import re, sys
pat = re.compile(sys.argv[1])
skip = int(sys.argv[2]) - 1 if len(sys.argv) > 2 else 0
for m in re.finditer(r"<node [^>]*>", sys.stdin.read()):
    n = m.group(0)
    t = re.search(r" text=\"([^\"]*)\"", n).group(1) + "|" + re.search(r"content-desc=\"([^\"]*)\"", n).group(1)
    if pat.search(t):
        if skip > 0:
            skip -= 1
            continue
        b = list(map(int, re.findall(r"\d+", re.search(r"bounds=\"([^\"]*)\"", n).group(1))))
        print((b[0] + b[2]) // 2, (b[1] + b[3]) // 2); break
' "$1" "${2:-1}"
}
case "$1" in
  tap) adb shell input swipe "$2" "$3" "$2" "$3" "${TAP_MS:-400}" ;;
  tap-text)
    xy=$(find_bounds "$2" "${3:-1}"); [ -n "$xy" ] || { echo "no view matching '$2'" >&2; exit 1; }
    adb shell input swipe $xy $xy "${TAP_MS:-400}" ;;
  wait-text)
    for _ in $(seq 1 "${3:-30}"); do [ -n "$(find_bounds "$2")" ] && exit 0; sleep 1; done
    echo "timeout waiting for '$2'" >&2; exit 1 ;;
  shot) adb exec-out screencap -p > "$2" ;;
  *) echo "usage: see header" >&2; exit 2 ;;
esac

#!/bin/bash
# SPDX-License-Identifier: MIT
# Build the standalone Sonic & Knuckles app (A.I.R. + a WebView menu, no game data) into dist/sonicknuckles-<version>.apk.
# Needs JDK 17 and an Android SDK with NDK 29.0.14206865, cmake 3.22.1, platform 36, build-tools 36.
# Env: ANDROID_HOME (default /opt/android-sdk), ABIS (default "arm64-v8a"; "x86_64" for an emulator, "arm64-v8a;x86_64" for both),
#      VARIANT (default release), S123_KEYSTORE / S123_KEYSTORE_PASS / S123_KEY_ALIAS / S123_KEY_PASS for a release key (else the
#      debug key signs), AIR_PACKED=<dir> packed A.I.R. data to use (enginedata.bin gamedata.bin audiodata.bin metadata.json
#      scripts.bin); default: build A.I.R. for Linux and pack it (tools/air/build-linux.sh, tools/air/pack-data.sh).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
export ANDROID_HOME="${ANDROID_HOME:-/opt/android-sdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
ABIS="${ABIS:-arm64-v8a}"
VARIANT="${VARIANT:-release}"
APP="$ROOT/android/skapp"

S="$ROOT/engines/air/Oxygen/sonic3air"
M="${AIR_PACKED:-$S/_master_image_template/data}"
if [ -z "${AIR_PACKED:-}" ]; then
  "$ROOT/tools/fetch-air-audio.sh"
  "$ROOT/tools/air/build-linux.sh"
  "$ROOT/tools/air/pack-data.sh"
fi
ASSETS="$APP/air-assets"
rm -rf "$ASSETS"; mkdir -p "$ASSETS/data"
cp "$M/enginedata.bin" "$M/gamedata.bin" "$M/audiodata.bin" "$M/metadata.json" "$M/scripts.bin" "$ASSETS/data/"
cp "$S/_master_image_template/config.json" "$ASSETS/"

if find "$APP/src" "$ROOT/android/games/sk" "$ASSETS" -iname '*.rsdk' -o -iname 'SData.bin' -o -iname 'Sonic_Knuckles_wSonic3.bin' -o -iname '*.ogg' -o -iname '*.ogv' | grep -q .; then
  echo "ERROR: game data in the app sources" >&2; exit 1
fi

echo "sdk.dir=$ANDROID_HOME" > "$ROOT/android/local.properties"
cd "$ROOT/android"
nice -n 10 ./gradlew --no-daemon -q ":skapp:assemble${VARIANT^}" -PABIFILTERS="$ABIS"

VER=$(sed -n "s/.*versionName '\(.*\)'.*/\1/p" "$APP/build.gradle")
mkdir -p "$ROOT/dist"
SRC=$(ls "$APP"/build/outputs/apk/"$VARIANT"/*.apk | head -n1)
OUT="$ROOT/dist/sonicknuckles-$VER.apk"
cp "$SRC" "$OUT"
"$ANDROID_HOME/build-tools/36.0.0/aapt" dump badging "$OUT" | grep -E "^package|^native-code" || true
echo "OK: $OUT ($(du -h "$OUT" | cut -f1))"

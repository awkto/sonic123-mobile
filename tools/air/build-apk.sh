#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Build the Sonic 3 A.I.R. Android APK (upstream build/_android project, app id dev.awkto.sonic3air).
#
# Steps: Linux build (needed to pack the data) -> pack data packages + compiled scripts ->
#        copy them into app/src/main/assets -> gradle assembleRelease -> out/sonic3air-<ver>.apk
#
# Env:
#   AIR_ABIS      ABIs to build (default arm64-v8a,x86_64; upstream builds all four)
#   AIR_REMASTER  1 (default) = ship the remastered soundtrack (audioremaster.bin, ~120 MB) in the APK,
#                 0 = leave it out like upstream (the game then offers to download it)
#   ANDROID_HOME  default /opt/android-sdk; needs NDK 29.0.14206865 + platform 36 (see app/build.gradle)
#   AIR_PACKED    <dir> with packed data to use (as tools/build-apk.sh), skips the Linux build + packing
#   S123_KEYSTORE / S123_KEYSTORE_PASS / S123_KEY_ALIAS / S123_KEY_PASS: release key (else the debug key signs)
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
S="$ROOT/engines/air/Oxygen/sonic3air"
A="$S/build/_android"
export ANDROID_HOME=${ANDROID_HOME:-/opt/android-sdk}

if [[ -z "${AIR_PACKED:-}" ]]; then
    "$ROOT/tools/air/build-linux.sh"
    "$ROOT/tools/air/pack-data.sh"
fi

ASSETS="$A/app/src/main/assets"
rm -rf "$ASSETS"; mkdir -p "$ASSETS/data"
M="${AIR_PACKED:-$S/_master_image_template/data}"
cp "$M/enginedata.bin" "$M/gamedata.bin" "$M/audiodata.bin" "$M/metadata.json" "$M/scripts.bin" "$ASSETS/data/"
[[ "${AIR_REMASTER:-1}" == 1 ]] && cp "$M/audioremaster.bin" "$ASSETS/data/"
cp "$S/_master_image_template/config.json" "$ASSETS/"

echo "sdk.dir=$ANDROID_HOME" > "$A/local.properties"
cd "$A"
nice -n 10 bash ./gradlew --no-daemon -q assembleRelease -PairAbis="${AIR_ABIS:-arm64-v8a,x86_64}"

VER=$(sed -n 's/.*versionName "\(.*\)".*/\1/p' app/build.gradle)
mkdir -p "$ROOT/out"
cp app/build/outputs/apk/release/app-release.apk "$ROOT/out/sonic3air-$VER.apk"
ls -l "$ROOT/out/sonic3air-$VER.apk"

#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Build the menu art tool: art/build/art.jar (JDK 11 or newer). The extractors are the Android app's; src/ has the command line, the
# pictures only the desktop menus need, and stand-ins for the few Android classes the extractors use.
#   java -jar desktop/art/build/art.jar s1 Data.rsdk desktop/app/art/s1
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd); A="$HERE/../../android"; B="$HERE/build"; P=dev/awkto/sonic123
mkdir -p "$B"; W=$(mktemp -d "$B/classes.XXXXXX"); trap 'rm -rf "${W:?}"' EXIT
find "$HERE/src" "$A/games/rsdk4art/src/$P/rsdk4art" "$A/games/s3/src/$P/games/s3/art" -name '*.java' > "$W/sources"
for f in RsdkPack CdArt ManiaArt PlayModes; do echo "$A/common/src/$P/menu/$f.java"; done >> "$W/sources"
for f in Md SkArt SkExtract; do echo "$A/games/sk/src/$P/sk/$f.java"; done >> "$W/sources"
javac -nowarn -encoding UTF-8 --release 11 -d "$W/out" "@$W/sources"
jar --create --file "$B/art.jar" --main-class dev.awkto.sonic123.desktop.Main -C "$W/out" .
ls -l "$B/art.jar"

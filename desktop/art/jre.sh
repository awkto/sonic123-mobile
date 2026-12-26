#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Small Java runtimes for the art tool, so players need no Java: art/build/jre-linux and art/build/jre-win (about 45 MB each).
# jlink of one JDK makes both; the modules come from the Temurin JDKs of the same version.
set -euo pipefail
B=$(cd "$(dirname "$0")" && pwd)/build; V=${JRE_RELEASE:-jdk-17.0.13+11}
mkdir -p "$B/jdk"; cd "$B/jdk"
get() { [ -d "$1" ] || { curl -fsSL -o "$1.$3" "https://api.adoptium.net/v3/binary/version/${V/+/%2B}/$2/x64/jdk/hotspot/normal/eclipse"; mkdir "$1.new"; if [ "$3" = zip ]; then unzip -q "$1.$3" -d "$1.new"; else tar xzf "$1.$3" -C "$1.new"; fi; mv "$1.new" "$1"; rm "$1.$3"; }; }
get linux linux tar.gz; get win windows zip
for o in linux win; do
    [ -d "../jre-$o" ] && continue
    linux/*/bin/jlink --module-path "$(echo $o/*/jmods)" --add-modules java.base,java.desktop --strip-java-debug-attributes --no-header-files --no-man-pages --compress=2 --output "../jre-$o"
done
du -sh ../jre-*

#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Build Sonic Mania's engine (sonicmania-mobile, RSDKv5) for the desktop app and put it next to app/engine/mania/embed.html.
# Env: MANIA_GIT = a sonicmania-mobile clone (default: the submodule engines/sonicmania), MANIA_REF = the commit to build (the pinned
# submodule is older: the embedding exports came with branch desktop-embed), EMSDK (default /opt/emsdk; 3.1.74).
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
SRC="${MANIA_GIT:-$ROOT/engines/sonicmania}"; REF="${MANIA_REF:-ed2d33e781bd6f0b755e7899308273e197df0aa0}"
if [ -z "${MANIA_GIT:-}" ] && [ ! -e "$SRC/.git" ]; then git -C "$ROOT" submodule update --init engines/sonicmania; fi
git -C "$SRC" cat-file -e "$REF^{commit}" 2>/dev/null || git -C "$SRC" fetch -q origin desktop-embed
B="$ROOT/build/web-mania"; mkdir -p "$B/src"
# the same commit again: its build folder is used again, so that is short
[ "$(cat "$B/ref" 2>/dev/null)" = "$(git -C "$SRC" rev-parse "$REF")" ] || { rm -rf "${B:?}/src"; mkdir -p "$B/src"; git -C "$SRC" archive "$REF" | tar -x -C "$B/src"; }
git -C "$SRC" rev-parse "$REF" > "$B/ref"
# shellcheck disable=SC1091
source "${EMSDK:-/opt/emsdk}/emsdk_env.sh" >/dev/null 2>&1
BUILD=$(cut -c1-8 "$B/ref") "$B/src/tools/build-web.sh"
cp "$B/src/dist-web/RSDKv5U.js" "$B/src/dist-web/RSDKv5U.wasm" "$ROOT/desktop/app/engine/mania/"
echo "OK: $ROOT/desktop/app/engine/mania"

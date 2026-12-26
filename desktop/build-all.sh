#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Everything for a release of the desktop app, on Linux: the engines of all five games, the menu art tool, then dist/*.AppImage and
# dist/*-win.zip, and a check that no game data or art is inside.
#   desktop/build-all.sh                 all engines, both packages
#   desktop/build-all.sh rsdk4 mania     only these engines (rsdk4 cd s3k mania), then both packages
#   desktop/build-all.sh package         only the packages, with the engines that are there
# Needs: Node 20+, JDK 17, git, cmake, ninja, g++, python3, curl, unzip, xvfb (A.I.R. compiles its scripts once) and A.I.R.'s Linux
# packages (tools/air/build-linux.sh). Two emsdk versions are installed into EMSDK_ROOT (default ~/.cache/sonic-classics) when missing.
# Env: AIR_PACKED=<A.I.R.'s packed data> skips its Linux build; TIMEFLASH_GIT, MANIA_GIT: clones to use instead of the submodules.
# No ROM and no Data.rsdk is needed or used.
set -euo pipefail
D="$(cd "$(dirname "$0")" && pwd)"; ROOT="$(dirname "$D")"
EMSDK_ROOT="${EMSDK_ROOT:-$HOME/.cache/sonic-classics}"
WANT=("$@"); [ ${#WANT[@]} -gt 0 ] || WANT=(rsdk4 cd s3k mania)
emsdk() { # version -> its folder
    local e="$EMSDK_ROOT/emsdk-$1"
    if [ ! -d "$e/upstream/emscripten" ]; then
        { mkdir -p "$EMSDK_ROOT"; [ -d "$e" ] || git clone -q --depth 1 https://github.com/emscripten-core/emsdk.git "$e"; "$e/emsdk" install "$1"; "$e/emsdk" activate "$1"; } >&2
    fi
    echo "$e"
}
step() { echo; echo "=== $* ($(date +%H:%M:%S))"; }
for e in "${WANT[@]}"; do
    case "$e" in
        rsdk4) step "Sonic 1 and 2"; S=$(emsdk 4.0.23); EMSDK="$S" "$D/build-rsdk4.sh" ;;
        cd) step "Sonic CD"; S=$(emsdk 3.1.74); ( set +u; source "$S/emsdk_env.sh" >/dev/null 2>&1; set -u; OUT="$ROOT/build/web-cd-out" DESKTOP=1 "$ROOT/tools/build-web-cd.sh" ) ;;
        s3k) step "Sonic 3 & Knuckles"; S=$(emsdk 4.0.23); EMSDK="$S" "$D/build-s3k.sh" ;;
        mania) step "Sonic Mania"; S=$(emsdk 3.1.74); EMSDK="$S" "$D/build-mania.sh" ;;
        package) ;;
        *) echo "unknown: $e (rsdk4 cd s3k mania package)" >&2; exit 2 ;;
    esac
done
for f in rsdk4/RSDKv4.wasm cd/RSDKv3.wasm s3k/sonic3air_web.wasm s3k/sonic3air.data mania/RSDKv5U.wasm; do
    [ -s "$D/app/engine/$f" ] || { echo "no engine: app/engine/$f" >&2; exit 1; }
done
step "Packages"
"$D/package.sh"
step "Contents"
"$D/check-package.sh"
( cd "$D/dist" && sha256sum ./*.AppImage ./*-win.zip | tee SHA256SUMS )

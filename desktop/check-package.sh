#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Looks into the finished packages (dist/): no game data, no ROM, no save, no menu art, no remastered soundtrack; all five engines are there.
#   desktop/check-package.sh       GAME_FILES=<folder with the player's files>: also compares the sizes and contents of every file with them
set -euo pipefail
D="$(cd "$(dirname "$0")" && pwd)"; W=$(mktemp -d); trap 'rm -rf "${W:?}"' EXIT
bad=0; no() { echo "NOT ALLOWED: $*" >&2; bad=1; }
look() { # name, folder with resources/
    local a="$W/$1-asar"
    (cd "$D" && npx asar extract "$2/resources/app.asar" "$a")
    for f in rsdk4/RSDKv4 cd/RSDKv3 s3k/sonic3air_web mania/RSDKv5U; do for x in js wasm; do [ -s "$a/app/engine/$f.$x" ] || no "$1: engine/$f.$x is missing"; done; done
    [ ! -e "$a/app/art" ] && [ ! -e "$a/app/data" ] || no "$1: app/art or app/data"
    while IFS= read -r -d '' f; do
        case "${f,,}" in *.rsdk | *wsonic3* | *.smd | *.gen | *audioremaster* | *sdata* | *savedata* | *sgame.bin) no "$1: ${f#"$W/"}" ;; esac
        # by content: RSDK packs, a Mega Drive ROM header
        case "$(head -c 6 "$f" | tr -d '\0')" in RSDKv*) no "$1: a game pack: ${f#"$W/"}" ;; esac
        case "$(dd if="$f" bs=1 skip=256 count=4 2>/dev/null | tr -d '\0')" in SEGA) no "$1: a ROM: ${f#"$W/"}" ;; esac
    done < <(find "$a" "$2" -type f -print0)
    # (the icon is in icon/)
    x=$(find "$a/app" "$a/main" -type f \( -iname '*.png' -o -iname '*.gif' -o -iname '*.jpg' -o -iname '*.ogg' -o -iname '*.wav' \)); [ -z "$x" ] || no "$1: pictures or sounds: $x"
    if [ -n "${GAME_FILES:-}" ]; then
        # any 4 KB from the middle of a game file inside any packaged file
        python3 -I - "$GAME_FILES" "$a" "$2" <<'PY' || no "$1: bytes of a game file"
import os, sys
probes = []
for r, _, fs in os.walk(sys.argv[1]):
    for f in fs:
        p = os.path.join(r, f); n = os.path.getsize(p)
        with open(p, 'rb') as h:
            for i in range(1, 40):
                h.seek(n * i // 40); b = h.read(64)
                if len(set(b)) > 24: probes.append((p, b))
hit = 0
for top in sys.argv[2:]:
    for r, _, fs in os.walk(top):
        for f in fs:
            p = os.path.join(r, f)
            if os.path.islink(p): continue
            d = open(p, 'rb').read()
            for q, b in probes:
                if b in d: print('  ' + os.path.basename(q) + ' in ' + p); hit = 1; break
print(f'  {len(probes)} samples of game files looked for')
sys.exit(hit)
PY
    fi
    echo "$1: $(find "$a" -type f | wc -l) files in the app, version $(node -p "require('$a/package.json').version")"
}
for p in "$D"/dist/*.AppImage; do [ -e "$p" ] || { no "no AppImage"; break; }; (cd "$W" && "$p" --appimage-extract >/dev/null); look linux "$W/squashfs-root"; done
for p in "$D"/dist/*-win.zip; do [ -e "$p" ] || { no "no Windows zip"; break; }; unzip -q "$p" -d "$W/win"; look win "$W/win"; done
[ $bad = 0 ] && echo "OK: no game data, no art"
exit $bad

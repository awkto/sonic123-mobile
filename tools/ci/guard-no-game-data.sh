#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Fail if a build output (APK, zip or directory) or the repository contains game data:
#  - RSDK data packs: Data.rsdk / any *.rsdk, or any file that starts with the "RSDKv" magic, whatever its name;
#  - files extracted from a data pack (Data/Game/GameConfig.bin, Data/Stages/, Data/Sprites/, Data/Music/, ...);
#  - RSDK save / user data (SData.bin, UData.bin);
#  - Mega Drive ROMs: Sonic_Knuckles_wSonic3.bin by name, the known S3&K ROM by MD5 (any 4 MiB file), any file with
#    a Mega Drive header ("SEGA GENESIS" / "SEGA MEGA DRIVE" at 0x100), and the S3&K header block inside any file
#    (e.g. a ROM packed into the web build's .data file);
#  - Sonic 3 A.I.R.'s remastered soundtrack (audioremaster.bin): our builds never ship it (the app and the web page
#    download it from upstream on request). GUARD_ALLOW_REMASTER=1 allows it (local builds only).
#   tools/ci/guard-no-game-data.sh dist/*.apk dist-web/
#   tools/ci/guard-no-game-data.sh --repo         # the git checkout: tracked files, plus no committed screenshots
set -euo pipefail
ROM_MD5=cfcc692427348e58682230a27d9e365d
BAD='(\.rsdk$|(^|/)(S|U)Data\.bin$|Sonic_Knuckles_wSonic3\.bin$)'
[[ "${GUARD_ALLOW_REMASTER:-0}" == 1 ]] || BAD="${BAD%)}|(^|/)audioremaster\.bin$)"
# a data pack's folders, case-sensitive (A.I.R.'s own lower-case data/sprites etc. are fine)
EXTRACTED='(^|/)Data/(Game/GameConfig\.bin|Stages/|Sprites/|Music/|SoundFX/|Scripts/|Palettes/|Animations/)'
# the S3&K header block at 0x100 (Mega Drive ROM header: system, copyright / date)
S3K_HEADER='SEGA GENESIS    (C)SEGA 1994.JUN'
rc=0
fail() { echo "::error::$*"; rc=1; }

check_files() { # dir label, then NUL-separated paths (relative to dir) on stdin
    local dir=$1 label=$2 here=$PWD f hits
    local -a files=()
    while IFS= read -r -d '' f; do files+=("$f"); done
    cd "$dir"
    local list; list=$(printf '%s\n' "${files[@]}")
    hits=$( (grep -Ei "$BAD" <<<"$list"; grep -E "$EXTRACTED" <<<"$list") || true)
    [[ -z "$hits" ]] || fail "game data in $label:"$'\n'"$hits"
    for f in "${files[@]}"; do
        [[ -f "$f" && ! -L "$f" ]] || continue
        local size hdr
        size=$(stat -c %s "$f")
        (( size >= 512 )) || continue
        hdr=$(head -c 272 "$f" | tr '\0' ' ')
        [[ "${hdr:0:5}" == RSDKv ]] && fail "RSDK data pack in $label: $f"
        [[ "${hdr:256:12}" == "SEGA GENESIS" || "${hdr:256:15}" == "SEGA MEGA DRIVE" ]] && fail "Mega Drive ROM in $label: $f"
        if (( size == 4194304 )) && [[ "$(md5sum < "$f" | cut -c1-32)" == "$ROM_MD5" ]]; then
            fail "S3&K ROM in $label: $f"
        fi
        if (( size >= 2097152 )) && LC_ALL=C grep -qaF "$S3K_HEADER" "$f"; then
            fail "S3&K ROM header inside $label: $f"
        fi
    done
    cd "$here"
}

check_dir() { # dir label
    check_files "$1" "$2" < <(cd "$1" && find . -name .git -prune -o -type f -print0)
}

if [[ "${1:-}" == --repo ]]; then
    root=$(git rev-parse --show-toplevel)
    cd "$root"
    check_files . "the repository" < <(git ls-files -z)
    shots=$(git ls-files -- shots | head -n 5)
    [[ -z "$shots" ]] || fail "screenshots committed under shots/ (they can show game graphics; keep them out of the repository):"$'\n'"$shots"
    [[ $rc == 0 ]] && echo "guard ok: repository ($(git ls-files | wc -l) files)"
    exit $rc
fi

for x in "$@"; do
    if [[ -d "$x" ]]; then
        check_dir "$x" "$x"
    else
        t=$(mktemp -d)
        unzip -qq "$x" -d "$t"
        check_dir "$t" "$x"
        rm -rf "$t"
    fi
done
[[ $rc == 0 ]] && echo "guard ok: $*"
exit $rc

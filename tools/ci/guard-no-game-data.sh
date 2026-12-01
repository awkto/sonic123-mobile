#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Fail if a build output (APK, zip or directory) contains game data: RSDK data files, save/user data
# files or the Sonic 3 & Knuckles ROM (by name, or any 4 MiB file whose MD5 is the known ROM's).
#   tools/ci/guard-no-game-data.sh dist/*.apk dist-web/
set -euo pipefail
ROM_MD5=cfcc692427348e58682230a27d9e365d
BAD='(\.rsdk$|(^|/)(S|U)Data\.bin$|Sonic_Knuckles_wSonic3\.bin$|(^|/)Data\.rsdk)'
rc=0
check_dir() { # dir label
    local hits
    hits=$(cd "$1" && find . -type f | grep -Ei "$BAD" || true)
    [[ -z "$hits" ]] || { echo "::error::game data in $2:"; echo "$hits"; rc=1; }
    while IFS= read -r f; do
        [[ "$(md5sum < "$f" | cut -c1-32)" == "$ROM_MD5" ]] && { echo "::error::ROM in $2: $f"; rc=1; }
    done < <(find "$1" -type f -size 4096k)
}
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

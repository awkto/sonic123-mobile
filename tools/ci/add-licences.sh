#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Put the licence texts (tools/licences.txt) and SOURCE.txt (where the complete source is) into a build directory, e.g.
# a web build before it is zipped:   tools/ci/add-licences.sh dist-web
# SOURCE_URL defaults to this repository on GitHub (in CI: the repository and tag being built).
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
OUT=$1/licences
mkdir -p "$OUT"
while read -r src dst; do
    case "$src" in '#'*|'') continue ;; esac
    cp "$ROOT/$src" "$OUT/$dst"
done < "$ROOT/tools/licences.txt"
url=${SOURCE_URL:-}
if [[ -z "$url" && -n "${GITHUB_REPOSITORY:-}" ]]; then
    url="${GITHUB_SERVER_URL:-https://github.com}/$GITHUB_REPOSITORY"
    [[ "${GITHUB_REF_TYPE:-}" == tag ]] && url="$url/tree/$GITHUB_REF_NAME"
fi
url=${url:-https://github.com/awkto/sonic123-mobile}
cat > "$OUT/SOURCE.txt" <<TXT
Sonic Classics (sonic123-mobile): Sonic 1 / Sonic 2 on the RSDKv4 decompilation, Sonic 3 & Knuckles on Sonic 3 A.I.R.,
Sonic CD (Android) on TimeFlash (RSDKv3 decompilation, the engines/timeflash submodule), Sonic Mania (Android) on Mania Mobile
(the RSDKv5(U) and Sonic Mania decompilations, the engines/sonicmania submodule).

Complete source code, including our changes to the engines and the build scripts:
  $url

Sonic 3 A.I.R. (Oxygen engine) is licensed under the GNU General Public License v3.0 (Sonic3AIR-GPL-3.0.txt).
The RSDKv4, RSDKv3 (TimeFlash) and RSDKv5(U) decompilations and the Sonic Mania decompilation have their own non-commercial
licences (RSDKv4-decompilation-LICENSE.md, TimeFlash-RSDKv3-decompilation-LICENSE.md, RSDKv5-decompilation-LICENSE.md,
SonicMania-decompilation-LICENSE.md); Sonic Mania has Plus content off by default.
Our own code is MIT (sonic123-MIT.txt). NOTICE.md explains how the parts fit together.
No game data is included. Sonic the Hedgehog is a trademark of SEGA; this project is not affiliated with SEGA.
TXT
echo "licences: $(ls "$OUT" | wc -l) files in $OUT ($url)"

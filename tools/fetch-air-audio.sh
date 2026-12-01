#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Fetch Oxygen/sonic3air/data/audio (emulated-audio definitions + remastered
# soundtrack, ~130 MB) from the pinned upstream sonic3air tag into the
# vendored tree. The directory is gitignored; it is not part of this repo.
#
#   tools/fetch-air-audio.sh            # fetch if missing
#   tools/fetch-air-audio.sh --force    # re-fetch
set -euo pipefail

UPSTREAM=${AIR_UPSTREAM:-https://github.com/Eukaryot/sonic3air.git}
TAG=v26.03.28.0-stable
COMMIT=29cf83c   # what engines/air was vendored from

ROOT=$(cd "$(dirname "$0")/.." && pwd)
DEST="$ROOT/engines/air/Oxygen/sonic3air/data/audio"
SUBDIR=Oxygen/sonic3air/data/audio

if [[ -f "$DEST/.fetched-$TAG" && "${1:-}" != --force ]]; then
    echo "A.I.R. audio already present: $DEST"
    exit 0
fi

TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

echo "Fetching $SUBDIR from $UPSTREAM @ $TAG"
git -C "$TMP" init -q
git -C "$TMP" remote add origin "$UPSTREAM"
git -C "$TMP" sparse-checkout set --no-cone "/$SUBDIR/"
git -C "$TMP" fetch -q --depth 1 --filter=blob:none origin "refs/tags/$TAG:refs/tags/$TAG"
git -C "$TMP" checkout -q "$TAG"

got=$(git -C "$TMP" rev-parse --short=7 HEAD)
if [[ "$got" != "$COMMIT" ]]; then
    echo "error: tag $TAG resolves to $got, expected $COMMIT" >&2
    exit 1
fi

rm -rf "$DEST"
mv "$TMP/$SUBDIR" "$DEST"
touch "$DEST/.fetched-$TAG"
du -sh "$DEST"

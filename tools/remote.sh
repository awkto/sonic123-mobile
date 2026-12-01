#!/bin/bash
# SPDX-License-Identifier: MIT
# Sync this repo to the build host, run a command there in the synced copy, pull shots/ back.
# usage: tools/remote.sh '<command run in the repo root on the host>'
#   e.g. tools/remote.sh 'tools/build-linux.sh && tools/run-linux.sh s1 ~/game/s1/Data.rsdk shots/linux-s1'
# Env: S123_HOST (default: contents of tools/.remote-host, gitignored), S123_DIR (dir under ~ on the host, default w1a)
# Game data is never synced: it is expected on the host (e.g. ~/game/s1/Data.rsdk).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
HOST="${S123_HOST:-$(cat "$ROOT/tools/.remote-host" 2>/dev/null || true)}"
[ -n "$HOST" ] || { echo "set S123_HOST or write user@host to tools/.remote-host" >&2; exit 1; }
DIR="${S123_DIR:-w1a}"
rsync -az --no-t --delete \
  --exclude .git --exclude build --exclude /dist --exclude /dist-web --exclude /shots --exclude /game \
  --exclude '*.rsdk' --exclude '*.bin' --exclude '.gradle' --exclude '.cxx' --exclude 'local.properties' \
  --exclude '/engines/rsdkv4/dependencies/android/*/' \
  --exclude '/android/app/src/main/java/org/libsdl' \
  "$ROOT/" "$HOST:~/$DIR/"
ssh "$HOST" "cd ~/$DIR && $1"
mkdir -p "$ROOT/shots"
rsync -az "$HOST:~/$DIR/shots/" "$ROOT/shots/" 2>/dev/null || true

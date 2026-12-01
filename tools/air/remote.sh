#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Sync this checkout to the build droplet, run a command there in the synced
# repo root, then pull back shots/ and the APKs in out/.
#
#   tools/air/remote.sh 'tools/air/build-linux.sh'
#
# Host: $AIR_HOST or the first line of tools/.remote-host (gitignored), e.g. root@1.2.3.4
# Remote dir: $AIR_DIR (default w1b, relative to the remote home)
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
HOST=${AIR_HOST:-$(head -n1 "$ROOT/tools/.remote-host" 2>/dev/null || true)}
[[ -n "$HOST" ]] || { echo "set AIR_HOST or write user@host to tools/.remote-host" >&2; exit 1; }
DIR=${AIR_DIR:-w1b}

rsync -az --delete \
  --exclude .git --exclude /game --exclude /out --exclude /shots \
  --exclude 'engines/air/Oxygen/sonic3air/data/audio' \
  --exclude /dist-web --exclude 'build/_cmake/build' --exclude 'build/_emscripten/build' \
  --exclude 'build/_emscripten/dist/sonic3air_web.js' --exclude 'build/_emscripten/dist/sonic3air_web.wasm' \
  --exclude '.gradle' --exclude '.cxx' \
  --exclude 'build/_android/app/build' --exclude 'build/_android/build' \
  --exclude 'build/_android/app/src/main/assets' \
  --exclude 'engines/air/Oxygen/sonic3air/sonic3air_linux' \
  --exclude 'engines/air/Oxygen/oxygenengine/oxygenapp_linux' \
  --exclude 'engines/air/Oxygen/sonic3air/saves/*.bin' --exclude 'engines/air/Oxygen/sonic3air/saves/*.json' \
  --exclude 'engines/air/Oxygen/sonic3air/*.bin' --exclude 'engines/air/Oxygen/sonic3air/_master_image_template/data' \
  --exclude '/engines/rsdkv4' \
  "$ROOT/" "$HOST:$DIR/"

ssh "$HOST" "cd $DIR && $1"

mkdir -p "$ROOT/shots" "$ROOT/out"
rsync -az "$HOST:$DIR/shots/" "$ROOT/shots/" 2>/dev/null || true
rsync -az --include="*.apk" --exclude="*" "$HOST:$DIR/out/" "$ROOT/out/" 2>/dev/null || true   # APKs only (out/linux holds the ROM)

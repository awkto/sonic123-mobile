#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Run the Linux A.I.R. build headless for testing: Xvfb display, PulseAudio null sink whose
# output is recorded to a WAV (so audio can be checked), xdotool input, screenshots.
#
#   tools/air/linux-session.sh start            # stage out/linux (release layout + ROM) and launch
#   tools/air/linux-session.sh key Return       # xdotool key names; "hold Right 2" holds for 2 s
#   tools/air/linux-session.sh shot shots/issue2/linux-title.png
#   tools/air/linux-session.sh stop             # stop game, Xvfb, recorder; prints audio stats
#
# Env: AIR_ROM (default game/s3/Sonic_Knuckles_wSonic3.bin), AIR_DISPLAY (default :57), AIR_ARGS (engine arguments,
#      e.g. "-s123game=s3k -s123slot=0 -s123chars=1"; start --keep keeps the stage dir and its saves)
# Needs: xvfb xdotool imagemagick pulseaudio pulseaudio-utils sox
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
S="$ROOT/engines/air/Oxygen/sonic3air"
STAGE="$ROOT/out/linux"
RUN="$ROOT/out/linux-run"
export DISPLAY=${AIR_DISPLAY:-:57}
export HOME="$STAGE/home"                 # keeps saves/settings inside the stage dir
export XDG_RUNTIME_DIR="$RUN/xdg"
export PULSE_SERVER="unix:$RUN/xdg/pulse/native"

case "${1:-}" in
start)
    ROM=${AIR_ROM:-$ROOT/game/s3/Sonic_Knuckles_wSonic3.bin}
    if [[ "${2:-}" != --keep ]]; then
        rm -rf "$STAGE"; mkdir -p "$ROOT/out"; cp -r "$S/_master_image_template" "$STAGE"
        cp "$S/sonic3air_linux" "$STAGE/"
        cp "$ROM" "$STAGE/Sonic_Knuckles_wSonic3.bin"
    fi
    mkdir -p "$HOME" "$RUN/xdg"; chmod 700 "$RUN/xdg"
    Xvfb "$DISPLAY" -screen 0 1280x720x24 </dev/null >"$RUN/xvfb.log" 2>&1 & echo $! >"$RUN/xvfb.pid"
    pulseaudio -n --daemonize=no --exit-idle-time=-1 \
        -L "module-native-protocol-unix socket=$RUN/xdg/pulse/native auth-anonymous=1" \
        -L "module-null-sink sink_name=rec" </dev/null >"$RUN/pulse.log" 2>&1 & echo $! >"$RUN/pulse.pid"
    sleep 2
    pactl set-default-sink rec
    parec -d rec.monitor --file-format=wav "$RUN/audio.wav" </dev/null >"$RUN/parec.log" 2>&1 & echo $! >"$RUN/parec.pid"
    (cd "$STAGE" && exec ./sonic3air_linux ${AIR_ARGS:-}) </dev/null >"$RUN/game.log" 2>&1 & echo $! >"$RUN/game.pid"
    echo "started, game pid $(cat "$RUN/game.pid")"
    ;;
key)
    shift
    if [[ "$1" == hold ]]; then
        xdotool keydown "$2"; sleep "${3:-1}"; xdotool keyup "$2"
    else
        for k in "$@"; do xdotool keydown "$k"; sleep 0.12; xdotool keyup "$k"; sleep 0.3; done
    fi
    ;;
shot)
    mkdir -p "$(dirname "$2")"
    import -display "$DISPLAY" -window root "$2"; echo "$2"
    ;;
stop)
    for p in game parec pulse xvfb; do
        [[ -f "$RUN/$p.pid" ]] && kill "$(cat "$RUN/$p.pid")" 2>/dev/null || true
        rm -f "$RUN/$p.pid"
    done
    sleep 1
    [[ -f "$RUN/audio.wav" ]] && sox "$RUN/audio.wav" -n stat 2>&1 | grep -E 'Length|RMS +amplitude|Maximum amplitude' || true
    ;;
*) echo "usage: $0 start|key ...|shot file|stop" >&2; exit 1 ;;
esac

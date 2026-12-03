# Sonic Classics (sonic123-mobile)

Sonic 1, Sonic 2 and Sonic 3 & Knuckles in one Android app, plus web (WebAssembly) builds, with
mobile-first features. It is an unofficial fan project built on two community engines:

| Game | Engine |
|---|---|
| Sonic 1 and Sonic 2 (2013 remasters) | [RSDKv4 decompilation](https://github.com/RSDKModding/RSDKv4-Decompilation) |
| Sonic 3 & Knuckles, Sonic 3 alone, Sonic & Knuckles alone | [Sonic 3 A.I.R.](https://github.com/Eukaryot/sonic3air) (Oxygen engine) |

**No game files are included, and none are downloaded for you.** You need your own copies of the games
(see [Supplying your game files](#supplying-your-game-files)).

## Features

- One app ("Sonic Classics") with a portrait menu for all games: game cards, 4 save slots per game,
  "Who's playing?", pause sheet, Extras (intros, start at any act), shared Settings.
- Portrait layout (4:3 picture on top, touch controls below) and landscape with an overlay pad;
  gamepads hide the touch controls. Rotation and orientation lock.
- Fast-forward (hold, or toggle) with a speed setting.
- Zoom levels for Sonic 1 / Sonic 2 (shape-keeping zoom in portrait).
- Skip the end-of-act waiting (score tally, sign post, capsule, special stage results).
- Level map: the whole act with the player's position, on Android and on the web.
- Sidekick switch: play as Tails with Sonic as the CPU sidekick (Sonic 1, Sonic 2, Sonic 3 & Knuckles).
- Sonic 3 and Sonic & Knuckles also playable on their own, by their own cartridge's rules.
- Optional download of Sonic 3 A.I.R.'s remastered soundtrack from Extras (from A.I.R.'s own download
  server); otherwise the original music plays.
- Web builds of both engines with the same gameplay features (keyboard / gamepad, wide picture).

## Screenshots

There are none in this repository, on purpose: every screen of the games shows SEGA's graphics, which
this project does not distribute. The menu's art is read from your own game files at runtime, so even
the app's own screens show game graphics once data is imported. Test scripts write their screenshots to
`shots/`, which is ignored by git and checked by CI.

## Supplying your game files

You need these files from games you own:

| Game | File | Where it comes from |
|---|---|---|
| Sonic 1 | `Data.rsdk` | the 2013 mobile remaster of Sonic the Hedgehog (Retro Engine v4) |
| Sonic 2 | `Data.rsdk` | the 2013 mobile remaster of Sonic the Hedgehog 2 (Retro Engine v4) |
| Sonic 3 & Knuckles | `Sonic_Knuckles_wSonic3.bin` | the Sonic & Knuckles + Sonic 3 locked-on ROM, as Sonic 3 A.I.R. expects it (for example from the Steam release of Sonic 3 & Knuckles) |

- **Android:** Settings > Game data > Import… for each game (the system file picker). The files are
  copied into the app's own storage; nothing leaves the device.
- **Web, Sonic 1 / 2:** the page loads `data/s1/Data.rsdk` or `data/s2/Data.rsdk` next to it if the
  server has them, else it asks you to pick the file and keeps it in the browser (IndexedDB).
- **Web, Sonic 3 & Knuckles:** the page loads `data/s3/Sonic_Knuckles_wSonic3.bin` next to it (or the URL
  in `?rom=`), else it asks you to pick the ROM.

These files are copyrighted by SEGA. This repository and its releases contain none of them, nor any art,
music or other data extracted from them. CI refuses to build or publish a package that contains game data
(`tools/ci/guard-no-game-data.sh`).

## Downloads

Builds are attached to [GitHub Releases](../../releases): the Android APK (arm64-v8a) and zip files of
the two web builds. Install the APK, start it, and import your game files. For the web builds, serve the
unzipped folder from any static web server (`.wasm` as `application/wasm`).

## Building

A Linux host with a C/C++ toolchain, CMake and Python 3, plus:

- for the APK: JDK 17 and an Android SDK with NDK 29.0.14206865, CMake 3.22.1, platform 36 and build-tools 36;
- for the web builds: [emsdk](https://emscripten.org/docs/getting_started/downloads.html) 4.0.23 (`EMSDK=/path/to/emsdk`).

```
tools/build-apk.sh                # Sonic Classics APK (both engines, no game data) into dist/
tools/build-web.sh                # Sonic 1 / Sonic 2 web build (RSDKv4, WebAssembly) into dist-web/
tools/air/build-web.sh            # Sonic 3 & Knuckles web build (A.I.R., WebAssembly) into dist-web/
tools/build-linux.sh              # RSDKv4 for Linux (development)
tools/air/build-linux.sh          # A.I.R. for Linux (development)
```

No game files are needed to build. Sources fetched at build time (not in the repository): libogg and
libvorbis for the RSDKv4 Android build, and A.I.R.'s audio data from its pinned upstream tag
(`tools/fetch-air-audio.sh`).

Each script lists its options and environment variables at the top. Without a keystore the release APK is
signed with the debug key (see [docs/ci.md](docs/ci.md) for release signing). The soundtrack download in the
app uses A.I.R.'s own server; extra download mirrors are optional (`S123_SOUNDTRACK_MIRRORS`, never committed).

The GitHub Actions workflow (`.github/workflows/build.yml`) builds the APK and both web builds on every push
and pull request, and publishes a release for `v*` tags. It works on a fork without any secrets (debug-signed
APK). Engine notes: [docs/rsdkv4.md](docs/rsdkv4.md), [docs/air.md](docs/air.md), [docs/android.md](docs/android.md).

## Repository layout

```
android/          the Sonic Classics app (menu, data import, both engines)
engines/rsdkv4/   vendored RSDKv4 decompilation (our changes marked "sonic123")
engines/air/      vendored Sonic 3 A.I.R. source (our changes marked "sonic123")
web/              web pages, level map viewer
tools/            build, packing, CI and test scripts
docs/             design and engine notes
tests/            emulator and browser test scripts
```

## Contributing

Issues and pull requests are welcome; see [CONTRIBUTING.md](CONTRIBUTING.md). Never attach or commit game
data or screenshots of the games.

## Credits

- **RSDKv4 decompilation:** Rubberduckycooly and st×tic, and the RSDKModding contributors. Original RSDK
  (Retro Engine) by Christian "Taxman" Whitehead.
- **Sonic 3 A.I.R. / Oxygen engine:** Eukaryot and the A.I.R. contributors. The remastered soundtrack is
  theirs, downloaded from their server by the app on request.
- **SDL2** (zlib licence), **libogg / libvorbis** (BSD), **zlib / minizip**, **Dear ImGui**, **curl**,
  **JsonCpp**, **TinyXML-2**, **stb_image**, **Asio** and the other libraries vendored by the engines, under
  their own licences.
- Sonic the Hedgehog games by SEGA and Sonic Team; the 2013 remasters by Christian Whitehead and Headcannon.

## Licences

MIT covers our own changes and tools; the engines and libraries we vendor keep their own licences, each in its
own directory. Nothing here is relicensed. See [NOTICE.md](NOTICE.md) for the details.

| Part | Licence |
|---|---|
| our own code and tools (files marked `SPDX-License-Identifier: MIT`, mostly `android/`, `web/`, `tools/`, `tests/`) | [MIT](LICENSE), Copyright (c) 2026 awkto |
| `engines/rsdkv4`: RSDKv4 decompilation | [RSDKv3/v4 Decompilation Source Code Licence v2](engines/rsdkv4/LICENSE.md): **non-commercial**, DLC disabled by default, credit the authors, no game assets |
| `engines/air`: Sonic 3 A.I.R. / Oxygen engine | [GPL-3.0](engines/air/LICENSE) |
| SDL2 | [zlib](engines/air/framework/external/sdl/SDL2/LICENSE.txt) |
| other vendored libraries | their own licences, in their folders |

The APK and the Sonic 3 & Knuckles web build contain A.I.R., so they are distributed under the GPL-3.0 terms
for A.I.R. and the code combined with it: the complete corresponding source is this repository at the
release tag, and every build carries the licence texts and the source link (in the app: Settings > About >
Licences & source; in the web zips: `licences/`). Sonic 1 / Sonic 2 run on the RSDKv4 decompilation as a
separate native library in a separate process, under the decompilation's own licence. The app and its builds
are free: they must not be sold or used for profit.

## Disclaimer

This is an unofficial, non-commercial fan project. It is not affiliated with, endorsed or sponsored by
SEGA, Sonic Team, or the authors of the RSDKv4 decompilation or Sonic 3 A.I.R. Sonic the Hedgehog and all
related names, characters and marks are trademarks of SEGA; other trademarks belong to their owners. No
game assets are distributed.

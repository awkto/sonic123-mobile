# Sonic Classics (sonic123-mobile)

Sonic 1, Sonic 2, Sonic 3 & Knuckles, Sonic CD and Sonic Mania in one Android app, plus web (WebAssembly) builds of
Sonic 1 / 2 and Sonic 3 & Knuckles, with mobile-first features. It is an unofficial fan project built on
community engines:

| Game | Engine |
|---|---|
| Sonic 1 and Sonic 2 (2013 remasters) | [RSDKv4 decompilation](https://github.com/RSDKModding/RSDKv4-Decompilation) |
| Sonic 3 & Knuckles, Sonic 3 alone, Sonic & Knuckles alone | [Sonic 3 A.I.R.](https://github.com/Eukaryot/sonic3air) (Oxygen engine) |
| Sonic CD (2011 remaster, Android) | [TimeFlash](https://github.com/awkto/sonic-cd-timeflash): the [RSDKv3 decompilation](https://github.com/RSDKModding/RSDKv3-Decompilation) with instant time travel |
| Sonic Mania (Android) | [Mania Mobile](https://github.com/awkto/sonicmania-mobile): the [Sonic Mania decompilation](https://github.com/RSDKModding/Sonic-Mania-Decompilation) on the [RSDKv5 decompilation](https://github.com/RSDKModding/RSDKv5-Decompilation) |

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
- Sonic CD with TimeFlash's instant time travel: TimeFlash's own touch controls, four time travel modes (Rings,
  Free, Modern, Classic) with on-screen time buttons, a pause card with the time period, time stones and Good Futures, and
  TimeFlash's level map of all four time periods.
- Sonic 3 and Sonic & Knuckles also playable on their own, by their own cartridge's rules.
- Sonic Mania on Mania Mobile: the app's slot screen on the game's own save file (new game with a character,
  continue at the act reached), Plus content only if you turn it on for a Plus `Data.rsdk` (off by default),
  Mania Mobile's portrait touch menus, zoom, loose camera and level map, with the app's controls, fast-forward,
  settings and pause sheet; the game's own menus from Extras.
- 4 or 8 save slots per game (Settings).
- Optional download of Sonic 3 A.I.R.'s remastered soundtrack from Extras (from A.I.R.'s own download
  server); otherwise the original music plays.
- Web builds of the RSDKv4 and A.I.R. engines with the same gameplay features (keyboard / gamepad, wide picture).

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
| Sonic CD | `Data.rsdk` | the 2011 remaster of Sonic CD (Retro Engine v3), for example from its Steam release |
| Sonic Mania | `Data.rsdk` | Sonic Mania (Retro Engine v5), for example from its Steam release |
| Sonic CD videos (optional) | `videos/*.ogv` | the Steam release of Sonic CD: its `videos` folder (the ending and opening videos the mobile data lacks) |

- **Android:** Settings > Game data > Import… for each game (the system file picker), or tap a game's card
  before its data is there. The files are copied into the app's own storage; nothing leaves the device. The
  app checks each file by its content, not its name: Sonic 1 / 2 need an RSDKv4 `Data.rsdk`, Sonic CD the
  RSDKv3 one, Sonic Mania the RSDKv5 one (any file name works). Sonic CD's videos are optional: Settings > Game data > Sonic CD videos
  takes `Good_Ending.ogv`, `Bad_Ending.ogv`, `Opening.ogv` and `Pencil_Test.ogv` from your Steam copy (about 200 MB; Remove
  deletes them again); without them the game skips the videos.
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

## Standalone apps

No longer built or released: Sonic Classics plays Sonic 3, Sonic & Knuckles and the combined game itself. The source of
two standalone apps that run Sonic 3 A.I.R. with their own menus is still here:
a Sonic 3 app (`dev.awkto.sonic3`, `android/s3app`, `tools/build-s3app.sh`; data select, level select, options, extras; Options > ADD-ON turns on & Knuckles: a title you swipe over Sonic 3, Sonic & Knuckles and Sonic 3 & Knuckles, a game per save slot, off by default)
and a Sonic & Knuckles app (`dev.awkto.sonicknuckles`, `android/skapp`, `tools/build-skapp.sh`; saves, new game, level
select, options, extras). Each has an in-game pause screen and installs next to Sonic Classics. Neither contains game
data: on first start you pick your own `Sonic_Knuckles_wSonic3.bin`, and the menu pictures are extracted from it on the
device.

Stand-ins in these betas: Blue Spheres, the Sound test and the A.I.R. option rows open A.I.R.'s own menus (the engine
has no hook for a stage or track number). In the Sonic 3 app the Level map in Extras shows A.I.R.'s act previews; in the
Sonic & Knuckles app END OF ACT and CUTSCENES share one setting.

## Building

A Linux host with a C/C++ toolchain, CMake and Python 3, plus:

- for the APK: JDK 17 and an Android SDK with NDK 29.0.14206865, CMake 3.22.1, platform 36 and build-tools 36;
- for the web builds: [emsdk](https://emscripten.org/docs/getting_started/downloads.html) 4.0.23 (`EMSDK=/path/to/emsdk`).

```
tools/build-apk.sh                # Sonic Classics APK (the four engines, no game data) into dist/
tools/build-web.sh                # Sonic 1 / Sonic 2 web build (RSDKv4, WebAssembly) into dist-web/
tools/air/build-web.sh            # Sonic 3 & Knuckles web build (A.I.R., WebAssembly) into dist-web/
tools/build-linux.sh              # RSDKv4 for Linux (development)
tools/air/build-linux.sh          # A.I.R. for Linux (development)
```

No game files are needed to build. Clone with `--recurse-submodules` (or run `git submodule update --init`):
Sonic CD's engine is the TimeFlash submodule in `engines/timeflash`, Sonic Mania's engine and game the Mania Mobile
submodule in `engines/sonicmania` (`tools/build-apk.sh` checks them out if needed). The APK also pulls the Android Game
Development Kit and Oboe (Sonic Mania's engine) from Google's Maven repository. Sources fetched at build time (not in the repository): libogg, libvorbis and libtheora for the
Android build, and A.I.R.'s audio data from its pinned upstream tag (`tools/fetch-air-audio.sh`).

Each script lists its options and environment variables at the top. Without a keystore the release APK is
signed with the debug key (see [docs/ci.md](docs/ci.md) for release signing). The soundtrack download in the
app uses A.I.R.'s own server; extra download mirrors are optional (`S123_SOUNDTRACK_MIRRORS`, never committed).

The GitHub Actions workflow (`.github/workflows/build.yml`) builds the APK and both web builds on every push
and pull request, and publishes a release for `v*` tags. It works on a fork without any secrets (debug-signed
APK). Engine notes: [docs/rsdkv4.md](docs/rsdkv4.md), [docs/air.md](docs/air.md), [docs/android.md](docs/android.md).

## Repository layout

```
android/          the Sonic Classics app (menu, data import, the four engines); android/s3app and android/skapp, the standalone Sonic 3 and Sonic & Knuckles apps
engines/rsdkv4/   vendored RSDKv4 decompilation (our changes marked "sonic123")
engines/air/      vendored Sonic 3 A.I.R. source (our changes marked "sonic123")
engines/timeflash/          TimeFlash (Sonic CD, RSDKv3), a git submodule at a pinned release
engines/timeflash-patches/  changes for TimeFlash applied at build time until TimeFlash has them
engines/sonicmania/         Mania Mobile (Sonic Mania, RSDKv5), a git submodule at a pinned release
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
- **TimeFlash** (Sonic CD with instant time travel) by awkto, on the **RSDKv3 decompilation** by
  Rubberduckycooly and st×tic; its mod uses Sonic CD's scripts as decompiled by **RSDKModding**
  (RSDKv3-Script-Decompilation). Sonic CD (2011) by Christian Whitehead; Sonic CD by SEGA and Sonic Team.
- **Mania Mobile** (Sonic Mania for phones) by awkto, on the **Sonic Mania decompilation** and the **RSDKv5(U)
  decompilation** by Rubberduckycooly, chuliRMG and the RSDKModding contributors; original RSDK by Evening Star.
  Sonic Mania by SEGA, Headcannon, PagodaWest Games, Hyperkinetic Studios and Christian "Taxman" Whitehead.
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
| `engines/timeflash`: TimeFlash's engine (RSDKv3 decompilation) | RSDKv3/v4 Decompilation Source Code Licence v2 (`engine/LICENSE.md` there): **non-commercial**, DLC disabled by default, credit the authors, no game assets |
| `engines/timeflash`: TimeFlash's own code, mod settings and jump sounds | MIT (`LICENSE` there) |
| `engines/timeflash`: the mod's Sonic CD scripts (`mod/TimeFlash/Data/Scripts`) | **not** open source: © SEGA, decompiled by RSDKModding (see the `README.md` there) |
| `engines/sonicmania`: Mania Mobile's engine (RSDKv5(U) decompilation) | RSDKv5(U) Decompilation Source Code Licence v2.1 (`dependencies/RSDKv5/LICENSE.md` there): **non-commercial**, DLC (Plus) disabled by default, credit the authors, no game assets |
| `engines/sonicmania`: Mania Mobile's game code (Sonic Mania decompilation) | Sonic Mania Decompilation Source Code Licence v1 (`LICENSE.md` there): **non-commercial**, credit the authors, no game assets |
| `engines/sonicmania`: Mania Mobile's own new files | MIT (`LICENSE-MIT` there) |
| Android Game Development Kit, Oboe, AndroidX (Gradle dependencies) | Apache-2.0 |
| SDL2 | [zlib](engines/air/framework/external/sdl/SDL2/LICENSE.txt) |
| other vendored libraries | their own licences, in their folders |

The APK and the Sonic 3 & Knuckles web build contain A.I.R., so they are distributed under the GPL-3.0 terms
for A.I.R. and the code combined with it: the complete corresponding source is this repository at the
release tag, and every build carries the licence texts and the source link (in the app: Settings > About >
Licences & source; in the web zips: `licences/`). Sonic 1 / Sonic 2 run on the RSDKv4 decompilation as a
separate native library in a separate process, under the decompilation's own licence, and so do Sonic CD on
TimeFlash's RSDKv3 and Sonic Mania on Mania Mobile's RSDKv5 (Plus content off by default). The app and its builds are free: they must not be sold or used for profit.

## Disclaimer

This is an unofficial, non-commercial fan project. It is not affiliated with, endorsed or sponsored by
SEGA, Sonic Team, or the authors of the RSDKv4 decompilation or Sonic 3 A.I.R. Sonic the Hedgehog and all
related names, characters and marks are trademarks of SEGA; other trademarks belong to their owners. No
game assets are distributed.

# Sonic Classics (sonic123-mobile)

Sonic 1, Sonic 2 and Sonic 3 & Knuckles in one Android app, plus web (WebAssembly) builds, with
mobile-first features. It is built on two community engines:

| Game | Engine |
|---|---|
| Sonic 1 and Sonic 2 (2013 remasters) | [RSDKv4 decompilation](https://github.com/RSDKModding/RSDKv4-Decompilation) |
| Sonic 3 & Knuckles, Sonic 3 alone, Sonic & Knuckles alone | [Sonic 3 A.I.R.](https://github.com/Eukaryot/sonic3air) (Oxygen engine) |

**No game files are included.** You need your own copies (see [Game files](#game-files)).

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
- Optional download of Sonic 3 A.I.R.'s remastered soundtrack from Settings / Extras (from upstream's
  own download); otherwise the original music plays.
- Web builds of both engines with the same gameplay features (keyboard / gamepad, wide picture).

## Game files

The app imports your own files on first start (Android: file picker; web: file chooser):

- **Sonic 1:** `Data.rsdk` from the 2013 mobile remaster of Sonic the Hedgehog.
- **Sonic 2:** `Data.rsdk` from the 2013 mobile remaster of Sonic the Hedgehog 2.
- **Sonic 3 & Knuckles:** the Sonic & Knuckles + Sonic 3 locked-on ROM (`Sonic_Knuckles_wSonic3.bin`),
  as Sonic 3 A.I.R. expects it.

These files are copyrighted by SEGA. This repository and its releases contain none of them, nor any art,
music or other data extracted from them. Menu art is read from your own files at runtime. CI refuses to
build a package that contains game data (`tools/ci/guard-no-game-data.sh`).

## Downloads

Builds are attached to [GitHub Releases](../../releases): the Android APK (arm64) and zip files of the
two web builds. Install the APK, start it, and import your game files.

## Building

Linux host with a C/C++ toolchain, CMake, JDK 17 and an Android SDK (NDK 29.0.14206865, CMake 3.22.1,
platform 36, build-tools 36) for the APK, emsdk for the web builds.

```
tools/build-apk.sh                # Sonic Classics APK (both engines, no game data) into dist/
tools/build-web.sh                # Sonic 1 / Sonic 2 web build (RSDKv4, WebAssembly)
tools/air/build-web.sh            # Sonic 3 & Knuckles web build (A.I.R., WebAssembly)
tools/build-linux.sh              # RSDKv4 for Linux (development)
tools/air/build-linux.sh          # A.I.R. for Linux (development)
```

Each script lists its options and environment variables at the top. Release signing and CI are described
in [docs/ci.md](docs/ci.md); engine-specific notes are in [docs/rsdkv4.md](docs/rsdkv4.md),
[docs/air.md](docs/air.md) and [docs/android.md](docs/android.md). Sources fetched at build time (not in
the repo): libogg, libvorbis and A.I.R.'s audio data from its pinned upstream tag.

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

## Credits

- **RSDKv4 decompilation:** Rubberduckycooly and st×tic, and the RSDKModding contributors. Original RSDK
  (Retro Engine) by Christian "Taxman" Whitehead.
- **Sonic 3 A.I.R. / Oxygen engine:** Eukaryot and the A.I.R. contributors. The remastered soundtrack is
  their download, fetched from their servers by the app on request.
- **SDL2**, **libogg / libvorbis** and the other libraries vendored by the engines, under their own licences.
- Sonic the Hedgehog games by SEGA and Sonic Team, the 2013 remasters by Christian Whitehead and
  Headcannon.

## Licence

Our own code (files marked `SPDX-License-Identifier: MIT`, mostly `android/`, `web/`, `tools/`, `tests/`)
is MIT licensed. The engines keep their upstream licences, and the builds that contain them are
distributed under those terms. See [LICENSE](LICENSE) and [NOTICE.md](NOTICE.md) for the details,
including the **non-commercial** condition of the RSDKv4 decompilation licence.

## Disclaimer

This is an unofficial fan project. It is not affiliated with, endorsed or sponsored by SEGA, Sonic Team,
or the authors of the RSDKv4 decompilation or Sonic 3 A.I.R. Sonic the Hedgehog and all related names,
characters and marks are trademarks of SEGA; other trademarks belong to their owners. No game assets are
distributed. It is free and must not be sold.

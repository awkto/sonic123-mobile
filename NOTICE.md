# Licences and notices

This repository combines our own code with two vendored open-source engines and two more as git submodules:
TimeFlash (Sonic CD) and Mania Mobile (Sonic Mania). Each part keeps its own licence. Nothing here licenses any SEGA game data; none is included.

## Our code: MIT

The MIT licence in [LICENSE](LICENSE) (Copyright (c) 2026 awkto) covers our own code and tools only: the files
marked `SPDX-License-Identifier: MIT` (the Android app in `android/`, `web/`, `tools/`, `tests/`, docs). It does
not relicense anything we vendor. Our changes inside the vendored engines are marked `sonic123` and are licensed
under that engine's licence (RSDKv4 decompilation licence, GPL-3.0), so they can flow back upstream.

| Part | Licence | Text |
|---|---|---|
| our code and tools | MIT | [LICENSE](LICENSE) |
| `engines/rsdkv4` (RSDKv4 decompilation) | RSDKv3/v4 Decompilation Source Code Licence v2 (non-commercial) | [engines/rsdkv4/LICENSE.md](engines/rsdkv4/LICENSE.md) |
| `engines/air` (Sonic 3 A.I.R. / Oxygen engine) | GPL-3.0 | [engines/air/LICENSE](engines/air/LICENSE) |
| `engines/timeflash/engine` (TimeFlash: RSDKv3 decompilation, Sonic CD) | RSDKv3/v4 Decompilation Source Code Licence v2 (non-commercial) | `engines/timeflash/engine/LICENSE.md` |
| `engines/timeflash` (TimeFlash's own code, mod settings, jump sounds) | MIT | `engines/timeflash/LICENSE` |
| `engines/timeflash/mod/TimeFlash/Data/Scripts` (Sonic CD's scripts) | none: © SEGA | `engines/timeflash/mod/TimeFlash/Data/Scripts/README.md` |
| `engines/sonicmania/dependencies/RSDKv5` (Mania Mobile: RSDKv5(U) decompilation) | RSDKv5(U) Decompilation Source Code Licence v2.1 (non-commercial, DLC off by default) | `engines/sonicmania/dependencies/RSDKv5/LICENSE.md` |
| `engines/sonicmania` (Mania Mobile: Sonic Mania decompilation) | Sonic Mania Decompilation Source Code Licence v1 (non-commercial) | `engines/sonicmania/LICENSE.md` |
| `engines/sonicmania`: Mania Mobile's own new files (level map, touch layout, Android code, web) | MIT | `engines/sonicmania/LICENSE-MIT` |
| Android Game Development Kit (GameActivity, Paddleboat, Swappy), Oboe, AndroidX (Gradle dependencies of the APK) | Apache-2.0 | the Apache-2.0 text in the app (Settings > Licences & source) |
| SDL2 (`engines/air/framework/external/sdl`) | zlib | [LICENSE.txt](engines/air/framework/external/sdl/SDL2/LICENSE.txt) |
| other vendored libraries | their own (BSD, zlib, MIT, ...) | in their folders; the ones in our builds are listed in `tools/licences.txt` |

## RSDKv4 decompilation (`engines/rsdkv4`)

Licensed under the **RSDKv3/v4 Decompilation Source Code Licence v2**, full text in
[engines/rsdkv4/LICENSE.md](engines/rsdkv4/LICENSE.md). It allows copying, modifying and distributing, for
public or private use, on these conditions, which apply to this project and to anyone who forks it or
redistributes its builds:

- **No commercial use** of any kind (no profit). The app and its builds must be free: no paid downloads,
  in-app purchases or ads.
- Every pre-built executable must have the **DLC (Plus) content disabled by default**. All our builds use
  `RETRO_DISABLE_PLUS=ON`.
- The decompilation and the original code must be **credited** to their authors, not presented as ours:
  original RSDK by Christian "Taxman" Whitehead; decompilation by Rubberduckycooly and st×tic.
- **No game assets** may be distributed other than unique, modded assets.
- The licence must stay with all modified copies of the source, and all forks must follow it.

The code is provided as-is, without warranty or liability.

## TimeFlash: Sonic CD (`engines/timeflash`)

[TimeFlash](https://github.com/awkto/sonic-cd-timeflash) is Sonic CD (2011) on the RSDKv3 decompilation with instant
time travel. It is a git submodule pinned to a TimeFlash release; its own `NOTICE.md`, `LICENSE` and
`THIRD-PARTY-NOTICES.txt` describe its parts, and the app ships them (Settings > Licences & source).

- Its engine (`engine/`) is the RSDKv3 decompilation with TimeFlash's changes, under the **RSDKv3/v4 Decompilation
  Source Code Licence v2**, the same licence and conditions as RSDKv4 above (non-commercial, DLC (Plus) disabled:
  our builds use `RETRO_DISABLE_PLUS=ON`, credit the authors, no game assets). Original RSDK by Christian "Taxman"
  Whitehead; decompilation by Rubberduckycooly and st×tic. The patches in `engines/timeflash-patches/` (applied at
  build time until TimeFlash has them) and the app's bridge `android/app/jni/cd/S123Cd.cpp` are built into it and
  are under the same licence.
- TimeFlash's own code and documentation, `mod.ini`, `Game.xml` and the two jump sounds it synthesizes are MIT.
- The mod's 591 Sonic CD scripts (`mod/TimeFlash/Data/Scripts`, 27 of them changed by TimeFlash) are **not** covered
  by any open licence: they are SEGA's game scripts (written by Christian Whitehead) in the text form decompiled by
  RSDKModding. TimeFlash includes them because the mod cannot work without them, and so does the APK (as TimeFlash's
  own builds do): they contain no art, music or other assets and do nothing without the player's own Sonic CD
  `Data.rsdk`. No other Sonic CD data is in the repository or the builds.
- Libraries built into it: TinyXML-2 and TheoraPlay (zlib, in TimeFlash's repository), libogg / libvorbis / libtheora
  (BSD, fetched at build time), SDL2 (zlib, shared with the other engines); texts in TimeFlash's
  `THIRD-PARTY-NOTICES.txt`.

## Mania Mobile: Sonic Mania (`engines/sonicmania`)

[Mania Mobile](https://github.com/awkto/sonicmania-mobile) (sonicmania-mobile) is the Sonic Mania decompilation and the
RSDKv5(U) decompilation with an Android front end (touch controls, zoom, loose camera, a level map, save resume). It is a
git submodule pinned to a Mania Mobile release; its `README.md` and `LICENSE-MIT` say which of its files are its own.

- Its engine (`dependencies/RSDKv5`) is the RSDKv5(U) decompilation with Mania Mobile's changes, under the **RSDKv5(U)
  Decompilation Source Code Licence v2.1**: no commercial use; every pre-built executable must have the **DLC (Plus)
  disabled by default** (our builds use `RETRO_DISABLE_PLUS=ON`, and the app keeps Plus content off unless the player turns it on for a Data.rsdk that has it); the developers of the
  original and of the decompilation must be credited (original RSDK by Evening Star; decompilation by Rubberduckycooly and
  chuliRMG); no game assets; the licence stays with every copy and fork. The patch in `engines/sonicmania-patches/`
  (Mania Mobile's embedding options, applied at build time until a Mania Mobile release has them) and the app's bridge
  `android/app/jni/mania/S123Mania.cpp` are built into it and are under the same licence.
- The game code (`SonicMania/`) is the Sonic Mania decompilation, under the **Sonic Mania Decompilation Source Code Licence
  v1**: the same conditions (non-commercial, credit, no assets, the licence stays with every copy). Sonic Mania by SEGA,
  Headcannon, PagodaWest Games, Hyperkinetic Studios and Christian "Taxman" Whitehead; decompilation by Rubberduckycooly,
  chuliRMG and the RSDKModding contributors.
- Mania Mobile's own new files are MIT; the app's copies of its level map and intro backdrop
  (`android/app/src/main/java/dev/awkto/sonic123/mania/MapOverlayView.java`, `IntroBackdrop.java`) come from there.
- Libraries built into it: libogg / libtheora (BSD), iniparser (MIT), miniz (MIT), TinyXML-2 (zlib), in Mania Mobile's
  repository; the Android Game Development Kit and Oboe (Apache-2.0) from Google's Maven repository.
- No Sonic Mania data is in the repository or the builds: the player imports their own `Data.rsdk`.

## Sonic 3 A.I.R. / Oxygen engine (`engines/air`)

Licensed under the **GNU General Public License v3.0**, full text in [engines/air/LICENSE](engines/air/LICENSE)
(Eukaryot and contributors). The libraries it vendors under `engines/air/framework/external` and
`engines/air/Oxygen/*/source/external` keep their own licences (SDL2: zlib; libogg / libvorbis: BSD; others as
stated in their folders). Of the Discord Game SDK in
`engines/air/Oxygen/sonic3air/source/external/discord_game_sdk` only upstream's source and headers are here (Discord's
terms); its prebuilt binaries are not, and Discord support is off (`USE_DISCORD=OFF`), as in all our builds.

Because A.I.R. is GPL-3.0, every build we distribute that contains it (the Android APK, the Sonic 3 & Knuckles
web build) is distributed under the terms of the GPL-3.0 for A.I.R. and everything combined with it into one
program (the app's Java code, MIT, and SDL2, zlib, are both GPL-compatible):

- The complete corresponding source is this repository at the release tag (including our changes and the
  build scripts); data fetched at build time comes from A.I.R.'s public upstream tag.
- Every build carries the licence texts and the source location: the app under Settings > Licences & source
  (assets `licences/`), the web zips in `licences/` (with `SOURCE.txt`). The list of texts is `tools/licences.txt`.
- Upstream copyright and licence notices are kept, and our changes are marked.
- Recipients get the GPL-3.0 rights for that part: no further restrictions are added to it.

The vendored A.I.R. tree is upstream's source without the parts that only carry game art and are not needed to
build: the developer sprite dumps and save states, the modding documentation's sprite / level samples and sample
mods, and the app icons with character art (the web build uses a plain icon of ours, the standalone A.I.R. Android
project a plain vector icon). A.I.R.'s runtime data folder (`engines/air/Oxygen/sonic3air/data`: menu, HUD and
widescreen sprites, zone previews, level data patches) is still upstream's, because the engine needs it to run; we
add no game data to it. Sonic 3 A.I.R.'s remastered soundtrack is not part of this repository or of our builds: the
app (and A.I.R.'s own options) download it from A.I.R.'s server on request.

## The app as a whole

The APK contains the four engines, as separate native libraries that run in separate processes, started by our
MIT-licensed menu; the RSDKv4, A.I.R., RSDKv3 (TimeFlash) and RSDKv5 (Mania Mobile) code are not linked with each other
(they share only SDL2, zlib licence, the C++ runtime and our MIT Java code; RSDKv5 does not use SDL2), so the APK is an
aggregate of separate programs. Taken together, a build
of Sonic Classics may be used and redistributed only on terms that satisfy every part: the GPL-3.0 for the A.I.R.
part (source available, notices kept), the decompilation licence for the Sonic 1 / Sonic 2 and Sonic CD parts (free,
non-commercial, DLC off, credits, no game assets), the RSDKv5(U) and Sonic Mania decompilation licences for the Sonic
Mania part (the same conditions), SEGA's rights in the Sonic CD scripts of TimeFlash's mod, and MIT
for our code.

## Trademarks

Sonic the Hedgehog and all related names, characters and marks are trademarks of SEGA. This project is not
affiliated with or endorsed by SEGA, Sonic Team or the engine authors.

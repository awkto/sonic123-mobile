# Licences and notices

This repository combines our own code with two vendored open-source engines. Each part keeps its own
licence. Nothing here licenses any SEGA game data; none is included.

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

The APK contains both engines, as separate native libraries that run in separate processes, started by our
MIT-licensed menu; the RSDKv4 and A.I.R. code are not linked with each other (they share only SDL2, zlib licence,
and our MIT Java code), so the APK is an aggregate of separate programs. Taken together, a build of Sonic Classics may be used and redistributed only on terms
that satisfy every part: the GPL-3.0 for the A.I.R. part (source available, notices kept), the RSDKv4
decompilation licence for the Sonic 1 / Sonic 2 part (free, non-commercial, DLC off, credits, no game
assets) and MIT for our code.

## Trademarks

Sonic the Hedgehog and all related names, characters and marks are trademarks of SEGA. This project is not
affiliated with or endorsed by SEGA, Sonic Team or the engine authors.

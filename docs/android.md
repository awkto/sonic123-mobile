# Sonic Classics: the Android app (one APK, #3) and its menu (#9)

One app, `dev.awkto.sonic123` ("Sonic Classics"), runs all five games: Sonic 1 and Sonic 2 on RSDKv4, and Sonic 3 & Knuckles,
Sonic 3 and Sonic & Knuckles on Sonic 3 A.I.R. Its own portrait menu is the launcher; the original title screens and menus of
both engines are skipped.

## One APK, three processes

| Process | Activity | Native libraries |
|---|---|---|
| main | `dev.awkto.sonic123.LauncherActivity` (the menu) | none |
| `:rsdk` | `dev.awkto.sonic123.RsdkActivity` (Sonic 1 / 2) | `libSDL2.so`, `libRetroEngine.so`, `libc++_shared.so` |
| `:air` | `org.eukaryot.sonic3air.GameActivity` (S3&K, S3, S&K) | `libSDL2.so`, `libmain.so`, `librmxbase.so`, `librmxmedia.so`, `liboggvorbis.so`, `libminizip.so`, `libc++_shared.so` |

- **One SDL2.** Both engines use A.I.R.'s vendored SDL 2.32.10 (`engines/air/framework/external/sdl/SDL2`) and its Java glue
  (`org.libsdl.app`, which carries A.I.R.'s targetSdk 35 fixes). RSDKv4 was built against SDL 2.28.3 before; it needs nothing
  newer and runs unchanged on 2.32. Two SDL builds in one APK cannot work: both would be `libSDL2.so` and both bind to the
  same Java class `org.libsdl.app.SDLActivity`.
- **No name clashes otherwise**: RSDKv4's library is `libRetroEngine.so`, A.I.R.'s is `libmain.so`; the CMake targets of the
  two engines do not overlap (RSDKv4: `RetroEngine`, `libogg`, `libvorbis`; A.I.R.: `oggvorbis`, `minizip`, `imgui`, `rmx*`,
  `lemonscript`, `oxygen*`, `main`). Nothing is renamed.
- **One process per engine.** SDL and both engines keep static state, so each game runs in its own process, ended when the
  game ends (back to the menu, Save and quit); the menu kills any game process before starting another, so the two engines
  never share a process and never run at the same time.
- `GameActivity` keeps its package and class name (`org.eukaryot.sonic3air.GameActivity`): A.I.R.'s JNI exports are named
  after it.
- Build: `android/` is the one Gradle project (AGP 8.13, Gradle 8.14, compileSdk 36, targetSdk 35, minSdk 26, NDK
  29.0.14206865 for both engines, `c++_shared`). `android/app/jni/CMakeLists.txt` adds SDL2 once, RSDKv4, and A.I.R.'s
  upstream Android CMakeLists (told to use that SDL2 with `SONIC123_SHARED_SDL`). The Java sources of A.I.R.'s activity are
  compiled from where they live in `engines/air/.../build/_android/app/src/main/java`; `android/common/src` holds the menu
  code shared by the game activities (also compiled into the standalone A.I.R. app).
- `tools/build-apk.sh` fetches libogg / libvorbis for RSDKv4 and A.I.R.'s audio (`tools/fetch-air-audio.sh`), builds A.I.R. for
  Linux and packs its data (`tools/air/pack-data.sh`, compiles the scripts with or without the ROM, or `AIR_PACKED=<dir>` with
  packed data), copies the packed data into `android/app/air-assets/` (gitignored) and runs Gradle:
  `dist/sonic-classics-<version>-{debug,release}.apk`. Defaults (from 1.0.0-beta6, CI tags too): arm64-v8a only (phones)
  and without A.I.R.'s remastered soundtrack. `ABIS=x86_64` builds for the emulator (`ABIS="arm64-v8a;x86_64"` both);
  `AIR_REMASTER=1` puts the soundtrack (126 MB) into the APK.
- Size: about 20 MB (1.0.0-beta6, arm64-v8a, no soundtrack; ~21 MB for x86_64). With the soundtrack it was ~158 MB.
- Soundtrack (#37): without it S3&K plays the original (emulated) music. The Extras tab's "Remastered soundtrack" card (section
  Sound) shows Not downloaded / Downloading n% (x of 132 MB) / Downloaded (132 MB) with Download / Stop / Delete (Delete
  asks first). While a download runs, the Games tab shows "Soundtrack downloading n%" on the S3&K, Sonic 3 and S&K cards
  (card list and carousel) and a notification shows the progress; when it ends with the app open a toast says "Soundtrack
  ready – plays from the next start" (the menu polls once a second while in front), else a notification. No question at
  a game's start (1.0.0-beta8; beta7 asked once and had the row in Settings).
- Download (`SoundtrackService`, a foreground service of type dataSync): sources are upstream (sonic3air.org, A.I.R.'s own
  URL) and the build's mirrors. The mirrors are not in the repository: `tools/build-apk.sh` reads `S123_SOUNDTRACK_MIRRORS`
  ("url1 url2") from the environment or the gitignored `tools/deploy.env` into `BuildConfig.SOUNDTRACK_MIRRORS`; CI builds
  never set it (mirror addresses would be readable in a public APK), so they use sonic3air.org only. The UI never names a source and the log
  says "upstream" / "mirror n/N". Before downloading, all sources are probed at once (first 512 KB, 3 s); those reporting
  the expected size (131,677,405 bytes) are tried fastest first, an unreachable one is skipped. A failure or a stall (15 s
  without data) moves to the next source, which resumes with an HTTP range. The finished file must have the SHA-256
  `5763d6c9…0648be3f`; a file from upstream alone may instead just have the expected size (upstream may update its
  file). Otherwise it is deleted and the next round starts (3 rounds). It downloads into `audioremaster.bin.part` and is
  renamed once verified to where A.I.R. loads it: the app's external files dir,
  `Android/data/dev.awkto.sonic123/files/data/audioremaster.bin` (one file; app updates keep it, an uninstall deletes
  it), so a game started meanwhile never loads half a package; the game plays it from its next start. A.I.R.'s own
  Options > Audio > Soundtrack Type > Remastered > Start download (reachable with Settings > Original title and menus)
  still works and writes the same file (straight, from sonic3air.org).
- Remastered by default once downloaded: A.I.R. sets `ActiveSoundtrack` to emulated at startup while the package is
  missing and saves that. `ConfigurationImpl::mSonic123SoundtrackAuto` (settings.json `Audio` > `Sonic123SoundtrackAuto`)
  remembers that this was not the player's choice, and the next start with the package switches to remastered. Changing
  Soundtrack Type in A.I.R.'s options clears it, so the player's choice stays. (Installs whose settings.json predates the
  flag count as "not chosen".)
- Updating from 1.0.0-beta5, whose APK carried the soundtrack in its assets, loses it: download it once.
- Verified (#37, x86_64 API 35 emulator, release-signed 1.0.0-beta8 built with two mirrors, fresh install): the first S3&K
  start goes straight into the game (no question); Extras shows "Not downloaded" / Download. Download: the probe found
  upstream at ~65-195 KB/s, mirror 1 unreachable from the test network (skipped, log "probe mirror 1/2: no"), mirror 2 at
  ~600-980 KB/s and used it; the card showed "Downloading n% (x of 132 MB)" / Stop, the S3&K, Sonic 3 and S&K cards
  "Soundtrack downloading n%", the notification the progress; the whole file came from the mirror, "verified (sha-256)",
  the toast "Soundtrack ready – plays from the next start" and "Downloaded (132 MB)" / Delete; after a restart A.I.R. loaded
  `.../files//data/audioremaster.bin`. Delete (asks first) removed it. With both mirrors blocked on the test host the probe
  answered only for upstream, which delivered the whole file (it was fast that day: 17 s), "verified (size, upstream)",
  and A.I.R. loaded it after a restart. Note: upstream's file and the mirrors' file have the same size but different
  SHA-256 (`55f460dd…` upstream, `5763d6c9…` the mirrors: a pack of the same soundtrack); both load. Remastered by default
  after the download was checked on beta7 (Options > Audio showed Remastered; same engine code). Screenshots
  `shots/issue37-android/` (beta7) and `shots/issue37-beta8-android/` (02, 03, 06, 07 from the first beta8 build, before the card got
  its picture and the note lost the server name).
- Note on A.I.R.'s own download (Options): the download manager pre-allocates the target file at full size, and A.I.R.'s
  own download writes straight to `data/audioremaster.bin`, so a game restarted before it completes finds a full-size
  file that is mostly empty. The app's own download writes the `.part` file and renames it only after the check.
- The standalone A.I.R. project (`engines/air/.../build/_android`, `dev.awkto.sonic3air`) still builds (`tools/air/build-apk.sh`);
  the merged app supersedes it.

### Data import and storage

Settings > Game data imports everything in one place (system file picker; nothing is downloaded): `Data.rsdk` of Sonic 1 / 2
into `files/s1/`, `files/s2/` (as before), the S3&K ROM (`Sonic_Knuckles_wSonic3.bin`, 4 MB) into A.I.R.'s app data
(`getExternalFilesDir`), where A.I.R. looks for its ROM copy. Tapping a game without data asks for it.

### Moving from the old apps

Sonic 1 / 2: same package (`dev.awkto.sonic123`, versionCode 100 > 6), so it installs over the old app and keeps the imported
`Data.rsdk` files and `SData.bin` saves; the old saves are the menu's slots 1-4 (they are the game's own four save files).

Sonic 3 A.I.R. (`dev.awkto.sonic3air`) is a different package, so its files cannot be reached by the new app; the ROM is imported
again. Its save slots are not migrated automatically: A.I.R. kept them in its persistent data (`Android/data/dev.awkto.sonic3air/files/
persistentdata/s3air_saveslots.bin`), while the menu keeps one slot file per game. They could be moved by hand (export the old
app's files with a file manager / adb, convert the first four 10-byte slots into `sonic123/slots-s3k.bin`), which is not done here.

## The menu (#9)

The approved game-styled mockup, built natively (`LauncherActivity` + `android/common/src/dev/awkto/sonic123/menu/`):

- **Games**: a Continue card (the slot played last), then one card per game (zone picture, logo, character art, the last slot)
  or, with Settings > Home screen > Big carousel, one big swipeable card with arrows and dots.
- **Save select** per game: 4 slots (zone, picture, time played, character, lives, emeralds) and No save. An empty slot opens
  "Who's playing?" (the game's characters, Metal Sonic as a locked placeholder) and starts the first act at once (Sonic &
  Knuckles: Mushroom Hill). Holding a slot offers Copy to another slot / Delete. A cleared A.I.R. slot asks for the zone, as
  A.I.R.'s data select does.
- **In a game**: the pause button, Start, Back or leaving the app pause the game and open the pause sheet instead of the
  game's own pause menu: Resume, Restart act, Map (the level map of #10), Settings, Save and quit to slots.
- **Extras**: the intro of each game on demand (the original logos and title screen; it ends where the main menu would open,
  or with Back), Start at any act (game, act, character; no save), placeholders for Speedrun mode, Ghost races and Act maps.
- **Settings**, shared by all games: home screen, orientation, full screen, zoom (Sonic 1 / 2 only: S3&K has no zoom, #22; the
  row is labelled so and left out of an A.I.R. game's settings), button size and opacity, fast-forward speed, skip end of
  act, "Original title and menus" (On starts the games the old way, with their own menus), and Game data.
- **Settings > About > Licences & source** (#15): which licence covers which part (RSDKv4 decompilation licence,
  GPL-3.0 for Sonic 3 A.I.R., MIT for our code), where the complete source is (`Licences.SOURCE_URL` =
  `BuildConfig.SOURCE_URL`, from `S123_SOURCE_URL` at build time; default the public repository; CI passes the repository
  and, for releases, the tag) with a button that opens it, and the full licence texts. The texts are the APK's assets
  `licences/`, copied by the Gradle task `s123Licences` from the files listed in `tools/licences.txt` (the web zips get the
  same files from `tools/ci/add-licences.sh`).
- Settings changed in the menu while a game runs in the background apply when it comes back (#30): Sonic 1 / 2 read them in
  `RsdkActivity.onResume`; A.I.R.'s `GameActivity.onResume` re-reads the orientation and the controls (`Sonic123Controls.onResume`).
  The `:air` process reads its preferences with `MODE_MULTI_PROCESS`: with `MODE_PRIVATE` the first read stayed in memory for
  the life of the process, so the menu's change was never seen. The in-game settings write the shared settings too (`MenuPrefs`).

### Full screen (#29)

Settings > Screen > Full screen (also in the pause sheet's Settings and the gear's in-game settings of both engines; applied at
once). Off is the default (#34; before 1.0.0-beta6 it was on): a value is stored only once the player changes it, so an
install that never touched it gets the new default and one that did keeps its choice. On is immersive: the status bar and the
navigation bar are hidden in the menu and in the games, a swipe from the edge shows them for a moment over the picture. Off keeps both bars (three buttons or the gesture bar) visible, and the menu,
the game picture and the controls lay out between them: in portrait the game band starts below the status bar / cut-out and the
control panel ends above the navigation bar, in landscape picture and controls stay clear of the bars and the cut-out on every
side (the engines follow the smaller surface: RSDKv4 picks its width from the surface's shape, A.I.R. letterboxes).

- `dev.awkto.sonic123.ui.FullScreen` (android/common): the setting (`MenuPrefs.FULLSCREEN`, key `fullscreen`), the window flags
  for the menu, and the edges to keep clear (`safe`: cut-out always, system bars when they are shown).
- Both engines ask SDL for full screen themselves (`SDL_SetWindowFullscreen` -> `SDLActivity.setWindowStyle`), and SDL drops it
  for a moment when the window loses focus. A.I.R.'s SDL Java glue (used by both) applies the setting instead of those requests
  (`SDLActivity.sonic123SetFullscreenAllowed`): on = immersive, off = the edge-to-edge flags with the bars shown.
- Layout: `RsdkActivity.GameRoot` and `Sonic123Controls.applyLayout` place the game and the controls inside the safe edges; the
  pause sheet, the settings panel and the A.I.R. map pad themselves the same way.

### Art from the player's own data

Nothing from the games ships with the app. `Art.java` reads the menu's pictures and fonts out of the imported `Data.rsdk`
(`RsdkPack.java`, the engine's pack format and decryption) once after the import and caches them in `files/art/`: the title
logos (`Data/Game/Menu/SonicLogo.png`), the HD character art of the player select (`PlayerSelect.png`), the save slot sprites,
emerald / item monitor / star post / signpost icons (`Symbols.png`, `HelpGraphics.png`), the act select screenshots of every act
(`TimeAttack1-4.png`) and the menu fonts (`Heading_EN`, `Label_EN`, `Text_EN`: BMFont descriptor + glyph page; `BmFont.java`).
For the three A.I.R. entries (#33) `AirArt.java` caches in `files/art/air/`:

- from A.I.R.'s own data package (`gamedata.bin` in the APK's assets, oxygen's `OPCK` file package: a table of paths, offsets
  and sizes, the files stored as they are): its data-select character sprites (`sprites/characters/menu_characters_*.png`,
  40 x 40, pairs 56 x 40) for the cards (the last slot's character) and "Who's playing?", and its act-select zone previews
  (`sprites/zone_preview/zoneNN_actMa.bmp`, 480 x 80) as the card and save-select pictures (the last slot's zone, else the
  game's first zone). No ROM needed.
- from the player's ROM, once after the import: the logos, decoded the way the game loads and draws them (Nemesis and
  Kosinski-moduled art, S3K sprite mappings, the Mega Drive palette): Sonic 3: the banner of its title screen (art 0x35026c,
  mappings 0x3501e0, palette 0x0047ac line 3); Sonic & Knuckles: the S&K title logo (art 0x0d3bb4, mappings 0x0cb994, palette
  0x005588 with line 1 from 0x005608); Sonic 3 & Knuckles: the "Sonic the Hedgehog 3 & Knuckles" logo the combined game shows
  in its ending (the logo sprite, mappings 0x060672 / art 0x16461e, with the "& Knuckles" and trademark children the game
  attaches, mappings 0x060938 / art 0x0de362, at the offsets of 0x05f544 and 0x05f520; palette 0x060ada). Checked against A.I.R.
  rendering the two title screens and the ending from the ROM: the S&K logo and the S3&K logo are identical pixel for pixel; the
  Sonic 3 banner differs only where A.I.R. draws its "Angel Island Revisited" line over the ROM's "Sonic The Hedgehog".

All of it is pixel art drawn without smoothing (the character sprites at a whole multiple). The game picture is still captured
(`PixelCopy`) when the pause sheet opens, for the slot thumbnails. Where no picture exists the menu shows a neutral placeholder
(a dashed box with a label, or the card's colour) and the system font.

### Save slots on each engine

- **Sonic 1 / 2**: the menu's slots are the game's own four save files (`SData.bin`, `SaveGame.files[0..3]`): character, lives,
  score, stage, emeralds. Engine arguments (`engines/rsdkv4/RSDKv4/S123Menu.cpp`): `s123slot=N` continues slot N exactly as the
  game's save select does (its stage, character, lives, score, emeralds, special stage), `s123slot=N s123new=P` starts a new game in
  it as the player select does, but straight into the first act; `s123nosave=P` plays without saving. The game's scripts save as
  they always do (at each new act), so a slot resumes at the act it was saved in.
- **S3&K / S3 / S&K**: A.I.R.'s data select slots (10 bytes each + the score), one file per game in A.I.R.'s app data:
  `sonic123/slots-s3k.bin`, `slots-s3.bin`, `slots-sk.bin`. Engine arguments (`sonic123/MenuBridge.*`): `-s123game=s3k|s3|sk
  -s123slot=N [-s123chars=C] [-s123zone=Z]`. `scripts/sonic123/menu.lemon` starts the game the way the data select does when a
  slot is picked (new game or continue: zone, characters, emeralds, lives, continues, score) and `general/saveslots.lemon` reads
  and writes the game's slot file instead of A.I.R.'s persistent data. The game saves as it always does (at the end of each zone),
  so a slot resumes at the start of the zone it was saved at, as in the original.
- **Sonic 3 alone** (#28) plays by Sonic 3's rules (star post stars from 50 rings, Gumball Machine only, Sonic 3 music versions;
  Sonic & Tails, Sonic or Tails) and ends after Launch Base: the slot is marked complete when Launch Base 2 is finished, the game
  goes on to the ending and credits instead of Mushroom Hill, then the app shows "Sonic 3 complete!" and returns to the slots.
- **Sonic & Knuckles alone** (#28) starts new games at Mushroom Hill 1 with the S&K cartridge's rules (A.I.R.'s "S&K alone" paths:
  Knuckles' own intro, Chaos Emerald special stages from 0 emeralds, Slot Machine / Glowing Spheres bonus stages, S&K title
  cards and credits; Sonic or Knuckles). Its slots keep S&K's own emeralds. After an ending (#38: Sonic's bad or good ending,
  Knuckles' ending, with the "Sonic & Knuckles" logo) the slot is complete and the app shows "Sonic & Knuckles complete!" before
  returning to the slots. See docs/air.md, "Sonic 3 alone and Sonic & Knuckles alone" and "Sonic & Knuckles alone: the endings".
- The menu's own record per slot (time played, last played, act, character) is `files/meta/<game>-<slot>.json`, the thumbnail
  `files/art/thumb/<game>-<slot>.png`; Continue starts the slot played last (`files/meta/last.txt`), or returns to it while its
  game is still running in the background.

### Pause sheet: engine side

- RSDKv4: the engine's pause (`ENGINE_INITPAUSE`: pause button, Start, losing focus) parks the main loop the way the level map
  does (`S123_MenuPause`, nothing runs or draws, the sound pauses) instead of opening the pause menu; the app resumes it
  (`nativeMenuRequest(1)`), restarts the act as the pause menu does (2), or hands the parked loop to the level map (3). A game
  over or the end of the game (`ENGINE_ENDGAME`) ends the run instead of returning to the main menu.
- A.I.R.: `GameApp::onGamePaused` pauses the simulation and the sound (as A.I.R. does) without its pause menu; resume and
  Restart act (`Game::restartLevel`) come from the app. Returning to A.I.R.'s main menu, the data select or the title screen
  ends the run.
- `dev.awkto.sonic123.menu.GameMenuHost` (both activities) polls the engine state, shows the sheets, counts the time played
  and returns to the menu.

## Testing

`tests/emu-menu-test.sh <apk> <out> <steps...>` drives the emulator (install, import through the system file picker, taps by
view text / description, screenshots); `tools/air/linux-session.sh` takes `AIR_ARGS` for the A.I.R. side on Linux
(`AIR_ARGS="-s123game=sk -s123slot=0 -s123chars=3 -s123zone=6"`), `tools/run-linux.sh` takes `ARGS="s123slot=0 s123new=2"`.

Verified (x86_64 emulator, API 35, 1080x2400, one install): import of both Data.rsdk files and the ROM through the file picker
(the art is read out of the Data.rsdk files at once); home as card list and carousel; Sonic 1 (Sonic), Sonic 2 (Knuckles),
S3&K (Knuckles), Sonic & Knuckles (Sonic, Mushroom Hill 1) new games straight into the act; Sonic 3 No save (Tails); a slot
continued from the menu and from Continue (S2 and S3&K); pause sheet: Resume, Restart act (lives - 1, timer reset), Map (the
level map, back into the game), Settings (the in-game settings panel, back to the sheet), Save and quit (slot thumbnail and
time played); Back opens the sheet; holding a slot (copy / delete, delete confirmed); intros of Sonic 2 and S3&K from Extras
(Back returns to Extras); Start at any act (Sonic 2, Casino Night 1, Tails); the engines started about 25 times in turn without
a crash after the audio lock fix. On Linux: RSDKv4 slot new game, act end save (stage 2, score, lives) and continue into Emerald
Hill 2; A.I.R. slot new game, continue at Hydrocity with score, lives and emeralds from the slot file, S&K at Mushroom Hill,
the app pause instead of the game's pause menu. Screenshots: `shots/issue9/`.

Not verified end to end: a cleared slot's zone choice.

#28 (same emulator, 1.0.0-beta3 release build): Sonic & Knuckles new games through the menu as Sonic (Mushroom Hill 1, S&K
title card, no Tails) and as Knuckles (his intro: Egg Robo's bomb, Egg Robo flying off); the "Who's playing?" lists (S&K: Sonic,
Knuckles; Sonic 3: Sonic & Tails, Sonic, Tails); the slot files after Save and quit (`slots-sk.bin` slots 1 and 2 at Mushroom Hill
with their characters, `slots-s3.bin` slot 1, no `slots-s3k.bin`); the Sonic 3 ending: a Sonic 3 slot started with the test aid
`-s123testfinish=120` (`adb shell am start -n dev.awkto.sonic123/org.eukaryot.sonic3air.GameActivity --es s123game s3 --ei s123slot 1
--esa s123menuArgs -s123game=s3,-s123slot=1,-s123chars=0,-s123testfinish=120`) plays the ending and credits, then the app shows
"Sonic 3 complete!" and the slot is complete. Special stages, emeralds, bonus stages and the slot contents were checked headless
in the web build (`tests/air-modes-test.mjs`, docs/air.md). Screenshots: `shots/issue28/`.

#29 full screen (same emulator, debug build, three-button and gesture navigation): the setting in the menu's Settings (the
menu shows or hides both bars at once), in the gear's in-game settings of both engines (applied at once while the game is
paused) and through the pause sheet's Settings; with full screen off the status bar and the navigation buttons / gesture bar stay
visible and nothing lies under them: Sonic 1 and Sonic 2 (portrait band below the status bar and control panel above the
navigation bar; landscape picture and overlay between the status bar and the navigation buttons on the side or the gesture bar),
S3&K the same (A.I.R. pillarboxes its picture in the smaller surface), the pause sheet over both, a device rotation in a game
(Sonic 2, portrait -> landscape -> portrait), back from the background (Home, then Continue). Full screen on as before (immersive
in the menu and the games). Screenshots: `shots/issue29/`.

#34 (x86_64 API 35 emulator, release-signed 1.0.0-beta6): a fresh install shows Settings > Full screen Off with the status
and navigation bars visible (no `fullscreen` key stored); beta5 installed and never changed, then updated in place: bars
visible (new default); beta5 with Full screen set on explicitly, then updated: stays on (`fullscreen` 1). Fast-forward:
Sonic 2 (logcat `fast-forward on` / `off`) and S3&K (game frames per second from logcat: ~60 normal, ~178 while the >>
button is held) are fast only while held; after a long press (1 s and 9 s) or a double tap the speed is normal again.

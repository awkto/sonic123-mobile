# Sonic 3 & Knuckles: Sonic 3 A.I.R. (Oxygen engine)

`engines/air` is upstream [Eukaryot/sonic3air](https://github.com/Eukaryot/sonic3air) at tag
`v26.03.28.0-stable` (commit `29cf83c`), GPL-3.0, vendored without `Oxygen/sonic3air/data/audio`
(129 MB). Our changes to engine files are marked `sonic123`.

## Game data

You need the Sonic 3 & Knuckles combined ROM, `Sonic_Knuckles_wSonic3.bin` (4 MB, e.g. from the Steam
release; md5 `cfcc692427348e58682230a27d9e365d`). It is never committed. Put it in
`game/s3/Sonic_Knuckles_wSonic3.bin` (gitignored) or point `AIR_ROM` at it.

- **Linux**: the ROM sits next to the executable (the scripts copy it there), A.I.R. then keeps a copy in
  `~/.local/share/Sonic3AIR/`.
- **Android**: upstream's flow, unchanged. On first start the game opens the system file picker (SAF
  `ACTION_OPEN_DOCUMENT`), reads the ROM and saves a copy into the app's external files dir
  (`Android/data/<app id>/files/`). Opening a `.bin` with the app also works (`IntentReceiverActivity`).
- **Web**: the page fetches the ROM from `?rom=<url>`, `window.S3AIR_ROM_URL`, or by default
  `data/s3/Sonic_Knuckles_wSonic3.bin` next to the page. If that fails it shows upstream's "Select File"
  picker. Either way the ROM is stored in IndexedDB (IDBFS), so it is loaded once per browser.

## Audio

- `tools/fetch-air-audio.sh` fetches `data/audio` (emulated-audio definitions + remastered soundtrack) from
  the pinned tag with a sparse, blob-filtered git checkout. All build scripts call it.
- `tools/air/pack-data.sh` packs it like upstream's mastering: `audiodata.bin` (emulated sound definitions;
  music and SFX are otherwise emulated from the ROM) and `audioremaster.bin` (remastered soundtrack, 126 MB).
- Linux ships `audioremaster.bin`; the Android APK leaves it out by default since 1.0.0-beta6 (`AIR_REMASTER=1` puts it
  back): the app's Settings and a one-time prompt download it (#37, docs/android.md), as does the game's own Options. Web: `audioremaster.bin` is served next to the page
  and installed into IDBFS on the first visit (`?remaster=0` skips it).
- The Options menu (soundtrack setting) switches between remastered and emulated (`ActiveSoundtrack` in `settings.json`).
  sonic123 (#37): when the package is missing at startup A.I.R. switches to emulated; `Sonic123SoundtrackAuto` remembers that
  this was not the player's choice, so the soundtrack is remastered again once the package is there (`audio/AudioOut.cpp`).

## Building

All builds run on a Linux build host (Ubuntu 24.04 tested), never on the developer machine.
`tools/air/remote.sh '<cmd>'` rsyncs the checkout to the host named in the gitignored `tools/.remote-host`
(`user@host`, or `AIR_HOST`), runs the command in the synced root (`AIR_DIR`, default `w1b`) and pulls
back `shots/` and `out/*.apk`. On the host, `game/` should hold (or link to) the ROM.

| Script | Output |
|---|---|
| `tools/air/build-linux.sh` | `engines/air/Oxygen/sonic3air/sonic3air_linux` (upstream `build/_cmake`, Discord off) |
| `tools/air/pack-data.sh` | `_master_image_template/data/*.bin` + `scripts.bin` (needs the Linux build and the ROM) |
| `tools/air/build-apk.sh` | `out/sonic3air-<version>.apk` |
| `tools/air/build-web.sh` | `dist-web/` |
| `tools/air/linux-session.sh` | headless Linux test run: Xvfb, recorded PulseAudio null sink, xdotool, screenshots |
| `tools/air/web-serve-test.sh` | serves `dist-web/` + the ROM on localhost, runs `web-test.mjs` (headless Chrome via puppeteer-core) |

Linux packages: `g++ cmake libgl1-mesa-dev libglu1-mesa-dev libasound2-dev libpulse-dev libxcomposite-dev
libxxf86vm-dev libcurl4-openssl-dev`, for tests also `xvfb xdotool imagemagick pulseaudio pulseaudio-utils sox`.

`pack-data.sh` compiles the game scripts by starting the engine once (it exits after script loading).
The engine loads the ROM before the scripts; for this compile-only run it goes on with a blank ROM when it
finds none (`GameLoader.cpp`, `sonic123`), so packing works without the ROM (CI does that, see `docs/ci.md`).
`scripts.bin` contains no ROM data either way.

### Android

Upstream project `engines/air/Oxygen/sonic3air/build/_android` (AGP 8.13, Gradle 8.14, compileSdk 36,
NDK `29.0.14206865`, minSdk 23, targetSdk 35 (upstream: 29), JDK 17). Our changes: `applicationId dev.awkto.sonic3air`,
`-PairAbis=...` (default in `build-apk.sh`: `arm64-v8a,x86_64`; upstream builds all four), release build
signed with the release key from `S123_KEYSTORE` etc. (as the RSDKv4 app, see `docs/ci.md`) or else the debug key, label "Sonic 3 A.I.R. (sonic123)". `build-apk.sh` copies the packed data and
`_master_image_template/config.json` into `app/src/main/assets` (gitignored). The APK (arm64-v8a + x86_64) is about 156 MB with
the remastered soundtrack.

targetSdk 35 (#21; upstream pins 29 for `requestLegacyExternalStorage`, and Play Protect blocks apps built
for old Android versions). A.I.R. does not need legacy storage: the ROM copy, saves (`storage/`),
`settings.json`, `mods/` and screenshots are all in app-specific storage (`getExternalFilesDir`, via SDL), and
file import / export uses SAF, so no storage permission and nothing to migrate on upgrade (tested: a
26.03.28.0 install with ROM and save slot upgraded to 26.03.28.1 in place, ROM and save kept). Other
targetSdk changes: `IntentReceiverActivity` exported explicitly, SDL's HIDDeviceManager registers its
receivers with `RECEIVER_EXPORTED` (34+), legacy `BLUETOOTH` permission only up to API 30, predictive back
off (the game handles Back), no notification permission needed. Edge-to-edge (35): the game runs immersive
and the portrait layout offsets the game band by the top inset / display cutout.

### Portrait layout and controls (#5, #23, #24)

`GameActivity` follows the device rotation by default (`SCREEN_ORIENTATION_SENSOR`); `Sonic123Controls` places
the game and the controls whenever the window changes shape:

- Portrait: the SDL surface is a band at the top (below the camera cut-out) in the shape of the Mega Drive's 320 x 224
  picture, which the engine renders in levels (`Sonic123Native.setScreenShape(1)`; no zoom out, see "Zoom" below);
  menus, special and bonus stages stay 400 x 224, letterboxed in the band. The control panel fills the rest.
  The picture is never narrower than 320 (#26): the game scripts use `getScreenExtend()` = (width - 320) / 2 as an
  unsigned 16 bit value. The first version (#23) rendered a 4:3 304 x 224 picture: the extend was then about 32760, and
  for Tails or Knuckles at the start of AIZ 1 (no intro) the left level border jumped to x = 0x9310, the player was
  pushed there and died, again after every restart, until the game was over. Sonic's start has the intro and did not
  hit it, but every zone has such script code.
- Landscape: the game fills the screen with A.I.R.'s wide 400 x 224 picture and the same controls as an overlay;
  touches that hit no control fall through to the game.

The controls are the shared `GamePadView` (`android/common`, also used by the Sonic 1 / 2 app; the look of our
Sonic CD and Sonic Mania apps): an 8-way d-pad in a round well, one big JUMP, a smaller SUPER (A.I.R.'s Y button:
Super transform in mid-air, or cancel it with the Super Cancel setting), an optional second jump (B, setting), and a
utility row: settings gear, level map (when present), zoom out (only when the host has zoom levels: Sonic 1 / 2, not
S3&K, #22), a reserved character swap slot,
START and fast-forward (fast only while held, #34; before 1.0.0-beta6 a long press or a double tap kept it on). A SKIP pill
appears while an end-of-level wait can be skipped (mode "on press": the waits call `Sonic123Native.markSkippable`, the
button sets `Sonic123Native.requestSkip`, which `Sonic123.skipWaiting` takes like a button press). Haptic tick on every
press. The buttons send the keys A.I.R. maps by default (arrows, A, S, Enter, W for Y) via
`SDLActivity.onNativeKeyDown/Up`; `setExternalTouchControls(true)` (JNI) makes A.I.R. ignore touches on the picture and
hide its own overlay in both orientations (its "Tap to continue" after an app switch goes away with START).

The gear opens the in-game settings (`SettingsPanel`) over the paused game (`pauseNativeThread`): fast-forward
speed, skip level end waits (stored by the engine in `settings.json`), orientation (rotate / portrait /
landscape) and the controls' size, landscape opacity, second jump button and vibration (SharedPreferences `sonic123`). Back or
"Back to game" closes it, and the game goes on at once (#30: pausing the native thread counts as a focus loss for A.I.R.; 300 ms after the resume `Sonic123Native.resumeFromFocusLoss` leaves its "Tap to continue" state, which taps on the picture cannot do with our touch controls). Portrait lock uses `USER_PORTRAIT` because SDLSurface treats a wide surface under
`PORTRAIT` as not ready. On Android the engine re-syncs its render size with the SDL window every frame (a resize
during startup was lost otherwise).

Test (#26): `tests/air-start-android.sh <apk> <out>` quick-starts AIZ 1 and MHZ 1 as Tails, Sonic, Knuckles and Sonic &
Tails in portrait on the emulator and fails if the player loses a life while standing at the start (logcat
`sonic123: level ...` lines). Before the fix Tails in AIZ 1 lost all three lives; after it all eight starts keep 3 lives
at 320 x 224 (screenshots `shots/issue26/`). Web, switching to the portrait shape mid-act (`call:setScreenShape:1`): the
same death at 304 x 224, none at 320 x 224.

### Web

Upstream project `build/_emscripten`, emsdk `4.0.23` (pinned by upstream's Dockerfile), `EMSDK` default
`/opt/emsdk`. `dist-web/` holds `index.html` (= `sonic3air_web.html`), `sonic3air_web.{js,wasm}`,
`loader.js` + `sonic3air.data` (preloaded data, cached in IndexedDB), `audioremaster.bin`, and an empty
`data/s3/` for the ROM. Serve it statically (`.wasm` as `application/wasm`). Keyboard and gamepad work as
on desktop; the page plays in landscape 16:9.

## Testing (phase 1b, how it was verified)

- Linux: `linux-session.sh start`, then `key Return` x3 (title, Normal Game, slot 1) reaches AIZ1. The
  recorded null-sink audio was non-silent with both soundtracks (`ActiveSoundtrack` 1 = remastered, 0 =
  emulated). After a restart the data select shows slot 1 at Angel Island.
- Android (x86_64 emulator, API 34, `-gpu swiftshader_indirect`): first start shows upstream's "ROM required"
  box, OK opens the system picker, picking `Download/Sonic_Knuckles_wSonic3.bin` copies it into the app
  dir and boots. Enter key events (`adb shell input keyevent --longpress KEYCODE_ENTER`) go through title,
  menu and slot 1 to AIZ1. `dumpsys audio` shows the app's OpenSL ES player `started`, the log shows
  `audioremaster.bin` loaded. After `am force-stop` and a restart, slot 1 shows Angel Island.
- Web: `web-serve-test.sh` serves `dist-web/` with the ROM at the default URL and drives headless Chrome
  (SwiftShader WebGL): page loads with 0 console errors, ROM fetched from `data/s3/...`, remastered
  soundtrack installed, `AudioContext` running, Enter through intro/title/menu/slot to AIZ1, then a page
  reload shows slot 1 at Angel Island (IDBFS save).

Screenshots: `shots/issue2/`.

### Known problems

- Android: if the activity is recreated (a config change it does not handle, e.g. font scale, or the
  assets-paths change a freshly booted emulator sends) while A.I.R. shows a native message box such as the
  first-start "ROM required" box, upstream hangs (ANR: `SDLActivity.onDestroy` joins the SDL thread that
  waits for the box). Fixed in `GameActivity` (#18/#19 PR): the box is released on destroy and no new box /
  file dialog opens afterwards. The engine then restarts with the new activity; when two recreations come
  right after each other (a font-scale change does that) SDL finishes the activity instead and the app
  closes. Reopening works. In-game recreations restart the engine, as upstream.
- The web build uses `ScriptProcessorNode` audio (Chrome logs a deprecation warning) and keeps the
  remastered soundtrack (126 MB) in memory, as upstream's web port does.

## Touch controls on the web (#18)

The web build counts as a mobile platform in A.I.R., which drew the virtual gamepad over the game on
desktop and treated mouse clicks as touches. On the web (`PLATFORM_WEB` only) the overlay now appears only
after a real touch-screen touch and hides again on keyboard / gamepad input; mouse clicks are not touches.
Android is unchanged.

## Getting into a level fast (#19)

- Skipping: disclaimer, SEGA logo and intro skip on any button. The title screen now opens the main menu
  on any face button too (A/B/C, not only Start; `scripts/menus/titlescreen.lemon`, GAMEAPP builds only).
  On Android a tap does the same through upstream's tap-to-start touch mode.
- Quick start: engine arguments `-stage=<zone><act>` (`aiz hcz mgz cnz fbz icz lbz mhz soz lrz ssz dez ddz`
  + `1`/`2`, or a raw value like `0x0601`) and `-char=sonic|tails|knuckles|sonictails|knucklestails`
  (`source/sonic3air/sonic123/QuickStart.h`). The level starts the way the Act Select menu starts one
  (`Game::startIntoLevel` in `ACT_SELECT` mode), so pause > Exit Game returns to the main menu. Upstream's
  dev-mode `LoadLevel` is not used: it is persisted into `settings.json`.
  - Web: `?stage=hcz1&char=knuckles`, or the small "Menu" button in the top-left corner (fades out
    while the mouse is idle) with zone/act + character pickers.
  - Android: a second launcher entry "S3&K Quick start" (dialog with zone/act + character, remembered), or
    `adb shell am start -n dev.awkto.sonic3air/org.eukaryot.sonic3air.GameActivity --es stage hcz1 --es char knuckles`.
    Only on a cold start (the engine reads its arguments once); the dialog says so if the game is running.
  - Linux: `./sonic3air_linux -stage=hcz1 -char=knuckles`.
- Tests: `AIR_STEPS="wait:20000,shot:x,key:Enter,touch:0.2:0.8,..." tools/air/web-serve-test.sh "?stage=hcz1"`
  drives the web build step by step (see `tools/air/web-test.mjs`). Screenshots: `shots/issue18/`,
  `shots/issue19/`.

## Fast-forward, skip end-of-level waiting, no zoom (#6, #8, #7, #22)

Engine side: `source/sonic3air/sonic123/Features.{h,cpp}` (settings, input, C entry points), script side:
`scripts/sonic123/sonic123.lemon` plus small hooks marked `sonic123` in the game scripts. The settings are in
the in-game Options menu (Gameplay tab, category "Speed & Sidekick") and saved in `settings.json` (object
`"Sonic123"`: `FastForwardSpeed`, `SkipWaiting`, `SidekickMode`; an old `ZoomLevel` is ignored).

What upstream A.I.R. already had, and what we reuse:

| Upstream | Used for |
|---|---|
| `Simulation::setSpeed` (dev-mode numpad speed keys 1x/2x/3x/5x/10x, Y-button cutscene skip at 4x) | fast-forward sets the same simulation speed |
| real-time audio (`AudioOut::realtimeUpdate`): music and sounds play at wall-clock speed, independent of the simulation | nothing to do: under fast-forward the music keeps its pitch and tempo, sound effects just come more often |
| "Game Speed" secret setting (50..144 Hz simulation frequency) | not used (it is a permanent speed change, locked behind a secret) |
| widescreen: game screen 400x224 (`GameScreen` in config), scripts use `getScreenWidth()` everywhere; dev mode lets numpad `*` / `/` change the width 320..496 in 16 px steps | the portrait shape sets the screen size the same way (`VideoOut::setScreenSize`) |
| "Score Tally Speed-Up" option (Tweaks): faster counting, holding A/B/C/Start counts in steps of 200 | kept; our skip ends the waits completely and works on any button press or automatically |
| dev-mode Act Select / level select, our quick start (#19) | used by the tests to get into a level |

### Fast-forward (#6)

- Hold F or Tab (keyboard), or the right shoulder button R (gamepad) = fast-forward while held. Shift+F or the
  left shoulder button L toggles it on/off (the keys planned for the S1/S2 builds as well: hold F / Tab, Shift+F).
  L/R are only used for this while no active mod uses L/R itself (`InputManager::isUsingControlsLR`); note
  that A.I.R.'s default keyboard layout maps E/R to L/R, so R holds and E toggles as well. On Android there is no toggle
  (#34): fast-forward runs only while held (the on-screen button, R, F / Tab).
- Speed setting: 2x, 3x (default) or 4x. While active, ">> 3x" shows in the lower left corner.
- Only touches the speed while the game runs at normal speed (pause, menus, dev-mode speeds and the
  cutscene skip are left alone); not in Time Attack and not in the main menu background.
- Web: the corner "Menu" has a fast-forward button that works while held (#34; the keys still toggle) and the speed. Android: `Sonic123Native` (below) + gamepad.

### Skip end-of-level waiting (#8)

Setting: Off / On Button Press (default) / Automatic. "On button press": one press of A, B, C or Start during
any of the waits skips the rest of that sequence. Skipped (all in lemonscript, see `scripts/sonic123/sonic123.lemon`):

- wait between a boss defeat and the signpost falling (`bosses/bosses_shared.lemon`), the signpost spinning
  on the ground (`objects/basics/signpost.lemon`), the wait after opening a capsule (`objects/basics/capsule.lemon`)
- act results: the wait before counting (still passes the frame that starts the jingle and resets the
  drowning timers), the score tally, the wait afterwards (`maingame/hud/levelresults.lemon`)
- special stage results: same waits and tally, the continue icon wait and the "can be Super" text wait
  (`level/special/bs_results.lemon`). The Hidden Palace / Super Emerald scenes are not skipped.

Counting stays correct: the remaining bonus is added at once but in chunks of at most 10,000 points, so
`addScore` grants every extra life (one per 50,000 points) on the way. Continues and emeralds are granted
inside the special stage, not in the results, so the skip cannot lose them. The signpost fall itself is not
skipped (hitting it for items is part of the game).

### Zoom (#7, #23, #22): none in S3&K until Z4 (#82)

**Z4 (#82):** S3&K has a zoom again: Out 1 = 1.25x (levels render 400 x 280, the scripts keep 224 lines, see the margin view in `sonic123/Zoom.*`). The app's shared Zoom setting and the pad's zoom button drive it live (`Sonic123Native.setZoom(percent)`, `-s123zoom=`); Out 2 stays Sonic 1 / 2 only for now (dimmed, "coming later"). The 400 x 280 picture has the shape of the portrait band (10:7), so the layout is unchanged. The text below is the history of why it was removed.

**Web (#121):** the corner menu ("Menu") has the zoom (Normal / Out 1) and the app's other gameplay options: "Allow zoom out in boss fights"
(off by default), sidekick flight assist, flight cancel, music / SFX / jump volume. Zoom, the boss rule and the flight options are kept in `localStorage`
(`s123.air.<name>`; `?zoom=1`, `?bosszoom=`, `?flightassist=`, `?flightcancel=` set one for a visit) and applied before the engine starts; the volumes are
A.I.R.'s own (`settings.json`), 100% = its default of 80. Test: `tests/air-web-options-test.mjs`.

**Bosses:** unless "Allow zoom out in boss fights" is on, the view goes back to 1x before the player reaches a boss: 384 px before it can
be on screen, measured for the widest view and largest zoom. After a boss at the end of an act it stays at 1x until the act is gone;
after one in the middle of an act the zoom returns once the boss is beaten and the arena is left. The bosses come from the act's object
table, see `sonic123/BossLatch.*` (add new ones to the tables there). Test: `tests/air-boss-latch.py`.

S3&K has no zoom out. Levels render 400 x 224 (wide: desktop, web, Android landscape) or 320 x 224 (Android portrait),
and every other screen renders 400 x 224. The Android pad shows no zoom button for S3&K (`GamePadView` shows it only when the
host has more than one zoom level). The A.I.R. settings, the Options menu and the web corner menu have no zoom setting.
The shared "Zoom" setting of the app is for Sonic 1 / 2 only: S3&K ignores it and does not overwrite it.

History: #7 widened the picture (400 / 448 / 496 x 224). #23 kept the picture's shape instead, and that allowed only one
level: 336 x 240 in portrait and 432 x 240 wide (1.07x). On a phone (#22) that level hung the game, and the bottom
16 lines did not move with the level. #22 removed zoom.

**Crash and frozen lines (#22).** The scripts keep the per-line horizontal scroll offsets in RAM `0xffffe000..0xffffe37f`.
That is 224 lines of 4 bytes, and the vertical-blank code DMAs `getScreenHeight() * 4` bytes of it to the VDP. The next
RAM is the dynamic object collision list: at `0xffffe380` its size word (twice the number of objects), then one word per
object. With a 240-line screen two things went wrong:
- The bottom 16 lines took the collision list as their scroll offsets. Those values do not follow the camera, so the
  lines looked frozen.
- Deformation code that writes `getScreenHeight()` lines overwrote the collision list. That includes the generic
  `WriteScrollOffsets` used by AIZ, HCZ, CNZ, ICZ, MHZ, FBZ, SOZ, LRZ, SSZ and DEZ, and AIZ's own loop. Line 224's
  plane A word, `-camera x`, became the size word. The players' touch-response loop reads that list before the object
  that resets it runs: `while (numObjects != 0) { ...; numObjects -= 2 }`. An odd camera x therefore never reaches 0.
  The game hangs, and on Android that shows up as "not responding" or a crash. An even value walks up to 32767 garbage
  object pointers.

With 224 lines, both problems are gone. Test hook `sonic123_debugInfo(39)` returns the size word.

Tests (#22):
- **Before**, on the old build (web, HCZ 1, zoom on, run right): wasm trap "unreachable", the game stopped. ICZ 1 ran at
  31 frames/s with Sonic gone. Screenshots: `shots/issue22-before/`.
- **After**, `tests/air-screen-test.sh` (web build, headless Chrome, 8 vCPU build host): one act of every zone, wide (400 x 224)
  and portrait (320 x 224).
  - In every act: V changes nothing, the height stays 224, and the collision list size is even and below 0x80 at
    every sample while running.
  - 57-59 frames/s everywhere; 17 of 17 pass. Screenshots: `shots/issue22/`.
- **Android** (x86_64 emulator, 1.0.0-beta4 release build):
  - HCZ 1, ICZ 1, AIZ 1 and MGZ 1 run at 320 x 224 in portrait and 400 x 224 after rotating to landscape, for 4400+
    frames each, with no crash.
  - The pad shows gear, map, START and fast-forward: no zoom button.
  - The emulator's System UI kept showing "not responding" under the host's load, so touch input was only partly
    driven. Screenshots: `shots/issue22-android/` (beta3 with its zoom button, beta4 without).

**What a real 4:3 zoom would need** (1.25x = 400 x 300 and 1.5x = 480 x 360 in portrait, and about 500 x 280 and
600 x 336 wide). We investigated this for #22 and stopped there. A.I.R. runs the original game logic on an emulated
Mega Drive memory layout, and the picture comes from the VDP state that this logic builds. Every one of these limits
would have to be lifted, and most of them sit in the game scripts of all 14 zones:

| Limit | Where | Work |
|---|---|---|
| Planes A / B are 512 x 256 (64 x 32 cells) at VRAM `0xc000` / `0xe000`; the hscroll table is at `0xf000` and the sprite table at `0xf800`, so VRAM is full. Taller (64 x 64) or wider (128 x 32 for 600 px) planes do not fit. | `maingame.lemon` (`setPlayfieldSizeInPixels(512, 256)`), `PlaneManager` (buffer holds 0x1000 cells) | Engine: plane storage outside the 64 KB VRAM, or virtual planes. Scripts: every plane address computation is `(row & 0x0f) * 0x80`-style for 32 rows. |
| The level drawing code fills the planes incrementally around the camera: 15 or 16 tile rows, columns for the screen width. | `level_display.lemon` plus custom background routines per zone (AIZ, HCZ, MGZ, CNZ, ICZ, LBZ, MHZ, FBZ, SOZ, LRZ, SSZ, DEZ, DDZ) | The foreground could be generated in the engine from the layout, as the level map (#10) does. Backgrounds are drawn per zone with their own row and section logic, and vertically they are made for a 256-line plane. A taller screen shows the background repeating unless each zone's background code is rewritten. |
| Per-line scroll: RAM buffer for 224 lines (above); `ScrollOffsetsManager` holds 256 lines; the zones' deformation code writes 224 lines with fixed counts (39 such loops in the level and boss scripts, 9 `u8` loops over `getScreenHeight()` that would never end at 256 or more lines). | `general/rendering.lemon`, every `level_*.lemon` deformation | Move the buffer (67 references in 24 files), size every deformation for the screen height, and extend the engine's scroll tables. |
| Camera: the vertical follow offset (0x60) and the level bottom limits assume 224 lines. 121 places set `move_area.bottom`, many of them boss arenas and events that lock the camera. | `general/camera.lemon`, zone events, bosses | Horizontally, upstream already adjusts for the screen width with `getScreenExtend()` throughout. A vertical equivalent would have to be added to every event and arena, or the camera handled separately for rendering. |
| Water: the H-interrupt split line and the underwater palette for the screen height. | `level_water.lemon`, `Renderer.configureHInt` | Probably works with `getScreenHeight()`, needs checking per water zone. |
| Objects: the spawn window is camera y & 0xff80 - 0x80 .. + 0x200 and x up to +0x280. Render culling uses `getScreenHeight()`. | `objectspawning.lemon`, `rendering.lemon` | Mostly fine up to 360 lines. Objects that delete themselves by fixed distances need checking. |

Two ways to go about it:
1. **Virtual planes in the engine.** Planes A and B would be rendered from a larger engine-side buffer (for example
   1024 x 512). Cells inside the VDP window would come from VRAM, so effects the scripts draw stay exact. Cells outside
   it would come from the level layout, the way `sonic123/Map.cpp` builds the act. This works for the foreground. The
   background has no generic source: about half of the zones draw it in sections with their own mapping.
2. **Generalise the scripts.** Taller planes would get new VRAM homes, and the drawing, deformation, camera and event
   code of every zone would change. That is what upstream did for the width (widescreen) over years of releases.

Either way it is weeks of work. Every zone, act transition and boss needs checking, and a mistake looks like this
crash: memory next to a buffer gets overwritten and the game hangs or kills the player. The user chose to drop zoom for
S3&K (#22). An S3&K port on an engine that draws levels from complete layer data, as RSDKv4 does for Sonic 1 / 2, gets
zoom for free. Keep that in mind when comparing engines.

### Android on-screen buttons

See "Portrait layout and controls" above: the fast-forward button is in the toolbar of `GamePadView`
(portrait panel and landscape overlay), the settings behind the gear.

### Entry points (Android buttons, web page)

C (`Features.h`, thread-safe, applied on the next frame) and Java (`org.eukaryot.sonic3air.Sonic123Native`,
JNI in `Features.cpp`):

| Java | C | |
|---|---|---|
| `setFastForwardHeld(boolean)` | `sonic123_setFastForwardHeld(int)` | FF button press / release |
| `toggleFastForward()` | `sonic123_toggleFastForward()` | |
| `setFastForwardSpeed(int)` | `sonic123_setFastForwardSpeed(int)` | 2..4, saved |
| `setScreenShape(int)` | `sonic123_setScreenShape(int)` | 0 wide, 1 portrait (#23, 320 x 224 since #26), not saved |
| `requestSkip()` | `sonic123_requestSkip()` | on-screen SKIP (#24) |
| `setSkipWaiting(int)` | `sonic123_setSkipWaiting(int)` | 0..2, saved |
| `getState()` | `sonic123_getState()` | bit 0 FF active, bit 1 FF toggled, bit 2 in a normal level (map available), bit 3 map open, bit 4 skippable wait, bit 7 the pocket for a second shield can be used here (setting on, level or bonus stage), bits 8-15 0 (no zoom), 16-23 speed, 24-31 skip |

The web page calls the same C functions as `Module._sonic123_*`. `sonic123_debugInfo(n)` and
`sonic123_debugAction(1)` are test hooks (read game state; end the act like a defeated boss does). `sonic123_debugInfo(39)`
is the collision list size word at 0xffffe380 (#22 test: it must stay even and below 0x80).

### Tests

- Web (`AIR_STEPS`, new ops `down/up/call/info/rate/until/expect` in `tools/air/web-test.mjs`):
  game timer 59 frames/s normal, 176 with F held (3x), 177 toggled with Shift+F, 119 with Tab at 2x,
  237 with the entry point at 4x, back to 60 after release; with a fake standard gamepad (`AIR_FAKEPAD=1`)
  175 with R held, 175 after an L press, 58 after another L press; screen width 400 / 448 / 496 at zoom 0 / 1 / 2
  (zoom as it was in #7, removed in #22), V cycles back to 400; 0 console errors. Screenshots `shots/issue6/`, `shots/issue7/` (AIZ 1 at zoom 0/1/2,
  no stale columns or missing objects at the edges, also while running at zoom 2), `shots/issue8/`.
- Skip (`?stage=aiz2` / `hcz2`, `sonic123_debugAction(1)` = boss-style act end: wait, signpost, results):
  from the act end to "results done" took 88 frames with Automatic and 1003 frames with Off (AIZ 2), with
  the same result both ways: score +50,000 (time bonus) and lives 3 -> 4 (the 50,000 points extra life).
  On Button Press: one B press while the signpost spins skips the rest (HCZ 2). The hook ends an act 1 the
  same way, but outside the boss arena the act 1 -> 2 layout change of some zones reads invalid memory
  (seen in HCZ 1 with skipping on and off), so the tests use act 2.
- Android (x86_64 emulator, API 34, 1080x2400, this APK 26.03.28.2; zoom as it was then, removed in #22): portrait pad shows FF and ZOOM between
  SCREEN and pause; ZOOM 0 -> 1 -> 2 narrows the game band (the 16:9 band letterboxes the wider picture);
  holding FF 1.5 s latches "FF ON": the game timer ran 40.4 s in 13.2 s (3.06x), after a tap 13.3 s in 13.0 s;
  the zoom level is saved in `settings.json`. Landscape (SCREEN > Landscape, or a cold start in landscape):
  the FF / ZOOM pills sit at the top centre and ZOOM works there; zoom 2 (2.21:1) fills the 20:9 screen.
  Screenshots `shots/issue6-android/`. Not verified on Android: the V / Shift+F keys via `adb input` (the
  key events did not reach the game in the emulator; on the web they work) and a physical gamepad.

## Level map (#10)

The same map as the Sonic CD and Sonic Mania apps: the whole act you are playing with your live position, drawn from
your own game data at runtime. Opening it pauses the game (simulation speed 0, in-game music and sounds paused, like
the pause menu); closing it continues exactly where you were. Only in normal levels (not in special / bonus stages,
menus, Competition Mode), and not while a level (re)loads (title card, restart after losing a life): the engine checks
game mode 0x0c, a layout and a main character (`Map::isLevelReady`, also bit 2 of `getState`, which dims the buttons).

- **Web**: the **Map** button next to the corner "Menu", **M**, or the gamepad's **Select**. Drag / pinch / wheel to pan
  and zoom (fling keeps gliding), double click zooms in, arrows pan, **+** / **-** zoom, **F** finds you; **M**, **Esc**,
  the X button, gamepad **B** or **Select** close it (gamepad: stick / d-pad pan, shoulders zoom, Y finds you). Keys
  pressed on the map never reach the game. View: `build/_emscripten/dist/s3map.js`.
- **Android**: **MAP** in the portrait pad's top bar (SCREEN, FF, ZOOM, MAP, pause) and the third pill at the top centre in
  landscape (dimmed outside levels), or a gamepad's Select. Pan, pinch, fling, double tap, burger menu; X, Back or gamepad
  B / Select close it. View: `Sonic123MapView.java`, engine calls in `Sonic123Native` (`mapOpen/mapState/mapInfo/
  mapRender/mapStamp/mapClose`). The object group toggles are remembered (localStorage / SharedPreferences).
- **What it shows**: the act's foreground (pixel exact, underwater part with the underwater palette), a still dimmed
  backdrop (the background layout around the background camera), the rings that are still there, item boxes with their
  item (A.I.R.'s monitor sprites), giant rings (big, circled, findable at any zoom), starposts (circled), springs,
  enemies, bosses / capsules, hazards and gimmicks in toggleable groups (burger menu, plus Backdrop, Names and Find me);
  destroyed enemies, opened item boxes and collected rings are left out. The player is drawn as the game draws him (A.I.R.'s
  character sprite of the current frame and his own palette lines) with a pulsing ring. Status line: rings left of the
  act's total, item boxes, giant rings, enemies, starposts.

### How the level is captured (engine side, `sonic3air/sonic123/Map.{h,cpp}`)

A.I.R. draws the levels through the emulated VDP: two 512x256 planes that the level code fills incrementally around the
camera, so the renderer never has more than one screen of the act. The map does not use the planes. It reads the data the
original level code builds them from:

| Data | Where |
|---|---|
| level layout: chunk index per 128x128 chunk, row pointers for foreground / background | RAM `0xffff8000` (sizes at `+0..+6`, row offsets from `+8`) |
| chunks: 8x8 block words (block index, flip bits, collision bits) | RAM `0xffff0000` (0x80 bytes per chunk) |
| 16x16 blocks: 2x2 VDP pattern names (as `fillPlane_DefaultUncropped` in `level_display.lemon`) | RAM `0xffff9000` |
| 8x8 patterns, palettes | VRAM; A.I.R.'s main palette (normal) and its second palette (below the water line) |
| rings | the act's ring table (A.I.R.'s or the ROM's, via `rings.around.first`) + ring state words at `0xffffe700` |
| objects | the act's object layout (via `dynobjects.addr.begin`) + respawn table at `0xffffeb00` + the loaded objects (`0xffffb000`) |
| object names / map groups | `MapObjects.inc`, generated by `tools/air/gen-map-objects.py` from the object type comments in A.I.R.'s scripts |

`sonic123_mapOpen` only asks; the next game frame (`Features::update`, between two frames, on the game thread) pauses the
game and copies RAM (64 KB), VRAM (expanded to 2048 8x8 patterns), the palettes, and builds the object / ring lists, the
stamps (cropped, deduplicated RGBA sprites) and a JSON description. Everything afterwards reads only this snapshot
(mutex-protected), so the Android UI thread can draw it while the game thread idles, and the map never changes the game.
`sonic123_mapRender(layer, x, y, w, h, shift)` renders any region of the foreground (or background) at mip shift 0..6:
exact 16x16 blocks at 0, per-block box-filtered mip images (cached per block word and palette) at 1..4, block averages
above. The views ask for 256x256 chunks and keep them in an LRU cache that also survives closing and reopening while the
act's layout is unchanged (the info's `key` = zone/act + hash of layout, chunks and blocks).

Object looks: an object that is loaded right now is drawn from its sprite mappings (ROM), mapping frame and art tile with
the VRAM art, i.e. as the game draws it this frame; objects of the layout that are not loaded reuse the look of a loaded
one of the same type (and subtype if possible); item boxes and rings use A.I.R.'s own sprites; starposts their mappings;
everything else is a coloured dot of its group.

Seamless act changes (AIZ 1 -> 2 after the fire, ICZ, LBZ, ...) need nothing special: the act is reloaded into the same RAM,
so the next opening shows the new act (new key, new chunks). The AIZ 1 intro replaces part of the layout when it ends;
that also just shows as a changed layout.

### Tests and performance

- Web: `AIR_TEST=tests/air-map-test.mjs AIR_FAKEPAD=1 tools/air/web-serve-test.sh "?stage=hcz1&char=knuckles"` (headless
  Chrome, SwiftShader, 8 vCPU build host): quick-started level, M opens (game timer stops), overlay / zoomed / whole-act
  screenshots, Esc closes, run right, the page's Map button reopens (marker moved), gamepad B closes, Select opens, M closes;
  0 console errors. Passed for AIZ 1 (Sonic), HCZ 1 (Knuckles), MHZ 1 (Sonic), LBZ 1 (Knuckles and Sonic). AIZ 2 (Knuckles):
  all checks except "marker moved" (Knuckles cannot move yet at that act start); MHZ 1 (Knuckles): running right drops him
  into a pit, so the reopen during the restart is refused, as it should be.
  Screenshots `shots/issue10/`.
- Android: `tests/air-map-android.sh hcz1 knuckles` (x86_64 API 34 emulator, 1080x2400, APK 26.03.28.3): MAP in the
  portrait pad opens the map (logcat: engine snapshot 11 ms, map ready 66 ms after the tap, 385 objects, 440 rings,
  15 stamps), pan, Back closes; SCREEN > Landscape, the MAP pill over the game, gamepad Select (key event) / B.
  Screenshots `shots/issue10-android/`. After a rotation A.I.R. shows "Tap to continue" (paused after a focus loss, the
  game is not updated then); opening the map leaves that state (`Application::requestResumeFromFocusLoss`), else the map
  request waited forever.
- Performance (web build, headless Chrome on the build host): game speed with the map feature in and the map closed 60
  frames/s, after opening and closing again 60 frames/s in every tested level (the closed map costs one atomic check per
  frame). Opening: snapshot 6-19 ms in the engine, map shown 40-70 ms after the request (next frame + JSON + stamps).
  Chunk renders (256x256, wasm): 0.15-0.4 ms at full resolution, 0.2-0.5 ms at shift 1, 0.5-1.2 ms at shift 3, 1.5-4.4 ms at
  shift 4. Android emulator (software GL, slow): snapshot 8-11 ms in the engine, map shown 45-90 ms after the tap.
  While the map is open the game is paused; the page draws the map at 7-14 frames/s in headless SwiftShader (depending on the host's load) (software
  2D canvas at 1280x720, the engine keeps re-rendering the paused frame behind it), fine for panning; with a GPU this is
  vsync-bound.

Known gaps: objects that are not loaded and have no loaded twin are dots, not sprites (the game sets their looks in their
init code; running that code for the map was out of scope); multi-sprite objects show their main piece; the backdrop is one
still view; no standalone "all acts" viewer like the Mania / CD web map page (the act must be loaded); HPZ entered through a
giant ring shows no objects. On the web the engine's main loop keeps running (paused game) while the map is open:
pausing Emscripten's main loop and resuming it did not restart A.I.R.'s loop.

## Sidekick switch (#12): play Tails, Sonic follows or stands still

With Sonic & Tails, a swap gives you Tails and makes Sonic the CPU sidekick; swap again for Sonic.

| | Swap | Setting "Sonic when you play Tails" |
|---|---|---|
| Desktop / web | **T**, gamepad **left stick button**; web: the **⇄** button next to "Menu" (shown only while available, dimmed while not possible) | Options > Gameplay > Speed & Sidekick; web corner menu; `?sidekick=0\|1` |
| Android | the swap button in the controls' top row (shown while `Sonic123Native.isSwapAvailable()`) | in-game settings (gear) |

- **How** (`scripts/sonic123/sidekick.lemon`): the two character objects change places, player 1's slot (0xffffb000) and
  the sidekick's (0xffffb04a), so **the controlled character is always player 1**: camera, rings and ring loss, a death that
  costs a life, monitors, signposts, capsules, bosses and level events follow it with the game's own code for a Tails player 1
  (`getMainCharacter()` reports Tails while swapped: his flight, his camera offsets, Tails-specific object handling, the life
  icon and "TAILS GOT THROUGH"). Sonic in the sidekick's slot runs his own character code, with input from the game's own
  sidekick AI routines (the ones Tails uses: follow player 1's recorded path, jump after him, spindash up slopes, respawn
  when off screen 5 s) or, with "stands still", no input. He comes back next to player 1 by **falling in from above the
  screen** (#31) instead of flying: at player 1's x, through the level (his update and collisions off, drifting to player 1's
  x), walking in the air (as after walking off a ledge); at player 1's height he gets his physics back and lands normally.
  While player 1 is dying he waits curled up.
- **Tails carries Sonic (#32)** with the game's own carry code: `Tails.UpdateCarrySonic` / `CheckCatchSonic` /
  `CheckDropSonic` / `fn01459e` (character.lemon) take the carried character in A1, which is player 1 without the switch;
  with Tails as player 1 it is the sidekick's slot (the hooks marked "sonic123 (#32)" pass it and replace the two
  hard-coded player 1 addresses by A1; the original cases are unchanged). So the catch box, the hanging animation, Tails'
  carry animations, the reduced flight under water and the release rules are the game's. The CPU Sonic **jumps up into
  Tails' arms** (`Sonic123.updateJumpIn`, follow mode): when Tails flies 0x38..0x70 px above him and within 0x30 px, Sonic
  jumps holding the button and steers under him. He lets go on the player's **down + jump** (the carried character's input
  for the game's jump off; with the "Tails drop" option Tails' flight ends too), when Tails lands, is hurt or stops flying,
  when something else moves Sonic, then the game's catch timeout. No swap while carried or flying in.
- **Death**: player 1's death costs a life (as Sonic's does in the original), the sidekick's death brings it back
  (`Character.CheckDiedStateEnd`). A lost life or a new zone restarts the level with Sonic as player 1 (the game creates him),
  and the switch gives you Tails again once the level gives control. Back to the main menu resets the choice.
- **What stays with the player**: shield, invincibility and speed shoes (flags and timers stay in player 1's slot, the shield
  objects follow their slot), rings. Speed caps are recomputed for both. Objects the two stand on get their player 1 / 2
  standing bits exchanged, Tails' tails and the dust effects their new parent, player 1's recorded path is restarted at the
  new player 1, the AI's "standing on" tracker learns the new sidekick's object. The CPU Sonic gets no double jump moves
  (insta-shield, shield moves, drop dash) and no Super form.
- **When** (the scripts report why not, `getSidekickState` bits 8..15): in a normal zone (AIZ .. DDZ, HPZ; not bonus or
  special stages, Competition Mode, the ending) while the timer runs, both characters are in a normal state (not hurt, dying,
  attached to an object, in a cutscene, carried, flying in, transforming, Super), the sidekick AI is in its normal routine,
  the sidekick is on screen, and player 1's drowning countdown has not started (its music would stay). Mid-air and under
  water are fine. Seamless act transitions move both slots, so the swap survives them.
- **Bonus and special stages (#35)**: they always have Sonic as player 1 and Tails second, and the act goes on with Tails
  as player 1 again afterwards (the wish is kept). The three bonus stages (Gumball, Glowing Spheres, Slot Machine) start
  the level afresh, so they always were right. The Blue Sphere special stage is another game mode: up to 1.0.0-beta5 the
  swap stayed set there, so `getMainCharacter()` reported Tails and the stage drew a glitched mix of both characters
  with Sonic behind. Now every game mode start resets the swap (`Sonic123.onGameModeStart`), the same as a level start
  does. (Drawing a Tails-led Blue Sphere stage properly is #36.)
- **Engine** (`source/sonic3air/sonic123/Features.*`): the setting (`settings.json` "Sonic123" `SidekickMode`), key / pad,
  requests and the state the scripts publish. C: `sonic123_swapCharacter()`, `sonic123_setSidekickMode(0|1)`,
  `sonic123_getSidekickState()` (bit 0 available, 1 possible now, 2 you play Tails, 3 the wish, 4 setting stands still,
  8..15 why not). Java: `Sonic123Native.swapCharacter()`, `setSidekickMode(int)`, `getSidekickState()`,
  `isSwapAvailable()`, `isSwapReady()`, `isPlayingTails()`. Test hooks: `sonic123_debugInfo(14..31, 40..43)`,
  `sonic123_debugWarp(x, y)` (restart the level at a checkpoint there), `sonic123_debugAction(4)` (leave a bonus stage as
  its end does, #35).
- **#35 verified** (headless Chrome, Hydrocity 1 as Sonic & Tails, `SCENARIO=bonus BONUS=blue|gumball|spheres|slots`): swap
  to Tails, warp next to the giant ring / a starpost (positions from the level map's object list), 20 / 35 / 50 rings for
  the Slot Machine / Glowing Spheres / Gumball; in each stage Sonic is player 1 (Blue Sphere: Sonic in front, Tails behind,
  clean sprites), and back in the act Tails is player 1 again. No console errors. Screenshots `shots/issue35/`.
- **Tests**: `AIR_TEST=$PWD/tests/air-sidekick-test.mjs SCENARIO=<basic|still|water|warp|death|bonus|fallin|carry> tools/air/web-serve-test.sh
  "?stage=hcz1&char=sonictails"` (see the test's header). Verified in headless Chrome: Angel Island (swap, camera, Tails
  runs, Sonic follows with the AI, mid-air swap, the page button, swap back; stands still, comes back after 5 s off screen,
  stands again, switching the setting while swapped), Hydrocity 1 under water (swap, swim, Sonic follows, swap back), Tails
  drowning (a life lost, the level restarts and you are Tails again), the Hydrocity 1 boss arena (swaps), and the act end
  in that arena with Tails as player 1 ("TAILS GOT THROUGH"), then the **seamless transition into Hydrocity 2** with Tails
  still player 1. No console errors. Screenshots `shots/issue12/`. (After that transition the test's act end hook
  `sonic123_debugAction(1)` leaves the camera off the player in Hydrocity 2, the same as Sonic in a run without any swap:
  the hook's known act 1 → 2 problem, see #8, not the switch.) The Android build (new controls) shows the swap button in the
  top row while `isSwapAvailable()` and has the setting in the in-game settings; built, not run on an emulator.
- **#31 / #32 verified** (headless Chrome, `SCENARIO=fallin|carry`, Angel Island 2 as Sonic & Tails): Sonic left behind
  (stands still) falls in from above the screen in the walking pose, lands next to Tails and stands still again; the CPU
  Sonic jumps up into flying Tails' arms, is carried 0x1c below him (Sonic hanging on, Tails' carry animation), down + jump
  lets him go, caught again he lets go when Tails lands. The earlier scenarios (basic, still on Angel Island 1, water on
  Hydrocity 1) pass as before. No console errors. Screenshots `shots/issue31/`, `shots/issue32/`.
- **Known gaps**: the Angel Island 1 → 2 transition (after the burning jungle miniboss) was not reached by the automated
  test; it moves both slots the same way as Hydrocity's. In Angel Island 1 with the intro, Tails is not in the level until
  act 2 (as in the original), so there is nothing to swap. Level events written for the sidekick Tails (e.g. MGZ 2 boss
  direct control, CNZ 1 start) only start when Tails is the sidekick (the swap needs the normal AI routine), but if one starts
  while you play Tails, Sonic just waits.

## Sonic 3 alone and Sonic & Knuckles alone (#28)

The app's "Sonic 3" and "Sonic & Knuckles" entries run the same ROM (S&K with Sonic 3 locked on) under the rules of the two
cartridges on their own. The engine argument `-s123game=s3|sk` (the app) or `-s123rules=s3|sk` (rules only, the web page's
`?game=s3|sk`) picks them; `Sonic123Menu.isSonic3Alone()` / `isSKAlone()` (`scripts/sonic123/menu.lemon`) ask for them.

**Sonic & Knuckles alone: A.I.R.'s own S&K-alone paths.** The original S&K code checks `SK_alone_flag` (Sonic 3 not locked on)
in about 50 places, and A.I.R.'s scripts, translated from it, kept those checks as `global.lock_on_state` (`0xffffffae`). A.I.R.
never sets it (it always plays the locked-on game), so `Sonic123Menu.applyGameRules()` (from `EntryFunctions.sharedInit`) sets it
to `0xffff` for the S&K entry, as the original does at power-on. That alone gives, from A.I.R.'s scripts:

- Giant rings lead to Chaos Emerald special stages with the S&K stage layouts and their own emerald order, from 0 emeralds
  (`BlueSpheres`, `bs_results`); with all 7, giant rings give 50 rings (no Super Emeralds). The first giant ring of Mushroom
  Hill 1 (negative subtype: Hidden Palace's emerald shrine) lies left of S&K alone's start border and cannot be reached (#38).
- Star post stars lead to the Slot Machine and the Glowing Spheres only (`Checkpoint.selectBonusStage`).
- Mushroom Hill 1: Sonic starts at the S&K spot without Tails and without the combined game's Knuckles cutscene; Knuckles'
  intro (Knuckles resting, Egg Robo's bomb, Egg Robo flying off; `level/07_mhz/intro_knuckles.lemon`) with Knuckles' S&K theme.
- S&K's continue screen, credits and Knuckles' ending, the S&K level select rules (no Sonic 3 zones). The endings' logos needed
  more (#38, see below).

Changed (`// sonic123 (#28)`), where A.I.R.'s standalone rewrites had dropped the check:

- `GiantRing.isSuperEmeraldStage`: no Super Emerald stage when the flag is set (A.I.R.'s rewrite only looked at the zone).
- Knuckles' intro: A.I.R. moved it to Angel Island 1 (setting "AIZ intro for Knuckles"); with the flag it stays in Mushroom Hill 1
  (`fn063446`, the level start music in `maingame.lemon`).
- Title cards: the original "Sonic & Knuckles" red bar (loaded from the ROM) instead of A.I.R.'s "Sonic 3 A.I.R." bar.
- Saving: the S&K cartridge had no save game, so the flag also switches off saving (`InitSaveSlots`, `SaveGameOnLevelFinished`,
  `UpdateLivesContinuesInSaveGame`, `CheckSaveGameSlotAfterBlueSpheres`). `Sonic123Menu.canSaveGame()` keeps it on for the app's
  slots (`slots-sk.bin`), so the S&K slots keep zone, character, lives and S&K's own emeralds; the web page's `?game=sk` saves
  nothing, as the cartridge.

**Sonic 3 alone.** The S&K code has no "Sonic 3 alone" flag (that is a different cartridge), so the differences are added where
the Sonic 3 disassembly (`s3.asm` of the public skdisasm) differs for the zones Angel Island to Launch Base:

- Star posts show the stars from 50 rings on (S&K: 20), and they always lead to the Gumball Machine (Sonic 3's only bonus stage).
- Special stages, giant rings and emeralds are the combined game's in the Sonic 3 zones already (Sonic 3 layouts, Chaos Emeralds,
  50 rings once all 7 are collected).
- The end: after Launch Base 2 (`TriggerNextZone(0x0700)` at the end of the post-boss cutscene), `MenuBridge::onTriggerNextZone`
  goes on to A.I.R.'s Sonic / Tails ending (zone `0x0d01`: the Tornado, Angel Island, the credits) instead of Mushroom Hill; its
  final logo is "Sonic the Hedgehog 3" without "& Knuckles". The slot is saved as complete (`SaveGameOnLevelFinished`). When the
  ending is over (the game leaves the level mode), the app shows "Sonic 3 complete!". A Knuckles slot (from before #28; Knuckles
  is not offered for Sonic 3 any more) stops at that point with the same message.
- Music: each cartridge's own versions of the tracks that differ (extra life, invincibility, mini-boss, Knuckles' theme,
  continue): Sonic 3 versions for Sonic 3, S&K versions for S&K (`MenuBridge::overrideSetting`, A.I.R.'s soundtrack settings).

**Not reproduced** (not part of the S&K code A.I.R. is made from):

- Sonic 3's own ending: on the cartridge, the boss is followed by a short scene of the character in Launch Base and a credits text
  screen ("S3Credits"); A.I.R.'s Sonic / Tails ending of the combined game stands in for it (it starts with the character falling
  from the sky, which in the combined game comes after the Death Egg).
- Sonic 3's title cards (A.I.R.'s "Sonic 3 A.I.R." bar stays), Sonic 3's data select with 6 slots, its title screen.

**Test aids**: `sonic123_debugPoke(address, bytes, value)` (game RAM `0xffff0000 + address`), `sonic123_debugAction(3)` and
`-s123testfinish=N` (N frames into the level: Launch Base 2 finished as after its final boss), `sonic123_debugInfo(32..38)`
(S&K-alone flag, Chaos / Super Emeralds, characters, ending type, `sk_bluespheres`, the bridge state), and the web page's
`?args=-s123game=sk,-s123slot=0,...` (the app's engine arguments, for testing its slots in the browser).
`tests/air-modes-test.mjs` (`SCENARIO=sk-knuckles|sk-slot|s3|s3k|s3-end`, see its header) checks all of the above headless (#38 adds
`sk-end`, `sk-hpz`, `s3k-end`).

## Sonic & Knuckles alone: the endings (#38)

Played through headless (`tests/air-modes-test.mjs`, `SCENARIO=sk-end`, app slots via `?args=`) as Sonic and as Knuckles, with no
emeralds and with all 7 Chaos Emeralds, and compared with the original's S&K-alone branches (public skdisasm: `Obj_5EF68`,
`sub_5B42A`, the final bosses, `SaveGame`):

| | Sonic, < 7 emeralds | Sonic, 7 Chaos Emeralds | Knuckles, < 7 | Knuckles, 7 Chaos Emeralds |
|---|---|---|---|---|
| final boss | Death Egg's final boss (`0x1700`) | the same, then Doomsday (`0x0c00`) as Super Sonic | Mecha Sonic in Sky Sanctuary (`0x0a01`) | the same |
| ending | bad ending (`0x0d01`, ending type -2) | good ending (type 0, Super Sonic) | Knuckles' bad ending (Mecha Sonic rises in the eyecatch) | Knuckles' good ending |
| end logo | "Sonic & Knuckles" | "Sonic & Knuckles" | "Sonic & Knuckles" | "Sonic & Knuckles" |
| slot | complete, status 1 | complete, status 2 | complete, status 1 | complete, status 2 |

What was wrong, and fixed:

- **No logo at the end.** The original picks the end pose logo and its art from tables with S&K-alone entries (`fn05ef68`,
  `fn05b42a` in A.I.R.'s scripts, which kept the tables and the `lock_on_state` test). A.I.R. never translated the S&K-alone entries
  (`0x05f046`, `0x05f072`, `0x05f090`, the logo object `0x05f1ac`, the art loaders `0x05b4ba` / `0x05b4c4`): a call to an address
  without a script does nothing in the game app, so with the S&K-alone flag every ending ended without a logo (and without
  Knuckles' end pose in his good ending). `scripts/sonic123/endings.lemon` adds them, translated from the ROM: the "Sonic & Knuckles"
  logo (art `0x16416c`, palette `0x060aba`, mappings from `ObjDat3_60118`) with the trademark, at the original's positions.
- **No "complete" in the app.** After the ending the game goes back to the SEGA screen and the app went back to the slots silently.
  The endings now tell the bridge (`Sonic123.onEnding`, from `InitLevelTiles.Outro` and Knuckles' `fn05e70e`); when the S&K entry
  leaves the level mode after that, the app shows "Sonic & Knuckles complete!" (state bit 3, renamed `STATE_COMPLETE`, which Sonic 3
  already used). The slot is saved as complete by the bosses themselves (`SaveGameOnLevelFinished`: after the Death Egg without 7
  emeralds, after Doomsday, after Sky Sanctuary for Knuckles), as in S3&K; the status byte keeps the emeralds (1 = fewer than 7,
  2 = 7 Chaos Emeralds).
- To find such gaps, the engine now prints `sonic123: no script function at address 0x......` once per address the scripts call
  without a script (`CodeExec::tryCallAddressHook`, web console / stdout); the ending tests fail on any such call into the
  ending code.

Checked and already right (the original's code, kept by A.I.R.): Doomsday needs all 7 Chaos Emeralds (`DEZFinalBoss3.canPlayerEnterDoomsday`,
as `loc_803D6`), not Super Emeralds; with 7 Chaos Emeralds Sonic and Knuckles go Super with 50 rings, never Hyper (no Super
Emeralds); the ending type is 0 with 7 Chaos Emeralds (2, the best ending, needs the Super Emeralds); the credits text is A.I.R.'s
own (it replaces the ROM's tables in both games; their timing still takes the S&K-alone values of `sub_5B514`); Tails flies the
Tornado in Sonic's ending as on the cartridge.

Hidden Palace's emerald logic (`SCENARIO=sk-hpz`): the only giant ring that leads there in S&K alone (Mushroom Hill 1's first one,
negative subtype) is at x 0x1c0, and S&K alone keeps the act's left border at 0x680 from the start (`InitLevelTiles.MHZ1` /
`fn054b80`, the original's `MHZ1_ScreenInit` / `sub_54B80` with `SK_alone_flag`), so it cannot be reached, as on the cartridge; a
warp there ends at the border. The shrine's trading of Chaos Emeralds (which would give Super Emerald states) therefore never
happens in the S&K entry, and nothing needed changing.

**Test aids** (#38): `sonic123_debugNextZone(zoneAct)` (go on to a zone as after a finished one, keeping slot and emeralds, e.g.
`0x1700` for the Death Egg's final boss), `sonic123_debugAction(6)` (the Death Egg's final boss or Doomsday's boss is defeated: the
boss's own code after its last hit), `sonic123_debugPeek(address, bytes)` (game RAM). Knuckles' Mecha Sonic fight is played for real
by the test, with the boss weakened to one hit per phase (`fightBoss`); the Death Egg's final boss and Doomsday use the aid (the
fights have no S&K-alone branch). With 7 emeralds the test writes them into the slot file and continues the slot, as a player
would come back to it.

Results: `sk-end` as Sonic and Knuckles with 0 and 7 emeralds, `sk-hpz`, and for regression `s3k-end` (Sonic and Knuckles: the
"Sonic 3 & Knuckles" logo, slot complete, back to the slots), `sk-slot` and `s3-end` all pass in headless Chrome; screenshots
`shots/issue38/`.

**Known gaps**: the credits text is A.I.R.'s S3&K + A.I.R. credits, not the S&K cartridge's shorter list; the fights before the endings
were not played by hand.

## Merging into the one app (phase 1c, #3)

Done: A.I.R. runs as `org.eukaryot.sonic3air.GameActivity` (process `:air`) in the Sonic Classics app, started from its menu
straight into a save slot (`sonic123/MenuBridge.*`, `scripts/sonic123/menu.lemon`); see docs/android.md. The notes below
were the plan for it:

- Java: `org.eukaryot.sonic3air.GameActivity` (+ `IntentReceiverActivity`) and SDL's `org.libsdl.app.*`.
  The JNI exports are `Java_org_eukaryot_sonic3air_GameActivity_*`, so keep that Java package and class
  name; the app id is not used anywhere in native code (`IntentReceiverActivity` looks the activity up by
  class name only).
- Native libs: `libSDL2.so`, `libmain.so`, `librmxbase.so`, `librmxmedia.so`, `liboggvorbis.so`,
  `libminizip.so` (names from `app/jni/CMakeLists.txt`). `libSDL2.so`/`libmain.so` will clash with any other
  SDL-based engine in the same APK: rename A.I.R.'s main library (e.g. `libair.so`, and override
  `getLibraries()` in `GameActivity`) and either share one SDL2 build (same SDL version) or rename one.
- SDL keeps static state per process: run `GameActivity` in its own process (`android:process=":air"`),
  as the plan already says.
- Data: the assets go to `assets/data/*.bin` + `assets/config.json`, which collides with nothing in RSDK but
  should move under an `air/` prefix if another engine also uses `data/`; that needs a path change where
  the engine opens assets (`librmx/source/rmxmedia/file/FileProviderSDL.cpp`).
- Saves, settings and the ROM copy live in `getExternalFilesDir(null)` root; give A.I.R. a subfolder there
  if the other engine uses the same dir (`EngineMain.cpp`, `SDL_AndroidGetExternalStoragePath`).
- Manifest: `GameActivity` (sensor orientation, `configChanges`, singleInstance), the `IntentReceiverActivity`
  filter for `application/octet-stream` (exported), permissions `VIBRATE`, `INTERNET`, `BLUETOOTH`
  (max API 30); no storage permission. Also `Sonic123QuickStartActivity` and the classes `Sonic123Settings`,
  `Sonic123Controls`, `Sonic123MapView`; the controls and the settings panel are already shared with the RSDK games
  (`android/common`, package `dev.awkto.sonic123.ui`).

## GPL-3.0 obligations (distributing the app or the web build)

A.I.R. is GPL-3.0, so anything we distribute that contains it (the APK, the merged app, the web build)
must be offered under GPL-3.0 terms as a whole for that part:

- Ship or offer the complete corresponding source of the exact version distributed, including our
  modifications and the build scripts needed to rebuild it (this repo at the release tag; the
  `fetch-air-audio.sh` data comes from upstream's public tag). A link to the public repo tag in the app's
  about screen / store listing / web page footer is the usual way.
- Keep upstream's copyright and license notices (`engines/air/LICENSE`, file headers), include the GPL-3.0
  text with the app, and mark modified files (we do, `sonic123`) with a note that we changed them.
- Our new files are MIT, which is GPL-compatible; combined with A.I.R. in one APK, the A.I.R. part and
  everything linked into the same native library must be GPL-3.0 when distributed. The RSDKv4 part in a
  separate process and library is a separate work, but check the RSDKv4 decomp licence terms before
  releasing one combined app.
- No extra restrictions on recipients (no DRM / anti-modification clauses in the A.I.R. part).
- Game data (ROM) is never distributed; users supply their own.
- We use our own app id and label so the build is not mistaken for the official Sonic 3 A.I.R. app.

## Per-slot options and volumes (wave 2: #48, #49, #60)

Jump volume, music / sound volume and the option list (`-s123opt=noflightassist`) are described in [engine-options.md](engine-options.md);
`tests/air-modes-test.mjs` scenarios `noflightassist` and `jumpvol` cover them in the web build.

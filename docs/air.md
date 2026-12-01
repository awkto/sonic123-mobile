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
- Linux and Android ship `audioremaster.bin` (Android: `AIR_REMASTER=0` leaves it out, then the game offers
  its own download from sonic3air.org like upstream). Web: `audioremaster.bin` is served next to the page
  and installed into IDBFS on the first visit (`?remaster=0` skips it).
- The Options menu (soundtrack setting) switches between remastered and emulated (`ActiveSoundtrack` in `settings.json`).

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

`pack-data.sh` compiles the game scripts by starting the engine once (it exits after script loading),
and the engine loads the ROM before the scripts, so packing needs the ROM. `scripts.bin` contains no ROM
data, but a CI build (phase 1d) needs a ROM secret or a committed/cached `scripts.bin`.

### Android

Upstream project `engines/air/Oxygen/sonic3air/build/_android` (AGP 8.13, Gradle 8.14, compileSdk 36,
NDK `29.0.14206865`, minSdk 23, targetSdk 35 (upstream: 29), JDK 17). Our changes: `applicationId dev.awkto.sonic3air`,
`-PairAbis=...` (default in `build-apk.sh`: `arm64-v8a,x86_64`; upstream builds all four), release build
signed with the debug key, label "Sonic 3 A.I.R. (sonic123)". `build-apk.sh` copies the packed data and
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

### Portrait layout (#5)

`GameActivity` follows the device rotation by default (`SCREEN_ORIENTATION_SENSOR`). In portrait the SDL
surface is a 16:9 band at the top and `Sonic123TouchControls` (a plain Android `View`) fills the area below:
d-pad left, A / B right, pause (Start) top right, SCREEN (orientation setting) top left, dark background,
round translucent buttons, haptic feedback. The buttons send the keys A.I.R. maps by default (arrows, A, S,
Enter) via `SDLActivity.onNativeKeyDown/Up`. While portrait controls are shown, `setExternalTouchControls`
(JNI) makes A.I.R. ignore touches on the game band and hide its own overlay. In landscape the game fills the
screen with A.I.R.'s overlay, as before. The orientation setting (rotate / portrait / landscape,
`Sonic123Settings`, SharedPreferences) is on the SCREEN button and in the "S3&K Quick start" launcher entry
(which shows only this setting while the game is running). Portrait lock uses `USER_PORTRAIT` because
SDLSurface treats a wide surface under `PORTRAIT` as not ready. On Android the engine re-syncs its render
size with the SDL window every frame (a resize during startup was lost otherwise).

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
  - Web: `?stage=hcz1&char=knuckles`, or the small "Quick start" button in the top-left corner (fades out
    while the mouse is idle) with zone/act + character pickers.
  - Android: a second launcher entry "S3&K Quick start" (dialog with zone/act + character, remembered), or
    `adb shell am start -n dev.awkto.sonic3air/org.eukaryot.sonic3air.GameActivity --es stage hcz1 --es char knuckles`.
    Only on a cold start (the engine reads its arguments once); the dialog says so if the game is running.
  - Linux: `./sonic3air_linux -stage=hcz1 -char=knuckles`.
- Tests: `AIR_STEPS="wait:20000,shot:x,key:Enter,touch:0.2:0.8,..." tools/air/web-serve-test.sh "?stage=hcz1"`
  drives the web build step by step (see `tools/air/web-test.mjs`). Screenshots: `shots/issue18/`,
  `shots/issue19/`.

## Merging into the one app (phase 1c, #3)

The A.I.R. part is self-contained enough to become one more activity in `dev.awkto.sonic123`:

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
  (max API 30); no storage permission. Also `Sonic123QuickStartActivity` and the classes `Sonic123Settings`
  / `Sonic123TouchControls` (the portrait controls could become shared with the RSDK games).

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

# Sonic 1 & 2 on RSDKv4

Engine: `engines/rsdkv4` (RSDKv4 decompilation, upstream af95198). Our changes are marked `// sonic123`.
Game data is never in the repo: each game needs the `Data.rsdk` from your own copy of the 2013 mobile version
(an RSDKv4 pack, it starts with `RSDKvB`). All builds use `RETRO_DISABLE_PLUS=ON`.

Heavy builds and tests run on a build host, not a laptop. `tools/remote.sh '<cmd>'` rsyncs the repo to the host
named in `tools/.remote-host` (gitignored, `user@host`), runs the command there and pulls `shots/` back.
Game data is expected on the host (e.g. `~/game/s1/Data.rsdk`, `~/game/s2/Data.rsdk`).

## Linux

```
tools/build-linux.sh                       # build/linux/RSDKv4 (SDL2, GLEW, ogg, vorbis dev packages)
tools/run-linux.sh s1 ~/game/s1/Data.rsdk shots/linux/s1 24          # headless (Xvfb): Sega logo -> title
tools/run-linux.sh s1 ~/game/s1/Data.rsdk shots/linux/s1-ghz1 15 1 0 # dev start: category 1, scene 0 = GHZ1 / EHZ1
```

The run dir is `build/run-<name>/` (Data.rsdk symlink, settings.ini, saves). `KEYS="t:key ..."` presses keys via xdotool.

## Fast path into gameplay (#19)

- Any key, button or tap during the Sega / CW logos, the intro or the title goes straight to the main menu (it fires
  when the input is released, so the same press does not select in the menu).
- Quick start: engine arguments `s123stage=<index in the regular stage list>` and `s123player=<0 Sonic, 1 Tails,
  2 Knuckles, 3 Sonic & Tails>`. The main menu is set up first, so pause > Exit returns to it; the stage starts in
  no save mode with 3 lives, as from the player select. Web: the "Start at" selector or `?stage=GHZ1|<index>&player=tails`.
  Android: "Start at…" in each game's row. Linux: `ARGS="s123stage=3 s123player=1" tools/run-linux.sh ...`.
- The stage lists (in `web/index.html` and `Games.java`) come from `S123_DUMP_STAGES=1 build/linux/RSDKv4`.

## Web (WebAssembly)

```
tools/build-web.sh                         # dist-web/: index.html, config.js, RSDKv4.js, RSDKv4.wasm (~1.6 MB)
tools/web-test.sh s1 ~/game/s1/Data.rsdk shots/web/s1 96 '' '36:Enter,40:Enter'   # headless Chrome (puppeteer)
tools/web-test.sh s2 ~/game/s2/Data.rsdk shots/web/s2-ehz1 15 'list=1&pos=0'
```

- Needs emsdk installed and activated in `/opt/emsdk` (or `EMSDK=...`). Built and tested with emsdk 4.0.23.
- Server layout: `data/s1/Data.rsdk` and `data/s2/Data.rsdk` next to `index.html`. The base is `dataBase` in
  `config.js` (`DATA_BASE=... tools/build-web.sh` sets it, `?data=<base>` overrides it per visit). If the download
  fails the page asks for the player's own file and keeps it in IndexedDB.
- `?game=s1|s2` picks the game (the header buttons reload the page; one engine run per page). Saves (`SData.bin`)
  are copied to IndexedDB per game. `?list=1&pos=0` starts the first zone directly (testing).
- Audio: the engine opens the SDL audio subsystem on its own. On Emscripten `SDL_Init(SDL_INIT_EVERYTHING)` fails
  (no haptics) and shuts audio down again, which made the first web builds silent (#17). `REQUIRE_AUDIO=1
  tools/web-test.sh ...` fails unless a running AudioContext produces non-silent output.
- Scaling (#20): every frame the engine sets the canvas backing store to its CSS size x devicePixelRatio and fits the
  GL viewport into it (`S123_WebFitCanvas`, Drawing.cpp), so the picture fills the canvas, crisp, at any DPR, browser
  zoom or window size. Check: `WEB_TEST=web-scale-test.js [MENU=1] tools/web-test.sh s2 <Data.rsdk> <out> 0 [stage=EHZ1]`
  (DPR 1, 1.25, 1.5, 1.67, 2 and a resize during play; fails unless the picture covers the canvas, centred).
- Wide (424x240) like the PC version; keyboard and gamepads (SDL2 game controller API through the browser).
- Rendering: the engine's hardware renderer is OpenGL 1.x fixed function; on the web it runs through Emscripten's
  legacy GL emulation (`-sLEGACY_GL_EMULATION`). GL lighting is skipped on the web (it made the menu's 3D meshes
  black; with the engine's ambient light of 2.0 lit and unlit look the same). Networking (2P VS, asio) is off.

## Android

```
tools/build-apk.sh                         # dist/sonic123-<ver>-debug.apk and -release.apk (arm64-v8a + x86_64)
```

- Needs JDK 17 and the Android SDK (NDK 26.3.11579264, cmake 3.22.1, platform 34). The script fetches SDL 2.28.3
  (the version upstream's Java glue is from), libogg and libvorbis into `engines/rsdkv4/dependencies/android/`.
- App `dev.awkto.sonic123`: `LauncherActivity` (one row per game: Play, Import / Replace Data.rsdk through the
  system file picker) and `RsdkActivity` (SDL2 + `libRetroEngine.so`, landscape, process `:rsdk`, ended when the
  game quits). Each game has its own folder in app storage (`files/s1/`, `files/s2/`: Data.rsdk, settings.ini,
  saves); the engine gets it through `getBasePath()`. Touch controls are the engine's own.
- Portrait and landscape (#5): the game follows the device rotation; the launcher's Settings can lock portrait or
  landscape and set the portrait controls' size and opacity. Landscape: the game full screen with the engine's own touch
  controls. Portrait: the game in a band at the top, 400 x 240 (S1/S2 run 400 to 520 wide; 400 keeps the menus wide
  and makes the band taller than 424 would), under the camera cut-out, and the app's `TouchControlsView` below it
  (d-pad left, A and B right, pause top right; held buttons go to the engine as a bitmask). The engine hides its own pad
  in portrait and ignores touches on the picture during play (menus stay touch). Rotation only resizes the game surface;
  the engine follows it every frame (`S123Android.cpp`: engine width = 240 x the surface aspect, then the stock Android
  viewport sequence). `S123_TEST_WIDTH=320 tools/run-linux.sh ...` exercises the runtime width change on Linux.
- Release signing: `S123_KEYSTORE`, `S123_KEYSTORE_PASS` (+ `S123_KEY_ALIAS`, `S123_KEY_PASS`); otherwise the debug key.
- Emulator helpers: `tools/emu.sh tap-text '<regex>'`, `wait-text`, `tap x y`, `shot out.png`
  (`ANDROID_SERIAL`, default `emulator-5554`).

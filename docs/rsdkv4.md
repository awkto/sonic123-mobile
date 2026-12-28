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
- `s123intro=1`: the logos and the title only, ending where the main menu would open (Extras). `s123intro=2` is the
  launcher intro (Sonic 1 / Sonic 2 menus, Sonic CD): the app's overlay takes the taps, request 5 (first tap) jumps to the
  finished title, which stays up, info 7 says whether it waits (1) or still animates (0), and the app opens its menu on the
  next tap or when the title has waited about 9 s (`S123Menu.cpp`).
- Quick start: engine arguments `s123stage=<index in the regular stage list>` and `s123player=<0 Sonic, 1 Tails,
  2 Knuckles, 3 Sonic & Tails>`. The main menu is set up first, so pause > Exit returns to it; the stage starts in
  no save mode with 3 lives, as from the player select. Web: the "Start at" selector or `?stage=GHZ1|<index>&player=tails`.
  Android: "Start at…" in each game's row. Linux: `ARGS="s123stage=3 s123player=1" tools/run-linux.sh ...`.
- The stage lists (in `web/index.html` and `Games.java`) come from `S123_DUMP_STAGES=1 build/linux/RSDKv4`.

## Gameplay features (#6 fast-forward, #7 zoom out, #8 skip the act end)

All in the engine (`engines/rsdkv4/RSDKv4/S123Features.cpp`), the same on the web and Android. Settings live in
`settings.ini` `[sonic123]` (`FastForwardSpeed`, `Zoom`, `SkipActEnd`, key / pad bindings); the web page and the Android
launcher write them and can change them live.

| | Keyboard | Gamepad | Web page | Android |
|---|---|---|---|---|
| Fast-forward | hold Tab, toggle F | hold R1, toggle R3 | Fast-forward button (hold; outlined while F / R3 keep it on), Speed | `>>` button: only while held; gamepad R1 / Tab held (no toggle on Android, #34) |
| Zoom out | V (Shift+V back) | L1 | Zoom select | magnifier button |
| Skip act end | Enter (Start) or jump | Start or A/B/X | Skip select (mode) | Start / jump; Settings for the mode |

- **Fast-forward**: 2x / 3x / 4x (default 3x) whole engine steps per shown frame; only the last step is rendered. Music
  keeps its normal speed and pitch (the stream is clocked by the audio device); each sound effect starts at most once per
  shown frame. Only in a running game (not in menus or while paused).
- **Skip the act end**: the sign post spin, the capsule, the score tally and the special stage results are run by the
  game's own scripts at 32 steps per frame until the next stage loads, so score, bonuses, extra lives, continues,
  emeralds and the save are counted exactly as without the skip. The engine finds these objects by type name
  (`SignPost`, `AnimalPrison`, `ActFinish`, `SpecialFinish`); `Data.rsdk` is not modified. Modes: off, on press (Start or
  jump; while Sonic 1's sign post spins only Start, since a giant ring can still be reached), automatic. During an act end
  Start skips instead of pausing.
- **Zoom out**: zones only, 0 = default, 1 = 1.25x, 2 = 1.5x of the width and height (300 / 360 lines). The software
  screen is rendered bigger and shown in the same place; camera, object activation, layers, parallax and water follow
  the screen size. The title card, results and game over text are laid out over the taller screen, the lives counter stays
  at the bottom; touches stay in the unzoomed layout. Special stages, menus and the pause menu are not zoomed.
  A bigger view stops earlier at the level's edges, so scripts that wait for a camera position get the default view's value:
  `VerticalWrap` (`screen.cameraY`, Labyrinth 3), the bosses (`screen.yoffset`, Green Hill 3) and `SignPost` (`screen.xcenter`, at most 212).
- **Zoom out and bosses** (#116, "Allow zoom out in boss fights" off, `s123bosszoom=0`): the view goes back to the default before
  the player reaches a boss and stays there until the next stage load (defeat, capsule, results and walking back included).
  - The boss positions come from the act layout: placed objects whose type name contains `Eggman`, `Boss`, `MechaSonic` or
    `DeathEgg`. Both games have one in every boss act, and none in the other acts except Scrap Brain 2 (the Eggman scene at its end).
  - Buffer from the player: 1.5x screen width + 0x80 + 64 px, and 360 + 0x100 + 64 lines (objects that ignore the height: width only).
    It is tested before every engine step, fast-forward included. A boss that is always active (Final Zone) holds from the start.
  - Fallbacks that only set the hold: the first update of a boss object, and boss music.
  - Boss acts run the objects' start-up scripts at the default view: Star Light 3 places its boss by the screen width.
  - Test aids: `s123walk=Eggman:-1600:-60:0:12` (approach a boss), `s123walkthen=back|fight` (`fight` beats most bosses and goes to
    the capsule on foot), `s123post=1` (die at the last checkpoint first), `S123_TEST_BOSSZOOM_AT=<frame>:<0|1>`,
    `S123_DUMP_ENTITIES=1`. The log has the anchors, the hold and the first boss update with its screen size.
- Engine API for the platform layers (any thread, applied at the next frame): `S123_SetFastForwardHeld`,
  `S123_SetFastForwardToggle`, `S123_SetFastForwardSpeed`, `S123_SetSkipMode`, `S123_RequestSkip`, `S123_SetZoom`,
  `S123_CycleZoom`, `S123_GetState`. Web: `Module._s123_*`; Android: `RsdkActivity.native*`.
- Test aids (engine arguments; web `?arg=...`): `s123warp=SignPost:16:0` (put the player at an object once the title card
  is over), `s123list=3` with `s123stage=` (quick start into a special stage), `s123ff=1`, `s123skip=`, `s123zoom=`.
  `WEB_TEST=web-features-test.js FEATURE=ff|zoom|skip|actend tools/web-test.sh ...` (see the test's header).
  The zoom check reads the activation borders (`s123_info` 18 / 19 = `OBJECT_BORDER_X2` / `Y2`, must be screen + 0x80 / + 0x100)
  and compares the active objects between the unzoomed and the zoomed range (16) with all objects there (17). That needs
  objects in the band, so run it in S1 GHZ 2 or S2 CPZ 1 (`... 30 stage=GHZ2`): at the start of GHZ 1 and EHZ 1 the band is
  empty and the check is skipped (#25: it read 0 -> 0 there, the same on the #7 build; not a regression).

## Level map (#10)

A map of the act you are playing, drawn at runtime from your own `Data.rsdk` (nothing is committed or shipped except object
type names). A port of the Sonic CD app's level map (RSDKv3) to RSDKv4; the Sonic Mania app's map is the same idea (pause,
draw the act from the game data, pan / zoom). Sonic 1 and 2 have one layout per act, so the CD map's time-period switcher is gone.

| | Opens | In the map | Returns |
|---|---|---|---|
| Web | **M**, the **Map** button under the game, gamepad **Back** | drag / wheel / pinch, double click, arrows, **+** / **-**, **C** find me; gamepad stick / d-pad pan, LB / RB zoom, Y find me | **M** / **Esc** / the X, gamepad **B** / **Back** |
| Web, standalone | `map.html?game=s1\|s2` ("All level maps" link) | every act without playing, `#<stage>/<x>/<y>/<zoom>` keeps the view | |
| Android | the **map** button next to `>>` and the magnifier (portrait: control area; landscape: top of the picture), gamepad **Select** | pan, pinch, fling, double tap, the ◎ button, the ☰ menu; gamepad d-pad / stick, L1 / R1, Y | the X, **Back**, gamepad **B** / **Select** |

- **The game pauses** while the map is open: the engine loop parks at the start of its next frame (`S123_MapFrame`,
  RetroEngine.cpp), the sound pauses, and closing it resumes exactly where it was (keys pressed on the map never reach the game).
  Only in a zone (`s123_map_in_stage`): the menus, special stages and a stage load ignore the button.
- **What it shows**: the foreground layer in 256 px chunks (128x128 chunks of 16x16 tiles read from the layout, chunk table,
  tileset and palette; box-filtered mip levels when zoomed out); a still dimmed backdrop drawn by the engine's own background
  layer code; objects drawn by **their own draw scripts** (rings, item boxes with their icon, enemies, springs, ...), in groups
  that the ☰ menu toggles (rings, item boxes, enemies, springs, checkpoints, giant rings / goal, hazards, breakables with a dashed
  outline, gimmicks, invisible logic objects off); checkpoints (lamp posts / star posts), Sonic 1's giant rings, the sign post
  and the capsule are circled and labelled so they stay findable zoomed out; the water level (Labyrinth, Scrap Brain 3,
  Chemical Plant 2, Aquatic Ruin, Hidden Palace) as a blue tint; the player as the game draws him with a pulsing ring, and
  Tails when he follows Sonic. The state is live: collected rings, broken boxes and beaten enemies are gone.
- **Object groups**: `web/object-groups.json` (type names only, from `S123_MAP_TYPES=1 tests/map-selftest.sh`); the APK gets
  it as an asset at build time (`android/app/build.gradle`, `s123MapAssets`). Names not listed fall into springs / hazards /
  breakables / enemies by name, else gimmicks.
- **Engine** (`engines/rsdkv4/RSDKv4/S123Map.cpp`, C API `s123_map_*`, exported to JS and through JNI as `MapNative`): `pause`,
  `open` (JSON: stage, player, sidekick, water, layers, objects), `capture` (objects in batches of 48: each is drawn alone into
  an offscreen 512x240 screen twice, on black and on white, to recover alpha, cropped and deduplicated by FNV hash; a stamp
  that fills the whole screen is a screen effect and is dropped), `stamp`, `render` (a 256x256 texel region at mip shift 0-6),
  `backdrop`, `close`; `load` / `status` for the standalone page.
- **The map never changes the game**: everything a draw script or the background code can touch is saved before and restored
  after (entities, globals, script engine, sprite frames, palettes, line buffer, draw lists, camera, boundaries, timers, screen
  size, parallax and layer scroll), script opcodes with effects outside that state do nothing while it draws (sound, music,
  files, sprite sheets, the layout, menus, native calls; `S123_MapSkipsOpcode` in Script.cpp), the scripts get private random
  numbers and additive / subtractive ink is skipped. `tests/map-selftest.sh <s1|s2> <Data.rsdk> <out>` quick-starts every zone
  act on the Linux build and runs `s123maptest=240:exit` (open, capture every object, every mip level, backdrop, close): the
  engine state hash is the same before and after in all 19 Sonic 1 and 21 Sonic 2 acts.
- **Performance** (the game is paused while the map is open, so it cannot slow the game; the numbers are for opening and moving
  the map). Native (Linux build, 8 vCPU build host): open 2-5 ms, all objects of an act 4-59 ms (19-642 objects, 0.05-0.1 ms
  each), a 256x256 chunk 0.6 ms (full res) to 3 ms (mip levels), backdrop 0.6 ms. Web (headless Chrome with SwiftShader, no
  GPU): open 31 ms, all objects 68-110 ms in batches between frames; the game runs at 60 fps before and after the map; the map
  view draws in 0.3-1 ms of script per frame and reaches 45 fps (30 fps fully zoomed out) in software rendering at 1100x900, the
  compositing being the limit there. The dimmed backdrop is its own canvas under the view, drawn once (scaling it every frame
  halved the frame rate). Standalone act load 150-340 ms. Android: chunks render on a worker thread, an LRU of at least 120
  bitmaps; the map logs its timings and the view's frame rate to logcat (`sonic123`) when it closes. On the x86_64 emulator
  (software GPU, no real phone available): parked in 5-99 ms, open + backdrop 150-600 ms, 300-500 objects drawn in 46-510 ms
  (the map shows the level at once, sprites fill in), the view at 4-12 fps with 6-24 ms per onDraw, which is the emulator's
  software canvas; a real phone draws the same bitmaps on its GPU.
- Tests: `tests/map-selftest.sh` (native, state hash), `WEB_TEST=web-map-test.js tools/web-test.sh s1 <Data.rsdk> <out> 0
  stage=GHZ1` (overlay: M / button / gamepad Back and B, frame counter stops and resumes, game fps before / after, view fps,
  the marker follows the player, console errors), `WEB_PAGE=map.html WEB_TEST=web-map-test.js MODE=standalone tools/web-test.sh
  ...` (every act), `tests/emu-map-test.sh <apk> <s1|s2> <Data.rsdk> <out>` (emulator: portrait and landscape button, Back, gamepad).
- Known gaps: the backdrop is one still view at the player, not parallax-correct across the map; the water is a tint at the
  current level (the underwater palette is not applied to the tiles); objects whose look depends on state only their main
  script sets show what their draw script draws at their current state; Tails' tails (a separate object) are not on his
  marker; only the foreground layer (layer 0) is drawn, so a background layer used as moving terrain (Hill Top's rising ground)
  is not on the map.

## Sidekick switch (#12): play Tails, Sonic follows or stands still

With Sonic & Tails (Sonic 2's player select; Sonic 1 has it too, from its title screen cheat or quick start `player=st`) a
swap gives you Tails; Sonic becomes the CPU sidekick. Swap again for Sonic.

| | Swap | Setting "Sonic when you play Tails" |
|---|---|---|
| Web | **T**, the **Swap** button under the game (shown only with Sonic & Tails in a zone, dimmed while not possible), gamepad **Y** | select next to the button (`?sidekick=0\|1`), kept per browser |
| Android | the swap button in the controls' top row (shown only when `STATE_SWAP_AVAILABLE`), gamepad **Y** | in-game settings, preference `sidekickMode` |

- **How**: the game keeps player 1 in object slot 0 and the CPU sidekick in slot 1 (type "Player 2 Object", whose script is
  Tails' follow AI, his fly-in respawn and the delayed copy of player 1's input). A swap exchanges the two characters between
  the slots, so **the controlled character is always player 1**: the camera, rings, hits that cost rings, a death that costs a
  life, sign posts, capsules, giant rings, bosses and title cards follow it with the game's own code. Tails in slot 0 is the
  game's solo-Tails object ("Tails Object", with his flight); Sonic in slot 1 runs the sidekick script: **follows you** with
  the game's own sidekick AI (the one Tails uses), or **stands still** (no input). Either way he comes back next to you when
  Tails would (after 4 s off screen, after falling out of the level or drowning), but not by flying in: **he falls in from
  above the screen** (#31) at your x, through the level (no collisions) down to your height, then lands with the game's own
  air state and animations (the walking pose while falling, as after walking off a ledge). Only while player 1 is dying he
  keeps the sidekick's fly-in (curled up).
- **Tails carries Sonic (#32)**: the 2013 scripts have the carry (`Player_HandleFlyCarry`, `Player_State_Carried`), but only
  the sidekick Tails carries player 1. With Tails as player 1 the engine does the same with the roles swapped: while Tails
  flies (`Player_State_Fly`) and Sonic touches the game's grab box below him (in one of the states the script catches in),
  Sonic hangs on ("Hanging") and is moved along by his own movement with tile collisions, as the script moves a carried
  player 1; Tails shows his lift animations ("Fly Lift Up / Down / Tired", "Swim Lift"). With "follows you", Sonic **jumps up
  into Tails' arms** when Tails flies 40 to 112 px above him (holding jump, steering under him). He lets go when the player
  presses **down + jump** (a small jump off, as the script's), when Tails stops flying (lands, gets hurt), when he bumps into
  a wall or the ground (his position differs from the carried one) or an object takes him; then 30 frames without a catch
  (the script's `flyCarryTimer`). The swap waits while Sonic falls in, jumps up or is carried. Sonic 1 and Sonic 2 alike
  (both 2013 scripts have the carry).
- **HUD and act results (#38)**: their scripts read `stage.playerListPos` (0 for Sonic & Tails): the HUD's life icon and name
  tag (frame `playerListPos + 15`), Sonic 1's "... HAS PASSED" name (frame `playerListPos`) when they draw, Sonic 2's
  "... GOT THROUGH" when the act results' startup defines its frames at the stage load. While you play Tails, the engine
  draws the HUD and the act results with `playerListPos` = Tails (1), and runs the act results' startup once more per stage
  with that value; its frames are used while you play Tails ("TAILS GOT THROUGH", "TAILS HAS PASSED", Tails' life icon and
  name). Nothing else sees the changed value (the save game, the
  perfect bonus, physics read it outside of drawing).
- **Death**: whoever you control is player 1, so its death costs a life (as Sonic's does in the original); the sidekick's death
  just brings it back next to you (as Tails' does).
- **What stays with the player**: rings, shield, invincibility and speed shoes stay in slot 0 (the shield objects follow their
  slot), so a swap hands them to the character you take over; physics are recomputed by the game's own
  `Player_UpdatePhysicsState`. The sidekick Sonic gets no jump ability (no CPU Super Sonic, no shield moves).
- **When**: in a zone while the timer runs (not during the title card, the act end or results), the player has control, both
  characters touch the ground or fly normally (not dying, flying in, in a tube / transport, carried by Tails, transforming,
  Super), the sidekick is on screen, not in debug mode or 2P versus, not in special / bonus stages. Mid-air and under water are
  fine. A press at another time is ignored (`S123_STATE_SWAP_READY` tells a UI to dim the button).
- **Persistence**: the choice survives stage loads: after the next act, a special stage or a lost life you are Tails again as
  soon as the title card is over (the stage itself creates Sonic as player 1). Back to the menus resets it.
- **No changes to Data.rsdk**: the bytecode has no names, so `S123Sidekick.cpp` finds what it needs by where the scripts use it
  (the "Player 2 Object" startup sets the sidekick's input function and jump ability and calls `Player_UpdatePhysicsState`; the
  AI's first call reads player 1's states; the update's last call is the respawn function, ...; `S123_ScriptDecode` in
  Script.cpp). If anything is not found, the switch stays off and logs why. The engine calls one script function between two
  steps through a 4-word trampoline (`S123_CallScriptFunction`). While the sidekick script runs for Sonic, slot 0 shows the
  type "Player Object" (the script follows only that type); Tails' solo object gets the sidekick's animation file and tail
  frames, the sidekick type Sonic's animation file.
- **How #31 / #32 / #38 are found**: `Player_State_Air` is the fly-in's end state, `Player_State_Fly` the carrier state
  `Player_State_Carried` checks player 2 for, the catchable states are the ones `Player_HandleFlyCarry` (the function that sets
  player 1 to `Player_State_Carried`) checks; the animations by name ("Walking", "Jumping", "Hanging" in Sonic's animation
  file, "Flying", "Fly Lift Up", ... in Tails'); the HUD and act result types by name (`HUD`, `ActFinish`). Without them
  the carry stays off (logged in the "sidekick switch ready" line). `S123_SidekickDrawBegin` / `End` (`DrawObjectList`).
- **API**: `S123_SwapCharacter()`, `S123_SetSidekickMode(0 AI | 1 still)`; `S123_GetState()` bits 5 available, 6 ready now,
  7 swapped, 16 mode still. Web: `Module._s123_swap_character()`, `_s123_set_sidekick_mode(m)`. Android:
  `RsdkActivity.nativeSwapCharacter()`, `nativeSetSidekickMode(int)`, `nativeGetState()` with `STATE_SWAP_AVAILABLE`,
  `STATE_SWAP_READY`, `STATE_SWAPPED`. settings.ini `[sonic123]` `SidekickMode`, `KeySwap` (SDL scancode, 23 = T),
  `PadSwap` (SDL game controller button, 3 = Y).
- **Tests**: `WEB_TEST=web-sidekick-test.js SCENARIO=<basic|still|water|boss|actend|death|sidedeath|fallin|carry|hud> tools/web-test.sh ...`
  (see the test's header; test aids `s123swap=<steps>`, `s123sidekick=`, `s123rings=`, `s123warp=@x:y[:slot]`,
  `S123_DUMP_OBJECTS=1`). Verified in headless Chrome: Sonic 2 Emerald Hill 1 (keys, button, camera, AI follow, mid-air swap,
  stands still and the fly-back), Chemical Plant 2 under water, Emerald Hill 2 boss arena, the act end by Tails into Emerald
  Hill 2 with Tails again, Tails' death (life lost, restart as Tails), Sonic's fall (no life lost, he comes back); Sonic 1
  Green Hill 1 the same basics, act end and death, Marble Zone 1 stands still. No console errors. Screenshots
  `shots/issue12/`. The Android app (new controls, #24) shows the swap button in its top row while `STATE_SWAP_AVAILABLE`
  and has the setting in its in-game settings; built, not run on an emulator.
- **Special stages (#35)**: a stage load always creates Sonic as player 1, so the special stages use the normal order
  whether or not you played Tails, and the act goes on with Tails afterwards. Verified in headless Chrome
  (`SCENARIO=special`): Sonic 2 Emerald Hill 1, swap, the starpost's stars with 50 rings: the special stage has Sonic in
  front and Tails behind, exactly as without a swap, and back in Emerald Hill Tails is player 1 again; Sonic 1 Green Hill 1,
  swap, the giant ring: the special stage has Sonic alone (as always), then Green Hill 2 starts with Tails again.
  Screenshots `shots/issue35/`.
- **#31 / #32 / #38 verified** in headless Chrome (`SCENARIO=fallin|carry|hud`, Sonic 2 Emerald Hill 1 and Sonic 1 Green Hill 1;
  Sonic 1's fall-in in Star Light 1, since in Green Hill 1 Tails stops at a wall next to badniks that can hit Sonic as he lands):
  Sonic falls in from above the screen in the walking pose, lands next to Tails and stands still again; the AI Sonic jumps
  into flying Tails' arms, is carried (Sonic hangs 31 px below, hanging / lift animations), down + jump lets him go, caught
  again he lets go when Tails lands; the HUD shows Tails' icon and name, the act results "TAILS GOT THROUGH" (Sonic 2) and
  "TAILS HAS PASSED" (Sonic 1), the next act Tails' HUD again, after a swap back Sonic's. No console errors. Screenshots
  `shots/issue31/`, `shots/issue32/`, `shots/issue38/`. The earlier scenarios (basic, still, sidedeath, death, actend) pass as
  before in both games (Sonic 1 basic with `s123rings=` against a Motobug).
- **Known gaps**: the swap moves the camera to the other character at its normal follow speed (16 px per frame), not a cut.
  The carry is engine code mirroring the script's rules, not the script itself (the scripts hard-code player 1 as the one
  carried).

## Web (WebAssembly)

- **Options (#121):** the page has the app's gameplay options: next to speed, zoom, act end skip and sidekick these are "Allow zoom out in
  boss fights" (off by default, as in the app), spin dash (Sonic 1), sidekick flight assist (Sonic 2), flight cancel, music / SFX / jump
  volume. They are kept in `localStorage` (`s123.<name>`, both games share them), `?<name>=` sets one for a visit (`bosszoom`, `spindash`, `flightassist`,
  `flightcancel`, `musicvol`, `sfxvol`, `jumpvol`); the engine gets them as start arguments and live through `Module._s123_set_*`. The volumes and
  the spin dash follow the game's own options menu until they are changed on the page. A boss act that holds the view dims the zoom select.
  Test: `WEB_TEST=web-options-test.js tools/web-test.sh s1 Data.rsdk out 0 "stage=GHZ3"`.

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
- Black stage after the menus (#27): `useHighResAssets` (set by the canvas fit above for a canvas over 480 lines) also turns
  on the engine's high-res filter pass when a game loop starts (`mixFiltersOnJekyll`), but its buffer is made only by
  `SetupViewport`, which on the web runs once at 480 lines. New game through the original menus then drew the stages through
  no buffer: black, sound running, the pause menu showed them again. The pass now runs only when its buffer exists
  (Renderer.cpp); the quick start was never affected. Test: `WEB_TEST=web-newgame-test.js tools/web-test.sh <s1|s2>
  <Data.rsdk> <out>` (Enter through title, menu, save select and player select into the first act; fails on a black
  picture, also after pause and continue). Screenshots `shots/issue27/`.
- Wide (424x240) like the PC version; keyboard and gamepads (SDL2 game controller API through the browser).
- Rendering: the engine's hardware renderer is OpenGL 1.x fixed function; on the web it runs through Emscripten's
  legacy GL emulation (`-sLEGACY_GL_EMULATION`). GL lighting is skipped on the web (it made the menu's 3D meshes
  black; with the engine's ambient light of 2.0 lit and unlit look the same). Networking (2P VS, asio) is off.

## Android

Since the one-app merge (#3, #9) the APK is "Sonic Classics" with its own menu and both engines; see docs/android.md for the
build, the processes, the menu and the save slots. The notes below are about RsdkActivity.

```
tools/build-apk.sh                         # dist/sonic123-<ver>-debug.apk and -release.apk (arm64-v8a + x86_64)
```

- Needs JDK 17 and the Android SDK (NDK 26.3.11579264, cmake 3.22.1, platform 34). The script fetches SDL 2.28.3
  (the version upstream's Java glue is from), libogg and libvorbis into `engines/rsdkv4/dependencies/android/`.
- App `dev.awkto.sonic123`: `LauncherActivity` (one row per game: Play, Import / Replace Data.rsdk through the
  system file picker) and `RsdkActivity` (SDL2 + `libRetroEngine.so`, landscape, process `:rsdk`, ended when the
  game quits). Each game has its own folder in app storage (`files/s1/`, `files/s2/`: Data.rsdk, settings.ini,
  saves); the engine gets it through `getBasePath()`.
- Portrait and landscape (#5, #23, #24): the game follows the device rotation; the in-game settings (gear) or the
  launcher's Settings can lock portrait or landscape. Portrait: the game in a 4:3 band at the top (320 x 240, the
  Mega Drive's width; zoom out keeps the shape: 400 x 300, 480 x 360), under the camera cut-out, the control panel
  below it. Landscape: the game full screen (240 lines x the screen's aspect, e.g. 532 x 240 on 20:9) with the same
  controls as an overlay; touches that hit no control fall through to the game (menus). The engine hides its own pad
  and ignores touches on the picture during play (`nativeSetPortrait(1)`, both orientations). Rotation only resizes the
  game surface; the engine follows it every frame (`S123Android.cpp`: engine width = 240 x the surface aspect, then the
  stock Android viewport sequence). `S123_TEST_WIDTH=320 tools/run-linux.sh ...` exercises the runtime width change on Linux.
- Controls (#24): the shared `GamePadView` (`android/common`, also used by the Sonic 3 A.I.R. app, in the look of our
  Sonic CD and Sonic Mania apps): an 8-way d-pad in a round well and one big JUMP button (every face button jumps in
  S1/S2; B is back in menus); an optional second jump button (B, setting, off by default). A utility row: the settings
  gear, the level map (#10, `MapOverlayView`; a gamepad's Select opens it too), zoom out (dots show the level), a
  reserved slot for the character swap (#12), START, and fast-forward (fast only while held, #34; before 1.0.0-beta6 a long
  press or a double tap kept it on). A SKIP pill appears while the act end can be skipped
  (`S123_STATE_SKIPPABLE`, `nativeRequestSkip`). Held buttons go to the engine as a bitmask (`nativeSetTouchPad`).
  Haptic tick on every press.
- In-game settings (#24): the gear opens `SettingsPanel` over the paused game (`pauseNativeThread`): fast-forward speed,
  zoom, skip the act end, orientation, the controls' size, landscape opacity, second jump button and vibration, and
  "Quit to the game list".
  Back or "Back to game" closes it. The launcher's Settings hold the same values (`Prefs`, shared by both games).
- Release signing: `S123_KEYSTORE`, `S123_KEYSTORE_PASS` (+ `S123_KEY_ALIAS`, `S123_KEY_PASS`); otherwise the debug key.
- Emulator helpers: `tools/emu.sh tap-text '<regex>'`, `wait-text`, `tap x y`, `shot out.png`
  (`ANDROID_SERIAL`, default `emulator-5554`).

## Per-slot options and volumes (wave 2: #46, #47, #60)

Jump volume, music / sound effect volume and "no flight assist" (the CPU Tails never flies) arrive as engine arguments and live setters; names, values and defaults
are in [engine-options.md](engine-options.md). Linux checks used `SDL_AUDIODRIVER=disk` (RMS of the jump sound at 100 / 50 / 20 %) and `S123_TRACE_FLIGHT=1`.

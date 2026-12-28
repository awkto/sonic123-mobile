# Per-slot options and volumes of the engines (wave 2)

For the app's per-slot Options page. Every value below reaches the engine as a launch argument (so a new run starts with the
slot's values) and, where it says so, can also be changed while the game runs. All of them default to "off / as the game is",
so a run without them behaves as before.

| Engine | Option | Launch argument | Values | Default | Live change (any thread) | Saved by the engine |
|---|---|---|---|---|---|---|
| RSDKv4 (Sonic 1 / 2) | music volume (#60) | `s123musicvol=N` | 0-100 | engine setting (100) | `RsdkActivity.nativeSetMusicVolume(int)`; web `Module._s123_set_music_volume(n)` / `_s123_music_volume()` | `settings.ini` `[Audio]` `BGMVolume`, written at once on a live change |
| RSDKv4 (Sonic 1 / 2) | sound effect volume (#60) | `s123sfxvol=N` | 0-100 | engine setting (100) | `RsdkActivity.nativeSetSfxVolume(int)`; web `Module._s123_set_sfx_volume(n)` / `_s123_sfx_volume()` | `settings.ini` `[Audio]` `SFXVolume`, at once |
| RSDKv4 (Sonic 1 / 2) | jump volume (#46) | `s123jumpvol=N` | 0-100, percent of the sound effect volume (the app's 100 / 50 / 20) | 100 | `RsdkActivity.nativeSetJumpVolume(int)` (next jump); web `Module._s123_set_jump_volume(n)` / `_s123_jump_volume()` | `settings.ini` `[sonic123]` `JumpVolume` (written with the other settings) |
| RSDKv4 (Sonic 1 / 2) | no flight assist (#47) | `s123noflightassist=1` | 0 / 1 | 0 | `RsdkActivity.nativeSetNoFlightAssist(int)`; web `Module._s123_set_no_flight_assist(n)` / `_s123_no_flight_assist()` | no (per slot, the app sends it) |
| A.I.R. (S3 / S&K / S3&K) | music volume (#60) | `-s123musicvol=N` | 0-100 | A.I.R.'s option (80) | `Sonic123Native.setMusicVolume(int)`; web `Module._sonic123_setMusicVolume(n)` / `_sonic123_getMusicVolume()` | `settings.json` `Audio.MusicVolume` (live calls are saved, the argument is this run only) |
| A.I.R. (S3 / S&K / S3&K) | sound effect volume (#60) | `-s123sfxvol=N` | 0-100 | A.I.R.'s option (80) | `Sonic123Native.setSoundVolume(int)`; web `_sonic123_setSoundVolume(n)` / `_sonic123_getSoundVolume()` | `settings.json` `Audio.SoundVolume` |
| A.I.R. (S3 / S&K / S3&K) | jump volume (#48) | `-s123jumpvol=N` | 0-100 | 100 | `Sonic123Native.setJumpVolume(int)` (next jump); web `_sonic123_setJumpVolume(n)` / `_sonic123_getJumpVolume()` | `settings.json` `Sonic123.JumpVolume` (live calls saved, the argument this run only) |
| A.I.R. (S3 / S&K / S3&K) | no flight assist (#49) | `-s123opt=noflightassist` (a list: `-s123opt=a:b`, names joined by `:`; unknown names are ignored) | the name | not set | restart the run | no |
| A.I.R. (S3 / S&K / S3&K) | flight cancel (#87) | `-s123opt=flightcancel` (joined with other names by `:`) | the name | the app sends it unless the slot turned it off (an unset slot = on, as A.I.R. always had it) | `Sonic123Native.setFlightCancel(boolean)`, live; web `_sonic123_setFlightCancel(n)` / `_sonic123_getOptions()` (bit 0 no flight assist, bit 1 flight cancel) | no (per slot, the app sends it) |
| A.I.R. (S3 / S&K / S3&K) | pocket for a second shield | `-s123pocket=N` | 0 off, 1 kept through the acts of a zone, 2 kept in the next zones too | 0 | `Sonic123Native.setPocket(int)` / `getPocket()`; web `_sonic123_setPocket(n)` / `_sonic123_getPocket()`; see "Pocket for a second shield" | no (the app sends it) |
| Sonic Mania | flight cancel (#87) | setup word bit 22 (`SAVEGAME_OPT_FLIGHTCANCEL`), sent by the app's direct start | 0 / 1 | 0 | `ManiaActivity.nativeSetFlightCancel(boolean)`, live (`GetVideoSetting(0x5C07)`); web `_web_set_flight_cancel(n)` | no (per slot, the app sends it) |
| RSDKv4 (Sonic 1 / 2) | flight cancel (#87) | `s123flightcancel=1` | 0 / 1 | 0 | `RsdkActivity.nativeSetFlightCancel(int)`, live; web `Module._s123_set_flight_cancel(n)` / `_s123_flight_cancel()` | no (per slot, the app sends it) |
| Sonic CD (TimeFlash) | flight cancel (#87) | `cdset:FlightCancel=true\|false` (settings.ini `[TimeFlash] FlightCancel`, env `RSDK_TF_FLIGHTCANCEL`; patch 0005) | true / false | false | `CdActivity.nativeSetFlightCancel(int)`, live (script global `TimeFlash.FlightCancel`) | no (per slot, the app sends it) |

## Emeralds and live switches for the redesigned menus (#66, #67)

| Engine | Call | Meaning |
|---|---|---|
| RSDKv4 (Sonic 1 / 2) | `RsdkActivity.nativeGetEmeralds()`; web `Module._s123_emeralds()` | live emerald bitmask (bit i = emerald i), the script global `specialStage.emeralds` |
| RSDKv4 (Sonic 1) | `s123spindash=0\|1`; `RsdkActivity.nativeSetSpindash(boolean)`; web `Module._s123_set_spindash(n)` | the 2013 game's own spin dash option (save RAM value 35, `spindashEnabled`); kept at the wanted value for the run and saved. Ignored in Sonic 2 |
| RSDKv4 | `RsdkActivity.nativeSetNoFlightAssist(int)` | works live, in the middle of an act |
| A.I.R. | `Sonic123Native.getEmeralds()`; web `Module._sonic123_getEmeralds()` | bits 0-6 Chaos Emeralds, bits 8-14 Super Emeralds (the game's emerald table) |
| A.I.R. | `Sonic123Native.setNoFlightAssist(boolean)`; web `Module._sonic123_setNoFlightAssist(n)` | the same option as `-s123opt=noflightassist`, switchable live; the fly-in stays |

Test aids (RSDKv4): `S123_TRACE_STATE=1` prints emeralds, the spin dash flag and player 1's position / speed every 6 steps; web `Module._s123_info(45)` is the CPU Tails' jump ability (1 none, 2 his flight), `_s123_info(46)` the spin dash flag. Switching "no flight assist" off live puts his own ability back (not while Sonic is the sidekick after a swap).

Music, SFX and jump volume combine: the jump sound is played at SFX volume x jump volume. A.I.R.'s own Options menu changes the same
music / sound settings (and is not shown when the app's menu runs it). With the arguments, a run starts at the slot's / app's values
without touching the stored defaults in A.I.R. (RSDKv4 writes the volumes back with its other settings, as all of its settings are).

How to send them:

- RSDKv4 on Android: add `s123jumpvol=50` / `s123noflightassist=1` / `s123musicvol=70` / `s123sfxvol=70` to the same engine argument string as `s123slot=` (`GameMenuHost.EXTRA_ARGS`).
  Linux: `ARGS="s123jumpvol=50 s123noflightassist=1" tools/run-linux.sh ...`. Web: `?arg=s123jumpvol=50` as the other test aids.
- A.I.R. on Android: in the argument list the app already builds (`--esa s123menuArgs`, e.g. `-s123game=s3k,-s123slot=2,-s123chars=2,-s123jumpvol=20,-s123opt=noflightassist`).
  Linux: `AIR_ARGS="-s123game=s3k -s123slot=-1 -s123chars=2 -s123jumpvol=20 -s123opt=noflightassist" tools/air/linux-session.sh start`.
  Web (test aid): `?args=-s123game=s3k,-s123slot=0,-s123chars=2,-s123jumpvol=20,-s123opt=noflightassist` (the `?args=` list is comma
  separated, so the option list inside uses `:`).
- Both jump volumes only scale the sound called "jump" (Sonic 1 / 2: the sound effect `Jump`, `Global/Jump.wav`; A.I.R.: sound id
  0x62, `SFX_JUMP`). Other sounds, and the music, are not touched. In A.I.R. the few game objects that reuse the jump sound
  (spiral runs, barrels, some gimmicks) get quieter too.
- "No flight assist" is only about the CPU Tails (the side character) during normal play: he does not fly and cannot carry or lift the lead
  (A.I.R.: the "Tails Assist" flight is not offered either). When he was left behind and respawns, the game's own fly-in is unchanged: he
  flies back in as usual. Tails as the character you control (Tails alone, or Tails after the sidekick switch) flies as usual. Scripted flights of the story
  stay (A.I.R.: the intro / Sonic-and-Tails carry cutscenes, Marble Garden 2 boss).

## RSDKv4: how the assist is dropped (spike #47: feasible)

The scripts are bytecode, so the hook is engine-side and reuses what the sidekick switch (`S123Sidekick.cpp`) finds in the bytecode:
the CPU Tails (object slot 1) flies in play because of his jump ability, the script function in entity value 32
(`Player2_Action_DblJumpTailsAI`, `ids.fnTailsAIJump`). With `s123noflightassist` set, every step that function is replaced by the do-nothing
function the switch already uses for Sonic as sidekick (`Player2_Input_None`), so he never enters the flight state in play and cannot carry.
His respawn is a state of its own (the fly-in state, `ids.stFlyIn`) and is not touched: he flies back in as without the option. Tails as
player 1 has a different ability and is not touched. Test aid: `S123_TRACE_FLIGHT=1` prints player 1's flight / jump ability and the
sidekick's fly-in / flight bits on every change.

## A.I.R.: the option list

`-s123opt=` fills a bit set in `sonic123/MenuBridge.cpp` (`OPTION_NAMES`); the scripts read it with `Sonic123Menu.getOption(id)`
(`Sonic123Menu.optionOn(SONIC123_OPTION_NOFLIGHTASSIST)` in `scripts/sonic123/menu.lemon`). New names are added at the end of that table
and as a constant in the lemon file. `noflightassist`: `onCharacterPressedJumpInMidAir` (`character.lemon`) does not offer the Tails Assist flight, so the CPU Tails does not fly or carry in play.
His respawn fly-in (`tails_ai.lemon`) and Tails as the lead are not touched.

## Flight cancel (#87)

Down + Jump while a Tails you control flies drops him out of flight into the normal jump fall; he cannot start another flight until he
lands (A.I.R.: `char.jumping = 0`; Mania: `jumpAbilityState` stays 0). Down + Jump in the air does not start a flight while the option is on.
Per slot, Options > Flight cancel: ON by default on the A.I.R. cards and launchers (S3, S&K, S3&K, also the standalones; a slot with no stored value counts as on, so players keep what they had), OFF by default in Mania, Sonic 1, Sonic 2 and Sonic CD (the originals have no flight cancel, so off is the game as it was). All five games where Tails can fly have it.
- A.I.R. has its own "Tails Flight Cancel" setting (Down + Jump, script `UpdateTailsFlight_innerA`), and its default is ON (a setting's default is the
  low byte of its id). In the app the slot's option decides (`Sonic123Menu.flightCancelOn`), so off really is off (and, being on by default, nothing changes for existing slots). The A.I.R. setting row is
  not consulted: every build of the game (web too) has the app flag `GAMEAPP`, so the web page sends its own option (corner menu, on by default).
- Mania: `Player_State_TailsFlight` in the engine, only for a Tails that is not the AI sidekick.

### RSDKv4 (Sonic 1 / 2) and Sonic CD

Tails can fly in all three (Sonic 1: the 2013 remaster with Tails playable; Sonic 2; Sonic CD once Tails is unlocked).
- RSDKv4 (`S123Sidekick.cpp`, `FlightCancelPre/Post`): the scripts are bytecode, so the hook is engine-side. After player 1's update, when he is Tails
  (`TailsObject`) in the flight state with Down held and Jump pressed, his state becomes the air state with his own jump animation, and his jump
  ability (entity value 32) becomes the do-nothing function until he is on the ground; Down held in the air also keeps the ability off before his update, so
  Down + Jump does not start a flight. The ability is put back on landing and when the option is turned off. Test aid: `S123_TRACE_FLIGHT=1` prints "flight cancel".
- Sonic CD: `engines/timeflash-patches/0005-flight-cancel.patch` (the pattern of 0003 / 0004): the global `TimeFlash.FlightCancel`, set from settings.ini, the env
  var or `nativeSetFlightCancel`, is read by `Player_State_Fly` (Down + Jump: back to `Player_State_Air`, jumping animation, flight sound stopped) and
  `Player_Action_DblJumpTails` (no flight with Down held, nor after a cancel: `TimeFlash.FlightCancelled`, cleared by `Player_State_Ground`).

## Pocket for a second shield (A.I.R.)

The same feature as in Sonic Mania, off by default. Player 1 has a shield and gets another one: the old one goes into the empty pocket. With a
shield in the pocket already, the new one only replaces the worn one. The pocket button swaps the two, or takes the pocketed one out if none is worn.
A hit takes only the worn shield. The rules are in `scripts/sonic123/pocket.lemon`, the hooks in `sonic123/Features.*`.

| C, web (`Module._...`) | Java (`Sonic123Native`) | Meaning |
|---|---|---|
| `void sonic123_setPocket(int mode)` | `setPocket(int)` | 0 off, 1 kept through the acts of a zone, 2 kept in the next zones too; live. Another value counts as 0 |
| `int sonic123_getPocket()` | `getPocket()` | the mode |
| `int sonic123_pocketHeld()` | `pocketHeld()` | the shield in the pocket: 0 none, 1 blue, 2 bubble, 3 fire, 4 lightning (as in Mania); 0 while the mode is off |
| `void sonic123_usePocket()` | `usePocket()` | the pocket button, once per press; call it on the press, it is needed in the middle of a jump |

Desktop and web keys: `C`, or a gamepad's right stick button (`E` and the right bumper, Mania's, are L and fast-forward here).

- An empty pocket ignores the button. It is refused, with the game's error sound, for fire and lightning under water, and while player 1 is Super or
  Hyper, hurt, dying, or without control (cutscenes, act results, inside a tube or cannon). A press during a pause or a loading screen is dropped.
- The bubble shield taken out under water resets the drowning countdown and its music, as one from a monitor does. One taken out after another
  shield's move in the same jump does not bounce on landing.
- The pocket survives deaths, restarts, act changes, bonus and special stages and the continue screen. A menu (data select, title, A.I.R.'s main menu) and
  every start from the app empty it. It is never saved, and it is off in Time Attack, Competition Mode and the Blue Sphere game.
- Zones for mode 1: Lava Reef's boss act belongs to Lava Reef, the final boss of Death Egg to Death Egg. Hidden Palace, Sky Sanctuary and The Doomsday Zone are
  zones of their own. Bonus stages and the emerald cave behind a giant ring do not count.
- Turning the mode off hides the pocket and what is in it; turned on again in the same zone, it is back.
- In mode 2 only the pocket goes to the next zone. The worn shield is lost there as always, unless A.I.R.'s own "maintain shields" setting is on.
- The HUD shows the pocketed shield under the ring count, with the game's monitor icon.

## Sonic CD on the web

`tools/build-web-cd.sh` builds TimeFlash's web page from the pinned submodule with all of `engines/timeflash-patches/` (boss zoom and flight
cancel exist only there). `0009-web-options.patch` adds the page's controls and `tf_web_*` exports in `TimeFlash.cpp` (Emscripten only):

| Setting | Default | localStorage, URL | To the engine |
|---|---|---|---|
| Allow zoom out in boss fights | off | `tfBossZoom`, `?bosszoom=1` | `tf_web_set_boss_zoom`, before the engine starts and live |
| Flight cancel | off | `tfFlightCancel`, `?flightcancel=1` | settings.ini `FlightCancel`, live `tf_web_set_flight_cancel` |
| Music volume, SFX volume | 100% | `tfMusicVolume`, `tfSfxVolume` | settings.ini `BGMVolume` / `SFXVolume`, live `tf_web_set_music_volume` / `_sfx_volume` |
| Skip end of act: Off, On press, Automatic | On press | `tfSkipEnd` 0 / 1 / 2, `?skipend=` | `SkipActEnd`; Automatic polls `tf_web_skip_kind` and calls `tf_web_skip` |
| Boss acts (act 3) | on | `tfNoBoss` (1 = off), `?noboss=1` | `NoBoss`, live for a game without a save slot |

The Zoom button hides while a boss holds the view (`tf_web_boss_zoom_held`). `tf_web_get(n)` reads a setting back for tests. There is no sidekick
flight assist switch: Sonic CD has no sidekick (the app leaves it out too). Tails is playable in the original menus once the game is finished.

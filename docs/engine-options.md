# Per-slot options and volumes of the engines (wave 2)

For the app's per-slot Options page. Every value below reaches the engine as a launch argument (so a new run starts with the
slot's values) and, where it says so, can also be changed while the game runs. All of them default to "off / as the game is",
so a run without them behaves as before.

| Engine | Option | Launch argument | Values | Default | Live change (any thread) | Saved by the engine |
|---|---|---|---|---|---|---|
| RSDKv4 (Sonic 1 / 2) | music volume (#60) | `s123musicvol=N` | 0-100 | engine setting (100) | `RsdkActivity.nativeSetMusicVolume(int)`; web `Module._s123_set_music_volume(n)` / `_s123_music_volume()` | `settings.ini` `[Audio]` `BGMVolume`, written at once on a live change |
| RSDKv4 (Sonic 1 / 2) | sound effect volume (#60) | `s123sfxvol=N` | 0-100 | engine setting (100) | `RsdkActivity.nativeSetSfxVolume(int)`; web `Module._s123_set_sfx_volume(n)` / `_s123_sfx_volume()` | `settings.ini` `[Audio]` `SFXVolume`, at once |
| RSDKv4 (Sonic 1 / 2) | jump volume (#46) | `s123jumpvol=N` | 0-100, percent of the sound effect volume (the app's 100 / 50 / 20) | 100 | `RsdkActivity.nativeSetJumpVolume(int)` (next jump); web `Module._s123_set_jump_volume(n)` / `_s123_jump_volume()` | `settings.ini` `[sonic123]` `JumpVolume` (written with the other settings) |
| RSDKv4 (Sonic 1 / 2) | no flight assist (#47) | `s123noflightassist=1` | 0 / 1 | 0 | `RsdkActivity.nativeSetNoFlightAssist(int)`; web `Module._s123_set_no_flight_assist(n)` | no (per slot, the app sends it) |
| A.I.R. (S3 / S&K / S3&K) | music volume (#60) | `-s123musicvol=N` | 0-100 | A.I.R.'s option (80) | `Sonic123Native.setMusicVolume(int)`; web `Module._sonic123_setMusicVolume(n)` / `_sonic123_getMusicVolume()` | `settings.json` `Audio.MusicVolume` (live calls are saved, the argument is this run only) |
| A.I.R. (S3 / S&K / S3&K) | sound effect volume (#60) | `-s123sfxvol=N` | 0-100 | A.I.R.'s option (80) | `Sonic123Native.setSoundVolume(int)`; web `_sonic123_setSoundVolume(n)` / `_sonic123_getSoundVolume()` | `settings.json` `Audio.SoundVolume` |
| A.I.R. (S3 / S&K / S3&K) | jump volume (#48) | `-s123jumpvol=N` | 0-100 | 100 | `Sonic123Native.setJumpVolume(int)` (next jump); web `_sonic123_setJumpVolume(n)` / `_sonic123_getJumpVolume()` | `settings.json` `Sonic123.JumpVolume` (live calls saved, the argument this run only) |
| A.I.R. (S3 / S&K / S3&K) | no flight assist (#49) | `-s123opt=noflightassist` (a list: `-s123opt=a:b`, names joined by `:`; unknown names are ignored) | the name | not set | restart the run | no |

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
- "No flight assist" is only about the CPU Tails (the side character): he does not fly, so he cannot carry or lift the lead, and when
  he respawns after being left behind there is no fly-in: he reappears at the lead and drops. Tails as the character you control
  (Tails alone, or Tails after the sidekick switch) flies as usual. Scripted flights of the story stay (A.I.R.: the intro / Sonic-and-Tails
  carry cutscenes, Marble Garden 2 boss; Sonic 1 / 2: whatever their scripts do on their own). A.I.R.'s "Tails Assist" setting is switched off by the option.

## RSDKv4: how the assist is dropped (spike #47: feasible, easier than flight off for the lead)

The scripts are bytecode, so the hook is engine-side and reuses what the sidekick switch (`S123Sidekick.cpp`) finds in the bytecode:
the CPU Tails (object slot 1) flies because of his jump ability, the script function in entity value 32 (`Player2_Action_DblJumpTailsAI`,
`ids.fnTailsAIJump`). With `s123noflightassist` set, every step that function is replaced by the do-nothing function the switch already uses
for Sonic as sidekick (`Player2_Input_None`), so he never enters the flight state and cannot carry. His respawn (the script's fly-in
state, `ids.stFlyIn`) is cut short: he is put at player 1 and given the game's own air state, input stays the follow AI. Tails as player 1
has a different ability and is not touched. After the sidekick switch the same applies to Sonic-as-sidekick (he already has no ability).
Verified on the Linux build in Sonic 2 (see the report in the PR): control run, the CPU Tails drops out of the level and flies in; with the option he
never enters the fly-in or flight state. Test aid: `S123_TRACE_FLIGHT=1` prints player 1's flight / jump ability and the sidekick's fly-in / flight
bits on every change.

## A.I.R.: the option list

`-s123opt=` fills a bit set in `sonic123/MenuBridge.cpp` (`OPTION_NAMES`); the scripts read it with `Sonic123Menu.getOption(id)`
(`Sonic123Menu.optionOn(SONIC123_OPTION_NOFLIGHTASSIST)` in `scripts/sonic123/menu.lemon`). New names are added at the end of that table
and as a constant in the lemon file. `noflightassist`: `fn013bf8` (the CPU Tails' fly-in after a respawn, `tails_ai.lemon`) ends at once with Tails
at player 1; `onCharacterPressedJumpInMidAir` (`character.lemon`) does not offer the Tails Assist flight. Tails as the lead is not touched.

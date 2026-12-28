# Desktop app

One window for all five games on Linux and Windows: an Electron shell with the widescreen menus, and the engines' WebAssembly builds running
inside it. The pause menu is drawn over the running game; nothing opens a second window. No game data or art is in the repository: both come
from the player's own files.

The same `app/` folder also runs from any web server, which is how it is tested.

## Layout

| Path | What |
|---|---|
| `main/` | Electron main process: window, `app://` protocol, files on disk, game data folder |
| `app/` | the page: `index.html`, `shell.js` (screens), `host.js` (files, data, window), `input.js` (keys and gamepads), `app.css` |
| `app/games/<id>.js` | one adapter per game: `s1`, `s2`, `cd`, `s3k`, `mania` (s1 and s2 may share a file) |
| `app/engine/<id>/embed.html` | the engine's page, loaded in an iframe; engine build output sits next to it (not in the repository) |
| `art/` | tool that cuts the menu art out of the player's game data into `art/<id>/` (output not in the repository) |

## Contract

Classic scripts, no framework, no build step. Same origin everywhere, so the shell may reach into the iframe.

### Host (`window.Host`, host.js)
- `await Host.read(game, name)` -> `Uint8Array` or `null`; `await Host.write(game, name, bytes)`; `await Host.remove(game, name)`; `await Host.list(game)`.
  Save files and settings, by the engine's own file names. Electron: real files in `<userData>/saves/<game>/`, written to a temporary file and renamed. Browser: IndexedDB.
- `Host.dataUrl(game)` -> URL of the player's game data file; `await Host.hasData(game)`.
  Optional second argument, a further file in the same folder: `await Host.hasData('s3k', 'audioremaster.bin')`, `Host.dataUrl('s3k', 'audioremaster.bin')` (A.I.R.'s remastered soundtrack, never bundled).
- `Host.setFullscreen(on)`, `Host.isFullscreen()`, `Host.quit()`.

### Game adapter (`Desktop.games[id]`)
- `slots: 8`.
- `await listSaves()` -> 8 entries, `null` when empty, else `{zone, act, period, char, buddy, lives, emeralds, superEmeralds, score, done, mode, cart}` (what the game has; ids as in the shell's zone and character tables).
- `await deleteSave(slot)`.
- `start(iframe, what, options, hooks)` -> `Promise<Run>`. `what` is one of `{continue: slot}`, `{newGame: slot, char, buddy, cart, mode}`, `{level: {zone, act, period}, char, buddy}` (never touches a save).
  `hooks`: `progress(0..1, text)`, `ended(reason)` (the game went back to its own title / menu), `failed(message)`.

### Run
- `buttons(mask)`: held buttons, called every frame it changes. Bits: UP 1, DOWN 2, LEFT 4, RIGHT 8, A 16, B 32, START 64, SUPER 128.
- `pause(on)`: freeze the game and its sound. The game's own pause menu never shows.
- `set(name, value)`: live option change, returns false when it needs a restart. Names: `music`, `sfx`, `jump` (0-100), `zoom` (0-2), `bossZoom`, `flightCancel`, `flightAssist`, `spindash` (0/1), `ffSpeed` (2-4), `skip` (0 off, 1 on press, 2 auto), `sidekick` (0 AI, 1 stands still), `shape` (`4:3`, `16:9`, `fill`), and the game's own ones.
- `action(name, on)`: `ff` (held), `swap`, `skip`, `map`, `past`, `present`, `future`.
- `state()` -> `{inLevel, zone, act, period, char, lives, rings, emeralds, canSwap, canSkip, canSuper, zoomHeld, saving}`.
- `restartLevel()` where the game can. `await stop()`: write the save, resolve when it is on the host, then the shell removes the iframe.
- `canvas`: the engine's canvas (screenshots, scaling filter).

### Values the shell passes (all lanes)
- `start(..., options, ...)`: an object with every live option name of `set()` plus the game's own: `{music, sfx, jump, zoom, bossZoom, ffSpeed, skip, sidekick, shape, flightCancel, flightAssist, ...}`.
  The shell always sends all of them; per-slot rows (flight cancel, flight assist, spindash, no boss) come from the slot's own settings.
- Game's own options. s1: `spindash` 0/1. cd: `soundtrack` `jp|us`, `jumpSound` `cd|classic|hybrid`, `spinStyle` `modern|classic`, `camera` `classic|mania`,
  `transitionSpeed` `normal|slow|slower`, `transitions` array of `tiles anchored sweep wind rip warpstrip radial dither blinds instant`, `noBoss` 0/1.
  s3k: `soundtrack` `original|remastered`, `dropDash` 0/1, `peelOut` 0/1, `skipCutscenes` 0-2, `layouts` `s3|s3k|air`, `pocket` as in mania. mania: `looseCamera` 0/1, `pocket` 0-2 (off, same zone, all zones; the action `pocket` swaps the shields), `plus` 0/1.
- `what`: slot is 0-7, or -1 for "No save". Ids: s1 zones `ghz mz syz lz slz sbz fz ss`; s2 `ehz cpz arz cnz htz mcz ooz mpz scz wfz dez ss`; cd `pp cc tt qq ww ss mm`,
  period `past present good bad`; s3k `aiz hcz mgz cnz icz lbz mhz fbz soz lrz hpz ssz dez ddz`; mania `0`-`12`; act from 1.
  Characters: s1/s2 `sonic tails knuckles` with buddy `none|tails`; cd `sonic tails`; s3k `sonic_tails sonic tails knuckles knuckles_tails`; mania `3 0 1 2 4 5` (Sonic & Tails, Sonic, Tails, Knuckles, Mighty, Ray).
  `cart` (s3k): `s3 sk s3k`. `mode`: cd `rings free modern classic original future past present badfuture`; mania `mania encore`. `listSaves` uses the same ids.
- `{original: true}` as `what`: the game's own title and menus; Start is then bit 64.
- Data files: `Host.dataUrl(id)`: `Data.rsdk` for s1, s2, cd, mania; `Sonic_Knuckles_wSonic3.bin` for s3k. Await `Host.hasData(id)` before `dataUrl` (in a browser the file may come from IndexedDB).
- Level map: `run.action('map', true)` returns true when it opened a map inside the iframe; `run.state().mapOpen` is true until the player closes it. While it is open the shell
  gives the iframe keyboard focus and mouse; the game stays frozen, and the shell goes back to where it was. An adapter with a map sets `hasMap: true`.
- Optional: `run.set('filter', 'sharp'|'smooth'|'crt')`: return true when the engine does it itself, else the shell uses CSS on `run.canvas`.
- Optional: `soundTest: {count, play(i) -> name, stop()}` for the Options page; without it the row is hidden.
- `hidden: ['optionName', ...]`: options the engine cannot do; the shell leaves their rows out. `later: [...]`: options that count from the next start only, not offered
  while playing. `noKeys: ['swap', 'super', ...]`: actions the game does not have, not in Controls (`map` goes by `hasMap`). `maxZoom`: the last zoom step.
- Optional `await refuses()` -> option names the player's own files cannot do (Mania's `plus` without the Plus content, S3&K's `soundtrack` without `audioremaster.bin`):
  no row, but a line that says why (`why` in tables.js).
- `{continue: slot, mode}`: the save's own `mode` (Sonic CD). A slot option that `listSaves` returns as a number (`noBoss`) is that slot's value until the player changes it.
- A failed start: call `hooks.failed`, reject, or both; the shell shows one message. `state().canRestart === false`: no "Restart act". `ended('done')`: the game was finished.
- Bytes read inside the iframe are copied (`new Uint8Array(bytes)`) before `Host.write` or keeping them: an array made in there keeps the whole engine page in memory.
- `ready: false` or a missing `app/games/<id>.js`: the shell says the game is not in this build.

### Rules
- A fresh iframe per run; removing it must end the engine. Two runs after each other must work.
- Saves: before the engine starts, copy its files from `Host` into its memory file system; after each write by the engine copy them back within a second. No IDBFS.
- Input comes only through `buttons` / `action`: the engine's own keyboard, mouse, touch and gamepad handling is off.
- No intro animations: a run starts in the level (or the game's own save-less title only if asked with `{original: true}`).
- Defaults and wording as in the Android app (`docs/engine-options.md`, `MenuPrefs.java`).
- The public web pages (`web/`, `sonic3air_web.html`, ...) keep working unchanged.

## Building everything

`desktop/build-all.sh` builds the five engines, the art tool, the AppImage and the Windows zip into `dist/`, and looks into both packages for game data and art
(`check-package.sh`; `GAME_FILES=<folder>` also searches them for pieces of your own files). `build-all.sh <rsdk4|cd|s3k|mania ...>` builds only those engines,
`build-all.sh package` none. It installs the two emsdk versions it needs. Sonic Mania's engine comes from the commit named in `build-mania.sh`.

`test/games-test.js` plays all five games through the shell, in Chrome or in the packaged app (how: at its top). The icon is `icon/icon.svg`, an own drawing.

## Building and testing the shell (lane 1)

- Engine of Sonic 1 / 2: `desktop/build-rsdk4.sh` (emsdk 4.0.23) fills `app/engine/rsdk4/`, which `engine/s1` and `engine/s2` share. `app/games/s1.js` registers both games.
- Menu art: `desktop/art/build.sh` (JDK 11+), then `java -jar desktop/art/build/art.jar <s1|s2|cd|mania> <Data.rsdk> desktop/app/art/<id>`; for `s3k` the ROM, the folder and A.I.R.'s `gamedata.bin` (or the web build's `sonic3air.data`, which contains it). In the app "Add game files" runs it, with the small Java runtime from `art/jre.sh` that the packages carry.
- In a browser: `node desktop/test/serve.js 8700 <folder with s1/Data.rsdk, ...>`. Tests: `test/run-test.js`, `test/screens-test.js`, `test/package-test.js` (the packaged app under Xvfb).
- Packages alone: `desktop/package.sh [linux] [win]`.
- The player's files are in `<userData>/{data,saves,art}/<game>/`; `SONIC_CLASSICS_HOME=<folder>` moves all of it.

### More of the contract

- `Host.hasData(game, extra)` / `Host.dataUrl(game, extra)`: another `.bin` file in the game's data folder (`audioremaster.bin`). The player puts it there ("Open the data folder").
- Optional adapter method `await browseMap(iframe, {zone, act, period}, {progress(p, text), closed()})` -> a run (`state().mapOpen`, `stop()`): the level map from Level select. Without it the Map button is hidden.
- `soundTest.play(i, musicVolume)`; `emeralds` in saves and `state()` is a count.
- `window.DesktopHost` (`main/preload.js`) is for `host.js` only.

## Sonic Mania

Engine files: `desktop/build-mania.sh` (sonicmania-mobile, branch `desktop-embed`, emsdk 3.1.74).

- Ids: zones `0`-`12` (12 = Egg Reverie); characters `3` Sonic & Tails, `0` Sonic, `1` Tails, `2` Knuckles, `4` Mighty, `5` Ray; `buddy` takes the same ids. `cart` is `Mania Mode` or `Encore Mode`, also for `level`.
- Own options: `plus` (0/1, off by default; needed for Mighty, Ray and Encore Mode; next start; the shell sends 1 unless the player turns it off), `looseCamera` (0/1, live), `swapStyle` (`free` by default, `none`; new games only).
- Encore Mode with Sonic (partner Mighty, or Ray as `buddy`) plays by Encore's own rules. Other characters play its levels by Mania Mode's rules.
- `music` 100 is Mania's own level (0.8 in the engine), as in the Android app. `sidekick` and `spindash` do not exist here: `set` returns false.
- Saves: the game's `SaveData.bin` and `SaveDataEncore.bin`, plus `slots.json` (which Encore save a slot plays in).
- Test: `CHROME=... NODE_PATH=<node_modules with puppeteer-core> node test/mania/test.js <part> <Data.rsdk> <out folder>`; parts: saves play level encore twice end skip.

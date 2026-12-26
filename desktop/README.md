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

Rules
- A fresh iframe per run; removing it must end the engine. Two runs after each other must work.
- Saves: before the engine starts, copy its files from `Host` into its memory file system; after each write by the engine copy them back within a second. No IDBFS.
- Input comes only through `buttons` / `action`: the engine's own keyboard, mouse, touch and gamepad handling is off.
- No intro animations: a run starts in the level (or the game's own save-less title only if asked with `{original: true}`).
- Defaults and wording as in the Android app (`docs/engine-options.md`, `MenuPrefs.java`).
- The public web pages (`web/`, `sonic3air_web.html`, ...) keep working unchanged.

## Sonic Mania

Engine files: in sonicmania-mobile (branch `desktop-embed` or later) with emsdk 3.1.74 run `tools/build-web.sh`, then copy `dist-web/RSDKv5U.js`
and `dist-web/RSDKv5U.wasm` to `app/engine/mania/`.

- Ids: zones `0`-`12` (12 = Egg Reverie); characters `3` Sonic & Tails, `0` Sonic, `1` Tails, `2` Knuckles, `4` Mighty, `5` Ray; `buddy` takes the same ids. `cart` is `Mania Mode` or `Encore Mode`, also for `level`.
- Own options: `plus` (0/1, off by default; needed for Mighty, Ray and Encore Mode; next start), `looseCamera` (0/1, live), `swapStyle` (`free` by default, `none`; new games only).
- Encore Mode with Sonic (partner Mighty, or Ray as `buddy`) plays by Encore's own rules. Other characters play its levels by Mania Mode's rules.
- `music` 100 is Mania's own level (0.8 in the engine), as in the Android app. `sidekick` and `spindash` do not exist here: `set` returns false.
- Saves: the game's `SaveData.bin` and `SaveDataEncore.bin`, plus `slots.json` (which Encore save a slot plays in).
- Test: `CHROME=... NODE_PATH=<node_modules with puppeteer-core> node test/mania/test.js <part> <Data.rsdk> <out folder>`; parts: saves play level encore twice end skip.

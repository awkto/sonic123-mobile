// SPDX-License-Identifier: MIT
// Sonic Mania (RSDKv5, sonicmania-mobile's web build in engine/mania/) for the shell: the contract is in desktop/README.md.
//
// - Saves are the game's own files: SaveData.bin (Mania Mode slots 0-7; Encore banks 0-2 = records 10-12) and SaveDataEncore.bin
//   (Encore banks 3-7). slots.json, ours, says which Encore bank a slot plays in.
// - A run starts with DirectStart.bin, which the game reads instead of showing its menus. When the game goes back to its title
//   or menus the engine parks before they load, and hooks.ended is called.
'use strict';
(() => {
  const GAME = 'mania', PAGE = 'engine/mania/embed.html';
  const RECORD = 0x400, SAVE = 'SaveData.bin', SAVE_ENCORE = 'SaveDataEncore.bin', SLOTS = 'slots.json';
  const ENCORE_RECORD = 10, MAIN_BANKS = 3, BANKS = 8;
  const MANIA = 'Mania Mode', ENCORE = 'Encore Mode';
  // not saves: written for each run from the options, or for the engine only
  const NOT_KEPT = new Set(['Data.rsdk', 'DirectStart.bin', 'Settings.ini', 'log.txt']);
  // the shell's character ids -> the game's save select ids and its character bits
  const CHARS = { 3: { menu: 0, bit: 1 }, 0: { menu: 1, bit: 1 }, 1: { menu: 2, bit: 2 }, 2: { menu: 3, bit: 4 }, 4: { menu: 4, bit: 8 }, 5: { menu: 5, bit: 16 } };
  const TAILS = 2, MIGHTY = 8, RAY = 16;
  const LINES = [240, 288, 352]; // zoom 0-2: lines of the level shown
  const PAD = { up: 1, down: 2, left: 4, right: 8, a: 16, b: 32, y: 128, start: 256 }; // the engine's touch pad
  // music: percent of Mania's own level, as in the Android app
  const MUSIC_LEVEL = 0.8;
  const DEFAULTS = { music: 100, sfx: 100, jump: 100, zoom: 0, bossZoom: 0, flightCancel: 0, flightAssist: 1, looseCamera: 0, pocket: 0, plus: 0, ffSpeed: 3, skip: 1,
    shape: '16:9', swapStyle: 'free' };

  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
  const on = (v) => v === true || Number(v) === 1;
  const charBit = (id) => (id !== null && id !== undefined && id !== '' && CHARS[id] ? CHARS[id].bit : 0);
  const charOfBits = (lead, buddy) => (lead === 1 && buddy === TAILS ? '3' : { 1: '0', 2: '1', 4: '2', 8: '4', 16: '5' }[lead] || '0');
  const count = (bits) => { let n = 0; for (let b = bits & 0x7f; b; b &= b - 1) n++; return n; };

  // ---------------------------------------------------------------- the save files
  const u8 = (d) => (d ? new Uint8Array(d) : null); // a copy of ours
  const int = (d, at) => (d && at + 4 <= d.length ? new DataView(d.buffer, d.byteOffset).getInt32(at, true) : 0);
  const inUse = (d, base) => { const s = int(d, base + 0x58); return s === 1 || s === 2; };

  class Saves {
    static async read() {
      const s = new Saves();
      s.main = u8(await Host.read(GAME, SAVE));
      s.ext = u8(await Host.read(GAME, SAVE_ENCORE));
      s.map = {};
      try {
        const j = await Host.read(GAME, SLOTS);
        if (j) for (const [k, b] of Object.entries(JSON.parse(new TextDecoder().decode(j)).encore || {})) if (k >= 0 && k < 8 && b >= 0 && b < BANKS) s.map[k] = b;
      } catch (e) { console.warn('mania: slots.json', e); }
      s.settle();
      return s;
    }
    bank(b) { return b < MAIN_BANKS ? { d: this.main, base: (ENCORE_RECORD + b) * RECORD } : { d: this.ext, base: (b - MAIN_BANKS) * RECORD }; }
    bankUsed(b) { const r = this.bank(b); return inUse(r.d, r.base); }
    maniaUsed(i) { return inUse(this.main, i * RECORD); }
    /** the Encore bank slot i plays in, -1 = a Mania Mode slot */
    encoreOf(i) { return this.map[i] === undefined ? -1 : this.map[i]; }
    /** entries without a save go; Encore saves nobody points at (files brought from elsewhere) get a free slot, their own number first */
    settle() {
      for (const k of Object.keys(this.map)) if (!this.bankUsed(this.map[k])) delete this.map[k];
      const taken = new Set(Object.values(this.map)), free = (i) => this.map[i] === undefined && !this.maniaUsed(i);
      for (let b = 0; b < BANKS; b++) {
        if (taken.has(b) || !this.bankUsed(b)) continue;
        const slot = free(b) ? b : [0, 1, 2, 3, 4, 5, 6, 7].find(free);
        if (slot !== undefined) this.map[slot] = b;
      }
    }
    clear(slot) {
      if (this.main && this.maniaUsed(slot)) this.main.fill(0, slot * RECORD, (slot + 1) * RECORD);
      const b = this.encoreOf(slot);
      if (b >= 0) {
        const r = this.bank(b);
        if (r.d) r.d.fill(0, r.base, r.base + RECORD);
        delete this.map[slot];
      }
    }
    freeBank(slot) {
      const taken = new Set(Object.values(this.map)), ok = (b) => !taken.has(b) && !this.bankUsed(b);
      return ok(slot) ? slot : [0, 1, 2, 3, 4, 5, 6, 7].find(ok);
    }
    mapFile() { return new TextEncoder().encode(JSON.stringify({ encore: this.map })); }
    entry(slot) {
      const bank = this.encoreOf(slot), encore = bank >= 0, r = encore ? this.bank(bank) : { d: this.main, base: slot * RECORD };
      if (!inUse(r.d, r.base)) return null;
      const at = (o) => int(r.d, r.base + o);
      const done = at(0x58) === 2, zone = Math.max(0, Math.min(12, at(0x60)));
      // the act: the resume point (zoneTimes[31]) is a scene number in the mode's list; the play setup (zoneTimes[30]) has the characters
      const resume = at(0x104), setup = at(0x100);
      let act = 1;
      if (!done && (resume & 0xff000000) === 0x5d000000 && ((resume >> 8) & 0xff) === zone + 1) act = placeAt(encore, resume & 0xff).act;
      let lead, buddy;
      if ((setup & 0xff000000) === 0x5e000000 && setup & 0xff) { lead = setup & 0xff; buddy = (setup >> 8) & 0xff; }
      else if (encore) { lead = at(0x110) & 0xff; buddy = (at(0x110) >> 8) & 0xff; }
      else { const c = Object.values(CHARS).find((x) => x.menu === at(0x5c)) || CHARS[3]; lead = c.bit; buddy = c.menu === 0 ? TAILS : 0; }
      const char = charOfBits(lead, buddy);
      return { zone: String(zone), act, period: null, char, buddy: buddy && char !== '3' ? charOfBits(buddy, 0) : null, lives: at(0x64), emeralds: count(at(0x70)),
        superEmeralds: 0, score: at(0x68), done, mode: encore ? 'encore' : 'mania', cart: encore ? ENCORE : MANIA };
    }
  }

  /** where each zone's act 1 is in the scene list of "Mania Mode" and "Encore Mode" (TimeAttackData.c); Mania Mode ends with Egg Reverie */
  const FIRST = { mania: [0, 2, 4, 6, 8, 10, 13, 15, 18, 20, 23, 25, 28], encore: [0, 2, 4, 6, 8, 10, 13, 15, 17, 19, 22, 24] };
  function placeAt(encore, index) {
    const first = encore ? FIRST.encore : FIRST.mania;
    let z = first.length - 1;
    while (z > 0 && first[z] > index) z--;
    const n = index - first[z];
    // Mirage Saloon 1 has a scene of its own for Knuckles; Stardust Speedway 2, Lava Reef 2 and Titanic Monarch 2 go on in another scene
    return { zone: String(z), act: n >= (z === 7 && !encore ? 2 : 1) ? 2 : 1 };
  }

  /** has the data file Plus content: the pack lists its files by the MD5 of their path, words byte-swapped; this is data/sprites/players/mighty.bin */
  const PLUS_FILE = 'bb168f97f871699e69b638d8b8d1dd8b';
  function isPlusPack(data) {
    const files = data[6] | (data[7] << 8);
    for (let i = 0, at = 8; i < files && at + 24 <= data.length; i++, at += 24) {
      let k = 0;
      while (k < 16 && data[at + k] === parseInt(PLUS_FILE.substr(k * 2, 2), 16)) k++;
      if (k === 16) return true;
    }
    return false;
  }

  /** the same from the first bytes of the player's file, read once per address */
  const packs = {};
  async function hasPlus() {
    const url = Host.dataUrl(GAME);
    if (packs[url] === undefined) {
      const stop = new AbortController(), r = await fetch(url, { signal: stop.signal }), reader = r.body.getReader();
      let head = new Uint8Array(0);
      while (head.length < 8 || head.length < 8 + 24 * (head[6] | (head[7] << 8))) {
        const { done, value } = await reader.read();
        if (done) break;
        const more = new Uint8Array(head.length + value.length);
        more.set(head); more.set(value, head.length);
        head = more;
      }
      stop.abort();
      packs[url] = isPlusPack(head);
    }
    return packs[url];
  }

  // ---------------------------------------------------------------- the start request
  /** @returns {{ints: number[], save: boolean, encore: boolean}} DirectStart.bin version 2 (sonicmania-mobile README, "Direct start") */
  function request(what, options, saves, plus) {
    const NO_INTRO = 1 << 24;
    if (what.continue !== undefined) {
      const slot = Number(what.continue), bank = saves.encoreOf(slot);
      if (!saves.entry(slot)) throw new Error('This slot has no saved game.');
      if (bank >= 0 && !plus) throw new Error('Encore Mode needs Plus content turned on.');
      return { ints: [bank >= 0 ? bank : slot, 0, 0, -1, bank >= 0 ? 1 | (bank << 8) : 0, 0x5e000000 | flightBits(options)], save: true };
    }
    const encore = /^encore/i.test(what.cart || what.mode || '');
    if (encore && !plus) throw new Error('Encore Mode needs Plus content turned on.');
    const char = CHARS[what.char] ? String(what.char) : encore ? '0' : '3';
    const lead = charBit(char);
    let buddy = char === '3' ? TAILS : charBit(what.buddy);
    if (buddy === lead) buddy = 0;
    if (!plus && (lead | buddy) & (MIGHTY | RAY)) throw new Error('Mighty and Ray need Plus content turned on.');
    // Encore's own rules (a stock of characters, Sonic starts with the partner from the capsule); other characters play its levels as in Mania Mode
    const own = encore && char === '0' && (!buddy || buddy === MIGHTY || buddy === RAY) && options.swapStyle !== 'none';
    const swap = own ? 2 : buddy && options.swapStyle === 'free' ? 1 : 0;
    const setup = 0x5e000000 | lead | (buddy << 8) | (swap << 16) | ((encore ? 1 : 0) << 20) | flightBits(options);
    const partner = own && buddy === RAY ? 1 << 25 : 0;
    if (what.level) {
      const zone = Number(what.level.zone), act = Math.max(1, Math.min(2, Number(what.level.act) || 1));
      if (!(zone >= 0 && zone <= 12)) throw new Error('Unknown zone.');
      return { ints: [-1, 1, CHARS[char].menu, zone, (encore ? 1 : 0) | (act << 16) | partner, setup], save: false };
    }
    const slot = Number(what.newGame);
    // "No save": as a level start, no save goes in and none comes out
    if (!(slot >= 0)) return { ints: [-1, 1, CHARS[char].menu, -1, (encore ? 1 : 0) | NO_INTRO | partner, setup], save: false };
    saves.clear(slot);
    let bank = slot;
    if (encore) {
      bank = saves.freeBank(slot);
      if (bank === undefined) throw new Error('All 8 Encore saves are in use.');
      saves.map[slot] = bank;
    }
    return { ints: [bank, 1, CHARS[char].menu, -1, (encore ? 1 | (bank << 8) : 0) | NO_INTRO | partner, setup], save: true };
  }
  const flightBits = (o) => (on(o.flightAssist) ? 0 : 1 << 21) | (on(o.flightCancel) ? 1 << 22 : 0);

  function settingsIni(o, plus, width, lines) {
    return `[Game]\nlanguage=0\ndisableFocusPause=y\nplusContent=${plus ? 'y' : 'n'}\n\n[Video]\nwindowed=y\nborder=n\nexclusiveFS=n\nvsync=n\nshaderSupport=y\nscreenShader=0\n`
      + `pixWidth=${width}\npixHeight=${lines}\nmaxPixWidth=${width}\nwinWidth=${Math.round((width * 240) / lines) * 4}\nwinHeight=960\n\n`
      + `[Audio]\nstreamsEnabled=y\nstreamVolume=${((percent(o.music) / 100) * MUSIC_LEVEL).toFixed(3)}\nsfxVolume=${(percent(o.sfx) / 100).toFixed(3)}\njumpVolume=${percent(o.jump)}\n`;
  }
  const percent = (v) => Math.max(0, Math.min(100, Math.round(Number(v)) || 0));

  // ---------------------------------------------------------------- one run
  async function download(progress) {
    const r = await fetch(Host.dataUrl(GAME));
    if (!r.ok) throw new Error('The game data could not be read.');
    const total = Number(r.headers.get('content-length')) || 0;
    let data;
    if (total && r.body) {
      data = new Uint8Array(total);
      const reader = r.body.getReader();
      for (let got = 0, shown = 0; ;) {
        const { done, value } = await reader.read();
        if (done) { if (got !== total) throw new Error('The game data is incomplete.'); break; }
        if (got + value.length > total) throw new Error('The game data is larger than announced.');
        data.set(value, got);
        got += value.length;
        if (got / total - shown > 0.01) { shown = got / total; progress(0.9 * shown, 'Loading game data'); }
      }
    } else data = new Uint8Array(await r.arrayBuffer());
    if (String.fromCharCode(...data.subarray(0, 6)) !== 'RSDKv5') throw new Error('This is not a Sonic Mania Data.rsdk.');
    return data;
  }

  function loadPage(iframe) {
    return new Promise((resolve, reject) => {
      iframe.setAttribute('allow', 'autoplay');
      iframe.addEventListener('load', () => (iframe.contentWindow.ManiaEngine ? resolve(iframe.contentWindow) : reject(new Error('The engine page is missing.'))), { once: true });
      iframe.src = PAGE;
    });
  }

  async function start(iframe, what, options, hooks) {
    try {
      return await begin(iframe, what, { ...DEFAULTS, ...options }, { progress() {}, ended() {}, failed() {}, ...hooks });
    } catch (e) {
      if (hooks && hooks.failed) hooks.failed(String((e && e.message) || e));
      throw e;
    }
  }

  async function begin(iframe, what, opt, hooks) {
    hooks.progress(0, 'Starting');
    const [win, saves, data] = await Promise.all([loadPage(iframe), Saves.read(), download(hooks.progress)]);
    const engine = win.ManiaEngine, M = win.Module, plus = on(opt.plus) && isPlusPack(data);
    const req = request(what, opt, saves, plus);
    await engine.runtime;
    hooks.progress(0.95, 'Starting the game');

    // ---- its files
    const FS = M.FS;
    FS.mkdir('/game');
    FS.chdir('/game');
    const f = FS.open('/game/Data.rsdk', 'w');
    FS.write(f, data, 0, data.length, 0, true); // the memory file system keeps this buffer: no second 200 MB copy
    FS.close(f);
    const kept = new Map(); // name -> {bytes, mtime} as the host has it
    const other = req.save ? await Host.list(GAME) : []; // a level start gets no saves at all, so it cannot change one
    for (const name of other) {
      if (NOT_KEPT.has(name) || name === SLOTS || /[\\/]/.test(name)) continue;
      const bytes = u8(await Host.read(GAME, name));
      if (bytes) kept.set(name, { bytes, mtime: 0 });
    }
    if (req.save) { // a new game may have cleared its slot
      if (saves.main) FS.writeFile('/game/' + SAVE, saves.main);
      if (saves.ext) FS.writeFile('/game/' + SAVE_ENCORE, saves.ext);
    }
    for (const [name, k] of kept) if (name !== SAVE && name !== SAVE_ENCORE) FS.writeFile('/game/' + name, k.bytes);
    FS.writeFile('/game/DirectStart.bin', new Uint8Array(new Int32Array([0x54525344, 2, ...req.ints]).buffer));

    // ---- the picture
    let zoom = level(opt.zoom), shape = opt.shape;
    /** screen width at 240 lines */
    const baseWidth = () => {
      let a = shape === '4:3' ? 4 / 3 : 16 / 9;
      if (shape === 'fill') a = Math.max(4 / 3, Math.min(2.6, (win.innerWidth || 16) / (win.innerHeight || 9)));
      return Math.round((240 * a) / 4) * 4;
    };
    let width = baseWidth();
    FS.writeFile('/game/Settings.ini', settingsIni(opt, plus, Math.round((width * LINES[zoom]) / 240 / 4) * 4, LINES[zoom]));

    M._web_host_start();
    M._web_set_boss_zoom(on(opt.bossZoom) ? 1 : 0);
    M._web_set_loose_camera(on(opt.looseCamera) ? 1 : 0);
    M._web_set_pocket(Number(opt.pocket) || 0);
    M._web_set_no_flight_assist(on(opt.flightAssist) ? 0 : 1);
    M._web_set_flight_cancel(on(opt.flightCancel) ? 1 : 0);
    M.callMain([]);

    // ---- while it runs
    let alive = true, paused = false, ended = false, held = 0, tap = 0, tapUntil = 0, ff = false, speed = Number(opt.ffSpeed) || 3, skip = Number(opt.skip);
    let last = { zone: null, act: null }, saving = 0;
    const read = () => JSON.parse(M.UTF8ToString(M._web_host_state()));
    const pad = () => {
      let m = held & 15;
      if (held & 16) m |= PAD.a;
      if (held & 32) m |= PAD.b;
      if (held & 64) m |= PAD.start; // the engine keeps it from the game in a stage (no pause menu); the Continue screen takes it
      if (held & 128 && read().canSuper) m |= PAD.y;
      M._web_set_touchpad(paused ? 0 : m | tap);
    };
    const sound = (go) => {
      const c = engine.audio();
      if (c && c.state !== 'closed') (go ? c.resume() : c.suspend()).catch(() => {});
    };
    const freeze = (p) => {
      paused = p;
      pad();
      M._web_map_pause(p ? 1 : 0);
      sound(!p);
    };

    /** the engine's files that changed -> the host; the order of writes is kept */
    let queue = Promise.resolve();
    const collect = () => {
      if (!req.save) return queue;
      for (const name of FS.readdir('/game')) {
        if (name === '.' || name === '..' || NOT_KEPT.has(name)) continue;
        const st = FS.stat('/game/' + name);
        if (!FS.isFile(st.mode)) continue;
        const was = kept.get(name), mtime = Number(st.mtime);
        if (was && was.mtime === mtime && was.bytes.length === st.size) continue;
        const bytes = u8(FS.readFile('/game/' + name)); // an array made in the iframe would keep its whole page in memory
        const same = was && was.bytes.length === bytes.length && was.bytes.every((b, i) => b === bytes[i]);
        kept.set(name, { bytes, mtime });
        if (same) continue;
        saving++;
        const map = name === SAVE || name === SAVE_ENCORE ? saves.mapFile() : null;
        queue = queue.then(async () => {
          await Host.write(GAME, name, bytes);
          if (map) await Host.write(GAME, SLOTS, map);
        }).catch((e) => { kept.delete(name); console.error('mania: could not save ' + name, e); }) // tried again at the next look
          .finally(() => { saving--; });
      }
      return queue;
    };

    const place = (s) => {
      if (s.category === MANIA || s.category === ENCORE) last = placeAt(s.category === ENCORE, s.pos);
      return last;
    };

    const finish = (reason) => {
      if (ended || !alive) return;
      ended = true;
      collect().then(() => hooks.ended(reason));
    };
    engine.onAbort = (why) => { if (alive) { alive = false; clearInterval(files); clearInterval(watch); hooks.failed('Sonic Mania stopped: ' + why); } };
    const files = setInterval(collect, 400);
    const watch = setInterval(() => {
      const s = read();
      if (s.ended) return finish('menu');
      place(s);
      if (tap && performance.now() > tapUntil) { tap = 0; pad(); }
      if (skip === 2 && !paused && s.skip) M._web_skip();
    }, 50);
    const resized = () => { if (shape === 'fill' && baseWidth() !== width) setShape(); };
    const setShape = () => { width = baseWidth(); M._web_set_aspect(width, width * 4, 960); };
    win.addEventListener('resize', resized);

    const close = () => {
      clearInterval(files);
      clearInterval(watch);
      win.removeEventListener('resize', resized);
    };

    // the run is there once the first stage shows
    const began = performance.now();
    for (;;) {
      const s = read();
      if (s.ended || !alive) { close(); alive = false; throw new Error('The game did not start. ' + engine.log.slice(-3).join(' ')); }
      if (s.play && s.player !== 0 && s.lives > 0) break;
      if (performance.now() - began > 60000) { close(); alive = false; throw new Error('The game did not start in time.'); }
      await sleep(30);
    }
    sound(true);
    hooks.progress(1, '');

    const canSwap = (s) => !!(s.buddy && s.swap > 0);
    return {
      canvas: engine.canvas,
      buttons(mask) {
        if (!alive) return;
        held = mask;
        const c = engine.audio();
        if (c && c.state === 'suspended' && !paused) sound(true); // the browser held it back until a key was pressed
        pad();
      },
      pause(p) { if (alive && !ended && !!p !== paused) freeze(!!p); },
      set(name, value) {
        if (!alive) return false;
        switch (name) {
          case 'music': M._web_set_music_volume(Math.round(percent(value) * MUSIC_LEVEL)); return true;
          case 'sfx': M._web_set_sfx_volume(percent(value)); return true;
          case 'jump': M._web_set_jump_volume(percent(value)); return true;
          case 'zoom': zoom = level(value); M._web_set_zoom(LINES[zoom]); return true;
          case 'bossZoom': M._web_set_boss_zoom(on(value) ? 1 : 0); return true;
          case 'flightCancel': M._web_set_flight_cancel(on(value) ? 1 : 0); return true;
          case 'flightAssist': M._web_set_no_flight_assist(on(value) ? 0 : 1); return true;
          case 'looseCamera': M._web_set_loose_camera(on(value) ? 1 : 0); return true;
          case 'pocket': M._web_set_pocket(Number(value) || 0); return true;
          case 'ffSpeed': speed = Math.max(2, Math.min(4, Number(value) || 3)); if (ff) M._web_set_game_speed(speed); return true;
          case 'skip': skip = Number(value); return true;
          case 'shape': shape = value; setShape(); return true;
          default: return false; // plus, swapStyle: the next start; sidekick, spindash: Mania has no such option
        }
      },
      action(name, down) {
        if (!alive || paused) return;
        if (name === 'ff') { ff = !!down; M._web_set_game_speed(ff ? speed : 1); }
        else if (name === 'skip' && down !== false) { if (skip !== 0) M._web_skip(); }
        else if (name === 'pocket' && down !== false) M._web_use_pocket();
        else if (name === 'swap' && down !== false && canSwap(read())) { tap = PAD.y; tapUntil = performance.now() + 80; pad(); }
      },
      state() {
        if (!alive) return { inLevel: false, saving: saving > 0 };
        const s = read(), at = place(s);
        return { inLevel: !!(s.level && s.play), zone: at.zone, act: at.act, period: null, char: charOfBits(s.player, 0), lives: s.lives, rings: s.rings, score: s.score,
          emeralds: count(s.emeralds), canSwap: canSwap(s), canSkip: skip !== 0 && !!s.skip, canSuper: !!s.canSuper, pocket: M._web_pocket_held(), zoomHeld: !!(s.bossHeld || !s.level || !s.play), saving: saving > 0 };
      },
      /** the act from its start, as the game's own Restart; false where there is none (cutscenes, results, special stages) */
      restartLevel() {
        const s = read();
        if (!alive || !s.level || !s.clock) return false;
        M._web_restart_level();
        return true;
      },
      async stop() {
        if (!alive) return queue;
        if (!paused) freeze(true);
        M._web_flush_saves();
        close();
        await collect();
        alive = false;
      },
    };
  }
  const level = (z) => Math.max(0, Math.min(2, Number(z) || 0));

  window.Desktop = window.Desktop || {};
  Desktop.games = Desktop.games || {};
  Desktop.games[GAME] = {
    slots: 8,
    hidden: ['sidekick', 'spindash'],
    later: ['plus'],
    refuses: async () => (await hasPlus() ? [] : ['plus']),
    async listSaves() {
      const s = await Saves.read();
      return [0, 1, 2, 3, 4, 5, 6, 7].map((i) => s.entry(i));
    },
    async deleteSave(slot) {
      const s = await Saves.read();
      s.clear(slot);
      if (s.main) await Host.write(GAME, SAVE, s.main);
      if (s.ext) await Host.write(GAME, SAVE_ENCORE, s.ext);
      await Host.write(GAME, SLOTS, s.mapFile());
    },
    start,
  };
})();

// SPDX-License-Identifier: MIT
// Sonic 3 & Knuckles for the desktop app: Sonic 3 A.I.R.'s web build in an iframe (app/engine/s3k/embed.html).
// Contract: desktop/README.md. The save files are the Android app's: slots-<cart>.bin (8 records per cartridge) and
// s3k-slots.json (which cartridge plays each of the 8 slots); see AirSlotFile.java and S3kSlots.java.
(function () {
  'use strict';
  const ID = 's3k', PAGE = 'engine/s3k/embed.html', MAP = 's3k-slots.json', MUSIC = 'audioremaster.bin';
  const CARTS = ['s3k', 's3', 'sk'];
  const RECORD = 10, HEAD = 0x50, EXTRA = 0x20, SIZE = HEAD + 8 * EXTRA;
  const file = (cart) => 'slots-' + cart + '.bin';

  // A.I.R.'s characters 0-4 and its data select's zones 0-13
  const CHARS = ['sonic_tails', 'sonic', 'tails', 'knuckles', 'knuckles_tails'];
  const ARG_CHARS = ['sonictails', 'sonic', 'tails', 'knuckles', 'knucklestails'];
  const SELECT = ['aiz', 'hcz', 'mgz', 'cnz', 'icz', 'lbz', 'mhz', 'fbz', 'soz', 'lrz', 'hpz', 'ssz', 'dez', 'ddz'];
  const ZONE_NO = { aiz: 0, hcz: 1, mgz: 2, cnz: 3, fbz: 4, icz: 5, lbz: 6, mhz: 7, soz: 8, lrz: 9, ssz: 10, dez: 11, ddz: 12 };
  const NO_ZONE = Object.keys(ZONE_NO).sort((a, b) => ZONE_NO[a] - ZONE_NO[b]);

  // A.I.R.'s settings (SharedDatabase.h)
  const SET_LAYOUTS = 0x2002, SET_DROPDASH = 0x8200, SET_PEELOUT = 0x8300;
  const LAYOUTS = { s3: 0, s3k: 1, air: 2 };
  const AIR_VOLUME = 80;      // 100% is what A.I.R. does on its own (EngineStart.AIR_DEFAULT_VOLUME)
  const DEFAULTS = { music: 100, sfx: 100, jump: 100, zoom: 0, bossZoom: 0, flightCancel: 1, flightAssist: 1, ffSpeed: 3, skip: 1, sidekick: 0, shape: '16:9',
    soundtrack: 'remastered', dropDash: 1, peelOut: 0, skipCutscenes: 1, layouts: 'air' };
  const percent = (v) => Math.max(0, Math.min(100, Math.round(+v || 0)));
  const on = (v) => (v === true || +v === 1 ? 1 : 0);

  // ---------------------------------------------------------------- save files
  const usedIn = (b, i) => !!b && b.length >= HEAD && (b[i * RECORD] & 0x80) === 0;
  function emptyFile() {
    const b = new Uint8Array(SIZE);
    for (let i = 0; i < 8; i++) b[i * RECORD] = 0x80;
    return b;
  }
  function cleared(b, i) {
    const r = b.slice();
    r.fill(0, i * RECORD, (i + 1) * RECORD);
    r[i * RECORD] = 0x80;
    if (r.length >= HEAD + (i + 1) * EXTRA) r.fill(0, HEAD + i * EXTRA, HEAD + (i + 1) * EXTRA);
    return r;
  }
  const same = (a, b) => !!a && !!b && a.length === b.length && a.every((v, i) => v === b[i]);

  /** {files: {cart: bytes or null}, owner: [cart or null, 8 times], moved} */
  async function loadSaves() {
    const files = {}, s = { files, owner: Array(8).fill(null), moved: [] };
    for (const c of CARTS) files[c] = await Host.read(ID, file(c));
    let map = null;
    try { const b = await Host.read(ID, MAP); if (b) map = JSON.parse(new TextDecoder().decode(b)); } catch (e) { console.warn('s3k: slot map: ' + e); }
    if (map && Array.isArray(map.slots)) {
      for (let i = 0; i < 8; i++) if (CARTS.includes(map.slots[i])) s.owner[i] = map.slots[i];
      if (Array.isArray(map.moved)) s.moved = map.moved;
    } else for (let i = 0; i < 8; i++) s.owner[i] = CARTS.find((c) => usedIn(files[c], i)) || null;       // slot files without a map
    return s;
  }
  const writeMap = (s) => Host.write(ID, MAP, new TextEncoder().encode(JSON.stringify({ v: 1, slots: s.owner, moved: s.moved })));

  function parse(b, i, cart) {
    if (!usedIn(b, i)) return null;
    const o = i * RECORD, e = HEAD + i * EXTRA, em = b[o + 6] << 8 | b[o + 7];
    let chaos = 0, sup = 0;
    for (let k = 0; k < 7; k++) { const st = (em >> (14 - 2 * k)) & 3; if (st) chaos++; if (st === 3) sup++; }
    const char = CHARS[b[o + 2] >> 4] || 'sonic';
    // (Sonic 3 alone, finished: the record already points to the zone after Launch Base)
    const zone = SELECT[cart === 's3' ? Math.min(b[o + 3], 5) : b[o + 3]] || 'ddz';
    return {
      zone, act: 1, char, buddy: /_tails$/.test(char) ? 'tails' : 'none', lives: b[o + 8],
      emeralds: chaos, superEmeralds: sup,
      // the game counts in tens
      score: b.length >= e + 4 ? ((b[e] << 24 | b[e + 1] << 16 | b[e + 2] << 8 | b[e + 3]) >>> 0) * 10 : 0,
      done: (b[o] & 3) !== 0, cart
    };
  }

  // ---------------------------------------------------------------- start
  /** A.I.R.'s character for the menu's choice; one the cartridge does not have becomes Sonic (S3kModes.effectiveLead) */
  function charNo(char, buddy, cart) {
    let c = String(char || 'sonic');
    if (buddy === 'tails' && (c === 'sonic' || c === 'knuckles')) c += '_tails';
    if (cart === 'sk') c = /^knuckles/.test(c) ? 'knuckles' : 'sonic';
    if (cart === 's3' && /^knuckles/.test(c)) c = c === 'knuckles_tails' ? 'sonic_tails' : 'sonic';
    return Math.max(0, CHARS.indexOf(c));
  }
  function stage(zone, act, char) {
    if (zone === 'hpz') return 0x1601;
    if (zone === 'ssz') return /^knuckles/.test(char) ? 0x0a01 : 0x0a00;
    if (!(zone in ZONE_NO)) throw new Error('No zone "' + zone + '"');
    return ZONE_NO[zone] << 8 | (zone !== 'ddz' && +act === 2 ? 1 : 0);
  }

  async function start(iframe, what, options, hooks) {
    options = Object.assign({}, DEFAULTS, options);
    hooks = Object.assign({ progress() {}, ended() {}, failed() {} }, hooks);
    let failed = false, over = false;
    const fail = (m) => { if (failed || over) return; failed = true; hooks.failed(m); };
    try { return await run(); } catch (e) {
      console.error(e);
      fail(e.message || String(e));
      throw e;
    }

    async function run() {
      if (!await Host.hasData(ID)) throw new Error('Sonic_Knuckles_wSonic3.bin is missing.');
      const saves = await loadSaves(), args = [];
      let slot = -1, cart = 's3k', fresh = false;
      if (what.original) cart = null;
      else if (what.level) {
        const c = charNo(what.char, what.buddy, 's3k');
        args.push('-s123game=s3k', '-s123slot=-1', '-stage=0x' + stage(what.level.zone, what.level.act, CHARS[c]).toString(16).padStart(4, '0'), '-char=' + ARG_CHARS[c]);
      } else if (what.newGame !== undefined) {
        slot = +what.newGame;
        fresh = slot >= 0;
        cart = CARTS.includes(what.cart) ? what.cart : 's3k';
        args.push('-s123game=' + cart, '-s123slot=' + slot, '-s123chars=' + charNo(what.char, what.buddy, cart));
        if (cart === 'sk') args.push('-s123zone=6');        // from Mushroom Hill
      } else {
        slot = +what.continue;
        cart = saves.owner[slot];
        const rec = cart && parse(saves.files[cart], slot, cart);
        if (!rec) throw new Error('This slot is empty.');
        args.push('-s123game=' + cart, '-s123slot=' + slot);
        // a finished game starts where the player says ({continue: slot, zone}), else at its first zone
        if (rec.done) args.push('-s123zone=' + Math.max(SELECT.indexOf(what.zone), cart === 'sk' ? 6 : 0));
      }
      args.push('-s123musicvol=' + Math.round(percent(options.music) * AIR_VOLUME / 100), '-s123sfxvol=' + Math.round(percent(options.sfx) * AIR_VOLUME / 100),
        '-s123jumpvol=' + percent(options.jump), '-s123skip=' + Math.max(0, Math.min(2, +options.skip || 0)));

      const music = await Host.hasData(ID, MUSIC) ? Host.dataUrl(ID, MUSIC) : null;
      await new Promise((ok, no) => {
        iframe.onload = () => ok();
        iframe.onerror = () => no(new Error('The engine page did not load.'));
        iframe.src = PAGE;
      });
      const E = iframe.contentWindow.S3kEmbed;
      if (!E) throw new Error('The engine page is missing from this build.');

      // ---- saves: the engine's file goes to the host after each write; one write at a time, in order
      const inUse = slot >= 0 ? file(cart) : null, files = {};
      let last = null, pending = 0, chain = Promise.resolve(), saveError = null;
      if (inUse) {
        last = saves.files[cart] || emptyFile();
        if (fresh) last = cleared(last, slot);              // the save that was here stays on the host until the new game's is written
        files[inUse] = last;
      }
      function flush() {
        if (!inUse) return chain;
        // copied into this window's own array: one made in the iframe would keep its whole page in memory for as long as the host has it
        const inside = E.read(inUse), b = inside && new Uint8Array(inside);
        if (!b || b.length < HEAD || same(b, last)) return chain;
        const claim = fresh && usedIn(b, slot);
        if (fresh && !claim) return chain;
        fresh = false;
        last = b;
        pending++;
        chain = chain.then(async () => {
          try {
            await Host.write(ID, inUse, b);
            if (claim) {
              saves.owner[slot] = cart;
              saves.moved = saves.moved.filter((m) => !String(m).startsWith(cart + ':' + slot + '>'));
              await writeMap(saves);
              // the record of another cartridge's game that this one replaces
              for (const c of CARTS) if (c !== cart && usedIn(saves.files[c], slot)) await Host.write(ID, file(c), cleared(saves.files[c], slot));
            }
            saveError = null;
          } catch (e) {
            console.error('s3k: the save could not be written', e);
            saveError = e;
            last = null;                                      // tried again at the next look
            if (claim) fresh = true;
          }
          pending--;
        });
        return chain;
      }

      await E.start({
        args, files, original: !!what.original, rom: Host.dataUrl(ID), remaster: music,
        hooks: { progress: (f, t) => hooks.progress(f, t), failed: fail, saved: () => setTimeout(flush, 0), exited: () => end('exit') }
      });

      // ---- run
      const c = E.call;
      let paused = false, mapPaused = false, held = 0;
      function end(reason) { if (over || failed) return; over = true; flush().then(() => hooks.ended(reason)); }
      const timer = setInterval(() => {
        if (over || failed) return;
        flush();
        if (what.original) return;
        const st = c('menuGetState');
        if (st & 2) end(st & 8 ? 'done' : 'title');
        else if (st & 1) c('menuRequest', 1);                 // the game paused itself: never without the shell
      }, 250);

      const zoneOf = (za) => {
        const z = za >> 8, a = (za & 0xff) + 1;
        if (z === 0x16) return a === 2 ? ['hpz', 1] : ['lrz', 2];
        if (z === 0x17) return a === 2 ? ['hpz', 1] : ['dez', 2];
        if (z === 10 || z === 12) return [NO_ZONE[z], 1];
        return z < 13 ? [NO_ZONE[z], a] : [z === 0x0d ? 'ending' : z >= 0x13 && z <= 0x15 ? 'bonus' : null, 1];
      };
      const peek = (a, n) => c('debugPeek', a, n);
      const fill = () => {
        const w = iframe.clientWidth, h = iframe.clientHeight;
        c('embedSetFill', options.shape === 'fill' && w && h ? Math.round(w / h * 1000) : 0);
      };
      const watch = new ResizeObserver(fill);
      watch.observe(iframe);

      const setters = {
        music: (v) => c('setMusicVolume', Math.round(percent(v) * AIR_VOLUME / 100)),
        sfx: (v) => c('setSoundVolume', Math.round(percent(v) * AIR_VOLUME / 100)),
        jump: (v) => c('setJumpVolume', percent(v)),
        zoom: (v) => c('setZoom', +v > 0 ? 125 : 100),          // one step out: 2 is the same as 1
        bossZoom: (v) => c('setBossZoom', on(v)),
        flightCancel: (v) => c('setFlightCancel', on(v)),
        flightAssist: (v) => c('setNoFlightAssist', 1 - on(v)),
        ffSpeed: (v) => c('setFastForwardSpeed', +v),
        skip: (v) => c('setSkipWaiting', +v),
        skipCutscenes: (v) => c('embedSetCutsceneSkip', +v),
        sidekick: (v) => c('setSidekickMode', on(v)),
        pocket: (v) => c('setPocket', Math.max(0, Math.min(2, +v || 0))),
        shape: (v) => { options.shape = v; c('setScreenShape', v === '4:3' ? 1 : 0); fill(); },
        dropDash: (v) => c('embedSetSetting', SET_DROPDASH, on(v)),
        peelOut: (v) => c('embedSetSetting', SET_PEELOUT, on(v)),
        layouts: (v) => c('embedSetSetting', SET_LAYOUTS, LAYOUTS[v] === undefined ? 2 : LAYOUTS[v]),
        soundtrack: (v) => c('embedSetSoundtrack', v === 'original' ? 0 : 1)
      };
      // the level's objects and rings are placed when it loads: a new layout is there from the next act or restart
      const LATER = { layouts: 1 };
      function set(name, value) {
        if (!setters[name] || over || failed) return false;
        const r = setters[name](value);
        if (name === 'soundtrack' && value !== 'original' && r !== 1) return false;                  // no audioremaster.bin
        return !LATER[name];
      }
      for (const name in setters) if (name in options && !['music', 'sfx', 'jump', 'skip'].includes(name)) set(name, options[name]);

      const run = {
        canvas: E.canvas,
        buttons(mask) {
          // Start is A.I.R.'s own pause; the app has its own
          held = what.original ? mask & 0xff : mask & 0xff & ~64;
          c('embedButtons', paused ? 0 : held);
          E.wakeSound();
        },
        pause(p) {
          p = !!p;
          if (p === paused || over || failed) return;
          paused = p;
          c('embedButtons', p ? 0 : held);
          if (p) c('setFastForwardHeld', 0);
          if (!E.mapOpen()) E.freeze(p);
        },
        set,
        action(name, down) {
          if (over || failed) return false;
          if (name === 'ff') { c('setFastForwardHeld', down && !paused ? 1 : 0); return true; }
          if (name === 'map') {
            if (!down) { E.closeMap(); return true; }
            if (!(c('getState') & 4)) return false;
            mapPaused = paused;
            const opened = E.openMap(() => {
              // the game takes the map off in its next frames; a pause that was there before comes back after that
              const t = setInterval(() => { if (over || failed || !c('mapState')) { clearInterval(t); if (paused && !over && !failed) E.freeze(true); } }, 4);
            });
            if (opened && mapPaused) E.freeze(false);
            return opened;
          }
          if (!down) return true;
          if (name === 'swap') { if (!(c('getSidekickState') & 2)) return false; c('swapCharacter'); return true; }
          if (name === 'skip') { if (!(c('getState') & 16)) return false; c('requestSkip'); return true; }
          if (name === 'pocket') { if (!(c('getState') & 128) || paused) return false; c('usePocket'); return true; }
          return false;
        },
        state() {
          if (over || failed) return { inLevel: false, saving: pending > 0 };
          const mode = peek(0xf600, 1) & 0x7f, inLevel = mode === 0x0c, [zone, act] = zoneOf(c('menuInfo', 0)), side = c('getSidekickState'), st = c('getState');
          const em = c('getEmeralds'), count = (b) => { let n = 0; for (b &= 0x7f; b; b >>= 1) n += b & 1; return n; };
          const chaos = count(em | em >> 16), sup = count(em >> 8), rings = peek(0xfe20, 2), char = CHARS[c('menuInfo', 1) & 0xff] || 'sonic';
          return {
            inLevel, zone: mode === 0x34 ? 'special' : zone, act, char, lives: c('menuInfo', 2), rings, emeralds: chaos, superEmeralds: sup, score: c('menuInfo', 4) * 10,
            lead: ['sonic', 'tails', 'knuckles'][c('debugInfo', 21)] || 'sonic',                    // who the player controls now
            canSwap: inLevel && (side & 1) !== 0, canSkip: (st & 16) !== 0,
            pocket: c('pocketHeld'),
            canSuper: inLevel && rings >= 50 && (/^tails/.test(char) ? sup : count(em)) === 7,
            zoomHeld: (st & 64) !== 0, fast: (st & 1) !== 0, saving: pending > 0, mapOpen: E.mapOpen(), paused
          };
        },
        restartLevel() {
          if (over || failed || !(c('menuGetState') & 4)) return false;
          c('menuRequest', 2);
          run.pause(false);
          return true;
        },
        async stop() {
          clearInterval(timer);
          watch.disconnect();
          await flush();
          await flush();                                      // (once more what failed or came meanwhile)
          const error = saveError;
          over = true;
          await E.end();
          if (error) throw error;
        }
      };
      run.embed = E;                                          // tests
      return run;
    }
  }

  // ---------------------------------------------------------------- the adapter
  window.Desktop = window.Desktop || {};
  Desktop.games = Desktop.games || {};
  Desktop.games[ID] = {
    slots: 8,
    hasMap: true,
    maxZoom: 1,
    hidden: ['spindash'],
    later: ['layouts'],
    /** the remastered soundtrack is a file of its own */
    refuses: async () => (await Host.hasData(ID, MUSIC) ? [] : ['soundtrack']),
    /** per cartridge: who can play (S3kModes.tails / knuckles) */
    cartChars: { s3: ['sonic_tails', 'sonic', 'tails'], sk: ['sonic', 'knuckles'], s3k: CHARS },
    async listSaves() {
      const s = await loadSaves();
      return s.owner.map((c, i) => (c ? parse(s.files[c], i, c) : null));
    },
    async deleteSave(slot) {
      const s = await loadSaves(), c = s.owner[slot];
      s.owner[slot] = null;
      if (c && usedIn(s.files[c], slot)) await Host.write(ID, file(c), cleared(s.files[c], slot));
      await writeMap(s);
    },
    start
  };
})();

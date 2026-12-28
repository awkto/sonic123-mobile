// SPDX-License-Identifier: MIT
// Sonic CD (TimeFlash, RSDKv3) for the desktop app: its save files and the engine in engine/cd/embed.html. The contract is in ../../README.md.
// Saves are the engine's own files, read as the Android app does (android/common/.../CdSlots.java): SData.bin has 8 ints per slot,
// TimeFlashSaves.ini next to it the time travel mode, the rules and the play time.
(function () {
  'use strict';
  var GAME = 'cd', SLOTS = 8, RAM_INTS = 0x2000;
  var RAM = 'SData.bin', OLD_RAM = 'SGame.bin', SIDE = 'TimeFlashSaves.ini', FILES = [RAM, OLD_RAM, SIDE];
  var ZONES = ['pp', 'cc', 'tt', 'qq', 'ww', 'ss', 'mm'], ZONE_DIGIT = '1345678';
  var PERIODS = ['present', 'past', 'good', 'bad']; // the engine's order, also the stage folders' last letter A-D
  var CHARS = ['sonic', 'tails'];
  // the engine's order (TFGameMode)
  var MODES = ['original', 'classic', 'modern', 'free', 'rings', 'future', 'past', 'present', 'badfuture'];
  var MODE_ALIAS = { debug: 'original', vanilla: 'original', goodfuture: 'future', good: 'future', bad: 'badfuture' };
  var TRANSITIONS = ['instant', 'tiles', 'sweep', 'wind', 'rip', 'radial', 'dither', 'blinds', 'anchored', 'warpstrip']; // TFTransStyle
  var SPEEDS = ['normal', 'slow', 'slower'], OSTS = ['jp', 'us'], SPINS = ['modern', 'classic'], CAMERAS = ['classic', 'mania'], JUMPS = ['cd', 'classic', 'hybrid'];
  // MenuPrefs.java
  var DEFAULTS = { music: 100, sfx: 100, jump: 100, zoom: 0, bossZoom: 0, flightCancel: 0, ffSpeed: 3, skip: 1, shape: 'fill', mode: 'rings', noBoss: 0,
                   soundtrack: 'jp', jumpSound: 'cd', spinStyle: 'modern', camera: 'classic', transitionSpeed: 'slow', transitions: ['tiles'] };
  // TF_TOUCH_* (engine/RSDKv3/TimeFlash.hpp)
  var PAD = { up: 1, down: 2, left: 4, right: 8, jump: 16, start: 32, past: 64, future: 128, present: 256, ff: 512 };
  // tf_desktop_set (TFDesktop.cpp)
  var SET = { zoom: 0, ffSpeed: 1, skip: 2, transitions: 3, transitionSpeed: 4, soundtrack: 5, spinStyle: 6, camera: 7, jumpSound: 8, jump: 9, mode: 10 };
  var base = new URL('../', document.currentScript.src).href;

  function int(v, lo, hi, def) { v = parseInt(v, 10); return isNaN(v) ? def : Math.max(lo, Math.min(hi, v)); }
  function pick(list, v) { return Math.max(0, list.indexOf(String(v).toLowerCase())); }
  function modeId(v) {
    v = String(v == null ? '' : v).trim().toLowerCase().replace(/\s+/g, '');
    if (/^\d+$/.test(v)) return MODES[+v] || null;
    v = MODE_ALIAS[v] || v;
    return MODES.indexOf(v) >= 0 ? v : null;
  }
  function transitionList(v) {
    var l = (Array.isArray(v) ? v : String(v || '').split(',')).map(function (s) { return String(s).trim().toLowerCase(); });
    l = TRANSITIONS.filter(function (t) { return l.indexOf(t) >= 0; });
    return l.length ? l : ['tiles'];
  }

  // ---- the save files ----
  function slotBase(n) { return n < 4 ? n * 8 : 4096 + (n - 4) * 8; } // n = 0-7
  function newSide() { return { mode: null, noBoss: 0, noFlightAssist: 0, done: 0, playSecs: 0, period: 0, saved: 0 }; }

  function Saves(ramName, ramBytes, sideBytes) {
    this.ramName = ramName;
    this.ram = new Int32Array(RAM_INTS);
    if (ramBytes) {
      var n = Math.min(RAM_INTS, ramBytes.length >> 2), dv = new DataView(ramBytes.buffer, ramBytes.byteOffset, n * 4);
      for (var i = 0; i < n; i++) this.ram[i] = dv.getInt32(i * 4, true);
    }
    this.side = [];
    for (var s = 0; s < SLOTS; s++) this.side.push(newSide());
    this.last = 0; // 1-8
    if (sideBytes) this.parseSide(new TextDecoder().decode(sideBytes));
  }
  Saves.load = async function () {
    var ram = await Host.read(GAME, RAM), name = RAM;
    if (!ram) {
      ram = await Host.read(GAME, OLD_RAM);
      if (ram) name = OLD_RAM;
    }
    return new Saves(name, ram, await Host.read(GAME, SIDE));
  };
  Saves.prototype = {
    used: function (n) { return n >= 0 && n < SLOTS && this.ram[slotBase(n) + 3] > 0; },
    parseSide: function (text) {
      var cur = null, front = true, self = this;
      text.split(/\r?\n/).forEach(function (line) {
        line = line.trim();
        if (!line || line[0] === ';' || line[0] === '#') return;
        if (line[0] === '[') {
          var m = /^\[Slot([1-8])\]/.exec(line);
          front = line === '[Front]';
          cur = m ? self.side[m[1] - 1] : null;
          return;
        }
        var eq = line.indexOf('=');
        if (eq <= 0) return;
        var k = line.slice(0, eq), v = line.slice(eq + 1).trim(), i = parseInt(v, 10) || 0;
        if (front && k === 'LastSlot') self.last = i >= 1 && i <= SLOTS ? i : 0;
        if (!cur) return;
        if (k === 'Mode') cur.mode = modeId(v);
        else if (k === 'PlayTime') cur.playSecs = i;
        else if (k === 'LastPeriod') cur.period = i;
        else if (k === 'LastSaved') cur.saved = i;
        else if (k === 'Completed') cur.done = i ? 1 : 0;
        else if (k === 'NoBoss') cur.noBoss = i ? 1 : 0;
        else if (k === 'NoFlightAssist') cur.noFlightAssist = i ? 1 : 0;
      });
    },
    slot: function (n) {
      if (!this.used(n)) return null;
      var r = this.ram.subarray(slotBase(n), slotBase(n) + 8), d = this.side[n];
      var pos = r[3] - 1, special = pos >= 80;
      if (special) pos -= 80;
      var end = pos >= 70, bits = r[4] & 0x7f, stones = 0;
      for (var i = 0; i < 7; i++) stones += bits >> i & 1;
      var act = end ? 3 : (pos % 10 >> 2) + 1;
      return {
        zone: end ? 'mm' : ZONES[pos / 10 | 0], act: act,
        // act 3 has two versions only, the position says which; else the period the last save was made in
        period: act === 3 ? (!end && pos % 10 === 9 ? 'bad' : 'good') : PERIODS[d.period] || 'present',
        char: CHARS[r[0]] || 'sonic', buddy: null, lives: r[1], emeralds: stones, superEmeralds: 0, score: r[2],
        done: !!d.done || end, mode: d.mode || 'rings', cart: null,
        emeraldBits: bits, special: special, noBoss: d.noBoss, playTime: d.playSecs, saved: d.saved
      };
    },
    clear: function (n) {
      this.ram.set([0, 3, 0, 0, 0, 0, 0, 0], slotBase(n));
      this.side[n] = newSide();
      if (this.last === n + 1) this.last = 0;
    },
    ramBytes: function () {
      var b = new Uint8Array(RAM_INTS * 4), dv = new DataView(b.buffer);
      for (var i = 0; i < RAM_INTS; i++) dv.setInt32(i * 4, this.ram[i], true);
      return b;
    },
    sideBytes: function () { // TFFront.cpp SideWrite
      var o = '; TimeFlash save slots (#36): the TimeFlash fields of the game\'s own save slots in SData.bin.\n[Front]\nLastSlot=' + this.last + '\nVersion=1\n';
      for (var n = 0; n < SLOTS; n++) {
        if (!this.used(n)) continue;
        var d = this.side[n];
        o += '[Slot' + (n + 1) + ']\n' + (d.mode ? 'Mode=' + d.mode + '\n' : '') + (d.noBoss ? 'NoBoss=1\n' : '') + (d.noFlightAssist ? 'NoFlightAssist=1\n' : '') +
          'PlayTime=' + d.playSecs + '\nLastPeriod=' + d.period + '\nLastSaved=' + d.saved + '\n' + (d.done ? 'Completed=1\n' : '');
      }
      return new TextEncoder().encode(o);
    }
  };

  // ---- settings.ini ----
  function setKey(ini, section, key, value) {
    var re = new RegExp('^' + key + '=.*$', 'm'), line = key + '=' + value;
    if (re.test(ini)) return ini.replace(re, function () { return line; });
    return ini.replace(new RegExp('^\\[' + section + '\\][^\\n]*\\n', 'm'), function (m) { return m + line + '\n'; });
  }
  function settings(ini, nativeStart, tails, original, o, width) {
    var tf = {
      GameMode: modeId(o.mode) || 'rings', TransitionStyle: transitionList(o.transitions).join(','), TransitionSpeed: SPEEDS[pick(SPEEDS, o.transitionSpeed)],
      CameraStyle: CAMERAS[pick(CAMERAS, o.camera)], JumpSound: JUMPS[pick(JUMPS, o.jumpSound)], JumpVolume: int(o.jump, 1, 100, 100),
      Zoom: int(o.zoom, 0, 2, 0), FastForwardSpeed: int(o.ffSpeed, 2, 8, 3), SkipActEnd: +o.skip ? 'true' : 'false',
      NoBoss: +o.noBoss ? 'true' : 'false', FlightCancel: +o.flightCancel ? 'true' : 'false',
      StartStage: 'Title', ClassicMenus: original ? 'true' : 'false', NativeFront: 'true', NativeStart: nativeStart, NativePlayer: tails ? 1 : 0,
      AppMenu: 'true', DebugKeys: 'false', KeyZoom: -1, KeyFastForward: -1, PadFastForward: -1
    }, k;
    for (k in tf) ini = setKey(ini, 'TimeFlash', k, tf[k]);
    ini = setKey(ini, 'Game', 'OriginalControls', pick(SPINS, o.spinStyle));
    ini = setKey(ini, 'Game', 'Soundtrack', OSTS[pick(OSTS, o.soundtrack)]);
    ini = setKey(ini, 'Game', 'DisableFocusPause', 2); // the app decides
    ini = setKey(ini, 'Audio', 'BGMVolume', (int(o.music, 0, 100, 100) / 100).toFixed(2));
    ini = setKey(ini, 'Audio', 'SFXVolume', (int(o.sfx, 0, 100, 100) / 100).toFixed(2));
    ini = setKey(ini, 'Window', 'ScreenWidth', width);
    ini = setKey(ini, 'Window', 'WindowScale', 3); // 720 lines: the zoomed-out picture (300 / 360 lines) keeps its pixels
    ini = setKey(ini, 'Window', 'DimLimit', -1);
    return ini;
  }

  async function download(url, progress, alive) {
    var res = await fetch(url);
    if (!res.ok) throw new Error('Data.rsdk could not be read (' + res.status + ')');
    var total = +res.headers.get('content-length') || 0;
    if (!res.body || !total) return new Uint8Array(await res.arrayBuffer());
    var buf = new Uint8Array(total), at = 0, r = res.body.getReader();
    for (;;) {
      var c = await r.read();
      if (c.done) break;
      if (!alive()) { r.cancel(); return null; }
      if (at + c.value.length > buf.length) { // compressed on the way: the length was not the file's
        var bigger = new Uint8Array(Math.max(buf.length * 2, at + c.value.length));
        bigger.set(buf); buf = bigger;
      }
      buf.set(c.value, at); at += c.value.length;
      progress(Math.min(1, at / total));
    }
    return buf.subarray(0, at);
  }

  function folderOf(l) {
    var z = ZONES.indexOf(l.zone), act = int(l.act, 1, 3, 1), p = Math.max(0, PERIODS.indexOf(l.period));
    if (z < 0) throw new Error('Sonic CD has no zone ' + l.zone);
    if (act === 3 && p < 2) p = 2; // act 3 is a Good or a Bad Future
    return 'R' + ZONE_DIGIT[z] + act + 'ABCD'[p];
  }

  // ---- a run ----
  async function start(iframe, what, options, hooks) {
    hooks = hooks || {};
    var o = Object.assign({}, DEFAULTS), k;
    for (k in options || {}) if (options[k] !== undefined && options[k] !== null) o[k] = options[k];
    var dead = false, failed = false;
    function call(name, a, b) { if (!dead && hooks[name]) hooks[name](a, b); }
    function fail(e) {
      if (failed || dead) return;
      failed = true;
      call('failed', e && e.message || String(e));
    }

    // what to start, as TimeFlash's NativeStart
    var original = !!what.original, slot = -1, keep = false, start = '', tails = false, saves = null;
    try {
      if (what.continue !== undefined) {
        slot = +what.continue;
        saves = await Saves.load();
        if (!saves.used(slot)) throw new Error('Save ' + (slot + 1) + ' is empty');
        start = 'continue ' + (slot + 1); keep = true;
        // the slot's own rules: what the app shows for it now
        if (options && options.noBoss !== undefined) saves.side[slot].noBoss = +options.noBoss ? 1 : 0;
        if (modeId(what.mode)) saves.side[slot].mode = modeId(what.mode);
      } else if (what.level) {
        tails = what.char === 'tails';
        o.mode = modeId(what.mode) || modeId(o.mode) || 'rings';
        start = 'nosave ' + o.mode + ' ' + folderOf(what.level);
      } else if (what.newGame !== undefined) {
        slot = +what.newGame; tails = what.char === 'tails';
        o.mode = modeId(what.mode) || modeId(o.mode) || 'rings';
        keep = slot >= 0 && slot < SLOTS;
        start = keep ? 'new ' + (slot + 1) + ' ' + o.mode + (tails ? ' tails' : '') : 'nosave ' + o.mode;
        if (keep) saves = await Saves.load();
      } else if (!original) throw new Error('Nothing to start');

      call('progress', 0, 'Loading Sonic CD');
      await new Promise(function (ok, no) {
        iframe.addEventListener('load', ok, { once: true });
        iframe.addEventListener('error', function () { no(new Error('The Sonic CD page could not be loaded')); }, { once: true });
        iframe.src = base + 'engine/cd/embed.html';
      });
    } catch (e) {
      fail(e);
      throw e;
    }
    var win = iframe.contentWindow, E = win.CdEmbed, M = win.Module;
    if (!E) {
      var missing = new Error('The Sonic CD page is missing');
      fail(missing);
      throw missing;
    }

    var running = false, paused = false, pad = 0, act = 0, over = false, timer = 0, endWhy = null;
    var seen = {}, queue = Promise.resolve(), writing = 0;

    // ---- saves: every file the engine has written goes to the host
    function stamp(n) {
      try { var st = M.FS.stat('/game/' + n); return st.mtime.getTime() + ':' + st.size; } catch (e) { return 'none'; }
    }
    function sync() {
      if (!keep || !running) return;
      FILES.forEach(function (n) {
        var s = stamp(n);
        if (s === seen[n] || s === 'none') return;
        seen[n] = s;
        var bytes = new Uint8Array(M.FS.readFile('/game/' + n)); // a copy that outlives the iframe
        writing++;
        queue = queue.then(function () { return Host.write(GAME, n, bytes); }).catch(function (e) {
          console.error('Sonic CD: ' + n + ' was not saved', e);
          if (seen[n] === s) seen[n] = 'again'; // the next tick tries it once more
        }).then(function () { writing--; });
      });
    }
    function tick() {
      sync();
      if (running && !paused && !over && +o.skip === 2 && M._tf_web_skip_kind() === 1) M._tf_web_skip(); // the end of an act, by itself
    }

    // ---- sound: the page has no clicks of its own, so a suspended context is woken by hand
    function audio() { return M.SDL2 && M.SDL2.audioContext; }
    function sound(on) {
      var c = audio();
      if (!c || c.state === 'closed') return;
      if (on && c.state !== 'running') c.resume().catch(function () {});
      if (!on && c.state === 'running') c.suspend().catch(function () {});
    }
    function sendPad() {
      if (!running || paused || over) return;
      M._tf_desktop_pad(pad | act);
      if (pad | act) sound(true);
    }
    function toPad(m) {
      var p = m & 15;
      if (m & 16) p |= PAD.jump;
      if (m & 32) p |= original && M._tf_desktop_info(1) === 0 ? PAD.future : PAD.jump; // in the original menus the second button goes back
      if (m & 64) p |= PAD.start;
      return p;
    }
    function info(n) { return M._tf_desktop_info(n); }

    var run = {
      canvas: E.canvas,
      buttons: function (m) { if (running) { pad = toPad(m); sendPad(); } },
      pause: function (on) {
        paused = !!on;
        if (!running || over) return;
        if (paused) M._tf_desktop_pad(0);
        M._tf_desktop_pause(paused ? 1 : 0);
        sound(!paused);
        if (!paused) sendPad();
      },
      set: function (name, v) {
        if (over) return false;
        if (name === 'shape') { E.setShape(v); return true; }
        if (name === 'noBoss') return +v === +o.noBoss; // a rule of the whole act: with the next start
        if (name === 'mode' && !modeId(v)) return false;
        if (!(name in DEFAULTS)) return false;
        var before = o[name], n = 0;
        o[name] = v;
        if (!running) return true;
        if (name === 'music') M._tf_web_set_music_volume(int(v, 0, 100, 100));
        else if (name === 'sfx') M._tf_web_set_sfx_volume(int(v, 0, 100, 100));
        else if (name === 'bossZoom') M._tf_web_set_boss_zoom(+v ? 1 : 0);
        else if (name === 'flightCancel') M._tf_web_set_flight_cancel(+v ? 1 : 0);
        else {
          if (name === 'transitions') transitionList(v).forEach(function (t) { n |= 1 << TRANSITIONS.indexOf(t); });
          else if (name === 'transitionSpeed') n = pick(SPEEDS, v);
          else if (name === 'soundtrack') n = pick(OSTS, v);
          else if (name === 'spinStyle') n = pick(SPINS, v);
          else if (name === 'camera') n = pick(CAMERAS, v);
          else if (name === 'jumpSound') n = pick(JUMPS, v);
          else if (name === 'mode') n = MODES.indexOf(modeId(v));
          else if (name === 'skip') n = +v ? 1 : 0;
          else if (name === 'jump') n = int(v, 1, 100, 100);
          else if (name === 'ffSpeed') n = int(v, 2, 8, 3);
          else n = int(v, 0, 2, 0); // zoom
          if (!M._tf_desktop_set(SET[name], n)) { o[name] = before; return false; } // a save keeps its mode
        }
        return true;
      },
      action: function (name, on) {
        if (!running || over) return false;
        if (name === 'skip') {
          if (!on || paused || !M._tf_web_skip_kind()) return false;
          M._tf_web_skip();
          return true;
        }
        if (name === 'map') {
          if (!on) return false;
          return E.openMap(function () { // closing it lets the loop go: only if the app has not paused it
            M._tf_desktop_pause(paused || over ? 1 : 0);
            sound(!paused && !over);
            window.focus();
            sendPad();
          });
        }
        if (name !== 'ff' && name !== 'past' && name !== 'present' && name !== 'future') return false;
        act = on ? act | PAD[name] : act & ~PAD[name];
        sendPad();
        return true;
      },
      state: function () {
        if (!running) return { inLevel: false, saving: writing > 0 };
        var z = info(2), list = info(1), bits = Math.max(0, info(8)) & 127, stones = 0, kind = over ? 0 : M._tf_web_skip_kind();
        for (var i = 0; i < 7; i++) stones += bits >> i & 1;
        return {
          inLevel: !over && !!info(0), zone: z >= 0 && list === 1 ? ZONES[z] : null, act: z >= 0 && list === 1 ? info(3) : 0,
          period: z >= 0 && list === 1 ? PERIODS[info(4)] : null, special: list === 2,
          char: CHARS[info(5)] || 'sonic', lives: info(6), rings: list === 1 ? info(7) : 0, score: info(14), emeralds: stones, emeraldBits: bits,
          mode: MODES[info(9)], machineDestroyed: info(10) > 0, hologramDestroyed: info(11) > 0, travelling: !!info(15),
          canSwap: false, canSkip: kind > 0, canSuper: false, canRestart: !over && !!info(0) && info(6) > 1, zoomHeld: !!M._tf_web_boss_zoom_held(),
          mapOpen: E.mapOpen(), paused: !!info(12), saving: writing > 0 || (keep && FILES.some(function (n) { var s = stamp(n); return s !== 'none' && s !== seen[n]; }))
        };
      },
      // the act again, a life less (the game's own pause menu does the same); goes on running
      restartLevel: function () {
        if (!running || over || !M._tf_desktop_restart()) return false;
        if (paused) run.pause(false);
        return true;
      },
      stop: async function () {
        if (dead) return queue;
        if (running) {
          over = true;
          E.closeMap();
          M._tf_desktop_leave();
          sync();
        }
        dead = true;
        clearInterval(timer);
        await queue;
        if (keep && running && FILES.some(function (n) { return seen[n] === 'again'; })) { sync(); await queue; }
        var c = audio();
        if (c && c.state !== 'closed') await c.close().catch(function () {});
      }
    };

    E.onFail = function (why) { fail(new Error('The Sonic CD engine stopped: ' + why)); };
    E.onProgress = function (p) { call('progress', 0.1 * p, 'Loading Sonic CD'); };
    E.onEnded = function (why) {
      if (over) return;
      over = true; endWhy = why;
      sound(false);
      sync();
      queue.then(function () { call('ended', endWhy); });
    };

    try {
      if (!(await Host.hasData(GAME))) throw new Error('Data.rsdk of Sonic CD is missing');
      var url = await Host.dataUrl(GAME);
      var got = await Promise.all([E.ready, download(url, function (p) { call('progress', 0.1 + 0.85 * p, 'Reading the game data'); }, function () { return !dead; })]);
      if (dead) return run;
      var FS = M.FS;
      FS.chdir('/game');
      FS.writeFile('/game/Data.rsdk', got[1], { canOwn: true });
      if (saves) {
        FS.writeFile('/game/' + saves.ramName, saves.ramBytes());
        FS.writeFile('/game/' + SIDE, saves.sideBytes());
      }
      E.setShape(o.shape);
      FS.writeFile('/game/settings.ini', settings(FS.readFile('/game/settings.ini', { encoding: 'utf8' }), start, tails, original, o, E.width()));
      FILES.forEach(function (n) { seen[n] = stamp(n); });
      M._tf_web_set_boss_zoom(+o.bossZoom ? 1 : 0);
      call('progress', 1, 'Starting');
      E.run();
      running = true;
      sound(true);
      if (paused) run.pause(true);
      timer = setInterval(tick, 200);
    } catch (e) {
      fail(e);
      throw e;
    }
    return run;
  }

  window.Desktop = window.Desktop || {};
  Desktop.games = Desktop.games || {};
  Desktop.games[GAME] = {
    slots: SLOTS,
    hasMap: true,
    hidden: ['sidekick', 'flightAssist', 'spindash'], // no second character; the spin dash is spinStyle
    later: ['noBoss'],
    noKeys: ['swap', 'super', 'pocket'],
    listSaves: async function () {
      var s = await Saves.load(), out = [];
      for (var n = 0; n < SLOTS; n++) out.push(s.slot(n));
      return out;
    },
    deleteSave: async function (n) {
      var s = await Saves.load();
      if (!s.used(n)) return;
      s.clear(n);
      await Host.write(GAME, s.ramName, s.ramBytes());
      await Host.write(GAME, SIDE, s.sideBytes());
    },
    start: start
  };
})();

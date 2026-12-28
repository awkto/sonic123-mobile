// SPDX-License-Identifier: MIT
// Sonic 1 and Sonic 2 (RSDKv4): saves and runs. The save file is the game's own SData.bin: 4 records of 32 bytes (character, lives, score,
// score bonus, stage, emeralds, special stage), then the game's settings and records. Slots 5-8 are four more records in SData-5-8.bin,
// as in the Android app: for a run in one of them the engine gets a file with those four in front, and what it writes is taken apart again.
(function () {
  'use strict';
  var FILE = 'SData.bin', MORE = 'SData-5-8.bin', RECORDS = 128, SIZE = 0x2000;
  var GAMES = {
    s1: { zones: ['ghz', 'mz', 'syz', 'lz', 'slz', 'sbz', 'fz'], first: [0, 3, 6, 9, 12, 15, 18], count: 19, specials: 6 },
    s2: { zones: ['ehz', 'cpz', 'arz', 'cnz', 'htz', 'mcz', 'ooz', 'mpz', 'scz', 'wfz', 'dez'], first: [0, 2, 4, 6, 8, 10, 12, 14, 17, 18, 19], count: 20, specials: 7 }
  };
  var CHARS = ['sonic', 'tails', 'knuckles', 'sonic'];
  function bits(n) { var c = 0; for (; n; n >>>= 1) c += n & 1; return c; }
  function sleep(ms) { return new Promise(function (r) { setTimeout(r, ms); }); }
  function same(a, b) { if (!a || !b || a.length !== b.length) return false; for (var i = 0; i < a.length; i++) if (a[i] !== b[i]) return false; return true; }
  function playerId(c, buddy) { return c === 'sonic' && buddy === 'tails' ? 3 : Math.max(0, CHARS.indexOf(c)); }

  function make(id) {
    var T = GAMES[id];
    /** a stage list position (0..) as zone and act */
    function place(pos) {
      var z = T.zones.length - 1;
      while (z > 0 && T.first[z] > pos) z--;
      return { zone: T.zones[z], act: pos - T.first[z] + 1 };
    }
    function record(b, o) {
      if (!b || b.length < o + 32) return null;
      var v = new DataView(b.buffer, b.byteOffset + o, 32), stage = v.getInt32(16, true), ch = v.getInt32(0, true);
      if (stage <= 0) return null;
      var special = stage >= 0x80, done = !special && stage > T.count;
      var p = special ? { zone: 'ss', act: Math.max(1, Math.min(T.specials, v.getInt32(24, true) + 1)) } : place(done ? T.count - 1 : stage - 1);
      return { zone: p.zone, act: p.act, char: CHARS[ch] || 'sonic', buddy: ch === 3 ? 'tails' : 'none', lives: v.getInt32(4, true), score: v.getInt32(8, true),
        emeralds: bits(v.getInt32(20, true) & 0x7F), done: done };
    }

    /** the game's file with progress, checked */
    async function gameData(progress) {
      var r = await fetch(Host.dataUrl(id));
      if (!r.ok) throw new Error('The game file is missing (' + r.status + ').');
      var total = +r.headers.get('Content-Length') || 0, rd = r.body.getReader(), parts = [], got = 0;
      for (;;) {
        var x = await rd.read();
        if (x.done) break;
        parts.push(x.value); got += x.value.length;
        progress(total ? got / total * .8 : .4, 'Reading the game file');
      }
      var b = new Uint8Array(await new Blob(parts).arrayBuffer());
      if (String.fromCharCode.apply(null, b.subarray(0, 6)) !== 'RSDKvB') throw new Error('This is not the 2013 version of the game (Data.rsdk).');
      return b;
    }
    /** the engine's page in the iframe, ready to boot */
    async function page(iframe) {
      await new Promise(function (res, rej) { iframe.onload = res; iframe.onerror = rej; iframe.src = 'engine/' + id + '/embed.html'; });
      var w = iframe.contentWindow;
      if (!w || !w.Embed) throw new Error('The engine of this game is not in this build.');
      return w;
    }
    function width(shape, w) {
      if (shape === '4:3') return 320;
      if (shape === '16:9') return 426;
      // fill: as wide as the window; the engine's buffers hold 1024 at the widest zoom (1.5x)
      return Math.max(320, Math.min(680, Math.round(240 * w.innerWidth / Math.max(1, w.innerHeight) / 2) * 2));
    }
    function runArgs(what, o) {
      var a = [];
      if (what.level) {
        var l = what.level;
        a.push('s123menu=1', 's123player=' + playerId(what.char, what.buddy));
        if (l.zone === 'ss') a.push('s123list=3', 's123stage=' + (l.act - 1));
        else a.push('s123stage=' + (T.first[T.zones.indexOf(l.zone)] + l.act - 1));
      } else if (what.continue !== undefined) a.push('s123slot=' + (what.continue & 3));
      else if (what.newGame >= 0) a.push('s123slot=' + (what.newGame & 3), 's123new=' + playerId(what.char, what.buddy));
      else if (!what.original) a.push('s123nosave=' + playerId(what.char, what.buddy));
      a.push('s123skip=' + o.skip, 's123zoom=' + o.zoom, 's123ffspeed=' + o.ffSpeed, 's123bosszoom=' + o.bossZoom, 's123sidekick=' + o.sidekick,
        's123musicvol=' + o.music, 's123sfxvol=' + o.sfx, 's123jumpvol=' + o.jump, 's123flightcancel=' + o.flightCancel);
      if (id === 's2') a.push('s123noflightassist=' + (o.flightAssist ? 0 : 1));
      if (id === 's1') a.push('s123spindash=' + o.spindash);
      return a.concat(o.args || []); // args: tests
    }

    async function start(iframe, what, o, hooks) {
      var slot = what.continue !== undefined ? what.continue : what.newGame, bank = slot >= 4, keep = slot >= 0 || !!what.original;
      var files = await Promise.all([gameData(hooks.progress), page(iframe), Host.read(id, FILE), Host.read(id, MORE)]);
      var data = files[0], w = files[1], main = files[2], more = files[3];
      hooks.progress(.9, 'Starting the game');
      // slots 5-8: their records in front of the rest of the file (a file the engine has not set up yet is all zeros: it does it then)
      var give = main;
      if (bank) {
        give = new Uint8Array(main || new Uint8Array(SIZE));
        give.set((more && more.length >= RECORDS ? more : new Uint8Array(RECORDS)).subarray(0, RECORDS), 0);
      }
      var M = await w.Embed.boot({ dir: id, data: data, save: give, width: width(o.shape, w), fill: o.shape === 'fill', filter: o.filter, zoom: o.zoom, args: runArgs(what, o) });
      data = files = null;

      var saved = record(give, (slot & 3) * 32), lead = what.char || saved && saved.char || 'sonic';
      var last = give, writing = null, over = false, map = false, paused = false, failed = '';
      /** the engine wrote its save: to the host */
      function sync() {
        if (!keep) return writing;
        var inside = w.Embed.save(), b = inside && new Uint8Array(inside); // our own array: one made in the iframe keeps its whole page in memory
        if (!b || same(b, last)) return writing;
        last = b;
        writing = (writing || Promise.resolve()).then(async function () {
          if (!bank) return Host.write(id, FILE, b);
          var rest = new Uint8Array(b);
          rest.set(main ? main.subarray(0, RECORDS) : new Uint8Array(RECORDS), 0);
          await Host.write(id, MORE, b.slice(0, RECORDS));
          await Host.write(id, FILE, rest);
        }).then(function () { failed = ''; }, function (e) { last = null; failed = e && e.message || 'write error'; console.warn(id + ' save', e); });
        return writing;
      }
      var timer = setInterval(function () {
        sync();
        if (!over && M._s123_menu_state() & 2) { over = true; hooks.ended(''); }
      }, 300);
      w.Embed.onError = function (m) { if (!over) { over = true; hooks.failed(m); } };

      // the level is up (its title card runs) before the shell hands the keys over
      for (var i = 0; i < 200 && !what.original && !over; i++) { if (M._s123_info(15) === 1 && M._s123_info(11) !== 0 && M._s123_info(4) > 0) break; await sleep(50); }
      hooks.progress(1, '');

      var LIVE = {
        music: function (v) { M._s123_set_music_volume(v); }, sfx: function (v) { M._s123_set_sfx_volume(v); }, jump: function (v) { M._s123_set_jump_volume(v); },
        zoom: function (v) { M._s123_set_zoom(v); w.Embed.zoom(v); }, bossZoom: function (v) { M._s123_set_boss_zoom(v); }, flightCancel: function (v) { M._s123_set_flight_cancel(v); },
        flightAssist: function (v) { M._s123_set_no_flight_assist(v ? 0 : 1); }, spindash: function (v) { M._s123_set_spindash(v); }, ffSpeed: function (v) { M._s123_set_ff_speed(v); },
        skip: function (v) { M._s123_set_skip_mode(v); }, sidekick: function (v) { M._s123_set_sidekick_mode(v); }, filter: function (v) { w.Embed.filter(v); return true; }
      };
      return {
        canvas: w.document.getElementById('canvas'),
        module: M, // tests
        buttons: function (m) { M._s123_set_pad(m & 127); },
        pause: function (on) { paused = !!on; if (!map) M._s123_map_pause(on ? 1 : 0); },
        set: function (k, v) { if (!LIVE[k]) return false; var r = LIVE[k](v); return r === undefined ? true : r; },
        action: async function (k, on) {
          if (k === 'ff') M._s123_set_ff_held(on ? 1 : 0);
          else if (k === 'swap' && on) M._s123_swap_character();
          else if (k === 'skip' && on) M._s123_request_skip();
          else if (k === 'map' && on) {
            if (map || !M._s123_map_in_stage()) return false;
            map = true;
            M._s123_map_pause(1);
            w.Embed.openMap(function () { map = false; M._s123_map_pause(paused ? 1 : 0); });
            return true;
          }
        },
        state: function () {
          var list = M._s123_info(4), pos = M._s123_info(5), st = M._s123_state(), p = list === 3 ? { zone: 'ss', act: pos + 1 } : place(pos);
          return { inLevel: list === 1 && M._s123_info(11) !== 0, zone: list === 1 || list === 3 ? p.zone : '', act: p.act, char: st & 128 ? 'tails' : lead, lives: M._s123_info(3), rings: M._s123_info(28),
            emeralds: bits(M._s123_emeralds() & 0x7F), canSwap: !!(st & 64), canSkip: !!(st & 8), canSuper: false, zoomHeld: !!(st & 1 << 18), saving: !!failed, mapOpen: map };
        },
        restartLevel: function () { M._s123_menu_restart(); },
        stop: async function () {
          over = true;
          clearInterval(timer);
          M._s123_map_pause(1);
          await sync();
          if (failed) { await sync(); if (failed) throw new Error(failed); }
        }
      };
    }

    return {
      slots: 8, hasMap: true, hidden: id === 's1' ? ['sidekick', 'flightAssist'] : ['spindash'], // Sonic 1 has no second character
      noKeys: id === 's1' ? ['swap', 'super', 'pocket'] : ['super', 'pocket'], // (Super Sonic is a second jump here)
      listSaves: async function () {
        var a = await Host.read(id, FILE), b = await Host.read(id, MORE), r = [];
        for (var i = 0; i < 8; i++) r.push(record(i < 4 ? a : b, (i & 3) * 32));
        return r;
      },
      deleteSave: async function (slot) {
        var n = slot < 4 ? FILE : MORE, b = await Host.read(id, n);
        if (!b) return;
        b = new Uint8Array(b);
        b.fill(0, (slot & 3) * 32, (slot & 3) * 32 + 32);
        await Host.write(id, n, b);
      },
      start: start,
      /** the level map of an act without playing: the engine loads the act, parked and silent */
      browseMap: async function (iframe, at, hooks) {
        var r = await Promise.all([gameData(hooks.progress), page(iframe)]), w = r[1];
        hooks.progress(.9, 'Loading the act');
        var M = await w.Embed.boot({ dir: id, data: r[0], width: 424, args: ['s123menu=1', 's123stage=0', 's123musicvol=0', 's123sfxvol=0'] });
        await w.Embed.browse(T.first[T.zones.indexOf(at.zone)] + at.act - 1, hooks.closed);
        return { canvas: w.document.getElementById('canvas'), module: M, buttons: function () {}, pause: function () {}, set: function () { return false; }, action: function () {}, state: function () { return { mapOpen: true }; }, stop: async function () {} };
      }
    };
  }

  window.Desktop = window.Desktop || { games: {} };
  Desktop.games.s1 = make('s1');
  Desktop.games.s2 = make('s2');
})();

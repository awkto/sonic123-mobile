// SPDX-License-Identifier: MIT
// Host: files, game data and the window. In Electron the preload script (main/preload.js) does the work with real files; in a browser
// saves and picked game data live in IndexedDB, and game data is first looked for at data/<game>/<file> on the server.
(function () {
  'use strict';
  var E = window.DesktopHost; // main/preload.js
  var FILE = { s1: 'Data.rsdk', s2: 'Data.rsdk', cd: 'Data.rsdk', mania: 'Data.rsdk', s3k: 'Sonic_Knuckles_wSonic3.bin' };
  var base = new URL(new URLSearchParams(location.search).get('data') || 'data/', location.href).href;
  var urls = {}, tail = {};
  /** writes of one file one after the other, so the last one wins */
  function queued(key, fn) { var p = (tail[key] || Promise.resolve()).catch(function () {}).then(fn); tail[key] = p; return p; }

  var dbp;
  function db() {
    return dbp || (dbp = new Promise(function (res, rej) {
      var r = indexedDB.open('sonic-classics-desktop', 1);
      r.onupgradeneeded = function () { r.result.createObjectStore('files'); };
      r.onsuccess = function () { res(r.result); };
      r.onerror = function () { rej(r.error); };
    }));
  }
  function idb(mode, fn) {
    return db().then(function (d) {
      return new Promise(function (res, rej) {
        var t = d.transaction('files', mode), q = fn(t.objectStore('files'));
        t.oncomplete = function () { res(q.result); };
        t.onerror = t.onabort = function () { rej(t.error); };
      });
    });
  }

  var web = {
    read: function (g, n) { return idb('readonly', function (s) { return s.get(g + '/' + n); }).then(function (b) { return b || null; }); },
    write: function (g, n, b) { return idb('readwrite', function (s) { return s.put(b, g + '/' + n); }); },
    remove: function (g, n) { return idb('readwrite', function (s) { return s.delete(g + '/' + n); }); },
    list: function (g) { return idb('readonly', function (s) { return s.getAllKeys(); }).then(function (k) { return k.filter(function (x) { return x.indexOf(g + '/') === 0; }).map(function (x) { return x.slice(g.length + 1); }); }); },
    hasData: async function (g, extra) {
      if (extra) { try { return (await fetch(base + g + '/' + extra, { method: 'HEAD' })).ok; } catch (e) { return false; } }
      if (urls[g]) return true;
      var u = base + g + '/' + FILE[g];
      try { var r = await fetch(u, { method: 'HEAD' }); if (r.ok) { urls[g] = u; return true; } } catch (e) { /* no server data */ }
      var b = await web.read('data', g);
      if (b) urls[g] = URL.createObjectURL(b);
      return !!b;
    },
    pickData: function (g) {
      return new Promise(function (res) {
        var i = document.createElement('input');
        i.type = 'file';
        i.oncancel = function () { res(null); };
        i.onchange = async function () {
          var f = i.files[0], bad = f ? await check(g, f) : 'No file';
          if (bad) return res({ error: bad });
          await idb('readwrite', function (s) { return s.put(f, 'data/' + g); });
          urls[g] = URL.createObjectURL(f);
          res({ added: [g] });
        };
        i.click();
      });
    }
  };
  /** a wrong file is refused here already: '' or what is wrong (main/data.js checks more in the app) */
  async function check(g, f) {
    var h = new Uint8Array(await f.slice(0, 0x110).arrayBuffer()), t = String.fromCharCode.apply(null, h.slice(0, 6));
    if (g === 's1' || g === 's2') return t === 'RSDKvB' ? '' : 'That is not the 2013 version of the game (Data.rsdk).';
    if (g === 'mania') return t.slice(0, 5) === 'RSDKv' && t[5] === '5' ? '' : 'That is not Sonic Mania\'s Data.rsdk.';
    if (g === 's3k') return f.size === 0x400000 ? '' : 'That is not the Sonic 3 & Knuckles ROM (4 MB).';
    return t.slice(0, 4) === 'RSDK' ? 'That Data.rsdk belongs to another game.' : '';
  }

  window.Host = {
    electron: !!E,
    file: FILE,
    read: function (g, n) { return (E || web).read(g, n).then(function (b) { return b ? new Uint8Array(b) : null; }); },
    write: function (g, n, b) { var c = new Uint8Array(b); return queued(g + '/' + n, function () { return (E || web).write(g, n, c); }); },
    remove: function (g, n) { return queued(g + '/' + n, function () { return (E || web).remove(g, n); }); },
    list: function (g) { return (E || web).list(g); },
    /** extra: another file in the game's data folder, like A.I.R.'s audioremaster.bin */
    hasData: function (g, extra) { return (E || web).hasData(g, extra); },
    dataUrl: function (g, extra) { return E ? new URL('data/' + g + '/' + (extra || FILE[g]), location.href).href : !extra && urls[g] || base + g + '/' + (extra || FILE[g]); },
    /** the player picks a game's file: null (cancelled), {added: [ids]} or {error} */
    pickData: function (g) { return (E || web).pickData(g); },
    /** Electron only: a folder searched for all games' files; the folder the files are kept in; the art tool */
    pickFolder: E && E.pickFolder,
    openDataFolder: E && E.openDataFolder,
    makeArt: E && E.makeArt,
    canMakeArt: function () { return E ? E.canMakeArt() : Promise.resolve(false); },
    setFullscreen: function (on) {
      if (E) return E.setFullscreen(!!on);
      var p = on ? document.documentElement.requestFullscreen() : document.fullscreenElement ? document.exitFullscreen() : Promise.resolve();
      return p.catch(function () {});
    },
    isFullscreen: function () { return E ? E.isFullscreen() : !!document.fullscreenElement; },
    /** cb() before the window closes: the shell saves, then calls quit() */
    onClosing: function (cb) { if (E) E.onClosing(cb); else window.addEventListener('pagehide', cb); },
    onFullscreen: function (cb) { if (E) E.onFullscreen(cb); else document.addEventListener('fullscreenchange', function () { cb(!!document.fullscreenElement); }); },
    quit: function () { if (E) return E.quit(); window.close(); }
  };
})();

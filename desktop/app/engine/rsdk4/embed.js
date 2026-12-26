// SPDX-License-Identifier: MIT
// The page around the RSDKv4 engine in the desktop app: one run per page load. The adapter (games/s1.js) calls Embed.boot; input comes
// only through the engine's exports, so the engine sees no keys, mouse, touch or gamepads of its own.
(function () {
  'use strict';
  var canvas = document.getElementById('canvas'), map = null, opt = null, dir = '/', aspect = 16 / 9, pads = navigator.getGamepads ? navigator.getGamepads.bind(navigator) : function () { return []; };
  navigator.getGamepads = function () { return map ? pads() : []; }; // the map view reads them, SDL must not
  ['keydown', 'keyup', 'keypress', 'mousedown', 'mouseup', 'mousemove', 'wheel', 'touchstart', 'touchmove', 'touchend', 'touchcancel', 'gamepadconnected', 'gamepaddisconnected', 'focus', 'blur', 'visibilitychange', 'beforeunload'].forEach(function (t) {
    window.addEventListener(t, function (e) {
      if (map && /^key/.test(t)) {
        if (t === 'keydown') { if (e.key === 'Escape' || e.key === 'm' || e.key === 'M') map.close(); else map.key(e); e.preventDefault(); }
      } else if (map && /^(mouse|wheel|touch)/.test(t)) return; // the map's own pointer handling
      e.stopImmediatePropagation();
    }, { capture: true, passive: false });
  });

  function fit() {
    var W = innerWidth, H = innerHeight, w = Math.min(W, H * aspect), h = w / aspect, s = canvas.style;
    if (opt && opt.fill && Math.abs(W / H - aspect) < .02) { w = W; h = H; } // the engine's width is even: a pixel or two at the sides
    if (opt && opt.filter === 'smooth') { // drawn at 2x or 3x and scaled by the browser, which smooths
      var lines = (opt.zoom ? 720 : 480) / devicePixelRatio;
      s.width = lines * w / h + 'px'; s.height = lines + 'px';
      s.transform = 'translate(-50%,-50%) scale(' + h / lines + ')';
    } else { s.width = w + 'px'; s.height = h + 'px'; s.transform = 'translate(-50%,-50%)'; }
  }
  addEventListener('resize', fit);

  // Emscripten's GL emulation prints a notice through console.error
  var error = console.error.bind(console);
  console.error = function (m) { return typeof m === 'string' && m.indexOf('WARNING: using emscripten GL') === 0 ? console.warn(m) : error.apply(console, arguments); };
  function oops(m) { if (window.Embed.onError) window.Embed.onError(m); }

  var ready, runtime = new Promise(function (r) { ready = r; });
  var M = window.Module = {
    canvas: canvas,
    print: function (t) { if (/[?&]log/.test(top.location.search)) console.log(t); },
    printErr: function (t) { console.warn(t); },
    onAbort: function (w) { oops('The game stopped: ' + w); },
    onRuntimeInitialized: function () { ready(); }
  };
  addEventListener('error', function (e) { if (e.message) oops('The game stopped: ' + e.message); });

  window.Embed = {
    onError: null,
    boot: async function (o) {
      opt = o;
      aspect = o.width / 240;
      fit();
      await new Promise(function (res, rej) { var s = document.createElement('script'); s.src = 'RSDKv4.js'; s.onload = res; s.onerror = function () { rej(new Error('The engine of this game is not in this build.')); }; document.body.appendChild(s); });
      await runtime;
      dir = '/' + o.dir;
      M.FS.mkdir(dir);
      M.FS.chdir(dir);
      M.FS.writeFile('Data.rsdk', o.data);
      if (o.save) M.FS.writeFile('SData.bin', o.save);
      M.FS.writeFile('settings.ini', ['[Dev]', 'DevMenu=false', 'EngineDebugMode=false', 'StartingCategory=255', 'StartingScene=255', 'DataFile=Data.rsdk', '[Game]', 'Language=0', 'GameType=0', 'DisableFocusPause=3',
        '[Window]', 'FullScreen=false', 'VSync=false', 'WindowScale=2', 'ScreenWidth=' + o.width, 'RefreshRate=60', 'DimLimit=-1', ''].join('\n'));
      M.callMain(o.args);
      return M;
    },
    /** the save file as the engine has it, null when there is none yet */
    save: function () { try { return M.FS.readFile(dir + '/SData.bin').slice(); } catch (e) { return null; } },
    zoom: function (z) { opt.zoom = z; fit(); },
    filter: function (f) { opt.filter = f; fit(); },
    openMap: function (closed) {
      map = new S123MapView({ M: M, onClose: function () { map = null; closed(); } });
      map.open().catch(function (e) { console.warn('map', e); if (map) map.close(); });
    },
    browse: async function (pos, closed) {
      function until(f) { return new Promise(function (res, rej) { var t0 = Date.now(), t = setInterval(function () { if (f()) { clearInterval(t); res(); } else if (Date.now() - t0 > 60000) { clearInterval(t); rej(new Error('The act did not load.')); } }, 30); }); }
      await until(function () { return M._s123_map_ready(); });
      M._s123_map_mute();
      M._s123_map_load(pos);
      await until(function () { return M._s123_map_status(); });
      map = new S123MapView({ M: M, onClose: function () { map = null; closed(); } });
      await map.open();
    }
  };
})();

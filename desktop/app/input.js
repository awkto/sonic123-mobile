// SPDX-License-Identifier: MIT
// Input: keyboard and gamepads. In a game it turns the bound keys and buttons into the held button mask and actions; in the menus it
// reports gamepad moves (the keyboard's are in shell.js). Bindings are key codes (places on the keyboard) and standard gamepad buttons.
(function () {
  'use strict';
  var UP = 1, DOWN = 2, LEFT = 4, RIGHT = 8;
  var BITS = { jump: 16, jump2: 32, super: 128 };
  // id, name, keys, gamepad button
  var ROWS = [
    ['move', 'Move', ['ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown'], [14, 15, 12, 13]], ['jump', 'Jump', 'KeyZ', 0], ['jump2', 'Second jump', 'KeyX', 1],
    ['swap', 'Swap character', 'KeyT', 3], ['super', 'Super', 'KeyC', 2], ['pocket', 'Pocket shield', 'KeyG', 6], ['ff', 'Fast-forward (hold)', 'KeyF', 7], ['skip', 'Skip', 'Enter', 8],
    ['zoom', 'Zoom', 'KeyV', 4], ['map', 'Level map', 'KeyM', 5], ['pause', 'Pause', 'Escape', 9], ['full', 'Full screen', 'F11', null]
  ];
  // Sonic CD has its own set: no Super, and its Future button is the others' map button
  var CD = ROWS.slice(0, 4).concat([['past', 'Past', 'KeyA', 6], ['present', 'Present', 'KeyS', 2], ['future', 'Future', 'KeyD', 5]], ROWS.slice(5).map(function (r) {
    return r[0] === 'map' ? ['map', r[1], r[2], null] : r;
  }));
  var MOVES = ['left', 'right', 'up', 'down'];
  var PADS = [
    ['A', 'B', 'X', 'Y', 'LB', 'RB', 'LT', 'RT', 'View', 'Menu', 'L3', 'R3', 'Up', 'Down', 'Left', 'Right', 'Guide'],
    ['Cross', 'Circle', 'Square', 'Triangle', 'L1', 'R1', 'L2', 'R2', 'Create', 'Options', 'L3', 'R3', 'Up', 'Down', 'Left', 'Right', 'PS'],
    ['B', 'A', 'Y', 'X', 'L', 'R', 'ZL', 'ZR', '−', '+', 'L3', 'R3', 'Up', 'Down', 'Left', 'Right', 'Home']
  ];
  var KEYNAME = { ArrowLeft: '←', ArrowRight: '→', ArrowUp: '↑', ArrowDown: '↓', Escape: 'Esc', Space: 'Space', ShiftLeft: 'Left Shift', ShiftRight: 'Right Shift', ControlLeft: 'Left Ctrl',
    ControlRight: 'Right Ctrl', AltLeft: 'Left Alt', AltRight: 'Right Alt', Backquote: '`', Minus: '-', Equal: '=', BracketLeft: '[', BracketRight: ']', Semicolon: ';', Quote: "'", Comma: ',', Period: '.', Slash: '/', Backslash: '\\' };
  var layout = null;
  if (navigator.keyboard && navigator.keyboard.getLayoutMap) navigator.keyboard.getLayoutMap().then(function (m) { layout = m; }, function () {});

  var own = { all: {}, cd: {} }, changed = function () {};
  function rows(game) { return game === 'cd' ? CD : ROWS; }
  function scope(game) { return own[game === 'cd' ? 'cd' : 'all']; }
  /** col 0 keys, 1 gamepad: what an action is bound to (null = nothing) */
  function get(game, id, col) {
    var o = scope(game)[id];
    if (o && o[col] !== undefined) return o[col];
    var r = rows(game).filter(function (x) { return x[0] === id; })[0];
    return r ? r[2 + col] : null;
  }
  function put(game, id, col, v) { var s = scope(game); (s[id] = s[id] || {})[col] = v; }
  /** binds and takes the key or button away from the action that had it; returns that action's name */
  function set(game, id, col, v) {
    var taken = '';
    if (v !== null) rows(game).forEach(function (r) {
      if (r[0] === id) return;
      var b = get(game, r[0], col), hit = Array.isArray(b) ? b.indexOf(v) >= 0 || Array.isArray(v) && b.some(function (x) { return v.indexOf(x) >= 0; }) : b !== null && (Array.isArray(v) ? v.indexOf(b) >= 0 : b === v);
      if (hit) { put(game, r[0], col, null); taken = r[1]; }
    });
    put(game, id, col, v);
    changed();
    return taken;
  }
  function keyName(c) {
    if (KEYNAME[c]) return KEYNAME[c];
    var l = layout && layout.get(c);
    if (l) return l.toUpperCase();
    return c.replace(/^(Key|Digit)/, '').replace(/^Numpad/, 'Num ');
  }
  function label(game, id, col, style) {
    var b = get(game, id, col);
    if (b === null) return '';
    if (id === 'move' && col === 1) return String(b) === '14,15,12,13' ? 'D-pad / stick' : b.map(function (x) { return PADS[style][x]; }).join(' ');
    var f = col ? function (x) { return PADS[style][x] || 'Button ' + (x + 1); } : keyName;
    return Array.isArray(b) ? b.map(f).join(' ') : f(b);
  }

  // ---------------------------------------------------------------- what is held now
  var keys = {}, ignore = {}, game = null, hooks = null, mask = 0, act = {}, menu = null, cap = null, padPrev = {}, rep = null, padOn = false;
  function pads() { return navigator.getGamepads ? [].filter.call(navigator.getGamepads(), function (p) { return p && p.connected !== false; }) : []; }
  /** all gamepads as one: {button index: true}; the left stick counts as the d-pad */
  function padState() {
    var s = {};
    pads().forEach(function (p) {
      for (var i = 0; i < p.buttons.length; i++) if (p.buttons[i].pressed || p.buttons[i].value > .4) s[i] = true;
      var x = p.axes[0] || 0, y = p.axes[1] || 0;
      if (x < -.4) s.l = true; if (x > .4) s.r = true; if (y < -.4) s.u = true; if (y > .4) s.d = true;
    });
    return s;
  }
  function apply(pad) {
    // a key or button still held from the menu counts only after it was let go
    Object.keys(ignore).forEach(function (k) { if (k[0] === 'p' ? !pad[k.slice(1)] : !keys[k.slice(1)]) delete ignore[k]; });
    function k(c) { return c !== null && keys[c] && !ignore['k' + c]; }
    function b(i) { return i !== null && pad[i] && !ignore['p' + i]; }
    var mk = get(game, 'move', 0) || [], mp = get(game, 'move', 1) || [], st = ['l', 'r', 'u', 'd'], bit = [LEFT, RIGHT, UP, DOWN], m = 0;
    for (var i = 0; i < 4; i++) if (k(mk[i] || null) || b(mp[i] === undefined ? null : mp[i]) || b(st[i])) m |= bit[i];
    if ((m & 12) === 12) m &= ~12;
    if ((m & 3) === 3) m &= ~3;
    var fire = [];
    rows(game).forEach(function (r) {
      var id = r[0];
      if (id === 'move') return;
      var on = !!(k(get(game, id, 0)) || b(get(game, id, 1)));
      if (on && BITS[id]) m |= BITS[id];
      if (on !== !!act[id]) { act[id] = on; if (id !== 'jump' && id !== 'jump2') fire.push([id, on]); }
    });
    if (m !== mask) { mask = m; hooks.buttons(m); }
    fire.forEach(function (f) { if (hooks) hooks.action(f[0], f[1]); });
  }
  function letGo() {
    if (mask && hooks) hooks.buttons(0);
    mask = 0;
    Object.keys(act).forEach(function (id) { if (act[id] && hooks) hooks.action(id, false); act[id] = false; });
  }
  function menuPad(pad, now) {
    var D = { u: 'up', d: 'down', l: 'left', r: 'right', 12: 'up', 13: 'down', 14: 'left', 15: 'right', 0: 'ok', 1: 'back', 2: 'x', 3: 'y', 4: 'prev', 5: 'next', 9: 'ok' };
    var dir = null;
    Object.keys(pad).forEach(function (i) {
      if (D[i] && !padPrev[i]) { if (/[udlr]|1[2-5]/.test(i)) rep = { d: D[i], t: now + 380 }; menu(D[i]); }
      if (rep && D[i] === rep.d) dir = rep.d;
    });
    if (rep && !dir) rep = null;
    if (rep && now > rep.t) { rep.t = now + 110; menu(rep.d); }
  }
  function frame(now) {
    requestAnimationFrame(frame);
    if (!pads().length && !padOn) return;
    var pad = padState();
    padOn = Object.keys(pad).length > 0;
    if (cap && cap.col === 1) {
      var hit = Object.keys(pad).filter(function (i) { return !padPrev[i] && !isNaN(i); })[0];
      padPrev = pad;
      if (hit !== undefined) captured(+hit);
      return;
    }
    if (hooks) apply(pad);
    else if (menu && document.hasFocus()) menuPad(pad, now);
    padPrev = pad;
  }
  requestAnimationFrame(frame);

  function captured(v) {
    var c = cap;
    if (c.id === 'move' && v !== null) {
      if (c.got.indexOf(v) < 0) c.got.push(v);
      if (c.got.length < 4) return c.step(MOVES[c.got.length]);
      v = c.got;
    }
    cap = null;
    c.done(set(c.game, c.id, c.col, v));
  }
  window.addEventListener('keydown', function (e) {
    keys[e.code] = true;
    if (cap) {
      e.preventDefault(); e.stopImmediatePropagation();
      if (e.repeat) return;
      if (e.code === 'Escape' && !(cap.id === 'pause' && cap.col === 0)) { var c = cap; cap = null; return c.done(''); }
      if (e.code === 'Backspace') return captured(null);
      if (cap.col === 0) captured(e.code);
      return;
    }
    if (hooks) { e.preventDefault(); e.stopImmediatePropagation(); if (!e.repeat) apply(padState()); }
  }, true);
  window.addEventListener('keyup', function (e) {
    delete keys[e.code];
    if (hooks) { e.preventDefault(); e.stopImmediatePropagation(); apply(padState()); }
  }, true);
  window.addEventListener('blur', function () { keys = {}; if (hooks) letGo(); });

  window.Input = {
    rows: rows, label: label,
    /** the key code an action has */
    code: function (game, id) { return get(game, id, 0); },
    load: function (o, cb) { if (o) { own.all = o.all || {}; own.cd = o.cd || {}; } changed = cb; },
    dump: function () { return own; },
    reset: function (game) { if (game === 'cd') own.cd = {}; else own.all = {}; changed(); },
    /** the next key (col 0) or gamepad button (col 1) is bound to the action; step(name) for the four directions */
    capture: function (game, id, col, step, done) { cap = { game: game, id: id, col: col, got: [], step: step, done: done }; },
    capturing: function () { return !!cap; },
    /** h.buttons(mask) and h.action(id, on) from now on; null: back to the menus */
    play: function (g, h) {
      if (hooks) letGo();
      hooks = h; game = g; mask = 0; act = {};
      ignore = {};
      var pad = padState();
      Object.keys(keys).forEach(function (k) { ignore['k' + k] = true; });
      Object.keys(pad).forEach(function (k) { ignore['p' + k] = true; });
      padPrev = pad;
    },
    onMenu: function (cb) { menu = cb; },
    rumble: function (ms, strength) {
      pads().forEach(function (p) { if (p.vibrationActuator) p.vibrationActuator.playEffect('dual-rumble', { duration: ms, strongMagnitude: strength, weakMagnitude: strength }).catch(function () {}); });
    }
  };
})();

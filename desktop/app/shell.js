// SPDX-License-Identifier: MIT
// The menus and the running game: every screen is built from tables.js, the saves the adapters read (Desktop.games) and the settings.
(function () {
  'use strict';
  var app = document.getElementById('app'), stage = document.getElementById('stage'), G = window.GAMES, C = window.COMMON, FT = {}, V = {};
  var D = window.Desktop = window.Desktop || { games: {} };
  D.games = D.games || {};
  var S = { g: 0, scr: 'home', slot: 0, z: 0, a: 1, per: 'present', wait: '', step: '', del: false, msg: '' };
  var X = {}; // per game: {saves, data, art}
  var LAST = {}; // per game: the slot played last
  var R = null; // the running game: {game, what, run, iframe, map, state, ...}
  var TABS = [['saves', 'Saves'], ['levels', 'Level select'], ['options', 'Options'], ['controls', 'Controls']];
  G.forEach(function (x) { X[x.id] = { saves: [null, null, null, null, null, null, null, null], data: false }; });
  function esc(s) { return String(s).replace(/[&<>"]/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]; }); }
  function g() { return G[S.g]; }
  function ad() { var a = D.games[g().id]; return a && a.ready !== false ? a : null; }

  // ---------------------------------------------------------------- the games' bitmap fonts, sized in rem (1rem = 8 font pixels at scale 2)
  function bm(text, font, s) {
    var f = FT[g().id] && FT[g().id][font], up = String(text).toUpperCase().replace(/'/g, '').replace(/&/g, 'AND'), out = '', u = (s || 2) / 16;
    if (!f) return '<b class="t">' + esc(text) + '</b>';
    if (g().head2 === 'c' && font === 'tc') for (var j = 0; j < up.length; j++) if (up[j] !== ' ' && !f.g[up[j]]) return bm(text, 'c', s * 1.25);
    for (var k = 0; k < up.length; k++) {
      var q = f.g[up[k]];
      if (!q) { out += '<i style="width:' + (f.sp || (f.h > 8 ? 8 : 6)) * u + 'rem;height:' + f.h * u + 'rem"></i>'; continue; }
      out += '<i style="width:' + q[1] * u + 'rem;height:' + f.h * u + 'rem;background-image:url(' + g().dir + 'font-' + font + '.png);background-size:' + f.w * u + 'rem ' + f.h * u + 'rem;background-position:-' + q[0] * u + 'rem 0;margin-right:' + (f.adv === undefined ? 1 : f.adv) * u + 'rem"></i>';
    }
    return '<span class="bm" role="img" aria-label="' + esc(text) + '">' + out + '</span>';
  }
  function head(t) { return g().css || !FT[g().id] ? '<b>' + esc(t) + '</b>' : bm(t, g().head, g().headS); }
  function lab(t, hot) { return g().css ? '<span class="t">' + esc(t) + '</span>' : bm(t, hot ? g().hi : g().lab, g().labS || 1.75); }
  var gone = {}; // pictures the art folder has not got
  function img(src, cls) { return '<img class="' + (cls || '') + (gone[src] ? ' gone' : '') + '"' + (gone[src] ? '' : ' src="' + src + '"') + ' alt="">'; }
  app.addEventListener('error', function (e) { if (e.target.tagName === 'IMG') { gone[e.target.getAttribute('src')] = 1; e.target.classList.add('gone'); } }, true);

  // ---------------------------------------------------------------- settings: 'all|key' is shared by every game, 'cd|key' belongs to one, 'cd:3|key' to a slot
  function val(k, d) { return V[k] === undefined ? d : V[k]; }
  function setVal(k, v) { V[k] = v; store(); }
  var storeT;
  function saveSettings() {
    clearTimeout(storeT); storeT = 0;
    return Host.write('shell', 'settings.json', new TextEncoder().encode(JSON.stringify({ v: 1, values: V, last: LAST, game: g().id, binds: Input.dump() })));
  }
  function store() { if (!storeT) storeT = setTimeout(saveSettings, 250); }
  function dflt(scope, o) {
    var n = scope.split(':')[1], s = n >= 0 && saves_()[n];
    if (s && typeof s[o.k] === 'number') return s[o.k]; // the save itself knows (Sonic CD: no boss acts)
    return scope.indexOf('s1:') === 0 && o.k === 'spindash' ? val('s1|newSpindash', 1) : o.d;
  }
  function cur(scope, o) { return Math.min(top(o), val(scope + '|' + o.k, dflt(scope, o))); }
  /** the last choice this game has (A.I.R. zooms out one step only) */
  function top(o) { var a = ad(); return o.k === 'zoom' && a && a.maxZoom !== undefined ? a.maxZoom : o.v ? o.v.length - 1 : 1; }
  function out(o, i) { return o.m ? o.m[i] : i; }
  /** everything a run starts with (desktop/README.md) */
  function runOptions(slot) {
    var x = g(), r = {};
    C.display.concat(C.play).forEach(function (o) { r[o.k] = out(o, cur('all', o)); });
    C.sound.forEach(function (o) { r[o[0]] = val('all|' + o[0], o[2]); });
    x.opts.forEach(function (o) { r[o.k] = out(o, cur(x.id, o)); });
    x.slotOpts.forEach(function (o) { r[o.k] = out(o, cur(x.id + ':' + slot, o)); });
    if (x.multi) r[x.multi.k] = val(x.id + '|' + x.multi.k, x.multi.d).map(function (i) { return x.multi.m[i]; });
    return r;
  }
  /** a changed row reaches the running game at once, or says that it waits for the next start */
  function live(k, v) {
    if (k === 'filter') filter(v);
    if (k === 'window') return Host.setFullscreen(!!v);
    if (!R || !R.run || k === 'filter') return;
    if (R.run.set(k, v) === false) toast('From the next start');
  }
  function find(key) { // 'scope|k' -> its option row
    var p = key.split('|'), x = g(), all = [C.window].concat(C.display, C.play, C.pad, x.opts, x.slotOpts);
    return all.filter(function (o) { return o.k === p[1]; })[0];
  }

  // ---------------------------------------------------------------- pieces
  function hiddenOpt(k) { var a = ad(); return !!a && ((a.hidden || []).indexOf(k) >= 0 || (X[g().id].no || []).indexOf(k) >= 0); }
  /** counts from the next start only: not offered while playing */
  function laterOpt(k) { var a = ad(); return !!a && (a.later || []).indexOf(k) >= 0; }
  function seg(scope, o) {
    if (hiddenOpt(o.k) || R && laterOpt(o.k)) return '';
    var k = scope + '|' + o.k, v = cur(scope, o);
    return '<div class="opt"><span class="nm">' + esc(o.n) + '</span><span class="seg" role="radiogroup" aria-label="' + esc(o.n) + '">' +
      o.v.slice(0, top(o) + 1).map(function (t, i) { return '<button role="radio" aria-checked="' + (i === v) + '" class="' + (i === v ? 'on' : '') + '" data-set="' + esc(k) + '" data-v="' + i + '">' + esc(t) + '</button>'; }).join('') + '</span></div>';
  }
  function slider(o) { var v = val('all|' + o[0], o[2]); return '<div class="opt"><span class="nm">' + o[1] + '</span><label class="sl"><input type="range" min="0" max="100" step="5" value="' + v + '" data-sl="' + o[0] + '" aria-label="' + o[1] + ' volume"><output>' + v + '%</output></label></div>'; }
  function zone(id) { return g().zones.filter(function (z) { return z.id === String(id); })[0] || { id: '', name: 'Unknown', acts: 1 }; }
  function actName(z, a) { return z.name + (z.acts > 1 ? ' ' + a : ''); }
  function chName(c, buddy) {
    var q = g().chars.filter(function (x) { return x[0] === String(c); })[0];
    return (q ? q[1] : String(c)) + (g().buddy && buddy === 'tails' && c === 'sonic' ? ' & Tails' : '');
  }
  function modeName(s) {
    var x = g(), m = x.modes && x.modes.filter(function (q) { return q[0] === s.mode; })[0], c = x.carts && x.carts.m.indexOf(s[x.carts.k]);
    return m ? m[1] : x.carts && c >= 0 ? x.carts.v[c] : '';
  }
  function ems(n) { var o = ''; for (var i = 0; i < g().ems; i++) o += img(g().em(i), i < n ? '' : 'no'); return '<span class="ems" aria-label="' + (n || 0) + ' of ' + g().ems + ' emeralds">' + o + '</span>'; }
  function saves_() { return X[g().id].saves; }
  function slotPic(s) { return g().pic(String(s.zone), s.act, s.period); }
  /** the slot Continue takes: the last one played, else the first used one, else -1 */
  function lastSlot() {
    var l = LAST[g().id], sv = saves_();
    if (l >= 0 && sv[l]) return l;
    for (var i = 0; i < 8; i++) if (sv[i]) return i;
    return -1;
  }
  function firstSlot() { var l = lastSlot(); return l < 0 ? 0 : l; }
  /** why the game cannot run ('' = it can) */
  function trouble() {
    if (!ad()) return g().name + ' is not in this build yet.';
    if (!X[g().id].data) return 'The game file of ' + g().name + ' is missing (' + Host.file[g().id] + ').';
    return '';
  }
  function note() { var t = trouble(); return t ? '<div class="note">' + esc(t) + '</div>' + (ad() ? '<button class="btn" data-go="setup">Add game files</button>' : '') : ''; }

  // ---------------------------------------------------------------- screens
  function home() {
    var x = g(), l = lastSlot(), s = l >= 0 && saves_()[l], z = s && zone(s.zone), t = trouble(), pic = x.dir + 'title.png', main;
    if (t) main = ad() ? ['data-go="setup"', 'Add game files', 'The game file is missing'] : ['disabled', 'Not in this build', x.name];
    else if (cur(x.id, { k: 'original', d: 0 })) main = ['data-play="1"', 'Play', 'Original title and menus'];
    else if (s) main = ['data-play="1"', 'Continue', s.done ? 'Clear · ' + chName(s.char, s.buddy) : actName(z, s.act) + ' · ' + chName(s.char, s.buddy)];
    else main = ['data-play="1"', 'New game', 'Slot 1'];
    return '<section class="scr home h-' + x.id + '"' + (gone[pic] ? '' : ' style="background-image:url(' + pic + ')"') + ' aria-label="' + esc(x.full) + '">' + (gone[pic] ? '<div class="noart">' + esc(x.full) + (X[x.id].data ? '<small>The menu pictures are not made yet (see Add game files).</small>' : '') + '</div>' : '') + '<div class="shade"></div>' +
      '<button class="side l" data-dg="-1" aria-label="Previous game"><svg viewBox="0 0 40 60"><path d="M34 4 6 30l28 26z"/></svg></button><button class="side r" data-dg="1" aria-label="Next game"><svg viewBox="0 0 40 60"><path d="M6 4l28 26L6 56z"/></svg></button>' +
      '<div class="acts"><button class="main" ' + main[0] + ' id="first"><kbd>Enter</kbd><span>' + main[1] + '<small>' + esc(main[2]) + '</small></span></button>' +
      TABS.map(function (q, i) { return '<button data-go="' + q[0] + '"><kbd>' + 'SLOC'[i] + '</kbd>' + q[1] + '</button>'; }).join('') + '</div>' +
      '<nav class="gtabs" aria-label="Games">' + G.map(function (q, i) { return '<button class="' + (i === S.g ? 'on' : '') + '" data-g="' + i + '">' + esc(q.name) + '</button>'; }).join('') + '</nav></section>';
  }
  function frame(body, keys) {
    var x = g();
    return '<section class="scr game g-' + x.id + '"><header class="top"><span class="ttl">' + head(x.title || x.name) + (x.num && !gone[x.num] ? '<img class="px" style="height:2.6rem;margin-left:.8rem" src="' + x.num + '" alt="2">' : '') + '</span><nav class="tabs">' +
      TABS.map(function (t) { return '<button data-go="' + t[0] + '" class="' + (S.scr === t[0] ? 'on' : '') + '" aria-label="' + t[1] + '">' + lab(t[1], S.scr === t[0]) + '</button>'; }).join('') + '</nav></header>' +
      '<div class="body b-' + S.scr + '">' + body + '</div><footer class="keys"><span><kbd>Esc</kbd>All games</span><span><kbd>Q</kbd><kbd>E</kbd>Tabs</span><span><kbd>← ↑ ↓ →</kbd>Move</span>' + keys + '<span class="sp"></span><span>Gamepad works too</span></footer></section>';
  }
  /** Mania without the Plus content (switched off, or a data file without it): no Mighty, Ray and Encore Mode */
  function noPlus() { var x = g(); return x.id === 'mania' && (hiddenOpt('plus') || !cur('mania', x.opts.filter(function (o) { return o.k === 'plus'; })[0])); }
  function cartOff(m) { return m === 'encore' && noPlus(); }
  function cartId() { var c = g().carts, m = c && c.m[val(g().id + '|cart', c.d)]; return c ? cartOff(m) ? c.m[c.d] : m : null; }
  /** Level select has the whole game: who can play there does not depend on the cartridge */
  function charOff(c) { var x = g(), no = S.scr !== 'levels' && x.carts && x.carts.no && x.carts.no[cartId()]; return !!no && no.indexOf(c) >= 0 || (c === '4' || c === '5') && noPlus(); }
  function charId() { var x = g(), c = x.chars[val(x.id + '|ch', 0)][0]; return charOff(c) ? x.chars.filter(function (q) { return !charOff(q[0]); })[0][0] : c; }
  function buddyId() { var b = g().buddy; return b ? charId() === b.only ? b.m[val(g().id + '|buddy', b.d)] : 'none' : undefined; }
  function chars() { var x = g(), c = charId(); return '<div class="chars">' + x.chars.map(function (q, i) { return '<button data-set="' + x.id + '|ch" data-v="' + i + '" class="' + (q[0] === c ? 'on' : '') + '"' + (charOff(q[0]) ? ' disabled' : '') + '>' + img(q[2], x.charPx ? 'px' : '') + esc(q[1]) + '</button>'; }).join('') + '</div>'; }
  function buddy() { var x = g(); return x.buddy ? '<div' + (charId() === x.buddy.only ? '' : ' style="visibility:hidden"') + '>' + seg(x.id, { k: 'buddy', n: 'Buddy', v: x.buddy.v, d: x.buddy.d }) + '</div>' : ''; }
  function saves() {
    var x = g(), sv = saves_(), s = S.slot < 0 ? null : sv[S.slot], no = trouble() ? ' disabled' : '';
    var list = sv.map(function (q, i) {
      var on = S.slot === i ? ' on' : '';
      if (!q) return '<button class="slot empty' + on + '" data-slot="' + i + '"><span class="pic"></span><span class="inf"><span class="row"><span class="num">' + (i + 1) + '</span>' + lab('New game') + '</span></span></button>';
      var z = zone(q.zone), m = modeName(q);
      return '<button class="slot' + on + '" data-slot="' + i + '"><span class="pic">' + img(slotPic(q)) + '</span><span class="inf"><span class="row"><span class="num">' + (i + 1) + '</span><b>' + esc(actName(z, q.act)) + '</b></span>' +
        '<span class="row">' + img(x.life(String(q.char)), 'life') + '<span>× ' + q.lives + '</span>' + ems(q.emeralds) + '</span>' + (m || q.done ? '<span class="row">' + (m ? '<span class="tag">' + esc(m) + '</span>' : '') + (q.done ? '<span class="tag">Clear</span>' : '') + '</span>' : '') + '</span></button>';
    }).join('') + '<button class="slot nosave' + (S.slot < 0 ? ' on' : '') + '" data-slot="-1">' + lab('No save') + '<span class="small">Play without saving</span></button>';
    var d;
    if (s) {
      var z = zone(s.zone);
      d = '<h3>' + lab('Slot ' + (S.slot + 1), 1) + '</h3><div class="big">' + img(slotPic(s)) + '</div><div><b style="font-size:1.4rem">' + esc(actName(z, s.act)) + '</b><div class="row" style="margin-top:.4rem">' + img(x.life(String(s.char)), 'life') + '<span>' + esc(chName(s.char, s.buddy)) + ' × ' + s.lives + '</span>' + ems(s.emeralds) + '</div></div><div>' +
        x.slotOpts.map(function (o) { return seg(x.id + ':' + S.slot, o); }).join('') + '</div>' + note() +
        (S.del ? '<div class="note">Delete slot ' + (S.slot + 1) + '? It cannot be brought back.</div><div class="btns" style="grid-template-columns:1fr 1fr"><button class="btn go" data-del="2">Delete</button><button class="btn" data-del="0">Keep it</button></div>' :
        '<div class="btns"><button class="btn go" data-play="1"' + no + '>' + (s.done ? 'Pick a level' : 'Play') + ' <kbd>Enter</kbd></button><button class="btn" data-go="levels">Levels</button><button class="btn" data-del="1">Delete</button></div>');
    } else {
      var m = val(x.id + '|Mode', 0);
      d = '<h3>' + lab(S.slot < 0 ? 'No save' : 'New game', 1) + '<small>' + (S.slot < 0 ? '' : 'Slot ' + (S.slot + 1)) + '</small></h3>' + chars() + buddy() +
        (x.carts ? '<div class="seg wrap">' + x.carts.v.map(function (c, i) { return '<button class="' + (cartId() === x.carts.m[i] ? 'on' : '') + '" data-set="' + x.id + '|cart" data-v="' + i + '"' + (cartOff(x.carts.m[i]) ? ' disabled' : '') + '>' + esc(c) + '</button>'; }).join('') + '</div>' : '') +
        (x.modes ? '<div><h3>Time travel</h3><div class="seg wrap">' + x.modes.map(function (c, i) { return '<button class="' + (m === i ? 'on' : '') + '" data-set="' + x.id + '|Mode" data-v="' + i + '">' + esc(c[1]) + '</button>'; }).join('') + '</div><div class="dim small" style="margin-top:.5rem">' + esc(x.modes[m][2]) + '</div></div>' : '') +
        '<div>' + x.slotOpts.map(function (o) { return seg(x.id + ':' + S.slot, o); }).join('') + '</div>' + note() + '<div class="btns one"><button class="btn go" data-play="1"' + no + '>Start <kbd>Enter</kbd></button></div>';
    }
    return frame('<div class="slots">' + list + '</div><aside class="panel det">' + d + '</aside>', '<span><kbd>1</kbd>–<kbd>8</kbd>Slot</span><span><kbd>Enter</kbd>Play</span>');
  }
  /** act 3 of Sonic CD has its two futures only */
  function periods() { return S.a === 3 ? g().periods.slice(2) : g().periods; }
  function levels() {
    var x = g(), n = x.zones.length, cols = n > 12 ? 5 : n > 8 ? 4 : 3, z = x.zones[S.z];
    if (n === 8) cols = 4;
    var grid = '<div class="zones" style="grid-template-columns:repeat(' + cols + ',1fr);grid-template-rows:repeat(' + Math.ceil(n / cols) + ',1fr)">' + x.zones.map(function (q, i) {
      var as = ''; for (var a = 1; a <= q.acts; a++) as += '<button data-z="' + i + '" data-act="' + a + '" class="' + (i === S.z && a === S.a ? 'on' : '') + '" aria-label="' + esc(q.name + ' ' + a) + '">' + (q.acts > 1 ? a : 'Play') + '</button>';
      return '<div class="zone' + (i === S.z ? ' on' : '') + '"><div class="zn">' + esc(q.name) + '</div><div class="pic">' + img(x.pic(q.id, 1, x.periods && S.per)) + '</div><div class="as">' + as + '</div></div>';
    }).join('') + '</div>';
    var a = ad(), d = '<h3>' + lab('Start here', 1) + '</h3><div class="big">' + img(x.pic(z.id, S.a, S.per)) + '</div><b style="font-size:1.4rem">' + esc(actName(z, S.a)) + '</b>' +
      (x.periods ? '<div class="per">' + periods().map(function (p) { return '<button data-per="' + p[0] + '" class="' + (S.per === p[0] ? 'on' : '') + '">' + img(x.pic(z.id, 1, p[0])) + '<b>' + p[1] + '</b></button>'; }).join('') + '</div>' : '') + (trouble() ? '' : chars() + (x.buddy ? buddy() : '')) + note() +
      '<div class="btns" style="grid-template-columns:1fr auto"><button class="btn go" data-play="1"' + (trouble() ? ' disabled' : '') + '>Play <kbd>Enter</kbd></button>' + (a && a.browseMap && z.id !== 'ss' ? '<button class="btn" data-map="1"' + (trouble() ? ' disabled' : '') + '>Map <kbd>M</kbd></button>' : '') + '</div>';
    return frame(grid + '<aside class="panel det">' + d + '</aside>', '<span>Double-click an act to play it</span>');
  }
  function soundTest() {
    var a = ad(), t = a && a.soundTest;
    if (!t || trouble()) return '';
    var n = val(g().id + '|track', 1);
    return '<div class="opt"><span class="nm">Sound test</span><span class="seg"><button data-tr="-1" aria-label="Previous track">◀</button><button data-track="' + n + '" style="min-width:6.5rem;text-align:center">' + (S.track === n ? '■' : '▶') + ' Track ' + n + '</button><button data-tr="1" aria-label="Next track">▶</button></span></div>';
  }
  function options() {
    var x = g(), all = '<small>All games</small>', own = x.opts.map(function (o) { return seg(x.id, o) || (X[x.id].data && (X[x.id].no || []).indexOf(o.k) >= 0 && o.why ? '<div class="opt why"><span class="nm">' + esc(o.n) + '</span><span class="dim small">' + esc(o.why) + '</span></div>' : ''); }).join('');
    if (x.multi && !hiddenOpt(x.multi.k)) { var k = x.id + '|' + x.multi.k, v = val(k, x.multi.d); own += '<div class="opt" style="display:block;padding-top:.4rem"><div class="nm">' + x.multi.n + ' <span class="dim small">' + x.multi.hint + '</span></div><div class="seg wrap" style="margin-top:.4rem">' + x.multi.v.map(function (t, i) { return '<button data-mul="' + k + '" data-v="' + i + '" class="' + (v.indexOf(i) >= 0 ? 'on' : '') + '" aria-pressed="' + (v.indexOf(i) >= 0) + '">' + t + '</button>'; }).join('') + '</div></div>'; }
    var pD = '<div class="panel"><h3>' + lab('Display', 1) + all + '</h3>' + seg('all', C.window) + C.display.map(function (o) { return seg('all', o); }).join('') + '</div>',
      pG = '<div class="panel"><h3>' + lab('Gameplay', 1) + all + '</h3>' + C.play.map(function (o) { return seg('all', o); }).join('') + '</div>',
      pS = '<div class="panel"><h3>' + lab('Sound', 1) + all + '</h3>' + C.sound.map(slider).join('') + soundTest() + '</div>',
      pO = '<div class="panel"><h3>' + lab(x.short || x.name, 1) + '<small>This game only</small></h3>' + own + '</div>';
    return frame(pD + pO + pG + pS, '<span>Changes apply right away</span>');
  }
  /** an action this game does not have */
  function noKey(id) { var a = ad(); return id === 'map' ? !!a && !a.hasMap : !!a && (a.noKeys || []).indexOf(id) >= 0; }
  function controls() {
    var x = g(), style = cur('all', C.pad[1]);
    var t = '<div class="panel"><h3>' + lab('Keys and gamepad', 1) + '<small>' + (x.id === 'cd' ? 'Sonic CD adds Past, Present and Future' : 'All games') + '</small></h3><table><tr><th>Action</th><th>Keyboard</th><th>Gamepad</th></tr>' + Input.rows(x.id).filter(function (r) { return !noKey(r[0]); }).map(function (r) {
      function b(c) { var k = r[0] + '|' + c, w = S.wait === k; return '<button class="bind' + (w ? ' wait' : '') + '" data-bind="' + k + '">' + (w ? (c ? 'Press a button' : 'Press a key') + (S.step ? ' for ' + S.step : '') + '…' : esc(Input.label(x.id, r[0], c, style) || 'Not set')) + '</button>'; }
      return '<tr><td>' + r[1] + '</td><td>' + b(0) + '</td><td>' + b(1) + '</td></tr>';
    }).join('') + '</table></div>';
    return frame(t + '<aside class="panel"><h3>' + lab('Gamepad', 1) + '</h3>' + C.pad.map(function (o) { return seg('all', o); }).join('') + '<p class="dim">Click a key to change it. Backspace clears it, Esc cancels.</p><button class="btn" data-reset="1" style="width:100%">Reset to defaults</button></aside>', '');
  }
  var AWAY = { special: 'Special Stage', bonus: 'Bonus Stage', ending: 'The ending' };
  function pause() {
    var x = g(), s = R.state || {}, away = s.special ? 'special' : s.zone, z = AWAY[away] ? { name: AWAY[away], acts: 1 } : away ? zone(away) : null, a = ad(), slot = R.slot;
    return '<section class="scr pause g-' + x.id + '"><div class="panel pl"><h3>' + lab('Paused', 1) + '</h3><b style="font-size:1.3rem">' + esc(z ? actName(z, s.act) : x.name) + '</b>' +
      (s.lives >= 0 && s.char !== undefined ? '<div class="row">' + img(x.life(String(s.char)), 'life') + '× ' + s.lives + '</div>' + ems(s.emeralds) : '') +
      '<span style="flex:1"></span><button class="btn go" id="first" data-run="resume">Resume</button>' + (R.run.restartLevel && s.canRestart !== false && !R.what.original ? '<button class="btn" data-run="restart">Restart act</button>' : '') +
      (a && a.hasMap && s.inLevel ? '<button class="btn" data-run="map">Level map</button>' : '') + '<button class="btn" data-run="saves">' + (slot >= 0 ? 'Save and quit to menu' : 'Quit to menu') + '</button><button class="btn" data-run="home">All games</button></div>' +
      '<div class="panel pr"><h3>' + lab('Quick options', 1) + '</h3>' + seg('all', C.display[2]) + seg('all', C.display[3]) + seg('all', C.play[0]) + seg('all', C.play[1]) + C.sound.map(slider).join('') + x.slotOpts.map(function (o) { return seg(x.id + ':' + slot, o); }).join('') +
      (x.quick || []).map(function (k) { return seg(x.id, x.opts.filter(function (o) { return o.k === k; })[0]); }).join('') +
      '</div><footer class="keys"><span><kbd>' + esc(Input.label(x.id, 'pause', 0, 0) || 'Esc') + '</kbd>Resume</span><span><kbd>↑ ↓</kbd>Move</span><span class="sp"></span><span>Gamepad works too</span></footer></section>';
  }
  function load() {
    return '<section class="scr load"><b style="font-size:1.8rem">' + esc(g().full) + '</b>' + (S.msg ? '<p>' + esc(S.msg) + '</p><button class="btn" id="first" data-run="saves">Back to the menu</button>' : '<progress max="1" value="0"></progress><p class="small" id="ltext">Loading</p>') + '</section>';
  }
  function play() { return '<section class="scr play"></section>'; }
  function setup() {
    return '<section class="scr setup"><h1>Your game files</h1><p>Sonic Classics runs the games you own: it has no game data of its own. Pick each file from your copy; the app keeps its own copy of it and never sends it anywhere.</p>' +
      G.map(function (x) {
        var has = X[x.id].data, own = D.games[x.id] && D.games[x.id].ready !== false;
        return '<div class="g"><b>' + esc(x.name) + '</b><span class="' + (has ? 'ok' : 'no') + '">' + (has ? 'Ready' : Host.file[x.id] + (x.id === 's1' || x.id === 's2' ? ' of the 2013 version' : x.id === 'cd' ? ' of the 2011 version' : '')) + (own ? '' : ' · not in this build yet') + '</span><button class="btn" data-pick="' + x.id + '">' + (has ? 'Change' : 'Choose file') + '</button></div>';
      }).join('') + (S.msg ? '<div class="note">' + esc(S.msg) + '</div>' : '') +
      '<div class="row">' + (Host.pickFolder ? '<button class="btn" data-pickdir="1">Search a folder</button><button class="btn" data-opendir="1">Open the data folder</button>' : '') + (X.canArt ? '<button class="btn" data-art="1">Make the menu pictures</button>' : '') + '<span style="flex:1"></span><button class="btn go" id="first" data-go="home">Done</button></div></section>';
  }
  var SCR = { home: home, saves: saves, levels: levels, options: options, controls: controls, pause: pause, load: load, play: play, setup: setup };

  // ---------------------------------------------------------------- drawing and moving around
  function keyOf(e) { return e && e.dataset ? JSON.stringify(e.dataset) : ''; }
  function render(keep) {
    var f = keep ? keyOf(document.activeElement) : '';
    app.innerHTML = SCR[S.scr]();
    document.title = R ? g().name : 'Sonic Classics';
    var t = f && [].filter.call(app.querySelectorAll('button,input'), function (b) { return keyOf(b) === f; })[0];
    if (t) t.focus({ preventScroll: true });
  }
  function go(s) { S.scr = s; S.wait = ''; S.del = false; if (s !== 'load' && s !== 'setup') S.msg = ''; stopTrack(); render(false); }
  function setGame(i) { S.g = (i + G.length) % G.length; S.slot = firstSlot(); S.z = 0; S.a = 1; S.per = 'present'; store(); render(true); }
  var tt; function toast(m) { var t = document.getElementById('toast'); t.textContent = m; t.className = 'show'; clearTimeout(tt); tt = setTimeout(function () { t.className = ''; }, 1500); }
  function stopTrack() { if (S.track) { S.track = 0; var a = ad(); if (a && a.soundTest) a.soundTest.stop(); } }
  async function refresh(x) {
    var a = D.games[x.id];
    if (!a || a.ready === false) return;
    X[x.id].no = X[x.id].data && a.refuses ? await a.refuses().catch(function (e) { console.warn(x.id, e); return []; }) : [];
    try { var l = await a.listSaves(); for (var i = 0; i < 8; i++) X[x.id].saves[i] = l[i] || null; } catch (e) { console.warn(x.id + ' saves', e); }
  }

  // ---------------------------------------------------------------- running a game
  function filter(v) {
    stage.classList.toggle('crt', v === 'crt');
    if (!R || !R.run) return;
    if (R.run.set('filter', v) !== true && R.run.canvas) R.run.canvas.style.imageRendering = v === 'sharp' ? 'pixelated' : 'auto';
  }
  function newWhat(slot) {
    var x = g(), w = { newGame: slot, char: charId() };
    if (x.buddy) w.buddy = buddyId();
    if (x.carts) w[x.carts.k] = cartId();
    if (x.modes) w.mode = x.modes[val(x.id + '|Mode', 0)][0];
    return w;
  }
  /** Play / Continue / Start of the screen we are on */
  function playHere() {
    if (trouble()) return ad() ? go('setup') : toast(trouble());
    var x = g(), sv = saves_(), s, z;
    if (S.scr === 'levels') {
      z = x.zones[S.z];
      return start({ level: { zone: z.id, act: S.a, period: x.periods ? S.per : undefined }, char: charId(), buddy: buddyId() }, -1);
    }
    if (S.scr === 'home') {
      if (cur(x.id, { k: 'original', d: 0 })) return start({ original: true }, -1);
      S.slot = lastSlot();
      if (S.slot < 0) { S.slot = 0; return go('saves'); }
    }
    s = S.slot < 0 ? null : sv[S.slot];
    if (s && s.done) return go('levels');
    start(s ? { continue: S.slot, mode: s.mode || undefined } : newWhat(S.slot), S.slot);
  }
  async function start(what, slot) {
    if (R) return;
    var x = g(), f = document.createElement('iframe'), r = R = { game: x.id, what: what, slot: slot, back: S.scr === 'levels' ? 'levels' : 'saves', iframe: f, run: null };
    f.tabIndex = -1;
    f.title = x.name;
    go('load');
    stage.insertBefore(f, stage.firstChild);
    if (document.activeElement && document.activeElement.blur) document.activeElement.blur();
    if (slot >= 0) { LAST[x.id] = slot; store(); }
    try {
      var run = await ad().start(f, what, runOptions(slot), {
        progress: function (p, t) { if (R !== r || S.scr !== 'load') return; var b = app.querySelector('progress'), l = document.getElementById('ltext'); if (b) b.value = p; if (l && t) l.textContent = t; },
        ended: function (why) { if (R === r) quit(r.back, why === 'done' ? 'The game is finished' : ''); },
        failed: function (m) { if (R === r) fail(r, m); }
      });
      if (R !== r) { await run.stop().catch(function () {}); f.remove(); return; } // left while loading
      r.run = run;
    } catch (e) { console.warn(x.id + ' start', e); if (R === r) fail(r, e && e.message || String(e)); else f.remove(); return; }
    filter(runOptions(slot).filter);
    resume(true);
    if (!document.hasFocus() && !navigator.webdriver) pauseGame();
  }
  /** once per run: an adapter calls hooks.failed and rejects as well */
  function fail(r, m) {
    if (r.failed || r.quitting) return;
    r.failed = true;
    Input.play(null, null);
    S.msg = m || 'The game stopped.';
    S.scr = 'load';
    r.map = false;
    stage.classList.remove('map');
    render(false);
    focusFirst();
  }
  function resume(fresh) {
    if (!R || !R.run || R.failed) return;
    S.scr = 'play';
    render(false);
    window.focus();
    Input.play(R.game, { buttons: function (m) { if (R && R.run) R.run.buttons(m); }, action: action });
    if (!fresh) R.run.pause(false);
  }
  function pauseGame() {
    if (!R || !R.run || S.scr !== 'play' || R.map) return;
    Input.play(null, null);
    R.run.pause(true);
    R.state = R.run.state() || {};
    S.scr = 'pause';
    render(false);
    focusFirst();
  }
  async function restart() {
    var r = R;
    if (await r.run.restartLevel() === false) toast('Nothing to restart here');
    if (R === r) resume();
  }
  function focusFirst() { var b = document.getElementById('first'); if (b) b.focus(); }
  function action(id, on) {
    if (!R || !R.run) return;
    if (id === 'pause') { if (on) pauseGame(); return; }
    if (id === 'full') { if (on) fullscreen(); return; }
    if (id === 'map') { if (on) openMap(); return; }
    if (id === 'zoom') {
      if (!on) return;
      if ((R.run.state() || {}).zoomHeld) return toast('The view is held in boss fights');
      var o = C.display[2], v = (cur('all', o) + 1) % (top(o) + 1);
      setVal('all|zoom', v); live('zoom', v);
      return toast('Zoom: ' + o.v[v]);
    }
    if (id === 'super') return; // in the button mask
    if (id === 'skip' && R.what.original) return R.run.buttons(on ? 64 : 0);
    if (!noKey(id)) R.run.action(id, on);
  }
  /** the game's own level map in the iframe: it gets the keyboard and mouse until it closes, then back to where it was opened */
  async function openMap() {
    var r = R, from = S.scr;
    if (!r || !r.run || r.map || !(ad() || {}).hasMap) return;
    if (await r.run.action('map', true) !== true) return toast('No map here');
    r.map = true;
    Input.play(null, null);
    app.innerHTML = '';
    stage.classList.add('map');
    r.iframe.contentWindow.focus();
    var t = setInterval(function () {
      if (R === r && r.run && (r.run.state() || {}).mapOpen) return;
      clearInterval(t);
      r.map = false;
      stage.classList.remove('map');
      window.focus();
      if (R !== r) return;
      if (from === 'pause') { S.scr = 'play'; pauseGame(); } else resume();
    }, 100);
  }
  async function quit(where, msg) {
    var r = R;
    if (!r || r.quitting) return;
    r.quitting = true;
    Input.play(null, null);
    if (r.run) {
      try { await Promise.race([r.run.stop(), new Promise(function (ok, no) { setTimeout(function () { no(new Error('no answer')); }, 10000); })]); } // (an engine that crashed may not answer)
      catch (e) { console.warn('stop', e); if (!r.failed) toast('The save could not be written'); }
    }
    r.iframe.remove();
    stage.classList.remove('map', 'crt');
    R = null;
    await refresh(g());
    if (where === 'saves' && r.slot >= -1 && !r.what.original) S.slot = r.slot;
    go(where);
    if (msg) toast(msg);
  }
  // rings lost or a life gone: the gamepad shakes
  setInterval(function () {
    if (!R || !R.run || S.scr !== 'play' || R.map) return;
    var s = R.run.state() || {}, p = R.seen || {};
    if (cur('all', C.pad[0]) && s.inLevel && p.inLevel && s.zone === p.zone && s.act === p.act) {
      if (s.lives < p.lives) Input.rumble(400, 1); else if (p.rings > 0 && s.rings === 0) Input.rumble(200, .7);
    }
    R.seen = s;
  }, 100);

  function fullscreen() { var v = Host.isFullscreen() ? 0 : 1; setVal('all|window', v); Host.setFullscreen(!!v); }
  Host.onFullscreen(function (on) { if (val('all|window', 1) !== +on) { setVal('all|window', +on); if (S.scr === 'options') render(true); } });
  Host.onClosing(async function () {
    try { if (R && R.run) await R.run.stop(); await saveSettings(); } catch (e) { console.warn('closing', e); }
    if (Host.electron) Host.quit();
  });
  window.addEventListener('blur', function () { if (!R || R.map || !R.run) return; setTimeout(function () { if (R && !R.map && !document.hasFocus()) pauseGame(); }, 50); });
  document.addEventListener('visibilitychange', function () { if (document.hidden) pauseGame(); });

  // ---------------------------------------------------------------- setup
  async function picked(p) {
    var r = await p;
    if (!r) return;
    S.msg = r.error || '';
    if (r.added && r.added.length) {
      S.msg = r.added.length ? 'Added: ' + r.added.map(function (id) { return G.filter(function (x) { return x.id === id; })[0].name; }).join(', ') + '.' : '';
      await check();
      await Promise.all(G.map(refresh));
      if (X.canArt) await art(r.added);
    } else if (r.added) S.msg = 'No game files found there.';
    if (S.scr === 'setup') render(true);
  }
  async function art(ids) {
    S.msg = 'Making the menu pictures…';
    if (S.scr === 'setup') render(true);
    var e = await Host.makeArt(ids);
    S.msg = e ? 'The menu pictures: ' + e : 'The menu pictures are made.';
    gone = {};
    await Promise.all(G.map(fonts));
    preload();
    if (S.scr === 'setup') render(true);
  }
  async function check() {
    await Promise.all(G.map(async function (x) { X[x.id].data = await Host.hasData(x.id).catch(function () { return false; }); }));
    X.canArt = await Host.canMakeArt();
  }

  // ---------------------------------------------------------------- mouse and keyboard
  app.addEventListener('click', function (e) {
    var b = e.target.closest('button'); if (!b || b.disabled) return; var d = b.dataset;
    if (d.dg) return setGame(S.g + +d.dg);
    if (d.g !== undefined) return setGame(+d.g);
    if (d.go) return go(d.go);
    if (d.run) return d.run === 'resume' ? resume() : d.run === 'map' ? openMap() : d.run === 'restart' ? restart() : quit(d.run === 'home' ? 'home' : R.back);
    if (d.play) return playHere();
    if (d.map) return browse();
    if (d.slot !== undefined) { S.slot = +d.slot; S.del = false; return render(true); }
    if (d.act) {
      S.z = +d.z; S.a = +d.act;
      if (g().periods && !periods().some(function (p) { return p[0] === S.per; })) S.per = 'good';
      return render(true);
    }
    if (d.per) { S.per = d.per; return render(true); }
    if (d.set) {
      var o = find(d.set), v = +d.v;
      setVal(d.set, v);
      if (o) live(o.k, out(o, v));
      return render(true);
    }
    if (d.mul) {
      var x = g().multi, l = val(d.mul, x.d).slice(), i = l.indexOf(+d.v);
      if (i < 0) l.push(+d.v); else if (l.length > 1) l.splice(i, 1);
      setVal(d.mul, l); live(x.k, l.map(function (q) { return x.m[q]; }));
      return render(true);
    }
    if (d.tr) { stopTrack(); setVal(g().id + '|track', Math.min(ad().soundTest.count, Math.max(1, val(g().id + '|track', 1) + +d.tr))); return render(true); }
    if (d.track) {
      if (S.track) { stopTrack(); return render(true); }
      S.track = +d.track; render(true);
      return Promise.resolve(ad().soundTest.play(S.track - 1, val('all|music', 80))).then(function (n) { if (n) toast(n); }, function (er) { S.track = 0; render(true); toast(er.message); });
    }
    if (d.bind) {
      var p = d.bind.split('|');
      S.wait = d.bind; S.step = p[0] === 'move' ? 'left' : '';
      Input.capture(g().id, p[0], +p[1], function (n) { S.step = n; render(true); }, function (taken) { S.wait = S.step = ''; render(true); if (taken) toast(taken + ' is not set now'); });
      return render(true);
    }
    if (d.reset) { Input.reset(g().id); render(true); return toast('Controls reset'); }
    if (d.del) {
      if (d.del !== '2') { S.del = d.del === '1'; render(false); return S.del && app.querySelector('[data-del="0"]').focus(); }
      var x2 = g(), n = S.slot;
      S.del = false;
      return ad().deleteSave(n).then(function () { Object.keys(V).forEach(function (k) { if (k.indexOf(x2.id + ':' + n + '|') === 0) delete V[k]; }); store(); return refresh(x2); }).then(function () { render(false); toast('Slot ' + (n + 1) + ' deleted'); });
    }
    if (d.pick) return picked(Host.pickData(d.pick));
    if (d.pickdir) return picked(Host.pickFolder());
    if (d.opendir) return Host.openDataFolder();
    if (d.art) return art(G.map(function (x) { return x.id; }).filter(function (id) { return X[id].data; }));
  });
  app.addEventListener('dblclick', function (e) { var b = e.target.closest('[data-act],[data-slot]'); if (b && (S.scr === 'saves' || S.scr === 'levels')) playHere(); });
  app.addEventListener('input', function (e) { var k = e.target.dataset.sl; if (k) { setVal('all|' + k, +e.target.value); live(k, +e.target.value); e.target.nextElementSibling.textContent = e.target.value + '%'; } });
  /** a level's map without playing it: the engine opens it in the iframe */
  async function browse() {
    if (R || trouble()) return;
    var x = g(), z = x.zones[S.z], f = document.createElement('iframe'), r = R = { game: x.id, what: {}, slot: -1, back: 'levels', iframe: f, run: null };
    go('load');
    stage.insertBefore(f, stage.firstChild);
    try {
      r.run = await ad().browseMap(f, { zone: z.id, act: S.a, period: S.per }, { progress: function (p, t) { var b = app.querySelector('progress'), l = document.getElementById('ltext'); if (b) b.value = p; if (l && t) l.textContent = t; }, closed: function () { if (R === r) quit('levels'); } });
    } catch (e) { return fail(r, e.message || String(e)); }
    r.map = true;
    app.innerHTML = '';
    stage.classList.add('map');
    f.contentWindow.focus();
  }
  /** arrow keys: the nearest control in that direction */
  function move(dx, dy) {
    var all = [].slice.call(app.querySelectorAll('button,input')).filter(function (b) { return !b.disabled && b.offsetParent && getComputedStyle(b).visibility !== 'hidden'; }), a = document.activeElement, best, bd = 1e9;
    if (!all.length) return;
    if (all.indexOf(a) < 0) { (app.querySelector('#first,.slot.on,.zone .on,.seg .on,.bind') || all[0]).focus(); return; }
    var r = a.getBoundingClientRect(), x = r.left + r.width / 2, y = r.top + r.height / 2;
    all.forEach(function (b) {
      if (b === a) return; var q = b.getBoundingClientRect(), qx = q.left + q.width / 2, qy = q.top + q.height / 2;
      var along = dx ? (qx - x) * dx : (qy - y) * dy, off = dx ? Math.max(0, Math.max(q.top - r.bottom, r.top - q.bottom)) * 4 + Math.abs(qy - y) * .5 : Math.max(0, Math.max(q.left - r.right, r.left - q.right)) * 2 + Math.abs(qx - x) * .3;
      if (along > 4 && along + off < bd) { bd = along + off; best = b; }
    });
    if (best) best.focus();
  }
  function tab(d) { var ti = TABS.map(function (q) { return q[0]; }).indexOf(S.scr); if (ti >= 0) go(TABS[(ti + d + 4) % 4][0]); }
  function back() {
    if (S.scr === 'pause') return resume();
    if (S.scr === 'load') return quit(R ? R.back : 'saves');
    if (S.del) { S.del = false; return render(false); }
    if (S.scr !== 'home') go('home');
  }
  /** Enter with nothing (or the selected slot / act) focused plays */
  function enterPlays() {
    var a = document.activeElement;
    return (S.scr === 'home' || S.scr === 'saves' || S.scr === 'levels') && !S.del && (a === document.body || !a || a.classList.contains('on') && (a.dataset.slot || a.dataset.act));
  }
  document.addEventListener('keydown', function (e) {
    var k = e.key, lo = k.toLowerCase();
    if (e.code === 'F11') { e.preventDefault(); if (!e.repeat) fullscreen(); return; }
    if (e.ctrlKey || e.metaKey || e.altKey || S.wait) return;
    if (k === 'Tab') return;
    var ar = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] }[k];
    if (S.scr === 'home') {
      if (ar && ar[0]) { e.preventDefault(); return setGame(S.g + ar[0]); }
      if (lo >= '1' && lo <= '5' && lo.length === 1) return setGame(+lo - 1);
      var t = { s: 'saves', l: 'levels', o: 'options', c: 'controls' }[lo]; if (t) return go(t);
      if (k === 'ArrowDown') { e.preventDefault(); return go('saves'); }
      if (k === 'Enter' && enterPlays()) { e.preventDefault(); if (!e.repeat) playHere(); }
      return;
    }
    if (k === 'Escape' || S.scr === 'pause' && e.code === Input.code(g().id, 'pause')) { e.preventDefault(); if (!e.repeat) back(); return; }
    if (ar) { if (document.activeElement.type === 'range' && ar[0]) return; e.preventDefault(); return move(ar[0], ar[1]); }
    if (S.scr === 'pause' || S.scr === 'load' || S.scr === 'setup') return;
    if (lo === 'q' || lo === 'e') return tab(lo === 'e' ? 1 : -1);
    if (S.scr === 'saves' && lo >= '1' && lo <= '8' && lo.length === 1) { S.slot = +lo - 1; S.del = false; return render(true); }
    if (S.scr === 'levels' && lo === 'm' && app.querySelector('[data-map]')) return browse();
    if (k === 'Enter' && enterPlays()) { e.preventDefault(); if (!e.repeat) playHere(); }
  });
  Input.onMenu(function (m) {
    var a = document.activeElement, dir = { left: [-1, 0], right: [1, 0], up: [0, -1], down: [0, 1] }[m];
    if (S.wait || R && R.map) return;
    if (dir) {
      if (S.scr === 'home') return dir[0] ? setGame(S.g + dir[0]) : move(0, dir[1]);
      if (a && a.type === 'range' && dir[0]) { a.value = +a.value + dir[0] * 5; a.dispatchEvent(new Event('input', { bubbles: true })); return; }
      return move(dir[0], dir[1]);
    }
    if (m === 'ok') return enterPlays() ? playHere() : a && a.click && a.click();
    if (m === 'back') return back();
    if (m === 'prev' || m === 'next') return S.scr === 'home' ? setGame(S.g + (m === 'next' ? 1 : -1)) : tab(m === 'next' ? 1 : -1);
    if (m === 'y' && S.scr === 'home') return go('saves');
  });

  // ---------------------------------------------------------------- start
  function script(src) { return new Promise(function (res) { var s = document.createElement('script'); s.src = src; s.onload = function () { s.remove(); res(true); }; s.onerror = function () { s.remove(); res(false); }; document.head.appendChild(s); }); }
  var fontTail = Promise.resolve();
  /** art/<id>/fonts.js sets window.FONTS: one after the other */
  function fonts(x) {
    if (x.css) return Promise.resolve();
    return (fontTail = fontTail.then(async function () { window.FONTS = null; if (await script(x.dir + 'fonts.js?' + Date.now()) && window.FONTS) FT[x.id] = window.FONTS; }));
  }
  function preload() { G.forEach(function (x) { var i = new Image(), p = x.dir + 'title.png'; i.onerror = function () { gone[p] = 1; if (S.scr === 'home' && g() === x) render(true); }; i.src = p; }); }
  async function boot() {
    try {
      var b = await Host.read('shell', 'settings.json'), o = b ? JSON.parse(new TextDecoder().decode(b)) : null;
      if (o) { V = o.values || {}; LAST = o.last || {}; G.forEach(function (x, i) { if (x.id === o.game) S.g = i; }); }
      Input.load(o && o.binds, store);
    } catch (e) { console.warn('settings', e); Input.load(null, store); }
    if (Host.electron) Host.setFullscreen(!!val('all|window', 1));
    await Promise.all([check(), (async function () { // one after the other: s1.js brings s2 as well
      for (var i = 0; i < G.length; i++) if (!D.games[G[i].id]) await script('games/' + G[i].id + '.js');
    })()].concat(G.map(fonts)));
    await Promise.all(G.map(refresh));
    S.slot = firstSlot();
    var h = location.hash.slice(1).split('/'); // tests: #s2/saves/3
    G.forEach(function (x, i) { if (x.id === h[0]) { S.g = i; S.slot = firstSlot(); } });
    if (h[2] !== undefined) S.slot = +h[2];
    preload();
    go(SCR[h[1]] && h[1] !== 'pause' && h[1] !== 'play' && h[1] !== 'load' ? h[1] : G.some(function (x) { return X[x.id].data; }) ? 'home' : 'setup');
    D.shell = { state: S, run: function () { return R; }, ready: true }; // for tests
  }
  boot();
})();

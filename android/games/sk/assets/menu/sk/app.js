/* Sonic & Knuckles (standalone app on Sonic 3 A.I.R.): the menus of the approved mockup 9 as one WebView page. All pictures are
   cut from the player's own ROM at runtime (art folder, served as assets/); the app's state and actions go through NB (the
   native bridge). game.js holds what is fixed for this game. Plain JS, no build step. */
(function () {
  'use strict';
  var A = 'assets/', SZ = window.SIZES || {}, F = window.FONTS || {}, O = window.ORIG || {}, G = window.GAME, S3 = G.id === 's3';

  // ------------------------------------------------------------------ helpers
  function esc(s) { return String(s).replace(/[&<>"]/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]; }); }
  /** a picture at an integer scale with its size set (no layout shift) */
  function im(n, s, cls, alt, style) {
    var z = SZ[n] || [16, 16]; s = s || 1;
    return '<img class="px ' + (cls || '') + '" src="' + A + n + '.png" width="' + z[0] * s + '" height="' + z[1] * s + '" alt="' + esc(alt || '') + '"' +
      (style ? ' style="' + style + '"' : '') + ' decoding="async">';
  }
  /** a sprite placed by its mapping origin (pivot at 0,0 of the parent .piv) */
  function at(n, s, cls, alt) { var o = O[n] || [0, 0]; return im(n, s, cls, alt, 'left:' + o[0] * s + 'px;top:' + o[1] * s + 'px'); }
  /** text in one of the bitmap fonts: ds0 / ds1 (the ROM's menu font, 8 x 8), b / c (A.I.R.'s Sonic 3 style fonts) */
  function bm(text, font, s, cls) {
    s = s || 2; font = font || 'b';
    var up = String(text).toUpperCase().replace(/&/g, 'AND').replace(/'/g, ''), out = '';
    if (font === 'ds0' || font === 'ds1') {
      var cs = F.ds.chars;
      for (var k = 0; k < up.length; k++) {
        var i = cs.indexOf(up[k]);
        if (i < 0) { out += '<i style="width:' + 8 * s + 'px;height:' + 8 * s + 'px"></i>'; continue; }
        out += '<i style="width:' + 8 * s + 'px;height:' + 8 * s + 'px;background-image:url(' + A + 'font-' + font + '.png);background-size:' + cs.length * 8 * s + 'px ' + 8 * s + 'px;background-position:-' + i * 8 * s + 'px 0"></i>';
      }
    } else {
      var f = F[font];
      for (var j = 0; j < up.length; j++) {
        var g = f.g[up[j]];
        if (!g) { out += '<i style="width:' + (f.h > 16 ? 8 : 5) * s + 'px;height:' + f.h * s + 'px"></i>'; continue; }
        out += '<i style="width:' + g[1] * s + 'px;height:' + f.h * s + 'px;background-image:url(' + A + 'font-' + font + '.png);background-size:' + f.w * s + 'px ' + f.h * s + 'px;background-position:-' + g[0] * s + 'px 0;margin-right:' + s + 'px"></i>';
      }
    }
    return '<span class="bm ' + (cls || '') + '" role="img" aria-label="' + esc(text) + '">' + out + '</span>';
  }
  function bmw(text, font, s) { // width of a ds text
    return String(text).replace(/&/g, 'AND').length * 8 * (s || 2);
  }
  /** an animation strip (frames side by side on one pivot) */
  function anim(n, s, secs, cls) {
    var a = SZ[n]; s = s || 1;
    return '<span class="sprite anim ' + (cls || '') + '" style="width:' + a[0] * s + 'px;height:' + a[1] * s + 'px;background-image:url(' + A + n + '.png);background-size:' + a[0] * a[2] * s + 'px ' + a[1] * s +
      'px;--sw:' + a[0] * a[2] * s + 'px;animation-duration:' + (secs || .5) + 's;animation-timing-function:steps(' + a[2] + ')" role="img" aria-label="' + esc(n.replace(/^a-/, '').replace('-', ' ')) + '"></span>';
  }
  /** a sprite that flips between frames on one shared timer */
  function flip(names, s, ms, cls, style) {
    var z = SZ[names[0]];
    return '<img class="px flip ' + (cls || '') + '" data-f="' + names.join(',') + '" data-ms="' + (ms || 200) + '" src="' + A + names[0] + '.png" width="' + z[0] * (s || 1) + '" height="' + z[1] * (s || 1) + '" alt=""' + (style ? ' style="' + style + '"' : '') + '>';
  }
  setInterval(function () {
    var now = Date.now();
    document.querySelectorAll('.screen.on img.flip').forEach(function (el) {
      var f = el.dataset.f.split(','), i = Math.floor(now / +el.dataset.ms) % f.length, src = A + f[i] + '.png';
      if (el.getAttribute('src') !== src) el.setAttribute('src', src);
    });
  }, 50);
  var toastT;
  function toast(msg) {
    var t = document.getElementById('toast'); t.textContent = msg; t.classList.add('show');
    clearTimeout(toastT); toastT = setTimeout(function () { t.classList.remove('show'); }, 1900);
  }
  function zone(id) { for (var i = 0; i < G.zones.length; i++) if (G.zones[i].id === id) return G.zones[i]; return G.zones[0]; }
  function zoneNo(id) { for (var i = 0; i < G.zones.length; i++) if (G.zones[i].id === id) return i + 1; return 1; }
  function chr(id) { for (var i = 0; i < G.chars.length; i++) if (G.chars[i].id === id) return G.chars[i]; return G.chars[0]; }
  function popcount(b) { var n = 0; while (b) { n += b & 1; b >>= 1; } return n; }
  /** the title card name of a zone (Hidden Palace has none of its own: the menu font) */
  function tcName(z, s) { return SZ['tc-' + z] ? im('tc-' + z, s || 1, '', zone(z).name) : bm(zone(z).name, 'b', 2); }
  function lifeIcon(ch) { var c = chr(ch); return im('life-' + (c.lead === 'tails' ? 'tails' : c.lead), 1, '', c.name); }
  /** the seven emeralds around a pivot, placed as the Data Select draws them (frames 0x10..0x16) */
  function emRing(bits, s) {
    var o = '';
    for (var k = 0; k < 7; k++) if ((bits >> k) & 1) o += at('em-' + k, s || 2, '', 'Chaos Emerald ' + (k + 1));
    return o;
  }
  /** the Data Select's red arrow (frame 0x0f, top half), turned for left / right */
  function arr(dir, s) { return im('arr-up', s || 1, 'arr', dir === 'l' ? 'Left' : dir === 'r' ? 'Right' : dir === 'd' ? 'Down' : 'Up', 'transform:rotate(' + { u: 0, r: 90, d: 180, l: -90 }[dir] + 'deg)'); }
  /** the selection cursor: Sonic 3's title menu shoe; S&K's title selector (Sonic pointing) */
  function cursor() { return S3 ? im('shoe', 2, 'shoe') : im('k-mini4', 1, 'shoe'); }
  function onoff(on) { return '<span class="onoff" aria-hidden="true"><span class="' + (on ? 'on' : '') + '">' + bm('ON', 'b', 2) + '</span><span class="' + (on ? '' : 'on') + '">' + bm('OFF', 'b', 2) + '</span></span>'; }

  // ------------------------------------------------------------------ state
  var S = {
    screen: 'title', sel: Math.max(0, G.last), slots: G.slots.map(function (s) { return s ? Object.assign({}, s) : null; }), mode: 'menu', ready: true, setup: {},
    nosaveCh: G.chars[0].id, titleCh: 0,
    ng: { lead: G.chars[0].lead === 'sonic' ? G.chars[0].id : G.chars[0].id, buddy: true, slot: 3 },
    lv: { zone: G.zones[0].id, act: 1 },
    o: { zoom: 1, ff: 3, skipEnd: 'auto', skipCut: 'auto', music: 10, sfx: 10, jump: 10, assist: false, side: 'helper', intro: true, air: {} },
    p: { sel: 0, assist: false }, main: 0, track: 0, mapFrom: 'extras', bsStage: 1, pz: null, optSlot: -2
  };
  /** the native state into the page: slots, the slot played last, options, the game being played (pause), what the setup needs */
  function loadState(pickLast) {
    var st = NB.call('state');
    if (!st) return;
    G.slots = st.slots; G.last = st.last;
    S.slots = st.slots.map(function (s) { return s ? Object.assign({}, s) : null; });
    if (pickLast) S.sel = st.last >= 0 ? st.last : 0;
    if (st.o) S.o = Object.assign(S.o, st.o);
    S.ready = !!st.ready; S.setup = st.setup || {}; S.mode = st.mode || 'menu'; S.pz = st.pause || null;
    S.shortcut = !!st.canShortcut; S.sound = st.sound || null;
    if (st.zone) G.mapZone = st.zone;
  }
  S.ng.lead = S3 ? 'st' : 'sonic'; // S3: a Data Select character (Sonic and Tails / Sonic / Tails); S&K: the lead
  function leadChar() { return S.ng.lead; }

  // ------------------------------------------------------------------ shared chrome
  /** the title card's red bar: drawn in its red (#fc0000), with the bar's own lettering at the foot (S3: A.I.R.'s, S&K: the ROM's) */
  function redbar() { return S3 ? im('air-badge', 1, '', 'Sonic 3 A.I.R.') : im('tc-badge', 1, '', 'Sonic and Knuckles'); }
  function badge() { return S3 ? '<span class="badge">' + im('mon-sonic', 1, '', 'Sonic 3') + '</span>' : '<span class="badge">' + im('tc-badge', 1, '', 'Sonic and Knuckles') + '</span>'; }
  function head(title, sub) {
    return '<div class="head"><div class="hl">' + bm(title, 'tc', 1) + (sub ? '<span>' + sub + '</span>' : '') + '</div>' + badge() + '</div>';
  }
  function back(to, label) { return '<button class="backbtn" data-go="' + to + '" aria-label="Back">' + arr('l', 2) + bm(label || 'BACK', 'b', 2) + '</button>'; }
  function foot(to, right) { return '<div class="foot">' + back(to) + '<div class="grow">' + (right || '') + '</div></div>'; }
  function sect(t) { return '<div class="sect">' + bm(t, 'by', 2) + '</div>'; }
  function runner(cls) { var c = chr(S.ng.lead); return c.run ? anim(c.run, 1, .4, cls) : im(c.ds, 1, cls); }

  // ------------------------------------------------------------------ 1. title
  function title() {
    var inner;
    if (S3) {
      inner = im('air-title-bg', 1, 't-bg', '', '') + flip(['t-tornado0', 't-tornado1', 't-tornado2', 't-tornado3', 't-tornado4', 't-tornado5'], 1, 70, 't-tornado') +
        im('t-emblem', 1, 't-emblem', 'Sonic in the ring') + flip(['t-hand0', 't-hand1'], 1, 260, 't-hand') + im('t-banner', 1, 't-banner', 'Sonic 3, Sonic the Hedgehog') +
        im('t-sega', 1, 't-sega', '1994 Sega') +
        '<span class="t-touch t-blink">' + bm('TOUCH TO START', 'by', 2) + '</span>';
    } else {
      inner = im('air-sk-bg', 1, 't-bg') + '<span class="k-ground"></span>' + im('k-deathegg', 1, 't-egg', 'The Death Egg') + im('k-chars', 1, 'k-chars', 'Sonic and Knuckles') +
        im('k-logo', 1, 'k-logo', 'Sonic and Knuckles') + im('k-tm', 1, 'k-tm') + im('k-sega', 1, 'k-sega', '1994 Sega') +
        '<span class="k-sel" aria-hidden="true"><span class="k-opt">' + flip(['k-mini4', 'k-mini5', 'k-mini6', 'k-mini5'], 1, 180) + im('k-sel-sonic', 1) + '</span>' +
        '<span class="k-opt">' + flip(['k-mini7', 'k-mini8'], 1, 220) + im('k-sel-knuckles', 1) + '</span></span>' +
        '<span class="t-touch t-blink">' + bm('TOUCH TO START', 'by', 2) + '</span>';
    }
    return '<section class="screen title" data-s="title" aria-label="Title screen"><div class="tstage" id="tstage">' + inner + '</div>' +
      '<button class="tap" data-go="main" aria-label="Touch to start"></button><div class="tfoot">' + esc(G.name) + ' · on Sonic 3 A.I.R.</div></section>';
  }
  function layoutTitle() {
    var st = document.getElementById('tstage'), ph = document.getElementById('phone');
    if (!st) return;
    var W = ph.clientWidth, H = ph.clientHeight, s = W / 320, h = Math.round(H / s);
    st.style.width = '320px'; st.style.height = h + 'px'; st.style.transform = 'scale(' + s + ')';
    var q = function (sel) { return st.querySelector(sel); };
    function put(el, x, y) { if (el) { el.style.left = x + 'px'; el.style.top = y + 'px'; } }
    function spr(sel, name, x, y) { var o = O[name] || [0, 0]; put(q(sel), x + o[0], y + o[1]); }
    if (S3) {
      // titlescreen.lemon: the plane pair at 0,0; banner object at (0x120, 0xf0), hand (0x148, 0xdc), Tornado y 0xc0, menu (0xf0, 0x140), (c) (0x158, 0x14c); minus 0x80
      var ft = Math.max(0, Math.round((h - 224) * 0.4));
      put(q('.t-bg'), -80, ft); put(q('.t-emblem'), 0, ft);
      spr('.t-banner', 't-banner', 160, ft + 112); spr('.t-hand', 't-hand0', 200, ft + 92); spr('.t-tornado', 't-tornado0', 0, ft + 64);
      spr('.t-sega', 't-sega', 216, ft + 210);
      put(q('.t-touch'), 160 - 112, Math.min(h - 40, ft + 224 + Math.round((h - ft - 224) * 0.3)));
    } else {
      // titlescreen_sk.lemon: island backdrop drawn 0x168 / 0xa8 off the terrain object, Death Egg (0x140, 0xb0), logo (0x120) where it settles, characters plane at 0,0
      var fk = Math.max(96, Math.round((h - 224) * 0.42));
      put(q('.t-bg'), -80, fk - 95); put(q('.k-chars'), 0, fk);
      var gr = q('.k-ground'); put(gr, 0, fk + 220); gr.style.width = '320px'; gr.style.height = Math.max(0, h - fk - 220) + 'px';
      spr('.t-egg', 'k-deathegg', 192, fk + 18);
      spr('.k-logo', 'k-logo', 160, fk + 172); put(q('.k-tm'), 286, fk + 194);
      spr('.k-sega', 'k-sega', 230, fk + 224 + 14);
      put(q('.k-sel'), 98, fk + 224 + 30); put(q('.t-touch'), 160 - 112, Math.min(h - 40, fk + 224 + 124)); // below the two lines of the character select (2 x 40 px from fk + 254)
    }
  }

  // ------------------------------------------------------------------ 2. main menu
  function main() {
    var s = G.last >= 0 ? S.slots[G.last] : null, z = s ? zone(s.zone) : null;
    var items = [['PLAY GAME', 'saves', 'ds-' + (S3 ? 'st' : 'sonic'), 'New game or a saved slot'], ['LEVEL SELECT', 'levels', 'mon-ring', 'Any zone, any act'], ['OPTIONS', 'options', 'mon-shield', 'Zoom, speed, skip, sound'],
      ['EXTRAS', 'extras', 'bs-sphere', 'Map, Blue Spheres, sound test'], ['EXIT', '', 'mon-robotnik', '']];
    var list = '<div class="mlist">' + items.map(function (it, i) {
      return '<button class="card mbtn' + (i === S.main ? ' sel' : '') + '"' + (it[1] ? ' data-go="' + it[1] + '"' : ' data-a="exit"') + ' aria-label="' + it[0] + '">' +
        '<span class="ic">' + im(it[2], 1) + '</span>' + cursor() + '<span>' + bm(it[0], i === S.main ? 'by' : 'b', 2) + (it[3] ? '<span class="hint" style="display:block">' + it[3] + '</span>' : '') + '</span>' +
        '<span class="cur">' + runner() + '</span></button>';
    }).join('') + '</div>';
    var cont = !s ? '' : '<button class="card cont" data-a="cont" aria-label="Continue slot ' + (G.last + 1) + ', ' + z.name + ' act ' + s.act + '"><span class="top"><span class="pic">' + im('zp-' + s.zone, 2, '', z.name) + '</span>' +
      '<span class="info">' + bm('CONTINUE', 'by', 2) + '<span class="row" style="gap:6px">' + lifeIcon(s.ch) + bm('*' + s.lives, 'b', 2) + '</span>' +
      '<span class="row" style="gap:6px">' + bm(popcount(s.em) + '', 'b', 2) + emRow(s.em, 1) + '</span>' + bm('SLOT ' + (G.last + 1), 'b', 1) + '</span></span>' +
      '<span class="tcrow">' + tcName(s.zone) + (SZ['tc-' + s.zone] ? im('tc-zone', 1) : '') + im('tc-act' + s.act, 1, '', 'Act ' + s.act) + '</span></button>';
    var art = S3 ? im('ds-st', 3, 'mainart') : '<span class="mainart row" style="gap:0">' + im('ds-sonic', 3) + im('ds-knuckles', 3) + '</span>';
    return '<section class="screen" data-s="main" aria-label="Main menu"><div class="head" style="justify-content:center">' + im(G.headArt, 1, '', G.name) + '</div>' +
      '<div class="body">' + cont + list + art + '</div>' +
      '<div class="foot"><button class="backbtn" data-go="title" aria-label="Title">' + arr('l', 2) + bm('TITLE', 'b', 2) + '</button><div class="grow">' + bm(S3 ? 'SONIC 3 AIR' : 'S AND K AIR', 'b', 1) + '</div></div></section>';
  }
  /** emeralds in a row (pause, continue card): the 8 x 8 Data Select emeralds */
  function emRow(bits, s) {
    var o = '<span class="row" style="gap:' + 2 * s + 'px" role="img" aria-label="' + popcount(bits) + ' of 7 Chaos Emeralds">';
    for (var k = 0; k < 7; k++) o += im('em-' + k, s, (bits >> k) & 1 ? '' : 'off', '', (bits >> k) & 1 ? '' : 'opacity:.2');
    return o + '</span>';
  }

  // ------------------------------------------------------------------ 3. save select (the Data Select)
  /** empty-slot TV static, drawn in code: a 4-frame noise strip painted once into a stylesheet */
  (function () {
    try {
      var c = document.createElement('canvas'), x, d, f, i, v, st = document.createElement('style');
      c.width = 640; c.height = 112; x = c.getContext('2d'); d = x.createImageData(640, 112);
      for (f = 0; f < 4; f++) for (var y = 0; y < 112; y++) for (var px = 0; px < 160; px++) {
        i = (y * 640 + f * 160 + px) * 4; v = (Math.random() * 200 + 30) | 0;
        if (y % 4 === 0) v = v >> 1;
        d.data[i] = d.data[i + 1] = d.data[i + 2] = v; d.data[i + 3] = 255;
      }
      x.putImageData(d, 0, 0);
      st.textContent = '.tvw .static{background-image:url(' + c.toDataURL() + ')}';
      document.head.appendChild(st);
    } catch (e) {}
  })();
  function tv(s, i) {
    var sel = S.sel === i, o;
    o = '<button class="tvw' + (sel ? ' sel' : '') + '" data-a="slot" data-i="' + i + '" aria-pressed="' + sel + '" aria-label="Slot ' + (i + 1) + (s ? ', ' + zone(s.zone).name + ' act ' + s.act : ', new game') + '">' + im('tv', 2, 'tvimg');
    if (s) {
      var pic = s.clear ? im(s.clear, 2, '', 'Game complete') : im('zp-' + s.zone, 2, '', zone(s.zone).name);
      o += '<span class="scr">' + pic + '</span>';
      o += '<span class="lbl" style="top:144px">' + bm(s.clear ? 'CLEAR' : 'ZONE ' + zoneNo(s.zone), 'ds1', 2) + '</span>';
      o += '<span class="piv" style="left:96px;top:276px">' + at(chr(s.ch).ds, 2, '', chr(s.ch).name) + emRing(s.em, 2) + '</span>';
      o += '<span class="lbl" style="top:322px;gap:4px">' + lifeIcon(s.ch) + bm('*' + s.lives, 'b', 2) + '</span>';
    } else {
      o += '<span class="scr"><span class="static" role="img" aria-label="Static"></span><span class="q" aria-hidden="true">?</span></span>' +
        '<span class="lbl" style="top:144px">' + bm('NEW', 'ds1', 2) + '</span>' +
        '<span class="piv" style="left:96px;top:276px">' + at(chr(sel ? S.newCh || G.chars[0].id : G.chars[0].id).ds, 2) + (sel ? at('ds-arrows', 2, 'arrows', 'Change character') : '') + '</span>' +
        (sel ? '<span class="arrowbtn" data-a="nch" data-d="-1" style="top:160px" role="button" aria-label="Previous character"></span><span class="arrowbtn" data-a="nch" data-d="1" style="top:284px" role="button" aria-label="Next character"></span>' : '');
    }
    o += '<span class="num">' + bm(String(i + 1), 'b', 2) + '</span>';
    return o + '</button>';
  }
  /** a sprite centred on x 0 with its bottom on y 0 (for the boxes, whose pictures are not drawn around a pivot) */
  function ctr(n, s, cls, alt) { var z = SZ[n]; return im(n, s, cls, alt, 'left:' + (-z[0] * s / 2) + 'px;top:' + (-z[1] * s) + 'px'); }
  function nosave() {
    var sel = S.sel === -1;
    return '<button class="tvw box' + (sel ? ' sel' : '') + '" data-a="slot" data-i="-1" aria-pressed="' + sel + '" aria-label="No save">' + im('tv-nosave', 2, 'tvimg') +
      '<span class="piv" style="left:88px;top:150px">' + ctr('dc-' + S.nosaveCh, 2, '', chr(S.nosaveCh).name) + (sel ? '<span style="position:absolute;left:-16px;top:-116px">' + im('ds-arrows', 2, 'arrows') + '</span>' : '') + '</span>' +
      (sel ? '<span class="arrowbtn" data-a="nsch" data-d="-1" style="top:20px;left:32px" role="button" aria-label="Previous character"></span><span class="arrowbtn" data-a="nsch" data-d="1" style="top:120px;left:32px" role="button" aria-label="Next character"></span>' : '') +
      '<span class="lbl" style="top:172px;left:32px">' + bm('NO SAVE', 'ds1', 2) + '</span></button>';
  }
  function delbox() {
    var sel = S.sel === 8;
    return '<button class="tvw box' + (sel ? ' sel' : '') + '" data-a="slot" data-i="8" aria-pressed="' + sel + '" aria-label="Delete a save">' + im('tv-nosave', 2, 'tvimg') +
      '<span class="piv" style="left:88px;top:160px">' + flip(['ds-robotnik0', 'ds-robotnik1'], 2, 400, '', 'position:absolute;left:' + (-SZ['ds-robotnik0'][0]) + 'px;top:' + (-SZ['ds-robotnik0'][1] * 2) + 'px') + '<span style="position:absolute;left:' + (-SZ['ds-del'][0]) + 'px;top:' + (-SZ['ds-robotnik0'][1] * 2 - SZ['ds-del'][1] * 2 - 4) + 'px">' + im('ds-del', 2, '', 'Delete') + '</span></span>' +
      '<span class="lbl" style="top:170px;left:32px">' + bm('DELETE', 'ds1', 2) + '</span></button>';
  }
  function saves() {
    var s = S.sel >= 0 && S.sel < 8 ? S.slots[S.sel] : null, info;
    if (S.sel === -1) info = '<span class="l1">' + bm('NO SAVE', 'by', 2) + '</span><span class="hint">Play as ' + chr(S.nosaveCh).name + ' from ' + zone(G.zones[0].id).name + ', nothing is saved. Arrows change the character.</span>';
    else if (S.sel === 8) info = '<span class="l1">' + bm('DELETE', 'by', 2) + '</span><span class="hint">Pick this, then the slot to clear, the way the game does it.</span>';
    else if (s) info = '<span class="l1">' + tcName(s.zone) + (SZ['tc-' + s.zone] ? im('tc-zone', 1) : '') + im('tc-act' + s.act, 1) + '</span>' +
      '<span class="hint">' + chr(s.ch).name + (s.buddy ? ' with Tails' : '') + ' · ' + s.lives + ' lives · ' + s.cont + ' continues · ' + popcount(s.em) + ' of 7 ' + G.emeralds + (s.clear ? ' · game complete' : '') + '</span>';
    else info = '<span class="l1">' + bm('SLOT ' + (S.sel + 1) + ' NEW', 'by', 2) + '</span><span class="hint">Arrows pick the character, tap the TV again to start.</span>';
    var dots = '<div class="dots" aria-hidden="true">'; for (var k = -1; k <= 8; k++) dots += '<i class="' + (k === S.sel ? 'on' : '') + '"></i>'; dots += '</div>';
    var used = !!s;
    return '<section class="screen saves" data-s="saves" aria-label="Save select">' + head('DATA SELECT') +
      '<div class="body"><span class="dsbg" aria-hidden="true"></span><div class="tvs" id="tvs">' + nosave() + S.slots.map(tv).join('') + delbox() + '</div>' + dots +
      '<div class="card dsinfo">' + info + '</div></div>' +
      '<div class="foot" style="flex-direction:column;align-items:stretch;gap:6px"><div class="slotbar">' +
      '<button data-a="play" aria-label="' + (used ? 'Play' : 'New game') + '">' + bm(used || S.sel === -1 ? 'PLAY' : 'NEW', 'by', 2) + '</button>' +
      '<button data-a="slotlv" ' + (used ? '' : 'disabled') + ' aria-label="Level select">' + bm('LEVEL', 'b', 2) + '</button>' +
      '<button data-a="del" ' + (used ? '' : 'disabled') + ' aria-label="Delete">' + im('ds-del', 1, '', 'Delete') + '</button></div>' +
      '<div class="row" style="justify-content:space-between">' + back('main') + '<span class="grow">' + bm(S.sel === -1 ? 'NO SAVE' : S.sel === 8 ? 'DELETE' : 'SLOT ' + (S.sel + 1), 'b', 1) + '</span></div></div></section>';
  }

  // ------------------------------------------------------------------ 4. new game
  function newgame() {
    var n = S.ng, z0 = G.zones[0].id;
    var leads = S3 ? [['st', 'Sonic and Tails', 'Tails follows; a second player can take him over'], ['sonic', 'Sonic', 'Spin dash, insta-shield'], ['tails', 'Tails', 'Flies and swims']] :
      [['sonic', 'Sonic', 'Insta-shield, Super forms'], ['knuckles', 'Knuckles', 'Glides and climbs, his own routes']];
    var cards = leads.map(function (l, k) {
      var on = n.lead === l[0];
      // the Data Select picture of the choice, trimmed to its pixels and centred on a shared baseline; the picked one hops
      var who = im('dc-' + l[0], 2, 'who' + (on ? ' hop' : ''), l[1]);
      return '<button class="card char' + (on ? ' sel' : '') + (S3 && k === 0 ? ' wide' : '') + '" data-a="nglead" data-c="' + l[0] + '" aria-pressed="' + on + '" aria-label="' + l[1] + '">' +
        '<span class="stagepic">' + (S3 && k === 0 ? im('pv-' + z0 + '1', 2, 'pano') : im('zp-' + z0, 2)) + who + '</span><span class="nm">' + bm(l[1], on ? 'by' : 'b', 2) + '</span><span class="hint">' + l[2] + '</span></button>';
    }).join('');
    return '<section class="screen" data-s="newgame" aria-label="New game">' + head('PLAYER SELECT', bm('SLOT ' + (n.slot + 1), 'b', 2)) +
      '<div class="body">' + sect('PLAYER') + '<div class="chars">' + cards + '</div>' +
      (S3 ? '' : '<div class="later" aria-label="Room for a second character, coming later">' + bm('SECOND PLAYER', 'b', 2) + '<span class="hint">Coming later: a buddy and how he follows you.</span></div>') +
      sect('START') + '<div class="card opt"><div class="row" style="gap:8px;flex-wrap:wrap">' + tcName(z0) + im('tc-zone', 1) + im('tc-act1', 1) + '</div></div>' +
      '<button class="card mbtn" data-a="ngopts" aria-label="Options"><span class="ic">' + im('mon-shield', 1) + '</span><span>' + bm('OPTIONS', 'b', 2) + '<span class="hint" style="display:block">' + (S3 ? 'Zoom, cutscenes, Tails, sound, A.I.R. tweaks' : 'Zoom, cutscenes, speed, sound, A.I.R. tweaks') + '</span></span><span class="cur">' + arr('r', 2) + '</span></button></div>' +
      '<div class="foot">' + back('saves') + '<button class="startbtn" data-a="ngstart" aria-label="Start">' + bm('START', 'b', 2) + '</button></div></section>';
  }

  // ------------------------------------------------------------------ 5. level select
  function levels() {
    var L = S.lv, z = zone(L.zone), pv = 'pv-' + L.zone + (SZ['pv-' + L.zone + L.act] ? L.act : 1);
    var bar = redbar();
    var cells = G.zones.map(function (q) {
      var on = q.id === L.zone;
      return '<button class="card zcell' + (on ? ' sel' : '') + '" data-a="lvz" data-z="' + q.id + '" aria-pressed="' + on + '" aria-label="' + q.name + '">' + im('zp-' + q.id, 1, '', q.name) +
        '<span class="zl">' + bm(q.id, on ? 'by' : 'b', 2) + '</span></button>';
    }).join('');
    var acts = [1, 2].map(function (a) {
      var dis = a > z.acts;
      return '<button class="card" data-a="lva" data-n="' + a + '" aria-pressed="' + (L.act === a) + '" ' + (dis ? 'disabled' : '') + ' aria-label="Act ' + a + (dis ? ', this zone has one act' : '') + '">' + im('tc-act' + a, 2, '', 'Act ' + a) + '</button>';
    }).join('');
    return '<section class="screen" data-s="levels" aria-label="Level select">' + head('LEVEL SELECT') +
      '<div class="body"><div class="pan"><span class="strip" style="background-image:url(' + A + pv + '.png)"></span>' +
      '<div class="tcard"><span class="bar">' + bar + '</span><span class="tcname">' + tcName(L.zone) + '<span class="row" style="gap:6px">' + (SZ['tc-' + L.zone] ? im('tc-zone', 1) : '') + '</span></span></div></div>' +
      '<div class="acts">' + acts + '<span class="hint" style="flex:1">' + z.name + (z.acts === 1 ? ' has one act' : ', act ' + L.act) + '. Plays with slot ' + (S.sel >= 0 && S.sel < 8 ? S.sel + 1 : 1) + '\'s character.</span></div>' +
      '<div class="zgrid">' + cells + '</div></div>' +
      '<div class="foot">' + back('main') + '<button class="startbtn" data-a="lvgo" aria-label="Go">' + bm('GO', 'b', 2) + '</button></div></section>';
  }

  // ------------------------------------------------------------------ 6. options
  function options() {
    var o = S.o;
    function seg(key, list) {
      return '<div class="seg" role="group">' + list.map(function (v) {
        return '<button data-a="opt" data-k="' + key + '" data-v="' + v[0] + '" aria-pressed="' + (String(o[key]) === String(v[0])) + '">' + bm(v[1], 'b', 2) + '</button>';
      }).join('') + '</div>';
    }
    function vol(key, label, icon) {
      var bars = ''; for (var i = 1; i <= 10; i++) bars += '<i class="' + (i <= o[key] ? 'on' : '') + '" style="height:' + (8 + i * 2) + 'px"></i>';
      return '<div class="card opt"><div class="row" style="justify-content:space-between;flex-wrap:nowrap">' + '<span class="row" style="gap:8px">' + im(icon, 1) + bm(label, 'b', 2) + '</span></div>' +
        '<div class="vol" style="margin-top:8px"><button data-a="vol" data-k="' + key + '" data-d="-1" aria-label="' + label + ' down">' + arr('l', 1) + '</button>' +
        '<span class="bars" role="img" aria-label="' + label + ' ' + o[key] * 10 + '%">' + bars + '</span><button data-a="vol" data-k="' + key + '" data-d="1" aria-label="' + label + ' up">' + arr('r', 1) + '</button>' + bm(o[key] === 10 ? 'MAX' : o[key] === 0 ? 'OFF' : String(o[key] * 10), 'by', 2) + '</div></div>';
    }
    var airl = G.airOpts.map(function (a, i) {
      return '<div class="card airopt off" aria-disabled="true">' + im(a[2], 1, 'pic', a[0]) + '<span class="tx"><b>' + a[0] + '</b><span class="hint">' + a[1] + '</span></span>' + bm('LATER', 'b', 1) + '</div>';
    }).join('');
    var groups = [['VIEW', 'o-view'], ['SKIP', 'o-skip'], ['SOUND', 'o-sound'], [S3 ? 'TAILS' : 'BUDDY', 'o-buddy'], ['AIR', 'o-air']];
    var jump = '<nav class="ojump" aria-label="Sections">' + groups.map(function (g) { return '<button data-a="ojump" data-t="' + g[1] + '">' + bm(g[0], 'b', 1) + '</button>'; }).join('') + '</nav>';
    return '<section class="screen" data-s="options" aria-label="Options">' + head('OPTIONS') + jump +
      '<div class="body" id="optbody">' +
      '<span id="o-view"></span>' + sect('VIEW') + '<div class="card opt">' + bm('ZOOM', 'b', 2) + '<div style="margin-top:8px">' + seg('zoom', [[1, '1X'], [2, '1.25X']]) + '</div><p class="hint">1.25X shows more of the level around you; the menus stay sharp.</p></div>' +
      '<div class="card opt">' + bm('FAST FORWARD', 'b', 2) + '<div style="margin-top:8px">' + seg('ff', [[2, '2X'], [3, '3X'], [4, '4X']]) + '</div><p class="hint">While the button is held. The music keeps its pitch.</p></div>' +
      '<span id="o-skip"></span>' + sect('SKIP') + '<div class="card opt">' + bm('END OF ACT', 'b', 2) + '<div style="margin-top:8px">' + seg('skipEnd', [['auto', 'AUTO'], ['on', 'ON'], ['off', 'OFF']]) + '</div><p class="hint">Off, on a button press, or automatic: the score tally, the capsule and the title cards.</p></div>' +
      '<div class="card opt">' + bm('CUTSCENES', 'b', 2) + '<div style="margin-top:8px">' + seg('skipCut', [['auto', 'AUTO'], ['on', 'ON'], ['off', 'OFF']]) + '</div><p class="hint">' + (S3 ? 'Knuckles\' ambushes and the zone intros' : 'The Knuckles and Eggrobo scenes') + ', same rule (one setting in the game).</p></div>' +
      '<button class="card toggle" data-a="optb" data-k="intro" aria-pressed="' + !!o.intro + '"><span class="row"><span>' + bm('PLAY INTRO ON START', 'b', 2) + '<span class="hint" style="display:block">The SEGA logo and the title with its music when the app opens. One tap skips it.</span></span></span>' + onoff(!!o.intro) + '</button>' +
      '<span id="o-sound"></span>' + sect('SOUND') + vol('music', 'MUSIC', 'mon-super') + vol('sfx', 'SOUND FX', 'mon-ring') + vol('jump', 'JUMP', 'mon-shoes') +
      '<span id="o-buddy"></span>' + sect(S3 ? 'TAILS' : 'BUDDY') + (S3 ?
        '<button class="card toggle" data-a="optb" data-k="assist" aria-pressed="' + o.assist + '"><span class="row">' + im('life-tails', 1) + '<span>' + bm('TAILS ASSIST', 'b', 2) + '<span class="hint" style="display:block">Tails flies in and carries you over pits</span></span></span>' + onoff(o.assist) + '</button>' +
        '<div class="card opt">' + bm('SIDEKICK', 'b', 2) + '<div style="margin-top:8px">' + seg('side', [['classic', 'CLASSIC'], ['helper', 'HELPER'], ['close', 'CLOSE']]) + '</div><p class="hint">How the CPU Tails follows: as in 1994, keeping up, or always at your side.</p></div>' :
        '<p class="hint" style="margin:-2px 0 8px">For the second character. Coming later; shown so the menu has its place.</p>' +
        '<div class="card toggle off" aria-disabled="true"><span class="row">' + im('life-tails', 1) + '<span>' + bm('TAILS ASSIST', 'b', 2) + '<span class="hint" style="display:block">Tails flies in and carries you over pits</span></span></span>' + bm('LATER', 'b', 1) + '</div>' +
        '<div class="card opt off" aria-disabled="true">' + bm('SIDEKICK', 'b', 2) + '<p class="hint">How the CPU buddy follows: as in 1994, keeping up, or always at your side.</p>' + bm('LATER', 'b', 1) + '</div>') +
      '<span id="o-air"></span>' + sect('AIR') + '<p class="hint" style="margin:-2px 0 8px">Sonic 3 A.I.R.\'s own options and tweaks. Not wired into this app yet; the list is here so the menu has its place.</p>' + airl + soundtrackCard() +
      '</div>' + foot(S.optFrom || 'main', bm('OPTIONS', 'b', 1)) + '</section>';
  }

  // ------------------------------------------------------------------ 7. pause
  function pause() {
    var s = S.pz || { zone: 'mhz', act: 1, ch: 'sonic', lives: 3, em: 0 }, z = zone(s.zone), pv = 'pv-' + s.zone + (SZ['pv-' + s.zone + s.act] ? s.act : 1);
    var bar = redbar();
    var items = [['RESUME', ''], ['RESTART', ''], ['LEVEL MAP', ''], ['OPTIONS', ''], ['ASSIST', 'assist'], ['SAVE AND EXIT', '']];
    var list = items.map(function (it, i) {
      var rt = it[1] === 'assist' ? (S3 ? '<span class="rt">' + im('life-tails', 1, '', 'Tails') + onoff(S.p.assist) + '</span>' : '<span class="rt" style="opacity:.45">' + im('life-tails', 1, '', 'Tails') + bm('LATER', 'b', 1) + '</span>') : '';
      return '<button class="pitem' + (S.p.sel === i ? ' sel' : '') + '" data-a="pi" data-i="' + i + '" aria-label="' + it[0] + (it[1] ? (S.p.assist ? ' on' : ' off') : '') + '"><span class="cur">' + runnerFor(s.ch) + '</span>' + bm(it[0], S.p.sel === i ? 'by' : 'b', 2) + rt + '</button>';
    }).join('');
    return '<section class="screen pause" data-s="pause" aria-label="Pause menu"><div class="ptop"><span class="strip" style="background-image:url(' + A + pv + '.png)"></span>' +
      '<span class="bar">' + bar + '</span><div class="tcard"><div class="names">' + tcName(s.zone) + '<span class="actrow">' + (SZ['tc-' + s.zone] ? im('tc-zone', 1) : '') + im('tc-act' + s.act, 1, '', 'Act ' + s.act) + '</span>' +
      im('air-paused', 1, '', 'Game paused', 'margin-top:8px') + '</div></div></div>' +
      '<div class="ppanel"><div class="pems">' + emRow(s.em, 2) + '<span class="row" style="gap:6px">' + lifeIcon(s.ch) + bm('*' + s.lives, 'b', 2) + '</span></div>' +
      '<div class="pitems">' + list + '</div></div></section>';
  }
  function runnerFor(ch) { var c = chr(ch); return c.run ? anim(c.run, 1, .4) : im(c.ds, 1); }
  function mapScreen() {
    var z = zone(G.mapZone), imgs = '';
    [1, 2].forEach(function (a) { if (SZ['pv-' + z.id + a]) imgs += im('pv-' + z.id + a, 3, '', z.name + ' act ' + a); });
    return '<section class="screen" data-s="map" aria-label="Level map">' + head('LEVEL MAP', tcName(z.id)) +
      '<div class="mapv" id="mapv"><div class="acts2">' + imgs + '</div></div>' +
      '<div class="legend">' + im('mon-ring', 1) + im('mon-shield', 1) + im('sign-' + (chr((S.pz || (G.last >= 0 && S.slots[G.last]) || { ch: 'sonic' }).ch).lead === 'knuckles' ? 'knuckles' : 'sonic'), 1) + '<span>Drag to pan · both acts of the zone (A.I.R.\'s act previews; the in-game map draws the act itself)</span></div>' +
      foot(S.mapFrom, bm('DRAG', 'b', 1)) + '</section>';
  }

  // ------------------------------------------------------------------ 8. extras
  function extras() {
    var z = zone(G.mapZone);
    return '<section class="screen" data-s="extras" aria-label="Extras">' + head('MORE') +
      '<div class="body">' +
      '<button class="card xrow" data-a="tomap"><span class="xpic cover">' + im('zp-' + z.id, 2, '', z.name) + '</span><span>' + bm('LEVEL MAP', 'b', 2) + '<span class="hint" style="display:block">Both acts of the zone you are in, to pan around</span></span></button>' +
      '<button class="card xrow" data-go="bspheres"><span class="xpic">' + im('air-sec-bluesphere', 1, '', 'Blue Spheres') + '</span><span>' + bm('BLUE SPHERES', 'b', 2) + '<span class="hint" style="display:block">' + (S3 ? 'The special stages on their own' : 'The lock-on game: endless stages by number') + '</span></span></button>' +
      '<button class="card xrow" data-go="sound"><span class="xpic">' + (S3 ? im('t-sound', 1, '', 'Sound test') : im('mon-super', 2, '', 'Sound test')) + '</span><span>' + bm('SOUND TEST', 'b', 2) + '<span class="hint" style="display:block">Every track, in A.I.R.\'s own sound test</span></span></button>' +
      '<button class="card xrow" data-go="credits"><span class="xpic">' + im(S3 ? 'zp-clear1' : 'zp-cleark0', 1, '', 'Ending picture') + '</span><span>' + bm('CREDITS', 'b', 2) + '<span class="hint" style="display:block">Who made what</span></span></button>' +
      '<button class="card xrow" data-a="classic"><span class="xpic">' + im('air-sec-levelselect', 1) + '</span><span>' + bm('AIR MENUS', 'b', 2) + '<span class="hint" style="display:block">A.I.R.\'s own main menu, untouched (Back returns here)</span></span></button>' +
      '<button class="card xrow" data-a="soundtrack"><span class="xpic">' + im('mon-super', 2, '', 'Remastered soundtrack') + '</span><span>' + bm('SOUNDTRACK', 'b', 2) + '<span class="hint" style="display:block">' + soundtrackLine() + '</span></span></button>' +
      '</div>' + foot('main') + '</section>';
  }
  function bspheres() {
    var sph = '', rows = [[0.5, 30, 1], [0.35, 70, 1.5], [0.65, 70, 1.5], [0.2, 128, 2], [0.5, 128, 2], [0.8, 128, 2]];
    rows.forEach(function (r) { sph += '<span class="sph" style="left:calc(' + r[0] * 100 + '% - ' + 12 * r[2] + 'px);top:' + (66 + r[1] * .9) + 'px">' + im('bs-sphere', r[2] === 1 ? 1 : 2, '', 'Blue sphere') + '</span>'; });
    var stage = S.bsStage;
    return '<section class="screen" data-s="bspheres" aria-label="Blue Spheres">' + head('BLUE SPHERES') +
      '<div class="body"><div class="bsfield" aria-hidden="true"><span class="bsfloor"></span>' + sph +
      '<span class="bshud"><span class="row" style="gap:4px">' + im('bs-sphere', 1) + bm('32', 'by', 2) + '</span>' + '<span class="row" style="gap:4px">' + bm('0', 'by', 2) + im('bs-ringbox', 1) + '</span></span>' +
'</div>' +
      '<p class="hint">Blue Spheres is part of A.I.R.\'s own Extras: PLAY opens its menus (Extras, then Blue Spheres).</p>' +
      sect('STAGE') + '<div class="stbig"><button class="card" data-a="bs" data-d="-1" aria-label="Previous stage">' + arr('l', 2) + '</button>' + bm(('0000000' + stage).slice(-8), 'b', 3) +
      '<button class="card" data-a="bs" data-d="1" aria-label="Next stage">' + arr('r', 2) + '</button></div>' +
      '<p class="hint" style="text-align:center">Stage numbers like the lock-on game; each has a level code.</p>' +
      '<div class="row" style="justify-content:center;gap:8px;margin-top:10px">' + im('bs-getblue', 1) + im('bs-spheres', 1) + '</div></div>' +
      '<div class="foot">' + back('extras') + '<button class="startbtn" data-a="bsgo">' + bm('PLAY', 'b', 2) + '</button></div></section>';
  }
  function sound() {
    var tr = G.zones.map(function (z, i) { return [z.id.toUpperCase() + ' 1', z.name + ' act 1']; });
    tr = tr.concat([['BOSS', 'Boss'], ['SPECIAL', 'Special stage'], ['1UP', 'Extra life']]);
    var list = tr.map(function (t, i) {
      return '<button class="card track' + (S.track === i ? ' sel' : '') + '" data-a="trk" data-i="' + i + '">' + bm(('0' + (i + 1)).slice(-2), 'by', 2) + '<span>' + bm(t[0], 'b', 2) + '<span class="hint" style="display:block">' + t[1] + '</span></span><span class="eq"><i></i><i style="animation-delay:.2s"></i><i style="animation-delay:.4s"></i><i style="animation-delay:.1s"></i></span></button>';
    }).join('');
    return '<section class="screen" data-s="sound" aria-label="Sound test">' + head('SOUND TEST') +
      '<div class="body"><p class="hint" style="margin:0 0 10px">The list shows what the game has; A.I.R.\'s sound test plays them (button below).</p><div class="tracks">' + list + '</div></div>' + '<div class="foot">' + back('extras') + '<button class="startbtn" data-a="airsound" aria-label="Open A.I.R. sound test">' + bm('PLAY', 'b', 2) + '</button></div></section>';
  }
  function credits() {
    return '<section class="screen" data-s="credits" aria-label="Credits">' + head('CREDITS') +
      '<div class="body credits">' + im(G.headArt, 1) + G.credits.map(function (r) { return '<div>' + bm(r[0], 'by', 2) + '<div style="margin-top:6px">' + bm(r[1], 'b', 1) + '</div></div>'; }).join('') +
      '<div class="row" style="gap:6px">' + im('sign-sonic', 1) + im('sign-knuckles', 1) + im('sign-robotnik', 1) + '</div>' +
      '<button class="card" data-a="licences" style="padding:10px 14px;min-height:48px" aria-label="Licences and source">' + bm('LICENCES AND SOURCE', 'b', 1) + '</button></div>' + foot('extras') + '</section>';
  }

  // ------------------------------------------------------------------ render + navigation
  var SCREENS = { setup: setup, title: title, main: main, saves: saves, newgame: newgame, levels: levels, options: options, pause: pause, extras: extras, map: mapScreen, bspheres: bspheres, sound: sound, credits: credits };
  var PARENT = {};
  var PRE = {};
  function render(keep) {
    var el = document.getElementById('screens'), old = el.querySelector('.screen.on .body, .screen.on .ppanel'), top = old ? old.scrollTop : 0;
    var ot = el.querySelector('#tvs'), tl = ot ? ot.scrollLeft : null;
    el.innerHTML = SCREENS[S.screen]();
    var sc = el.querySelector('.screen'); sc.classList.add('on');
    document.getElementById('phone').classList.toggle('plain', S.screen === 'title' || S.screen === 'pause' || S.screen === 'saves' || S.screen === 'map' || S.screen === 'setup');
    if (keep) { var b = sc.querySelector('.body, .ppanel'); if (b) b.scrollTop = top; }
    sc.querySelectorAll('img.flip').forEach(function (im) { im.dataset.f.split(',').forEach(function (n) { if (!PRE[n]) { PRE[n] = new Image(); PRE[n].src = A + n + '.png'; } }); });
    if (S.screen === 'title') layoutTitle();
    if (S.screen === 'saves') centreTv(keep && tl !== null ? tl : null);
    if (S.screen === 'map') { var m = sc.querySelector('.mapv'); if (m) m.scrollLeft = 200; }
  }
  /** keep the selected TV in the middle; swiping the row picks the TV that lands there */
  function centreTv(prev) {
    var row = document.getElementById('tvs'); if (!row) return;
    var sel = row.querySelector('.tvw.sel'); if (!sel) return;
    var target = sel.offsetLeft + sel.offsetWidth / 2 - row.clientWidth / 2;
    if (prev !== null) { row.scrollLeft = prev; if (Math.abs(prev - target) > 2) row.scrollTo({ left: target, behavior: 'smooth' }); }
    else row.scrollLeft = target;
    var t;
    row.addEventListener('scroll', function () {
      clearTimeout(t);
      t = setTimeout(function () {
        var mid = row.scrollLeft + row.clientWidth / 2, best = null, bd = 1e9;
        row.querySelectorAll('.tvw').forEach(function (b) { var d = Math.abs(b.offsetLeft + b.offsetWidth / 2 - mid); if (d < bd) { bd = d; best = b; } });
        if (best && +best.dataset.i !== S.sel) { S.sel = +best.dataset.i; render(true); }
      }, 140);
    }, { passive: true });
  }
  function go(s) { S.screen = s; render(false); }

  // ------------------------------------------------------------------ the setup page (before any art exists: plain, no game pictures)
  function setup() {
    var t = S.setup || {}, busy = t.phase === 'copy' || t.phase === 'extract';
    var msg = t.phase === 'copy' ? 'Copying the ROM… ' + (t.pct || 0) + '%' : t.phase === 'extract' ? 'Cutting the pictures out of your ROM… ' + (t.pct || 0) + '%' : '';
    return '<section class="screen setup on" data-s="setup" aria-label="Set up"><div class="body" style="display:flex;flex-direction:column;justify-content:center;align-items:center;text-align:center;gap:16px">' +
      '<div style="font:700 28px/1.1 system-ui,sans-serif;color:#fcd800;letter-spacing:.02em">SONIC &amp; KNUCKLES</div>' +
      '<p style="max-width:300px;margin:0;color:#fcd8b4;font-size:15px">This app plays Sonic &amp; Knuckles on Sonic 3 A.I.R. It needs your own copy of the game: pick <b>Sonic_Knuckles_wSonic3.bin</b> (the 4 MB Sonic 3 &amp; Knuckles ROM).</p>' +
      '<p style="max-width:300px;margin:0;color:#fcd8b4;font-size:13px;opacity:.8">The ROM stays on this phone. The menu pictures are cut from it once, here, and nothing of the game is stored in the app itself.</p>' +
      (t.err ? '<p role="alert" style="max-width:300px;margin:0;color:#ff8a80;font-size:14px">' + esc(t.err) + '</p>' : '') +
      (busy ? '<p aria-live="polite" style="margin:0;color:#fff;font-size:15px">' + msg + '</p>' : '<button class="startbtn" data-a="import" aria-label="Choose the ROM" style="font:700 17px system-ui,sans-serif;color:#fff;min-height:56px;padding:0 24px">CHOOSE ROM</button>') +
      '</div></section>';
  }

  // ------------------------------------------------------------------ the soundtrack (A.I.R.'s remastered one, an optional download)
  function soundtrackLine() {
    var t = S.sound || {};
    return t.state === 'downloading' ? 'Downloading ' + (t.pct || 0) + '%' : t.have ? 'Remastered soundtrack installed' : 'Optional download, about 132 MB';
  }
  function soundtrackCard() {
    var t = S.sound || {}, dl = t.state === 'downloading';
    return '<div class="card opt">' + bm('REMASTERED SOUNDTRACK', 'b', 2) + '<p class="hint">' + soundtrackLine() + '. It plays from the next start of a game.</p><div class="seg" style="margin-top:8px">' +
      (dl ? '<button data-a="stdl" data-v="stop">' + bm('STOP', 'b', 2) + '</button>' : t.have ? '<button data-a="stdl" data-v="delete">' + bm('DELETE', 'b', 2) + '</button>' : '<button data-a="stdl" data-v="start">' + bm('DOWNLOAD', 'b', 2) + '</button>') + '</div></div>';
  }

  // ------------------------------------------------------------------ actions
  function go2(to) { if (to) go(to); }
  var JUMPS = [2, 5, 10];
  function slotOf(i) { return i >= 0 && i < 8 ? S.slots[i] : null; }
  function charOf(i) { return i === -1 ? S.nosaveCh : (slotOf(i) ? slotOf(i).ch : (S.newCh || G.chars[0].id)); }

  document.addEventListener('click', function (e) {
    var t = e.target.closest('[data-go],[data-a]');
    if (!t || t.disabled) return;
    var d = t.dataset;
    if (d.go !== undefined && !d.a) {
      if (d.go === 'options') { S.optFrom = S.screen; S.optSlot = -2; }
      if (d.go) go(d.go);
      return;
    }
    var o = S.o, a = d.a;
    switch (a) {
      case 'import': S.setup = {}; NB.call('import'); break;
      case 'exit': NB.call('exit'); break;
      case 'cont': NB.call('continue', { slot: G.last }); break;
      case 'nch': case 'nsch':
        e.stopPropagation();
        var list = G.chars.map(function (c) { return c.id; }), key = a === 'nch' ? 'newCh' : 'nosaveCh', cur = list.indexOf(S[key] || list[0]);
        S[key] = list[(cur + (+d.d) + list.length) % list.length]; render(true); break;
      case 'slot':
        var i = +d.i;
        if (e.target.closest('.arrowbtn')) break;
        if (S.sel === i) play(); else { S.sel = i; render(true); }
        break;
      case 'play': play(); break;
      case 'slotlv': S.lv.zone = S.slots[S.sel].zone; S.lv.act = S.slots[S.sel].act; go('levels'); break;
      case 'del': askDelete(); break;
      case 'nglead': S.ng.lead = d.c; render(true); break;
      case 'ngopts': S.optFrom = 'newgame'; S.optSlot = S.ng.slot; NB.call('optslot', { slot: S.ng.slot, ch: S.ng.lead }); loadState(); go('options'); break;
      case 'ojump': var tg = document.getElementById(d.t), ob = document.getElementById('optbody'); if (tg && ob) ob.scrollTo({ top: tg.offsetTop - 4, behavior: 'smooth' }); break;
      case 'ngstart': NB.call('newgame', { slot: S.ng.slot, ch: S.ng.lead }); break;
      case 'lvz': S.lv.zone = d.z; if (S.lv.act > zone(d.z).acts) S.lv.act = 1; render(true); break;
      case 'lva': S.lv.act = +d.n; render(true); break;
      case 'lvgo': NB.call('level', { zone: S.lv.zone, act: S.lv.act, ch: charOf(S.sel >= 0 && S.sel < 8 ? S.sel : -1) }); break;
      case 'opt': o[d.k] = typeof o[d.k] === 'number' ? +d.v : d.v; NB.call('opt', { k: d.k, v: o[d.k], slot: S.optSlot }); render(true); break;
      case 'optb': o[d.k] = !o[d.k]; NB.call('opt', { k: d.k, v: o[d.k] ? 1 : 0, slot: S.optSlot }); render(true); break;
      case 'vol':
        if (d.k === 'jump') { var ji = JUMPS.indexOf(o.jump); if (ji < 0) ji = 2; o.jump = JUMPS[Math.max(0, Math.min(2, ji + (+d.d)))]; }
        else o[d.k] = Math.max(0, Math.min(10, o[d.k] + (+d.d)));
        NB.call('opt', { k: d.k, v: o[d.k], slot: S.optSlot }); render(true); break;
      case 'stdl': NB.call('soundtrack', { op: d.v }); setTimeout(function () { loadState(); render(true); }, 300); break;
      case 'soundtrack': S.optFrom = 'extras'; go('options'); setTimeout(function () { var tg2 = document.getElementById('o-air'), ob2 = document.getElementById('optbody'); if (tg2 && ob2) ob2.scrollTop = tg2.offsetTop - 4; }, 0); break;
      case 'pi':
        var n = +d.i; S.p.sel = n;
        if (n === 0) return NB.call('resume');
        if (n === 1) return NB.call('restart');
        if (n === 2) return NB.call('map');
        if (n === 3) { S.optFrom = 'pause'; return go('options'); }
        if (n === 4) { toast('Tails assist: coming later, with the second character'); render(true); break; }
        if (n === 5) return NB.call('quit');
        break;
      case 'tomap': S.mapFrom = 'extras'; go('map'); break;
      case 'bs': S.bsStage = Math.max(1, S.bsStage + (+d.d)); render(true); break;
      case 'bsgo': case 'classic': case 'airsound': NB.call('airmenus'); break;
      case 'trk': S.track = +d.i; render(true); break;
      case 'licences': NB.call('licences'); break;
      case 'shortcut': closeModal(); NB.call('shortcut'); go('title'); break;
      case 'noshortcut': closeModal(); go('title'); break;
    }
  });
  function play() {
    if (S.sel === -1) return NB.call('nosave', { ch: S.nosaveCh });
    if (S.sel === 8) { toast('Pick the slot to delete'); return; }
    var s = S.slots[S.sel];
    if (s) NB.call('continue', { slot: S.sel });
    else { S.ng.slot = S.sel; var c = chr(S.newCh || G.chars[0].id); S.ng.lead = c.id; go('newgame'); }
  }
  function closeModal() { var m = document.getElementById('modal'); m.hidden = true; m.innerHTML = ''; m.onclick = null; }
  function askDelete() {
    var m = document.getElementById('modal');
    m.innerHTML = '<div class="card dlg" role="dialog" aria-label="Delete slot ' + (S.sel + 1) + '?">' + '<div class="row" style="gap:12px">' + flip(['ds-robotnik0', 'ds-robotnik1'], 2, 400) + im('ds-yesno', 2, '', 'Yes or no') + '</div>' +
      bm('DELETE SLOT ' + (S.sel + 1), 'by', 2) + '<div class="btns"><button data-m="yes" aria-label="Yes">' + bm('YES', 'by', 2) + '</button><button data-m="no" aria-label="No">' + bm('NO', 'b', 2) + '</button></div></div>';
    m.hidden = false;
    m.onclick = function (e) {
      var b = e.target.closest('[data-m]'); if (!b && e.target !== m) return;
      if (b && b.dataset.m === 'yes') { var n = S.sel; NB.call('delete', { slot: n }); loadState(); S.sel = n; render(true); toast('Slot ' + (n + 1) + ' deleted'); }
      closeModal();
    };
  }
  /** the page was loaded before the pictures existed: reload it, and offer the shortcut once it is up again */
  function reloadWithOffer() {
    try { sessionStorage.setItem('offerShortcut', '1'); } catch (e) {}
    location.reload();
  }
  /** after the import: offer the home-screen shortcut (its icon is the S&K logo, built from the ROM just imported) */
  function offerShortcut() {
    if (!S.shortcut) return go('title');
    var m = document.getElementById('modal');
    m.innerHTML = '<div class="card dlg" role="dialog" aria-label="Add a home-screen shortcut"><div class="row">' + im('k-logo', 1, '', 'Sonic and Knuckles') + '</div>' + bm('ADD HOME SCREEN SHORTCUT', 'by', 1) +
      '<p class="hint" style="text-align:center;margin:0">An icon with the Sonic &amp; Knuckles logo from your ROM. Long-press it for Continue and New game.</p>' +
      '<div class="btns"><button data-a="shortcut" aria-label="Add">' + bm('ADD', 'by', 2) + '</button><button data-a="noshortcut" aria-label="Not now">' + bm('NOT NOW', 'b', 2) + '</button></div></div>';
    m.hidden = false;
  }

  // ------------------------------------------------------------------ native callbacks and Back
  /** the ROM import / picture extraction reports here */
  window.__setup = function (t) {
    S.setup = t || {};
    if (t && t.phase === 'done') { if (!window.SIZES) { reloadWithOffer(); return; } loadState(); S.screen = 'title'; render(false); offerShortcut(); return; }
    if (S.screen !== 'setup') { S.screen = 'setup'; }
    render(false);
  };
  /** a game ended (or the app came to the front): the slots again, the slot just played selected */
  window.__returned = function () {
    loadState(true);
    if (S.mode === 'pause') return;
    if (!S.ready) { S.screen = 'setup'; return render(false); }
    if (S.screen === 'setup') S.screen = 'title';
    render(true);
  };
  /** the pause screen: the game just paused (the page stays loaded between pauses) */
  window.__pause = function (st) {
    S.mode = 'pause'; S.pz = st.pause; S.o = Object.assign(S.o, st.o || {}); S.slotNow = st.slot; S.optSlot = st.slot; S.p.sel = 0; S.sound = st.sound || S.sound;
    if (st.zone) G.mapZone = st.zone;
    S.screen = 'pause'; render(false);
  };
  var BACK = { main: 'title', saves: 'main', newgame: 'saves', levels: 'main', extras: 'main', bspheres: 'extras', sound: 'extras', credits: 'extras' };
  /** Android Back: true = handled here, false = leave the app (menu) / resume the game (pause) */
  window.__back = function () {
    var m = document.getElementById('modal');
    if (!m.hidden) { closeModal(); return true; }
    if (S.mode === 'pause') {
      if (S.screen === 'options' || S.screen === 'map') { go('pause'); return true; }
      return false;
    }
    var sc = S.screen;
    if (sc === 'title' || sc === 'setup') return false;
    if (sc === 'options') { go(S.optFrom || 'main'); return true; }
    if (sc === 'map') { go(S.mapFrom || 'extras'); return true; }
    go(BACK[sc] || 'main');
    return true;
  };
  /** the UI handlers of a few screens call back here for the pause page's Back button (the foot's back) */
  window.addEventListener('resize', function () { if (S.screen === 'title') layoutTitle(); });
  setInterval(function () { if ((S.screen === 'options' || S.screen === 'extras') && S.sound && S.sound.state === 'downloading') { loadState(); render(true); } }, 1500);

  // a "done" pushed by the native side before this page was ready is lost: while the setup page shows work, ask again
  setInterval(function () {
    if (S.screen !== 'setup' || !S.setup || (S.setup.phase !== 'extract' && S.setup.phase !== 'copy')) return;
    loadState();
    if (S.ready) { if (!window.SIZES) { reloadWithOffer(); return; } S.screen = 'title'; render(false); }
  }, 1000);

  var q = (location.hash || '').slice(1);
  loadState(true);
  if (S.mode === 'pause') S.screen = 'pause';
  else if (!S.ready) S.screen = 'setup';
  else if (SCREENS[q]) S.screen = q;
  render(false);
  try { if (sessionStorage.getItem('offerShortcut') === '1') { sessionStorage.removeItem('offerShortcut'); if (S.ready && S.screen === 'title') offerShortcut(); } } catch (e) {}
  window.__go = go; // for the screenshot script
})();

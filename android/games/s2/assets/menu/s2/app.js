/* The Sonic 2 menu (from mockup 7), built from Sonic 2 (2013)'s own art, cut from the player's Data.rsdk. Plain JS, no build step. Talks to the app through window.Android.call. */
(function () {
  'use strict';
  var A = 'assets/';
  var SZ = window.SIZES || {}, FONTS = window.FONTS, AN = window.ANIMS, G = window.GAME;

  // ------------------------------------------------------------------ helpers
  function esc(s) { return String(s).replace(/[&<>"]/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]; }); }
  function src(n) { return A + n + '.png'; }
  /** a sprite at a scale with its size set (no layout shift); pixel art unless hd */
  function im(n, s, cls, alt, eager) {
    var z = SZ[n] || [16, 16]; s = s || 1;
    return '<img class="' + (/^(art|box-[uje]|chev|back|mon|sign|pause|ff)/.test(n) ? 'hd ' : 'px ') + (cls || '') + '" src="' + src(n) + '" width="' + Math.round(z[0] * s) + '" height="' + Math.round(z[1] * s) +
      '" alt="' + esc(alt || '') + '"' + (eager ? '' : ' loading="lazy"') + ' decoding="async">';
  }
  /** a picture window (CSS sets its box) */
  function win(n, cls, alt) { return '<img class="px ' + (cls || 'z') + '" src="' + src(n) + '" alt="' + esc(alt || '') + '" loading="lazy" decoding="async">'; }
  /** text in one of the game's bitmap fonts: card (title card letters), w8 / y8 (8 x 8 menu font), label (the 2013 menus) */
  function bm(text, font, s, cls) {
    font = font || 'w8'; var f = FONTS[font]; s = s || 2;
    var up = String(text).toUpperCase().replace(/&/g, font === 'label' ? '&' : 'AND'), out = '';
    for (var k = 0; k < up.length; k++) {
      var ch = up[k], g = f.g[ch];
      if (ch === ' ') { out += '<i style="width:' + f.sp * s + 'px;height:' + f.h * s + 'px"></i>'; continue; }
      if (!g) continue;
      var mr = f.a ? (f.a[ch] - g[1]) * s : f.adv * s;
      out += '<i style="width:' + g[1] * s + 'px;height:' + f.h * s + 'px;background-image:url(' + A + 'font-' + font + '.png);background-size:' + f.w * s + 'px ' + f.h * s +
        'px;background-position:-' + g[0] * s + 'px 0;margin-right:' + mr + 'px"></i>';
    }
    return '<span class="bm ' + (font === 'label' ? 'smooth ' : '') + (cls || '') + '" role="img" aria-label="' + esc(text) + '">' + out + '</span>';
  }
  /** width of a text at scale 1 in a bitmap font */
  function bmw(text, font) {
    var f = FONTS[font], w = 0, up = String(text).toUpperCase();
    for (var k = 0; k < up.length; k++) { var g = f.g[up[k]]; w += up[k] === ' ' ? f.sp : g ? (f.a ? f.a[up[k]] : g[1] + f.adv) : 0; }
    return w;
  }
  /** the biggest of the scales at which the text fits the width */
  function fit(text, font, avail, scales) { for (var i = 0; i < scales.length; i++) if (bmw(text, font) * scales[i] <= avail) return scales[i]; return scales[scales.length - 1]; }
  function phoneW() { var p = document.getElementById('phone'); return Math.min(p ? p.clientWidth : 390, 430); }
  function lbl(t, s) { return bm(t, 'label', s || 0.55); }
  /** an animation strip from Data/Animations (*.ani), every frame on one pivot */
  function anim(n, s, secs) {
    var a = AN[n]; s = s || 1;
    return '<span class="sprite px anim-sd" style="width:' + a[0] * s + 'px;height:' + a[1] * s + 'px;background-image:url(' + A + 'a-' + n + '.png);background-size:' + a[0] * a[2] * s + 'px ' + a[1] * s +
      'px;--sw:' + a[0] * a[2] * s + 'px;animation-duration:' + (secs || .5) + 's;animation-timing-function:steps(' + a[2] + ')" role="img" aria-label="' + esc(n.replace('-', ' ')) + '"></span>';
  }
  var toastT;
  function toast(msg) {
    var t = document.getElementById('toast'); t.textContent = msg; t.classList.add('show');
    clearTimeout(toastT); toastT = setTimeout(function () { t.classList.remove('show'); }, 1900);
  }

  // ------------------------------------------------------------------ data (zone names: Data/Game/StringList.txt)
  var ZONES = G.zones;
  function zone(id) { for (var i = 0; i < ZONES.length; i++) if (ZONES[i].id === id) return ZONES[i]; return ZONES[0]; }
  function actPic(z, a) { return SZ['act-' + z + a] ? 'act-' + z + a : null; }
  var CHARS = {}; G.chars.forEach(function (c) { CHARS[c.id] = c.name; });
  function nat(cmd, args) {
    try { return JSON.parse(window.Android.call(cmd, JSON.stringify(args || {}))); } catch (e) { return {}; }
  }
  function team(ch, bud) { return CHARS[ch] + (bud && bud !== 'none' ? ' & ' + CHARS[bud] : ''); }

  var S = {
    screen: 'title', sel: 0, slots: [], last: -1, rom: false, art: false, ver: '', busy: false, err: '',
    ng: { ch: 'sonic', bud: 'tails', slot: 0 },
    lv: { zone: 'ehz', act: 1 },
    o: { zoom: 0, ff: 3, skip: true, music: 10, sfx: 10, jump: 10, assist: true, box: 0, intro: true },
    main: 0, mapFrom: 'extras'
  };
  var BOXES = ['us', 'jp', 'eu'];
  function sync() {
    var st = nat('state', { slot: -1 });
    if (!st.slots) return;
    S.slots = st.slots; S.last = st.last; S.rom = st.rom; S.art = st.art; S.o = st.o; S.ver = st.ver;
    if (S.sel < 0 || S.sel >= S.slots.length) S.sel = S.last >= 0 ? S.last : 0;
  }
  /** the act number picture: none on the one-act zones and the special stages */
  function actTag(zid, a, s) { var z = zone(zid); return z.acts > 1 && zid !== 'ss' ? im('tc-' + a, s || 1, 'act', 'Act ' + a) : ''; }

  // ------------------------------------------------------------------ shared chrome (the Sonic 2 title card: blue, red zigzag, yellow band)
  function head(title, right) {
    return '<div class="head"><span class="sub">' + bm(G.title, 'y8', 1) + '</span><div class="htitle">' + bm(title, 'card', fit(title, 'card', phoneW() - 58 - (right ? 72 : 0), [2, 1.5, 1])) + '<span class="hr">' + (right || '') + '</span></div></div><div class="check" aria-hidden="true"></div>';
  }
  function back(to) { return '<button class="backbtn" data-go="' + to + '" aria-label="Back">' + im('back', 1) + '</button>'; }
  function foot(to, right) { return '<div class="foot">' + back(to) + '<div class="grow">' + (right ? '<span class="chip">' + right + '</span>' : '') + '</div></div>'; }
  function sect(t) { return '<div class="sect">' + bm(t, 'y8', 2) + '</div>'; }
  function gems(bits, s) {
    var o = '<span class="gems" role="img" aria-label="' + popcount(bits) + ' of 7 Chaos Emeralds">';
    for (var i = 0; i < 7; i++) o += im('emerald-' + i, s || 1, (bits >> i) & 1 ? '' : 'off', '');
    return o + '</span>';
  }
  function popcount(b) { var n = 0; while (b) { n += b & 1; b >>= 1; } return n; }
  // the 2P sheet's own ON / OFF buttons: red = the active one
  function onoff(on) { return '<span class="onoff" aria-hidden="true">' + im(on ? 'b-on-r' : 'b-on', 1.5) + im(on ? 'b-off' : 'b-off-r', 1.5) + '</span>'; }
  function okbtn(act, label, red) { return '<button class="okbtn" data-a="' + act + '" aria-label="' + esc(label) + '">' + im(red ? 'b-ok-r' : 'b-ok', 2) + '</button>'; }
  function mbtn(t, go, sel, act, icon) {
    return '<button class="card mbtn' + (sel ? ' sel' : '') + '"' + (go ? ' data-go="' + go + '"' : '') + (act ? ' data-a="' + act + '"' : '') + ' aria-label="' + esc(t) + '">' +
      '<span class="row" style="gap:12px">' + (icon ? im(icon, 1, '', '') : '') + lbl(t, .55) + '</span><span class="chv">' + im('chev', .9, '') + im('chev-y', .9, 'y') + '</span></button>';
  }
  function duo(ch, bud, s) { return '<span class="duo">' + im('life-' + ch, s || 1, '', CHARS[ch]) + (bud && bud !== 'none' ? im('life-' + bud, s || 1, '', CHARS[bud]) : '') + '</span>'; }

  // ------------------------------------------------------------------ 1. title (Title/STLogo.txt final pose, TinkleStars.txt, Start.txt)
  function title() {
    var stars = '';
    for (var k = 0; k < 4; k++) stars += im('t-star' + (k % 3), 1, 't-star ts' + k, '', true);
    return '<section class="screen title" data-s="title" aria-label="Title screen"><div class="tstage" id="tstage">' +
      '<div class="t-band t-sky"></div><div class="t-band t-sea"></div><div class="t-band t-deep"></div>' +
      im('t-top', 1, 't-top', '', true) + im('t-tails', 1, 't-tails', 'Tails', true) + im('t-thand', 1, 't-thand', '', true) + im('t-sonic', 1, 't-sonic', 'Sonic', true) + im('t-shand', 1, 't-shand', '', true) +
      im('t-bottom', 1, 't-bottom', 'Sonic the Hedgehog 2', true) + stars + im('t-touch', 1, 't-touch', 'Touch to start', true) + im('t-copy', 1, 't-copy', 'Sega 1992, Sega 2013', true) +
      '</div><button class="tap" data-go="main" aria-label="Touch to start"></button></section>';
  }
  // the 320-wide title view scaled to the phone; the background layer (sky bands, the island on the horizon at row ~200) sits so
  // the emblem's banner ends above the island; STLogo.txt frame offsets around the emblem centre
  var titleT = null;
  function layoutTitle() {
    var st = document.getElementById('tstage'), ph = document.getElementById('phone');
    if (!st) return;
    var W = ph.clientWidth, H = ph.clientHeight, s = W / 320, h = Math.ceil(H / s), w = 320, cx = 160;
    st.style.width = w + 'px'; st.style.height = h + 'px'; st.style.transform = 'scale(' + s + ')'; st.style.background = 'var(--sky)';
    var bgTop = Math.round(h * 0.62) - 200, cy = bgTop + 112;
    var q = function (sel) { return st.querySelector(sel); };
    function at(el, x, y) { el.style.left = x + 'px'; el.style.top = y + 'px'; }
    var sk = q('.t-sky'); at(sk, 0, bgTop); sk.style.width = w + 'px'; sk.style.height = '256px'; sk.style.backgroundSize = '1024px 256px'; sk.style.animation = 'sea 90s linear infinite';
    var dp = q('.t-deep'); at(dp, 0, bgTop + 256); dp.style.width = w + 'px'; dp.style.height = Math.max(0, h - bgTop - 256) + 'px'; dp.style.background = 'var(--sky)';
    q('.t-sea').style.display = 'none';
    at(q('.t-top'), cx - 128, cy - 78); at(q('.t-bottom'), cx - 128, cy - 8);
    at(q('.t-tails'), cx - 83, cy - 68); at(q('.t-thand'), cx - 11, cy - 26); at(q('.t-sonic'), cx, cy - 79); at(q('.t-shand'), cx + 41, cy - 47);
    [[cx - 110, cy - 60], [cx + 96, cy - 40], [cx - 70, cy + 60], [cx + 60, cy - 90]].forEach(function (p, k) { var e = q('.ts' + k); at(e, p[0], p[1]); e.style.animationDelay = (k * .37) + 's'; });
    at(q('.t-touch'), cx - 57, cy + 104); at(q('.t-copy'), w - 96, h - 28);
  }
  function startTitle() {
    clearInterval(titleT); var tick = 0, offs = [[45, -49], [43, -47], [40, -46], [41, -47]];
    titleT = setInterval(function () {
      if (S.screen !== 'title') { clearInterval(titleT); return; }
      tick++; var e = document.querySelector('.t-shand'), o = offs[tick % 4], ph = document.getElementById('tstage');
      if (e && ph) { e.style.left = (160 + o[0]) + 'px'; e.style.top = (parseInt(document.querySelector('.t-bottom').style.top, 10) + 8 + o[1]) + 'px'; } // STLogo.txt frames 14-17: Sonic's thumb
    }, 140);
  }

  // ------------------------------------------------------------------ 2. main menu
  function main() {
    var last = S.last >= 0 ? S.slots[S.last] : null, z = last ? zone(last.zone) : zone('ehz');
    var items = [['START GAME', 'saves', '', 'life-sonic'], ['2P VERSUS', '', 'vs', 'life-tails'], ['STAGE SELECT', 'levels', '', 'life-knuckles'], ['OPTIONS', 'options', ''], ['EXTRAS', 'extras', ''], ['EXIT', '', 'exit']];
    var cont = last
      ? '<button class="card cont" data-a="cont" aria-label="Continue: ' + z.name + ' act ' + last.act + '"><span class="pic">' + win(actPic(last.zone, last.act) || 'ic-' + last.zone, 'z', z.name) + actTag(last.zone, last.act) + '</span>' +
        '<span class="info">' + bm('CONTINUE', 'y8', 2) + bm(z.name + (last.zone === 'ss' ? ' STAGE' : ' ZONE'), 'w8', 1) + '<span class="row" style="gap:6px">' + duo(last.ch, last.bud) + bm('X ' + last.lives, 'w8', 2) + '</span>' + gems(last.gems, .8) + '</span></button>'
      : '<button class="card cont" data-go="saves" aria-label="New game"><span class="pic">' + win('act-ehz1', 'z', 'Emerald Hill') + im('tc-1', 1, 'act', 'Act 1') + '</span>' +
        '<span class="info">' + bm('NEW GAME', 'y8', 2) + bm('EMERALD HILL ZONE', 'w8', 1) + '<span class="row" style="gap:6px">' + duo('sonic', 'tails') + bm('X 3', 'w8', 2) + '</span></span></button>';
    return '<section class="screen" data-s="main" aria-label="Main menu">' + head('MAIN MENU', im('ls-emblem', 1, '', 'Sonic emblem')) +
      '<div class="body">' + cont +
      '<div class="mlist">' + items.map(function (it, i) { return mbtn(it[0], it[1], i === S.main, it[2], it[3]); }).join('') + '</div>' +
      '<div style="height:70px"></div><span class="runner">' + anim('tails-run', 1, .3) + '</span><span class="runner" style="animation-delay:-.35s">' + anim('sonic-run', 1, .3) + '</span></div>' +
      '<div class="foot"><button class="backbtn" data-go="title" aria-label="Title">' + im('back', 1) + '</button><div class="grow"><span class="chip">' + bm('VERSION ' + (S.ver || ''), 'w8', 1) + '</span></div></div></section>';
  }

  // ------------------------------------------------------------------ 3. save select
  function slotCard(s, i) {
    var sel = S.sel === i, num = '<span class="num">' + bm(String(i + 1), 'y8', 2) + '</span>';
    if (!s) {
      return '<button class="card slot empty' + (sel ? ' sel' : '') + '" data-a="slot" data-i="' + i + '" aria-label="Slot ' + (i + 1) + ', empty, new game">' +
        '<span class="pic"><span class="newg">' + im('mon-life', 1) + lbl('NEW GAME', .45) + '</span></span>' +
        '<span class="meta"><span class="top">' + num + bm('EMPTY', 'w8', 2) + '</span><span class="hint">Tap again to start a new game here</span></span></button>';
    }
    var z = zone(s.zone);
    return '<button class="card slot' + (sel ? ' sel' : '') + '" data-a="slot" data-i="' + i + '" aria-label="Slot ' + (i + 1) + ', ' + z.name + ' act ' + s.act + ', ' + team(s.ch, s.bud) + ', ' + popcount(s.gems) + ' emeralds">' +
      '<span class="pic">' + win(actPic(s.zone, s.act) || 'ic-' + s.zone, 'z', z.name + ' act ' + s.act) + actTag(s.zone, s.act) + '</span>' +
      '<span class="meta"><span class="top">' + num + bm(z.name, sel ? 'y8' : 'w8', 1) + '</span>' +
      '<span class="row" style="gap:6px">' + duo(s.ch, s.bud) + bm('X ' + s.lives, 'w8', 2) + '</span>' + gems(s.gems) +
      '<span class="pills"><span class="pill" style="color:#e0e0e0">' + bm(team(s.ch, s.bud).replace('&', '+'), 'w8', 1) + '</span>' + (popcount(s.gems) === 7 ? '<span class="pill" style="color:#40e0ff">' + bm('SUPER', 'w8', 1) + '</span>' : '') +
      (s.clear ? '<span class="pill" style="color:var(--yellow)">' + bm('CLEAR', 'y8', 1) + '</span>' : '') + '</span></span></button>';
  }
  function saves() {
    var s = S.slots[S.sel], used = !!s;
    return '<section class="screen" data-s="saves" aria-label="Save select">' + head('SAVE SELECT') +
      '<div class="body"><div class="slots">' + S.slots.map(slotCard).join('') +
      '<button class="card toggle" data-a="nosave" aria-label="No save mode">' + '<span>' + lbl('NO SAVE MODE', .5) + '<span class="hint" style="display:block">Play without saving</span></span>' + im('chev', .9) + '</button>' +
      '</div></div><div class="foot tall"><div class="slotbar">' +
      '<button data-a="play" aria-label="' + (used ? 'Play' : 'New game') + '">' + lbl(used ? 'PLAY' : 'NEW', .5) + '</button>' +
      '<button data-go="levels" ' + (used ? '' : 'disabled') + ' aria-label="Stage select">' + lbl('STAGE', .5) + '</button>' +
      '<button class="del" data-a="del" ' + (used ? '' : 'disabled') + ' aria-label="Delete">' + lbl('DELETE', .5) + '</button></div>' +
      '<div class="row" style="justify-content:space-between">' + back('main') + '<span class="chip">' + bm('SLOT ' + (S.sel + 1), 'y8', 1) + '</span></div></div></section>';
  }

  // ------------------------------------------------------------------ 4. new game: player, buddy, options strip
  function newgame() {
    var n = S.ng, o = S.o, bud = n.ch === 'sonic' ? n.bud : 'none';
    function ch(id) {
      var on = n.ch === id;
      return '<button class="card char' + (on ? ' sel' : '') + '" data-a="ngch" data-c="' + id + '" aria-pressed="' + on + '" aria-label="' + CHARS[id] + '">' +
        '<span class="portrait">' + im('art-' + id, .5, '', CHARS[id]) + '</span><span class="sp">' + (on ? anim(id + '-run', 1, .3) : im('life-' + id, 2)) + '</span>' + bm(CHARS[id], on ? 'y8' : 'w8', 1) + '</button>';
    }
    var buds = ['tails', 'none'].map(function (b) {
      var on = n.bud === b;
      return '<button class="card bud' + (on ? ' sel' : '') + '" data-a="ngbud" data-b="' + b + '" aria-pressed="' + on + '" aria-label="Buddy: ' + (b === 'none' ? 'none' : CHARS[b]) + '">' +
        (b === 'none' ? '<span style="height:24px;display:grid;place-items:center">' + bm('ALONE', 'w8', 1) + '</span>' : im('life-' + b, 2, '', CHARS[b])) + bm(b === 'none' ? 'NONE' : CHARS[b], on ? 'y8' : 'w8', 1) + '</button>';
    }).join('');
    return '<section class="screen" data-s="newgame" aria-label="New game">' + head('NEW GAME', bm(n.slot < 0 ? 'NO SAVE' : 'SLOT ' + (n.slot + 1), 'y8', 1)) +
      '<div class="body"><div class="sect">' + im('h-playersel', 1, '', 'Player select') + '</div><div class="chars">' + ch('sonic') + ch('tails') + ch('knuckles') + '</div>' +
      (n.ch === 'sonic' ? sect('BUDDY') + '<div class="buddy" style="grid-template-columns:repeat(2,1fr)">' + buds + '</div>' : '') +
      '<p class="hint" style="margin-top:8px;min-height:17px">Plays as <b>' + team(n.ch, bud) + '</b>' + (bud === 'none' ? ', alone.' : ', Tails follows on the CPU.') + '</p>' +
      sect('OPTIONS') + '<div class="strip">' +
      '<button class="card sopt" data-a="optb" data-k="assist" aria-pressed="' + o.assist + '">' + lbl('TAILS ASSIST', .42) + '<span class="v">' + onoff(o.assist) + '</span></button>' +
      '<button class="card sopt" data-a="optb" data-k="skip" aria-pressed="' + o.skip + '">' + lbl('SKIP ACT END', .42) + '<span class="v">' + onoff(o.skip) + '</span></button>' +
      '<button class="card sopt" data-a="cyc" data-k="zoom" aria-label="Zoom out">' + lbl('ZOOM OUT', .42) + '<span class="v">' + bm(['1X', '1.25X', '1.5X'][o.zoom], 'y8', 2) + '</span></button>' +
      '<button class="card sopt" data-a="cyc" data-k="ff" aria-label="Fast forward">' + lbl('FAST FORWARD', .42) + '<span class="v">' + im('ff', .75) + bm(o.ff + 'X', 'y8', 2) + '</span></button>' +
      '</div></div>' +
      '<div class="foot">' + back('saves') + '<button data-a="ngstart" class="card sel startbtn" aria-label="Start game">' + lbl('START GAME', .5) + im('chev-y', .8) + '</button></div></section>';
  }

  // ------------------------------------------------------------------ 5. level select (the 2P sheet's zone icons, TimeAttack*.png act shots)
  function lvChar() { var s = S.slots[S.sel]; return s ? { ch: s.ch, bud: s.bud } : { ch: 'sonic', bud: 'tails' }; }
  function levels() {
    var L = S.lv, z = zone(L.zone);
    var zs = ZONES.filter(function (q) { return !q.noStart; }).map(function (q) {
      var on = q.id === L.zone;
      return '<button class="card zone' + (on ? ' sel' : '') + '" data-a="lvz" data-z="' + q.id + '" aria-pressed="' + on + '" aria-label="' + q.name + (q.id === 'ss' ? ' stage' : ' zone') + '">' + win('ic-' + q.id, 'z', '') +
        '<span class="zl">' + bm(q.id.toUpperCase(), on ? 'y8' : 'w8', 1) + '</span></button>';
    }).join('');
    var acts = '';
    for (var a = 1; a <= z.acts; a++) {
      var on = L.act === a, pic = actPic(z.id, a);
      acts += '<button class="card actc' + (on ? ' sel' : '') + '" data-a="lva" data-n="' + a + '" aria-pressed="' + on + '" aria-label="' + (z.id === 'ss' ? 'Special stage ' + a : 'Act ' + a) + '">' +
        (pic ? win(pic, 'z', '') : z.id === 'ss' ? win('ss-pic', 'z', '') : win('ic-' + z.id, 'z', '')) +
        '<span class="al">' + (z.id === 'ss' ? '<span class="chip">' + bm(String(a), on ? 'y8' : 'w8', 2) + '</span>' : z.acts > 1 ? im('tc-' + a, 1) : '') + '</span></button>';
    }
    return '<section class="screen" data-s="levels" aria-label="Level select">' + head('STAGE SELECT') +
      '<div class="body"><div class="zones">' + zs + '</div><div class="zname"><span>' + bm(z.name + (z.id === 'ss' ? ' STAGE' : ''), 'card', fit('WING FORTRESS', 'card', phoneW() - 40, [2, 1.5])) + '</span>' + (z.id === 'ss' ? '' : im('tc-zone', 2, '', 'Zone')) + '</div>' +
      '<div class="acts' + (z.acts > 3 ? ' six' : '') + '">' + acts + '</div>' +
      '<p class="hint" style="margin-top:10px">No save: plays from this act as ' + team(lvChar().ch, lvChar().bud) + '.</p></div>' +
      '<div class="foot">' + back('main') + okbtn('lvgo', 'Go', true) + '</div></section>';
  }

  // ------------------------------------------------------------------ 6. options
  function options() {
    var o = S.o;
    function seg(key, list) {
      return '<div class="seg" role="group">' + list.map(function (v) {
        var on = String(o[key]) === String(v[0]);
        return '<button data-a="opt" data-k="' + key + '" data-v="' + v[0] + '" aria-pressed="' + on + '">' + (v[2] || '') + bm(v[1], on ? 'y8' : 'w8', 2) + '</button>';
      }).join('') + '</div>';
    }
    function vol(key, name) {
      var bars = '';
      for (var i = 1; i <= 10; i++) bars += '<i class="' + (i <= o[key] ? 'on' : '') + '" style="height:' + (8 + i * 2) + 'px"></i>';
      return '<div class="vrow">' + lbl(name, .36) + '<div class="vol" style="flex:1"><button data-a="vol" data-k="' + key + '" data-d="-1" aria-label="' + name + ' down">' + bm('-', 'y8', 2) + '</button>' +
        '<span class="bars" role="img" aria-label="' + name + ' ' + o[key] * 10 + '%">' + bars + '</span><button data-a="vol" data-k="' + key + '" data-d="1" aria-label="' + name + ' up">' + bm('+', 'y8', 2) + '</button></div></div>';
    }
    var boxes = [['us', 'US'], ['jp', 'JP'], ['eu', 'EU']].map(function (b) {
      var on = BOXES[o.box || 0] === b[0];
      return '<button class="card boxc' + (on ? ' sel' : '') + '" data-a="opt" data-k="box" data-v="' + BOXES.indexOf(b[0]) + '" aria-pressed="' + on + '" aria-label="Box art ' + b[1] + '">' + im('box-' + b[0], .75, '', b[1] + ' box art') + bm(b[1], on ? 'y8' : 'w8', 2) + '</button>';
    }).join('');
    return '<section class="screen" data-s="options" aria-label="Options">' + head('OPTIONS', im('mon-shoes', 1, '', '')) +
      '<div class="body" id="optbody">' +
      sect('DISPLAY') + '<div class="card opt">' + lbl('ZOOM OUT', .45) + '<div style="margin-top:8px">' + seg('zoom', [[0, '1X'], [1, '1.25X'], [2, '1.5X']]) + '</div><p class="hint">Shows more of the level around the team.</p></div>' +
      '<div class="card opt">' + lbl('FAST FORWARD', .45) + '<div style="margin-top:8px">' + seg('ff', [[2, '2X'], [3, '3X'], [4, '4X']]) + '</div><p class="hint">While the fast forward button is held.</p></div>' +
      '<button class="card toggle" data-a="optb" data-k="skip" aria-pressed="' + o.skip + '"><span>' + lbl('SKIP ACT END', .45) + '<span class="hint" style="display:block">Past the tally and the sign post</span></span>' + onoff(o.skip) + '</button>' +
      '<button class="card toggle" data-a="optb" data-k="intro" aria-pressed="' + !!o.intro + '"><span>' + lbl('PLAY INTRO ON START', .45) + '<span class="hint" style="display:block">The SEGA logo and the title with its music when the app opens. One tap skips ahead.</span></span>' + onoff(!!o.intro) + '</button>' +
      '<button class="card toggle" data-a="optb" data-k="touch" aria-pressed="' + !!o.touch + '"><span>' + lbl('TOUCH CONTROLS', .45) + '<span class="hint" style="display:block">Off: no buttons on screen, for a gamepad. Turn them on again here.</span></span>' + onoff(!!o.touch) + '</button>' +
      sect('SOUND') + '<div class="card opt">' + vol('music', 'MUSIC') + vol('sfx', 'SOUND FX') + vol('jump', 'JUMP') + '<p class="hint">Jump sets the jump sound alone, under Sound FX.</p></div>' +
      sect('TAILS') + '<p class="hint" style="margin:0 0 8px">For new games; a saved game keeps the setup it started with.</p><button class="card toggle" data-a="optb" data-k="assist" aria-pressed="' + o.assist + '"><span class="row" style="gap:8px">' + anim('tails-lift', 1, .3) + '<span>' + lbl('TAILS ASSIST', .45) + '<span class="hint" style="display:block">Tails lifts you when he follows</span></span></span>' + onoff(o.assist) + '</button>' +
      '<div class="sect" style="margin-top:14px">' + lbl('BOX ART', .45) + '</div><div class="boxes">' + boxes + '</div><p class="hint">The box on the app\'s shelf and in Extras.</p>' +
      '</div>' + foot('main', bm('SETTINGS', 'y8', 1)) + '</section>';
  }

  // 7. pause: Classics' own pause sheet (the game process), not a page; the level map is reached from Extras
  function mapScreen() {
    return '<section class="screen" data-s="map" aria-label="Level map">' + head('EMERALD HILL') +
      '<div class="mapv">' + '<img class="px" src="' + A + 'map-ehz1.png" alt="Emerald Hill act 1, level map" width="5632" height="512">' + '</div>' +
      '<div class="legend">' + im('tc-1', .5, '', 'Act 1') + im('sign-sonic', .5) + '<span>Act 1 · drag to pan · the whole act, drawn from its own tiles</span></div>' +
      foot(S.mapFrom || 'extras', bm('DRAG TO PAN', 'y8', 1)) + '</section>';
  }

  // ------------------------------------------------------------------ 8. extras
  function extras() {
    return '<section class="screen" data-s="extras" aria-label="Extras">' + head('EXTRAS', im('mon-stars', 1, '', '')) +
      '<div class="body">' +
      '<button class="card xrow" data-a="tomap"><span class="xpic"><img class="px z" src="' + A + 'map-ehz1.png" alt="" loading="lazy" style="object-fit:none;object-position:-700px 70%"></span><span>' + lbl('LEVEL MAP', .5) + '<span class="hint" style="display:block">Every act, whole, from its tiles</span></span></button>' +
      '<button class="card xrow stub" data-a="vs"><span class="xpic">' + im('h-match', 1, '', 'Match stage') + '</span><span>' + lbl('2P VERSUS', .5) + '<span class="hint" style="display:block">Not in this version yet</span></span></button>' +
      '<button class="card xrow stub" data-a="st"><span class="xpic">' + anim('sonic-wait', 1, 1.4) + '</span><span>' + lbl('SOUND TEST', .5) + '<span class="hint" style="display:block">Not in this version yet</span></span></button>' +
      '<button class="card xrow" data-go="levels"><span class="xpic">' + win('ic-hpz', 'z', '') + '</span><span>' + lbl('STAGE SELECT', .5) + '<span class="hint" style="display:block">Hidden Palace included</span></span></button>' +
      '<button class="card xrow" data-a="box"><span class="xpic">' + im('box-' + BOXES[S.o.box || 0], .5) + '</span><span>' + lbl('BOX ART', .5) + '<span class="hint" style="display:block">The US, JP and EU boxes</span></span></button>' +
      '<button class="card xrow" data-go="credits"><span class="xpic">' + win('zp-title', 'z', '') + '</span><span>' + lbl('STAFF CREDITS', .5) + '<span class="hint" style="display:block">Who made what</span></span></button>' +
      '</div>' + foot('main') + '</section>';
  }
  function credits() {
    var rows = G.credits;
    return '<section class="screen" data-s="credits" aria-label="Credits">' + head('STAFF CREDITS') +
      '<div class="body credits">' + im('ls-emblem', 2, '', 'Sonic emblem') + rows.map(function (r) { return '<div>' + bm(r[0], 'card', 1) + '<div style="margin-top:6px">' + bm(r[1], 'w8', 1) + '</div></div>'; }).join('') +
      '<span class="row">' + anim('tails-fly', 2, .2) + anim('sonic-wait', 2, 1.4) + '</span></div>' + foot('extras') + '</section>';
  }

  // ------------------------------------------------------------------ 0. welcome (no data yet, or the pictures are being made)
  var progT = null;
  function welcome() {
    var body;
    if (!S.rom) {
      body = '<p>Sonic 2 is not set up yet. Import its Data.rsdk in Sonic Classics, then open this again.</p><button class="card" data-a="import" aria-label="Open Sonic Classics">OPEN SONIC CLASSICS</button>';
    } else if (S.err) {
      body = '<p class="err">' + esc(S.err) + '</p>';
    } else {
      body = '<p>Making the menu pictures from your Sonic 2 data. This happens once.</p><div class="bar" role="progressbar" aria-label="Progress"><i id="prog"></i></div>';
    }
    return '<section class="screen welcome" data-s="welcome" aria-label="Setting up"><h1 style="margin:0;font-size:20px;color:var(--yellow)">SONIC 2</h1>' + body + '</section>';
  }
  function pollProgress() {
    clearInterval(progT);
    progT = setInterval(function () {
      var bar = document.getElementById('prog');
      if (!bar) { clearInterval(progT); return; }
      var p = nat('progress'); bar.style.width = Math.min(100, Math.round(100 * (p.n || 0) / (p.of || 114))) + '%';
    }, 300);
  }

  // ------------------------------------------------------------------ render + navigation
  var SCREENS = { welcome: welcome, title: title, main: main, saves: saves, newgame: newgame, levels: levels, options: options, extras: extras, map: mapScreen, credits: credits };
  function render(keepScroll) {
    var el = document.getElementById('screens'), old = el.querySelector('.screen.on .body'), top = old ? old.scrollTop : 0;
    el.innerHTML = SCREENS[S.screen]();
    var sc = el.querySelector('.screen'); sc.classList.add('on');
    document.getElementById('phone').classList.toggle('plain', S.screen === 'title' || S.screen === 'map' || S.screen === 'welcome');
    if (keepScroll) { var b = sc.querySelector('.body'); if (b) b.scrollTop = top; }
    if (S.screen === 'title') { layoutTitle(); startTitle(); }
    if (S.screen === 'map') { var m = sc.querySelector('.mapv'); if (m) m.scrollLeft = 200; }
    if (S.screen === 'welcome') pollProgress();
  }
  function go(s) {
    if (s === 'saves' || s === 'main' || s === 'levels') sync();
    S.screen = s; render(false);
  }
  var BACK = { main: 'title', saves: 'main', newgame: 'saves', levels: 'main', options: 'main', extras: 'main', credits: 'extras' };
  /** Back (the system button): one screen back; false = nothing to go back to (the app closes) */
  window.__back = function () {
    if (!document.getElementById('modal').hidden) { closeModal(); return true; }
    var to = S.screen === 'map' ? S.mapFrom : BACK[S.screen];
    if (!to) return false;
    go(to); return true;
  };
  /** a screen asked for from outside: a game that ended, a shortcut */
  window.__open = function (what) {
    if (!S.art) return;
    if (what === 'continue') { sync(); if (S.last >= 0) return nat('continue', { slot: S.last }); what = 'saves'; }
    if (what === 'new') { sync(); var e = -1; for (var i = 0; i < S.slots.length; i++) if (!S.slots[i] && e < 0) e = i; if (e >= 0) S.sel = e; return go('saves'); }
    if (what === 'saves') { sync(); if (S.last >= 0) S.sel = S.last; }
    if (SCREENS[what] && what !== 'welcome') go(what);
  };
  window.__resume = function () { if (S.art && S.screen !== 'title') { sync(); render(true); } };
  window.__ev = function (name, d) { if (name === 'art' && d.error) { S.err = d.error; S.screen = 'welcome'; render(false); } };

  function setOpt(k, v) {
    nat('option', { k: k, v: String(v), slot: -1 });
    S.o[k] = (k === 'sd' || k === 'skip' || k === 'assist' || k === 'intro') ? !!+v : +v; render(true);
  }
  function closeModal() { var m = document.getElementById('modal'); m.hidden = true; m.innerHTML = ''; }
  /** the engine's player id: 0 Sonic, 1 Tails, 2 Knuckles, 3 Sonic and Tails */
  function pid(ch, bud) { return ch === 'sonic' ? (bud === 'tails' ? 3 : 0) : ch === 'tails' ? 1 : 2; }
  function play() {
    var s = S.slots[S.sel];
    if (s && s.clear) { toast('Game complete: pick a stage'); return go('levels'); }
    if (s) return nat('continue', { slot: S.sel });
    S.ng.slot = S.sel; go('newgame');
  }

  document.addEventListener('click', function (e) {
    var t = e.target.closest('[data-go],[data-a]');
    if (!t || t.disabled) return;
    var d = t.dataset;
    if (d.go !== undefined && !d.a) { if (d.go) go(d.go); return; }
    var a = d.a, o = S.o;
    switch (a) {
      case 'import': nat('import'); break;
      case 'exit': nat('exit'); break;
      case 'vs': toast('2P Versus is not in this version yet'); break;
      case 'st': toast('Sound test is not in this version yet'); break;
      case 'cont': nat('continue', { slot: S.last }); break;
      case 'slot':
        var i = +d.i;
        if (S.sel === i) play(); else { S.sel = i; render(true); }
        break;
      case 'play': play(); break;
      case 'nosave': S.ng.slot = -1; go('newgame'); break;
      case 'del': askDelete(); break;
      case 'ngch': S.ng.ch = d.c; render(true); break;
      case 'ngbud': S.ng.bud = d.b; render(true); break;
      case 'ngstart': nat('newgame', { slot: S.ng.slot, ch: pid(S.ng.ch, S.ng.bud) }); break;
      case 'lvz': S.lv.zone = d.z; if (S.lv.act > zone(d.z).acts) S.lv.act = 1; render(true); break;
      case 'lva': S.lv.act = +d.n; render(true); break;
      case 'lvgo': var lc = lvChar(); nat('level', { zone: S.lv.zone, act: S.lv.act, ch: pid(lc.ch, lc.bud) }); break;
      case 'opt': setOpt(d.k, d.v); break;
      case 'optb': setOpt(d.k, o[d.k] ? 0 : 1); break;
      case 'cyc': setOpt(d.k, d.k === 'zoom' ? (o.zoom + 1) % 3 : (o.ff >= 4 ? 2 : o.ff + 1)); break;
      case 'vol': setOpt(d.k, Math.max(0, Math.min(10, o[d.k] + (+d.d)))); break;
      case 'tomap': S.mapFrom = 'extras'; go('map'); break;
      case 'box': setOpt('box', ((o.box || 0) + 1) % 3); toast('Box art: ' + BOXES[S.o.box].toUpperCase()); break;
    }
  });
  function askDelete() {
    var m = document.getElementById('modal'), sl = S.sel;
    m.innerHTML = '<div class="dlg" role="dialog" aria-label="Delete saved game?">' + lbl('DELETE SAVED GAME?', .5) + bm('SLOT ' + (sl + 1), 'y8', 2) +
      '<div class="btns"><button class="yes" data-m="yes" aria-label="Yes">' + lbl('YES', .5) + '</button><button data-m="no" aria-label="No">' + lbl('NO', .5) + '</button></div></div>';
    m.hidden = false;
    m.onclick = function (e) {
      var b = e.target.closest('[data-m]'); if (!b && e.target !== m) return;
      if (b && b.dataset.m === 'yes') { nat('delete', { slot: sl }); sync(); toast('Slot ' + (sl + 1) + ' deleted'); render(true); }
      closeModal();
    };
  }
  window.addEventListener('resize', function () { if (S.screen === 'title') layoutTitle(); });

  // ------------------------------------------------------------------ start
  (function () {
    sync();
    if (!S.art || !SZ.hasOwnProperty('t-top')) { S.screen = 'welcome'; render(false); return; }
    S.sel = S.last >= 0 ? S.last : 0;
    render(false);
    var r = nat('ready'); if (r.go) setTimeout(function () { window.__open(r.go); }, 0);
  })();
})();

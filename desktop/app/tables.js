// SPDX-License-Identifier: MIT
// The five games as the menus show them: zones, characters, options. The pictures come from art/<id>/ (made by the art tool from the
// player's own data). Option rows: {k: name for the game (Run.set), n: label, v: labels, d: default index, m: values, else the index,
// why: said in place of the row when the player's files cannot do it (the adapter's refuses())}.
(function () {
  'use strict';
  function z(id, name, acts) { return { id: id, name: name, acts: acts }; }
  function o(k, n, v, d, m, why) { return { k: k, n: n, v: v, d: d, m: m, why: why }; }
  var OFFON = ['Off', 'On'], A1 = 'art/s1/', A2 = 'art/s2/', AC = 'art/cd/', AX = 'art/s3k/', AM = 'art/mania/';
  var CANCEL = 'Tails flight cancel', ASSIST = 'Sidekick flight assist';
  window.GAMES = [
    { id: 's1', name: 'Sonic 1', full: 'Sonic the Hedgehog', dir: A1, head: 'card', lab: 'w8', hi: 'y8', headS: 1.6, title: 'Sonic the Hedgehog',
      zones: [z('ghz', 'Green Hill', 3), z('mz', 'Marble', 3), z('syz', 'Spring Yard', 3), z('lz', 'Labyrinth', 3), z('slz', 'Star Light', 3), z('sbz', 'Scrap Brain', 3), z('fz', 'Final', 1), z('ss', 'Special', 6)],
      pic: function (zid, a) { return zid === 'fz' ? A1 + 'zp-fz.png' : A1 + 'act-' + zid + a + '.png'; },
      chars: [['sonic', 'Sonic', A1 + 'art-sonic.png'], ['tails', 'Tails', A1 + 'art-tails.png'], ['knuckles', 'Knuckles', A1 + 'art-knuckles.png']],
      life: function (c) { return A1 + 'life-' + c + '.png'; }, em: function (i) { return A1 + 'emerald-' + i + '.png'; }, ems: 6,
      slotOpts: [o('spindash', 'Spindash', OFFON, 1), o('flightCancel', CANCEL, OFFON, 0)],
      opts: [o('original', 'Original title and menus', OFFON, 0), o('newSpindash', 'Spindash in new games', OFFON, 1)] },
    { id: 's2', name: 'Sonic 2', full: 'Sonic the Hedgehog 2', dir: A2, head: 'card', lab: 'w8', hi: 'y8', headS: 1.6, title: 'Sonic the Hedgehog', num: A2 + 'tc-2.png',
      zones: [z('ehz', 'Emerald Hill', 2), z('cpz', 'Chemical Plant', 2), z('arz', 'Aquatic Ruin', 2), z('cnz', 'Casino Night', 2), z('htz', 'Hill Top', 2), z('mcz', 'Mystic Cave', 2), z('ooz', 'Oil Ocean', 2), z('mpz', 'Metropolis', 3), z('scz', 'Sky Chase', 1), z('wfz', 'Wing Fortress', 1), z('dez', 'Death Egg', 1), z('ss', 'Special', 7)],
      pic: function (zid, a) { return zid === 'ss' ? A2 + 'ss-pic.png' : A2 + 'act-' + zid + a + '.png'; },
      chars: [['sonic', 'Sonic', A2 + 'art-sonic.png'], ['tails', 'Tails', A2 + 'art-tails.png'], ['knuckles', 'Knuckles', A2 + 'art-knuckles.png']],
      buddy: { v: ['Alone', 'Tails'], m: ['none', 'tails'], d: 1, only: 'sonic' }, // the engine has no Knuckles sidekick
      life: function (c) { return A2 + 'life-' + c + '.png'; }, em: function (i) { return A2 + 'emerald-' + i + '.png'; }, ems: 7,
      slotOpts: [o('flightAssist', ASSIST, OFFON, 1), o('flightCancel', CANCEL, OFFON, 0)],
      opts: [o('original', 'Original title and menus', OFFON, 0)] },
    { id: 'cd', name: 'Sonic CD', full: 'Sonic CD', dir: AC, head: 'card', lab: 'sb', hi: 'menu', headS: 2, labS: 1.05,
      zones: [z('pp', 'Palmtree Panic', 3), z('cc', 'Collision Chaos', 3), z('tt', 'Tidal Tempest', 3), z('qq', 'Quartz Quadrant', 3), z('ww', 'Wacky Workbench', 3), z('ss', 'Stardust Speedway', 3), z('mm', 'Metallic Madness', 3)],
      pic: function (zid, a, p) { return AC + 'z-' + zid + '-' + (a === 3 && (!p || p === 'present' || p === 'past') ? 'good' : p || 'present') + '.png'; },
      periods: [['past', 'Past'], ['present', 'Present'], ['good', 'Good Future'], ['bad', 'Bad Future']],
      chars: [['sonic', 'Sonic', AC + 'mini-sonic.png'], ['tails', 'Tails', AC + 'mini-tails.png']], charPx: 2,
      life: function (c) { return AC + 'mini-' + c + '.png'; }, em: function (i) { return AC + 'ts-' + i + '.png'; }, ems: 7,
      modes: [['rings', 'Rings', 'One period back or ahead, 10 rings a trip'], ['free', 'Free', 'Past, Present and Future keys, any time'], ['modern', 'Modern', 'Posts give credits: arm a trip, then run'], ['classic', 'Classic', 'Original post rules, instant warp'], ['original', 'Original', 'Untouched game, warp cutscene'], ['future', 'Good Future', 'Every act in its Good Future'], ['past', 'Past', 'Every act in the Past'], ['present', 'Present', 'Every act in the Present'], ['badfuture', 'Bad Future', 'Every act in its Bad Future']],
      slotOpts: [o('noBoss', 'No boss acts', OFFON, 0), o('flightCancel', CANCEL, OFFON, 0)],
      opts: [o('soundtrack', 'Soundtrack', ['JP / EU', 'US'], 0, ['jp', 'us']), o('jumpSound', 'Jump sound', ['CD', 'Sonic 3', 'Hybrid'], 0, ['cd', 'classic', 'hybrid']), o('spinStyle', 'Spindash', ['Modern', 'Sega CD'], 0, ['modern', 'classic']), o('camera', 'Camera', ['Classic', 'Mania'], 0, ['classic', 'mania']), o('transitionSpeed', 'Transition speed', ['Normal', 'Slow', 'Slower'], 1, ['normal', 'slow', 'slower'])],
      multi: { k: 'transitions', n: 'Time travel transition', v: ['Tiles', 'Anchored', 'Sweep', 'Wind', 'Rip', 'Warp strip', 'Radial', 'Dither', 'Blinds', 'Instant'], m: ['tiles', 'anchored', 'sweep', 'wind', 'rip', 'warpstrip', 'radial', 'dither', 'blinds', 'instant'], d: [0], hint: 'Pick several for a random one each trip' },
      quick: ['soundtrack', 'camera'] },
    { id: 's3k', name: 'Sonic 3 & Knuckles', short: 'Sonic 3 & K', full: 'Sonic 3 & Knuckles', dir: AX, head: 'tc', head2: 'c', lab: 'b', hi: 'by', headS: 1.1,
      zones: [z('aiz', 'Angel Island', 2), z('hcz', 'Hydrocity', 2), z('mgz', 'Marble Garden', 2), z('cnz', 'Carnival Night', 2), z('icz', 'IceCap', 2), z('lbz', 'Launch Base', 2), z('mhz', 'Mushroom Hill', 2), z('fbz', 'Flying Battery', 2), z('soz', 'Sandopolis', 2), z('lrz', 'Lava Reef', 2), z('hpz', 'Hidden Palace', 1), z('ssz', 'Sky Sanctuary', 1), z('dez', 'Death Egg', 2), z('ddz', 'Doomsday', 1)],
      pic: function (zid, a) { return AX + 'pv-' + zid + a + '.png'; },
      chars: [['sonic_tails', 'Sonic & Tails', AX + 'air-ch-sonic_tails.png'], ['sonic', 'Sonic', AX + 'air-ch-sonic.png'], ['tails', 'Tails', AX + 'air-ch-tails.png'], ['knuckles', 'Knuckles', AX + 'air-ch-knuckles.png'], ['knuckles_tails', 'Knuckles & Tails', AX + 'air-ch-knuckles_tails.png']], charPx: 1.5,
      carts: { k: 'cart', v: ['Sonic 3', 'Sonic & Knuckles', 'Sonic 3 & Knuckles'], m: ['s3', 'sk', 's3k'], d: 2, no: { s3: ['knuckles', 'knuckles_tails'], sk: ['sonic_tails', 'tails', 'knuckles_tails'] } },
      life: function (c) { return AX + 'life-' + c.split('_')[0] + '.png'; }, em: function (i) { return AX + 'em-' + i + '.png'; }, ems: 7, emPx: 2,
      slotOpts: [o('flightCancel', CANCEL, OFFON, 1), o('flightAssist', ASSIST, OFFON, 1)],
      opts: [o('soundtrack', 'Soundtrack', ['Original', 'Remastered'], 1, ['original', 'remastered'], 'Original. For Remastered, put audioremaster.bin of Sonic 3 A.I.R. in the data folder s3k'), o('dropDash', 'Drop dash', OFFON, 1), o('peelOut', 'Super Peel Out', OFFON, 0), o('pocket', 'Pocket shield', ['Off', 'Same zone', 'All zones'], 0), o('skipCutscenes', 'Skip cutscenes', ['Off', 'On press', 'Auto'], 1), o('layouts', 'Level layouts', ['Sonic 3', 'S3&K', 'A.I.R.'], 2, ['s3', 's3k', 'air'])] },
    { id: 'mania', name: 'Sonic Mania', full: 'Sonic Mania', dir: AM, css: true,
      zones: [z('0', 'Green Hill', 2), z('1', 'Chemical Plant', 2), z('2', 'Studiopolis', 2), z('3', 'Flying Battery', 2), z('4', 'Press Garden', 2), z('5', 'Stardust Speedway', 2), z('6', 'Hydrocity', 2), z('7', 'Mirage Saloon', 2), z('8', 'Oil Ocean', 2), z('9', 'Lava Reef', 2), z('10', 'Metallic Madness', 2), z('11', 'Titanic Monarch', 2), z('12', 'Egg Reverie', 1)],
      pic: function (zid) { return AM + 'zone-' + zid + '.png'; },
      chars: [['3', 'Sonic & Tails', AM + 'player-3.png'], ['0', 'Sonic', AM + 'player-0.png'], ['1', 'Tails', AM + 'player-1.png'], ['2', 'Knuckles', AM + 'player-2.png'], ['4', 'Mighty', AM + 'player-4.png'], ['5', 'Ray', AM + 'player-5.png']], charPx: 1.4,
      carts: { k: 'mode', v: ['Mania Mode', 'Encore Mode'], m: ['mania', 'encore'], d: 0 },
      life: function (c) { return AM + 'life-' + ({ 3: '0', 4: '3', 5: '4' }[c] || c) + '.png'; }, em: function (i) { return AM + 'em-' + i + '.png'; }, ems: 7, emPx: 1.6,
      slotOpts: [o('flightCancel', CANCEL, OFFON, 0), o('flightAssist', ASSIST, OFFON, 1)],
      opts: [o('pocket', 'Pocket shield', ['Off', 'Same zone', 'All zones'], 0), o('looseCamera', 'Loose camera', OFFON, 0), o('plus', 'Plus content', OFFON, 1, null, 'Not in this data file')] }
  ];
  window.COMMON = {
    window: o('window', 'Window', ['Windowed', 'Full screen'], 1),
    display: [o('shape', 'Picture shape', ['4:3', '16:9', 'Fill'], 2, ['4:3', '16:9', 'fill']), o('filter', 'Scaling', ['Sharp', 'Smooth', 'CRT'], 0, ['sharp', 'smooth', 'crt']), o('zoom', 'Zoom', ['Normal', 'Out 1', 'Out 2'], 0), o('bossZoom', 'Zoom out in boss fights', OFFON, 0)],
    play: [o('ffSpeed', 'Fast-forward speed', ['2×', '3×', '4×'], 1, [2, 3, 4]), o('skip', 'Skip end of act', ['Off', 'On press', 'Auto'], 1), o('sidekick', 'Sidekick when you swap', ['AI', 'Stands still'], 0)],
    sound: [['music', 'Music', 80], ['sfx', 'Effects', 100], ['jump', 'Jump', 100]],
    pad: [o('vibration', 'Vibration', OFFON, 1), o('labels', 'Button labels', ['Xbox', 'PS', 'Switch'], 0)]
  };
})();

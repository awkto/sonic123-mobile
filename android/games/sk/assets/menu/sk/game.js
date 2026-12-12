/* Sonic & Knuckles (standalone app on Sonic 3 A.I.R.): what is fixed for this game. The slots, options and the game being played come
   from the native app (NB, below). */
window.GAME = {
  id: 'sk', name: 'Sonic & Knuckles', short: 'SONIC AND KNUCKLES', app: 'SONIC AND KNUCKLES AIR',
  zones: [
    { id: 'mhz', name: 'Mushroom Hill', acts: 2, boss: 'Hey Ho' },
    { id: 'fbz', name: 'Flying Battery', acts: 2, boss: 'Big Arms' },
    { id: 'soz', name: 'Sandopolis', acts: 2, boss: 'Guardian' },
    { id: 'lrz', name: 'Lava Reef', acts: 2, boss: 'Hot Mobile' },
    { id: 'hpz', name: 'Hidden Palace', acts: 1, boss: 'Knuckles' },
    { id: 'ssz', name: 'Sky Sanctuary', acts: 1, boss: 'Mecha Sonic' },
    { id: 'dez', name: 'Death Egg', acts: 2, boss: 'Giant Eggman Robo' },
    { id: 'ddz', name: 'The Doomsday', acts: 1, boss: 'Final' }],
  chars: [
    { id: 'sonic', name: 'Sonic', ds: 'ds-sonic', air: 'air-ch-sonic', airb: 'air-ch-sonic_tails', run: 'a-sonic-run', lead: 'sonic', buddy: false },
    { id: 'knuckles', name: 'Knuckles', ds: 'ds-knuckles', air: 'air-ch-knuckles', airb: 'air-ch-knuckles_tails', run: 'a-knuckles-run', lead: 'knuckles', buddy: false }],
  slots: [null, null, null, null, null, null, null, null],
  last: -1, hero: 'mhz', mapZone: 'mhz',
  emeralds: 'Chaos Emeralds',
  headArt: 'k-logo', headScale: 1, lifeIcon: 2,
  airOpts: [
    ['Drop Dash', 'Sonic Mania\'s landing dash, a secret A.I.R. unlocks', 'air-sec-dropdash'],
    ['Knuckles and Tails', 'Tails follows Knuckles too', 'air-sec-kt'],
    ['Game speed', 'Slow-motion or faster game logic', 'air-sec-gamespeed'],
    ['Blue Spheres', 'Endless Blue Sphere stages', 'air-sec-bluesphere'],
    ['Level select', 'Any act from the main menu', 'air-sec-levelselect'],
    ['Debug mode', 'Place objects, fly through walls', 'air-sec-debug']],
  credits: [['SONIC AND KNUCKLES', 'SEGA 1994'], ['SONIC 3 AIR', 'ANGEL ISLAND REVISITED'], ['THIS APP', 'STANDALONE SONIC AND KNUCKLES ON AIR'], ['THIS MENU', 'MADE FROM YOUR OWN ROM']]
};
/** the native bridge (WebView: Android.call(name, json) returns json); outside the app a page can define window.__preview(name, args) */
window.NB = {
  call: function (name, args) {
    try {
      if (window.Android) { var r = window.Android.call(name, JSON.stringify(args || {})); return r ? JSON.parse(r) : null; }
      if (window.__preview) return window.__preview(name, args || {});
    } catch (e) { if (window.console) console.log('NB ' + name + ': ' + e); }
    return null;
  }
};

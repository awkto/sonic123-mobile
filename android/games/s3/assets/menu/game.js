/* Mockup 8: Sonic 3 (standalone app on Sonic 3 A.I.R.). What differs from mockup 9 lives here; app.js is the same file in both. */
window.GAME = {
  id: 's3', name: 'Sonic 3', short: 'SONIC 3', app: 'SONIC 3 AIR',
  zones: [
    { id: 'aiz', name: 'Angel Island', acts: 2, boss: 'Fire Breath' },
    { id: 'hcz', name: 'Hydrocity', acts: 2, boss: 'Big Shaker' },
    { id: 'mgz', name: 'Marble Garden', acts: 2, boss: 'Tunnelbot' },
    { id: 'cnz', name: 'Carnival Night', acts: 2, boss: 'Graviton Mole' },
    { id: 'icz', name: 'IceCap', acts: 2, boss: 'Freezer' },
    { id: 'lbz', name: 'Launch Base', acts: 2, boss: 'Big Arm' }],
  // the data select's character choices (dataselect frames 4..7) and who can be the buddy
  chars: [
    { id: 'st', name: 'Sonic and Tails', ds: 'ds-st', air: 'air-ch-sonic_tails', run: 'a-sonic-run', lead: 'sonic', buddy: true },
    { id: 'sonic', name: 'Sonic', ds: 'ds-sonic', air: 'air-ch-sonic', run: 'a-sonic-run', lead: 'sonic', buddy: false },
    { id: 'tails', name: 'Tails', ds: 'ds-tails', air: 'air-ch-tails', run: null, lead: 'tails', buddy: false }],
  slots: [
    { zone: 'icz', act: 1, ch: 'st', lives: 5, em: 0x1f, cont: 2 },
    { zone: 'cnz', act: 2, ch: 'sonic', lives: 3, em: 0x07, cont: 1 },
    { zone: 'lbz', act: 2, ch: 'st', lives: 9, em: 0x7f, cont: 4, clear: 'zp-clear1' },
    null,
    { zone: 'hcz', act: 1, ch: 'tails', lives: 4, em: 0x00, cont: 0 },
    null, null, null],
  last: 0, hero: 'aiz', mapZone: 'icz',
  emeralds: 'Chaos Emeralds',
  // header art: the Sonic 3 banner of the ROM's title screen; body backdrop: A.I.R.'s blue "SONIC" pattern
  headArt: 't-banner', headScale: 1, lifeIcon: 0,
  airOpts: [
    ['Drop Dash', 'Sonic Mania\'s landing dash, a secret A.I.R. unlocks', 'air-sec-dropdash'],
    ['Super Peel Out', 'Sonic CD\'s figure-eight dash', 'air-sec-peelout'],
    ['Game speed', 'Slow-motion or faster game logic', 'air-sec-gamespeed'],
    ['Competition', 'Split-screen races, Sonic 3\'s own mode', 'air-sec-competition'],
    ['Level select', 'Any act from the main menu', 'air-sec-levelselect'],
    ['Debug mode', 'Place objects, fly through walls', 'air-sec-debug']],
  credits: [['SONIC 3', 'SEGA 1994'], ['SONIC 3 AIR', 'ANGEL ISLAND REVISITED'], ['THIS APP', 'STANDALONE SONIC 3 ON AIR'], ['THIS MENU', 'MADE FROM THE ROMS OWN ART']],
};

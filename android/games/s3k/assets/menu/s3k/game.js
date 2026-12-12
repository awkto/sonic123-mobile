/* The Sonic 3 & Knuckles menu (from mockup 10): window.GAME is Sonic 3, window.ADDON what Sonic & Knuckles adds; app.js lays one over the other. */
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
  hero: 'aiz', mapZone: 'icz',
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
  credits: [['SONIC 3', 'SEGA 1994'], ['SONIC 3 AIR', 'ANGEL ISLAND REVISITED'], ['SONIC CLASSICS', 'SONIC 3 AND KNUCKLES LAUNCHER'], ['THIS MENU', 'MADE FROM THE ROMS OWN ART']],
};

window.ADDON = {
  name: 'Sonic 3 & Knuckles', short: 'SONIC 3 AND KNUCKLES',
  zones: window.GAME.zones.concat([
    { id: 'mhz', name: 'Mushroom Hill', acts: 2, boss: 'Hey Ho', sk: true },
    { id: 'fbz', name: 'Flying Battery', acts: 2, boss: 'Big Arms', sk: true },
    { id: 'soz', name: 'Sandopolis', acts: 2, boss: 'Guardian', sk: true },
    { id: 'lrz', name: 'Lava Reef', acts: 2, boss: 'Hot Mobile', sk: true },
    { id: 'hpz', name: 'Hidden Palace', acts: 1, boss: 'Knuckles', sk: true },
    { id: 'ssz', name: 'Sky Sanctuary', acts: 1, boss: 'Mecha Sonic', sk: true },
    { id: 'dez', name: 'Death Egg', acts: 2, boss: 'Giant Eggman Robo', sk: true },
    { id: 'ddz', name: 'The Doomsday', acts: 1, boss: 'Final', sk: true }]),
  chars: window.GAME.chars.concat([
    { id: 'knuckles', name: 'Knuckles', ds: 'ds-knuckles', air: 'air-ch-knuckles', run: 'a-knuckles-run', lead: 'knuckles', buddy: false }]),
  // mode: which game the slot plays (s3 / sk / s3k); sem: Super Emeralds (S&K's Hidden Palace turns the Chaos ones super)
  mapZone: 'lrz',
  credits: [['SONIC 3 AND KNUCKLES', 'SEGA 1994'], ['SONIC 3 AIR', 'ANGEL ISLAND REVISITED'], ['SONIC CLASSICS', 'THREE GAMES, ONE LAUNCHER'], ['THIS MENU', 'MADE FROM THE ROMS OWN ART']],
};

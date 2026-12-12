/* Sonic 2 (2013): what differs per game lives here; app.js is the menu. The zone names are the game's own (Data/Game/StringList.txt). */
window.GAME = {
  id: 's2', name: 'Sonic 2', title: 'SONIC THE HEDGEHOG 2',
  zones: [
    { id: 'ehz', name: 'Emerald Hill', acts: 2 }, { id: 'cpz', name: 'Chemical Plant', acts: 2 }, { id: 'arz', name: 'Aquatic Ruin', acts: 2 },
    { id: 'cnz', name: 'Casino Night', acts: 2 }, { id: 'htz', name: 'Hill Top', acts: 2 }, { id: 'mcz', name: 'Mystic Cave', acts: 2 },
    { id: 'ooz', name: 'Oil Ocean', acts: 2 }, { id: 'mpz', name: 'Metropolis', acts: 3 }, { id: 'scz', name: 'Sky Chase', acts: 1 },
    { id: 'wfz', name: 'Wing Fortress', acts: 1 }, { id: 'dez', name: 'Death Egg', acts: 1 }, { id: 'hpz', name: 'Hidden Palace', acts: 1 },
    // the special stages show on a slot that is saved in one, but the engine cannot start one from the menu: no Stage select entry
    { id: 'ss', name: 'Special', acts: 7, noStart: true }],
  chars: [{ id: 'sonic', name: 'Sonic' }, { id: 'tails', name: 'Tails' }, { id: 'knuckles', name: 'Knuckles' }],
  credits: [['SONIC THE HEDGEHOG 2', 'SEGA 1992'], ['REMASTER', 'SEGA 2013'], ['RETRO ENGINE', 'DECOMPILATION'], ['THIS MENU', 'MADE FROM THE GAMES OWN ART']],
};

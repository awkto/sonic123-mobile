/* Sonic 1 (2013): what differs per game lives here; app.js is the menu. The zone names are the game's own (Data/Game/StringList.txt). */
window.GAME = {
  id: 's1', name: 'Sonic 1', title: 'SONIC THE HEDGEHOG',
  zones: [
    { id: 'ghz', name: 'Green Hill', acts: 3 }, { id: 'mz', name: 'Marble', acts: 3 }, { id: 'syz', name: 'Spring Yard', acts: 3 }, { id: 'lz', name: 'Labyrinth', acts: 3 },
    { id: 'slz', name: 'Star Light', acts: 3 }, { id: 'sbz', name: 'Scrap Brain', acts: 3 }, { id: 'fz', name: 'Final', acts: 1 },
    // the special stages show on a slot that is saved in one, but the engine cannot start one from the menu: no Stage select entry
    { id: 'ss', name: 'Special', acts: 6, noStart: true }],
  chars: [{ id: 'sonic', name: 'Sonic' }, { id: 'tails', name: 'Tails' }, { id: 'knuckles', name: 'Knuckles' }],
  credits: [['SONIC THE HEDGEHOG', 'SEGA 1991'], ['REMASTER', 'SEGA 2013'], ['RETRO ENGINE', 'DECOMPILATION'], ['THIS MENU', 'MADE FROM THE GAMES OWN ART']],
};

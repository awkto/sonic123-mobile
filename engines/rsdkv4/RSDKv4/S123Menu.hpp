#ifndef S123MENU_H
#define S123MENU_H
// sonic123 (#9): the bridge to the app's own menu (Sonic Classics, android/). The app starts the engine straight into a game
// from its save slot screen and shows its own pause sheet instead of the engine's pause menu (S123Menu.cpp).
//
// Engine arguments:
//   s123slot=<0..3>      the game's save slot (SData.bin files[0..3], the same slots as the game's own save select);
//                        continued at its stage with its character, lives, score and emeralds, or a new game if it is empty
//   s123new=<0..3>       new game in that slot with this player (0 Sonic, 1 Tails, 2 Knuckles, 3 Sonic & Tails)
//   s123nosave=<0..3>    no save, from the first act with this player
//   s123intro=1          the original logos and title screen only; ends when the main menu would open
//   s123intro=2          the same for the app's launcher menu: the app's overlay takes the taps. Request 5 (first tap) jumps to the
//                        finished title, which stays up; the app opens its menu on the next tap (or Start, or after a while)
//   s123menu=1           only the app's pause sheet (with the quick start s123stage= of #19)
// Any of them turns on the menu mode: pause opens the app's sheet, a game over / the end of the game ends the engine run.

#if !RETRO_USE_ORIGINAL_CODE

enum S123MenuStateBits {
    S123_MENU_PAUSED = 1 << 0, // the game is parked for the app's pause sheet
    S123_MENU_ENDED  = 1 << 1, // the game ended (game over, credits, the intro reached the main menu): back to the app
    S123_MENU_STAGE  = 1 << 2, // a zone is running
};

bool S123_MenuParseArgument(const char *arg);
bool S123_MenuStartPending();  // Object.cpp: start the slot instead of the logos
void S123_MenuStart();
bool S123_MenuActive();
void S123_MenuFrame();         // RetroEngine::Run, start of every frame (applies the app's requests)
bool S123_MenuPause();         // RetroGameLoop ENGINE_INITPAUSE: true = the app shows its sheet (no pause menu)
bool S123_MenuEndGame();       // RetroGameLoop ENGINE_ENDGAME: true = the run is over, the app takes over
bool S123_MenuIntroTap();      // s123intro=2
bool S123_IntroWantsTitle();   // the app asked to skip to the title (the logos, CW and the title's animation)
void S123_IntroTitleState(bool finished, float dt); // TitleScreen.cpp, every frame of an app intro
void S123_MenuMainMenu();      // MenuControl_Create: the main menu opens (intro mode: over)

// API for the app (any thread)
int S123_MenuState();
void S123_MenuRequest(int request); // 1 resume, 2 restart the act, 3 leave the pause to open the level map, 4 pause, 5 intro: skip to the title
int S123_MenuInfo(int what);        // 0 stage list position, 1 player, 2 lives, 3 emeralds, 4 score, 5 stage list, 6 save slot, 7 intro title (1 waits, 0 animates, -1 none)

#endif
#endif

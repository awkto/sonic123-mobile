// sonic123 (#9): the bridge to the app's own menu, see S123Menu.hpp.
#include "RetroEngine.hpp"

#if !RETRO_USE_ORIGINAL_CODE
#include <atomic>

extern "C" int s123_map_pause(int on); // S123Map.cpp: park / resume the main loop
static int Clamp(int v, int lo, int hi) { return v < lo ? lo : v > hi ? hi : v; }

static int menuSlot   = -1; // s123slot=
static int menuNew    = -1; // s123new=
static int menuNoSave = -1; // s123nosave=
static bool menuIntro = false;
static bool menuIntroTap = false;                 // s123intro=2: the app's tap overlay drives the intro (see S123Menu.hpp)
static std::atomic<int> introIdle(-1);            // 1 the title waits for a button, 0 the logos / animation run, -1 not an app intro
static std::atomic<int> introSkipReq(0);          // the app's first tap: jump to the finished title
static float introHold = 0;                       // seconds the finished title has been up
static bool menuActive = false;
static bool menuStartPending = false;
static std::atomic<int> menuState(0);
static std::atomic<int> menuRequest(0);

bool S123_MenuParseArgument(const char *a)
{
    if (!strncmp(a, "s123slot=", 9))
        menuSlot = Clamp(atoi(a + 9), -1, 3);
    else if (!strncmp(a, "s123new=", 8))
        menuNew = Clamp(atoi(a + 8), 0, 3);
    else if (!strncmp(a, "s123nosave=", 11))
        menuNoSave = Clamp(atoi(a + 11), 0, 3);
    else if (!strncmp(a, "s123intro=", 10))
    {
        menuIntro    = atoi(a + 10) != 0;
        menuIntroTap = atoi(a + 10) == 2;
        if (menuIntroTap)
            introIdle.store(0);
    }
    else if (!strncmp(a, "s123menu=", 9)) {
        // the app's pause sheet only (quick start into an act from the app's extras, s123stage=)
    }
    else
        return false;
    menuActive       = true;
    menuStartPending = !menuIntro && (menuSlot >= 0 || menuNoSave >= 0);
    return true;
}

bool S123_MenuActive() { return menuActive; }
bool S123_MenuIntroTap() { return menuActive && menuIntroTap; }
bool S123_IntroWantsTitle() { return S123_MenuIntroTap() && introSkipReq.load() != 0; }

// the title screen reports itself every frame while the intro runs: finished = it waits for a button. Left alone for
// S123_INTRO_HOLD seconds the intro ends by itself (the app opens its menu), as the other games' title demos do.
void S123_IntroTitleState(bool finished, float dt)
{
    if (!S123_MenuIntroTap())
        return;
    if (!finished) {
        introIdle.store(0);
        return;
    }
    introIdle.store(1);
    introSkipReq.store(0);
    introHold += dt;
    if (introHold > 9.0f)
        menuState.fetch_or(S123_MENU_ENDED);
}
bool S123_MenuStartPending() { return menuStartPending; }

// As the save select / player select start a game (SaveSelect.cpp SAVESELECT_STATE_LOADSAVE, PlayerSelectScreen.cpp), without
// their screens. The main menu is set up first (it backs itself up), as for the quick start (#19).
void S123_MenuStart()
{
    menuStartPending = false;
    printf("sonic123: menu start slot %d new %d nosave %d\n", menuSlot, menuNew, menuNoSave);
    CREATE_ENTITY(SegaSplash); // its create loads the menu fonts
    ClearNativeObjects();
    CREATE_ENTITY(MenuControl);
    ClearNativeObjects();

    SaveGame *saveGame = (SaveGame *)saveRAM;
    SetGlobalVariableByName("options.stageSelectFlag", 0);
    SetGlobalVariableByName("timeAttack.result", 0);
    SetGlobalVariableByName("lampPostID", 0);
    SetGlobalVariableByName("starPostID", 0);
    debugMode = false;

    int slot = menuSlot;
    if (slot >= 0 && menuNew < 0 && saveGame->files[slot].stageID > 0) {
        // continue the slot
        SaveFile &f = saveGame->files[slot];
        SetGlobalVariableByName("options.saveSlot", slot);
        SetGlobalVariableByName("options.gameMode", 1);
        SetGlobalVariableByName("player.lives", f.lives);
        SetGlobalVariableByName("player.score", f.score);
        SetGlobalVariableByName("player.scoreBonus", f.scoreBonus);
        SetGlobalVariableByName("specialStage.listPos", f.specialStageID);
        SetGlobalVariableByName("specialStage.emeralds", f.emeralds);
        if (f.stageID >= 0x80) {
            SetGlobalVariableByName("specialStage.nextZone", f.stageID - 0x81);
            InitStartingStage(STAGELIST_SPECIAL, f.specialStageID, f.characterID);
        }
        else {
            int pos = f.stageID - 1;
            if (pos >= stageListCount[STAGELIST_REGULAR]) // a finished game: from the first act, as a new run of that slot
                pos = 0;
            SetGlobalVariableByName("specialStage.nextZone", pos);
            InitStartingStage(STAGELIST_REGULAR, pos, f.characterID);
        }
    }
    else {
        int player = slot >= 0 ? (menuNew >= 0 ? menuNew : 0) : (menuNoSave >= 0 ? menuNoSave : 0);
        if (slot >= 0) {
            // new game in the slot (PlayerSelectScreen)
            SaveFile &f      = saveGame->files[slot];
            f.characterID    = player;
            f.lives          = 3;
            f.score          = 0;
            f.scoreBonus     = 50000;
            f.stageID        = 1;
            f.emeralds       = 0;
            f.specialStageID = 0;
            WriteSaveRAMData();
            SetGlobalVariableByName("options.saveSlot", slot);
            SetGlobalVariableByName("options.gameMode", 1);
        }
        else {
            SetGlobalVariableByName("options.saveSlot", 0);
            SetGlobalVariableByName("options.gameMode", 0);
        }
        SetGlobalVariableByName("player.lives", 3);
        SetGlobalVariableByName("player.score", 0);
        SetGlobalVariableByName("player.scoreBonus", 50000);
        SetGlobalVariableByName("specialStage.listPos", 0);
        SetGlobalVariableByName("specialStage.emeralds", 0);
        SetGlobalVariableByName("specialStage.nextZone", 0);
        // straight into the first act (the player select goes through the presentation stage 0 first)
        InitStartingStage(STAGELIST_REGULAR, 0, player);
    }

    CREATE_ENTITY(RetroGameLoop);
    if (Engine.gameDeviceType == RETRO_MOBILE)
        CREATE_ENTITY(VirtualDPad);
}

void S123_MenuFrame()
{
    if (!menuActive)
        return;
    int st = menuState.load() & ~S123_MENU_STAGE;
    if (Engine.gameMode == ENGINE_MAINGAME && activeStageList == STAGELIST_REGULAR && stageMode != STAGEMODE_LOAD)
        st |= S123_MENU_STAGE;
    menuState.store(st);

    int req = menuRequest.exchange(0);
    if (req == 4) { // pause now (Back), as the pause button does in a running stage
        if (!(st & S123_MENU_PAUSED) && Engine.gameMode == ENGINE_MAINGAME && stageMode != STAGEMODE_LOAD && activeStageList != STAGELIST_PRESENTATION)
            Engine.gameMode = ENGINE_INITPAUSE;
        return;
    }
    if (!req || !(st & S123_MENU_PAUSED))
        return;
    if (req == 2) {
        // restart the act, as the pause menu's Restart (PauseMenu.cpp PAUSEMENU_STATE_RESTART)
        stageMode = STAGEMODE_LOAD;
        if (GetGlobalVariableByName("options.gameMode") <= 1)
            SetGlobalVariableByName("player.lives", GetGlobalVariableByName("player.lives") - 1);
        if (activeStageList != STAGELIST_SPECIAL) {
            SetGlobalVariableByName("lampPostID", 0);
            SetGlobalVariableByName("starPostID", 0);
        }
        StopMusic(true);
    }
    menuState.fetch_and(~S123_MENU_PAUSED);
    if (req != 3) // 3: the level map takes over the parked loop and resumes it when it closes
        s123_map_pause(0);
}

bool S123_MenuPause()
{
    if (!menuActive || menuIntro)
        return false;
    // stay in the game mode and park the loop (as the level map does: nothing runs or draws, the sound pauses);
    // the app's sheet resumes it through S123_MenuRequest
    Engine.gameMode = ENGINE_MAINGAME;
    menuState.fetch_or(S123_MENU_PAUSED);
    s123_map_pause(1);
    return true;
}

bool S123_MenuEndGame()
{
    if (!menuActive)
        return false;
    menuState.fetch_or(S123_MENU_ENDED);
    s123_map_pause(1);
    return true;
}

void S123_MenuMainMenu()
{
    if (menuActive && menuIntro)
        menuState.fetch_or(S123_MENU_ENDED);
}

int S123_MenuState() { return menuState.load(); }
void S123_MenuRequest(int request)
{
    if (request == 5) // the intro's first tap
        introSkipReq.store(1);
    else
        menuRequest.store(request);
}

int S123_MenuInfo(int what)
{
    switch (what) {
        case 0: return stageListPosition;
        case 1: return GetGlobalVariableByName("player.character"); // not all games have it: -1 / 0
        case 2: return GetGlobalVariableByName("player.lives");
        case 3: return GetGlobalVariableByName("specialStage.emeralds");
        case 4: return GetGlobalVariableByName("player.score");
        case 5: return activeStageList;
        case 6: return GetGlobalVariableByName("options.gameMode") == 1 ? GetGlobalVariableByName("options.saveSlot") : -1;
        case 7: return introIdle.load();
        default: return -1;
    }
}

#ifdef __EMSCRIPTEN__
// the desktop app's embedded page (desktop/app/engine): the same bridge as the Android app's natives
#include <emscripten.h>
extern "C" {
EMSCRIPTEN_KEEPALIVE int s123_menu_state() { return S123_MenuState(); }
EMSCRIPTEN_KEEPALIVE void s123_menu_request(int r) { S123_MenuRequest(r); }
EMSCRIPTEN_KEEPALIVE int s123_menu_info(int w) { return S123_MenuInfo(w); }
// the act again, also when the page parked the game itself (s123_map_pause) and not through the pause button
EMSCRIPTEN_KEEPALIVE void s123_menu_restart()
{
    menuState.fetch_or(S123_MENU_PAUSED);
    S123_MenuRequest(2);
}
}
#endif

#if RETRO_PLATFORM == RETRO_ANDROID
#include <jni.h>
extern "C" {
JNIEXPORT jint JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeMenuState(JNIEnv *, jclass) { return S123_MenuState(); }
JNIEXPORT void JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeMenuRequest(JNIEnv *, jclass, jint r) { S123_MenuRequest(r); }
JNIEXPORT jint JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeMenuInfo(JNIEnv *, jclass, jint w) { return S123_MenuInfo(w); }
}
#endif
#endif

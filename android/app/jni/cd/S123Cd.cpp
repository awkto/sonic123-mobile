// sonic123 (our code, built into the RSDKv3 engine: under the RSDKv3 decompilation licence like our changes inside the engines, NOTICE.md)
// sonic123: the bridge between Sonic CD (TimeFlash's RSDKv3, engines/timeflash) and the Sonic Classics app's own menu, as
// S123Menu.cpp is for RSDKv4. It implements TimeFlash's embedding hooks (TF_Embed*, TimeFlash.hpp) and is built into the engine
// with CMake's TF_EXTRA_SOURCES (android/app/jni/CMakeLists.txt). The app (android/app/src/main/java/dev/awkto/sonic123/cd/
// CdActivity.java) starts a game through TimeFlash's native front ([TimeFlash] NativeStart, TFFront.cpp) and, with
// [TimeFlash] AppMenu=true:
//  - pausing (Start, the pause button, Back, leaving the app) parks the main loop the way the level map does (nothing runs or
//    draws, the sound pauses) instead of opening the game's pause menu; the app shows its pause sheet and resumes the loop
//    (request 1), restarts the act as the pause menu's Restart does (2), or hands the parked loop to the level map (3)
//  - where the native front would quit the engine (game over, the pause menu's Exit, the end of the credits, the end of the
//    intro), the loop parks and the state says "ended"; the app goes back to its slot screen and ends the process
//  - the state and a few values (zone, act, time period, the Past's machine, the Metal Sonic hologram, time stones, lives) for
//    the pause sheet's status card
// Requests come from the UI thread and are applied on the engine thread (atomics); the parked loop handles them too.
#include "RetroEngine.hpp"

#if !RETRO_USE_ORIGINAL_CODE
#include <atomic>

enum S123CdStateBits { S123CD_PAUSED = 1, S123CD_ENDED = 2, S123CD_STAGE = 4 };

extern "C" int tf_map_pause(int on); // TFMap.cpp
extern bool tfMapPaused;

static std::atomic<int> cdState(0);
static std::atomic<int> cdRequest(0);
static std::atomic<int> cdWidth(0);

// zone 0-6 and act 1-3 of a zone stage folder (R11A .. R83D) and its period (A Present, B Past, C Good Future, D Bad Future)
static bool CdStage(int *zone, int *act, int *period)
{
    const char *f = currentStageFolder;
    if (f[0] != 'R' || f[1] < '1' || f[1] > '8' || f[1] == '2' || f[2] < '1' || f[2] > '3' || f[3] < 'A' || f[3] > 'D' || f[4])
        return false;
    *zone   = f[1] == '1' ? 0 : f[1] - '2';
    *act    = f[2] - '0';
    *period = f[3] - 'A';
    return true;
}

bool TF_EmbedPause()
{
    if (!tfAppMenuCfg || activeStageList == STAGELIST_PRESENTATION || Engine.gameMode != ENGINE_MAINGAME)
        return false;
    if (cdState.load() & (S123CD_PAUSED | S123CD_ENDED))
        return true;
    cdState.fetch_or(S123CD_PAUSED);
    tf_map_pause(1);
    printf("sonic123: paused for the app's pause sheet\n");
    return true;
}

bool TF_EmbedEnd(const char *why)
{
    if (!tfAppMenuCfg)
        return false;
    cdState.fetch_or(S123CD_ENDED);
    tf_map_pause(1);
    printf("sonic123: %s, back to the app's slots\n", why);
    return true;
}

static void CdHandle(int req)
{
    if (req == 5) { // leaving (Save and quit): the slot's play time into TimeFlash's sidecar
        TF_FrontLeave();
        return;
    }
    if (req == 4) { // pause now (Back, leaving the app), as Start does in a running stage
        if (Engine.gameMode == ENGINE_MAINGAME && stageMode == STAGEMODE_NORMAL && !TF_FrontActive())
            TF_EmbedPause();
        return;
    }
    if (!(cdState.load() & S123CD_PAUSED))
        return;
    if (req == 2) { // restart the act, as the pause menu's Restart (Global/PauseMenu.txt PAUSEMENU_EXIT_LEVEL)
        SetGlobalVariableByName("LampPost.Check", 0);
        if (GetGlobalVariableByName("Options.GameMode") == 2) { // time attack
            SetGlobalVariableByName("Player.Lives", 1);
            SetGlobalVariableByName("Player.Score", 0);
        }
        else {
            SetGlobalVariableByName("Player.Lives", GetGlobalVariableByName("Player.Lives") - 1);
        }
        stageMode = STAGEMODE_LOAD;
    }
    cdState.fetch_and(~S123CD_PAUSED);
    if (req != 3) // 3: the level map takes over the parked loop and resumes it when it closes
        tf_map_pause(0);
}

// every running frame
void TF_EmbedFrame()
{
    int w = cdWidth.exchange(0);
    if (w > 0)
        TF_ResizeScreen(w);
    if (!tfAppMenuCfg)
        return;
    int st = cdState.load() & ~S123CD_STAGE;
    if (Engine.gameMode == ENGINE_MAINGAME && activeStageList == STAGELIST_REGULAR && stageMode != STAGEMODE_LOAD && !TF_FrontActive())
        st |= S123CD_STAGE;
    cdState.store(st);

    // a pause menu the scripts opened themselves (some platform paths do not ask the engine): take it over
    if (Engine.gameMode == ENGINE_MAINGAME && stageMode == STAGEMODE_PAUSED && activeStageList != STAGELIST_PRESENTATION
        && !(st & S123CD_PAUSED)) {
        Entity &m = objectEntityList[9];
        if (m.type > 0 && (StrComp(typeNames[m.type], "PauseMenu") || StrComp(typeNames[m.type], "Pause Menu"))) {
            m.type    = 0;
            stageMode = STAGEMODE_NORMAL;
            ResumeSound();
            TF_EmbedPause();
        }
    }
    int req = cdRequest.exchange(0);
    if (req)
        CdHandle(req);
}

// while the loop is parked (RetroEngine.cpp, before TF_MapParked)
void TF_EmbedParkedFrame()
{
    int w = cdWidth.exchange(0);
    if (w > 0)
        cdWidth.store(w); // resized once the loop runs again
    int req = cdRequest.exchange(0);
    if (req)
        CdHandle(req);
}

int S123_CdState() { return cdState.load(); }
void S123_CdRequest(int r) { cdRequest.store(r); }
void S123_CdSetWidth(int w) { cdWidth.store(w); }

int S123_CdInfo(int what)
{
    int zone = -1, act = 0, period = 0;
    bool stage = CdStage(&zone, &act, &period);
    switch (what) {
        case 0: return stageListPosition;
        case 2: return GetGlobalVariableByName("Player.Lives");
        case 5: return activeStageList;
        case 10: return stage ? zone : -1;
        case 11: return stage ? act : 0;
        case 12: return stage ? period : -1;
        case 13: return TF_GetGlobal("Transporter_Destroyed");
        case 14: return TF_GetGlobal("MetalSonic_Destroyed");
        case 15: return TF_GetGlobal("SpecialStage.TimeStones");
        case 16: return tfGameMode;
        case 17: return playerListPos;
        case 18: return GetGlobalVariableByName("Options.GameMode");
        default: return -1;
    }
}

#if RETRO_PLATFORM == RETRO_ANDROID
#include <jni.h>
extern "C" {
JNIEXPORT jint JNICALL Java_dev_awkto_sonic123_cd_CdActivity_nativeMenuState(JNIEnv *, jclass) { return S123_CdState(); }
JNIEXPORT void JNICALL Java_dev_awkto_sonic123_cd_CdActivity_nativeMenuRequest(JNIEnv *, jclass, jint r) { S123_CdRequest(r); }
JNIEXPORT jint JNICALL Java_dev_awkto_sonic123_cd_CdActivity_nativeMenuInfo(JNIEnv *, jclass, jint w) { return S123_CdInfo(w); }
JNIEXPORT void JNICALL Java_dev_awkto_sonic123_cd_CdActivity_nativeSetScreenWidth(JNIEnv *, jclass, jint w) { S123_CdSetWidth(w); }
}
#endif
#endif

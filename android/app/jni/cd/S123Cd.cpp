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
#include <chrono>
#include <cctype>
#include <cstring>
#include <strings.h>

enum S123CdStateBits { S123CD_PAUSED = 1, S123CD_ENDED = 2, S123CD_STAGE = 4 };

extern "C" int tf_map_pause(int on); // TFMap.cpp
extern bool tfMapPaused;

static std::atomic<int> cdState(0);
static std::atomic<int> cdRequest(0);
static std::atomic<int> cdWidth(0);

// The launcher's intro (NativeStart "intro 2", the app's tap overlay takes the taps): the original Sega logo, CW logo and title.
// Request 6 (the first tap) jumps to the finished title, whose "touch start" prompt then waits; info 20 says which it is.
static std::atomic<int> cdIntroIdle(-1); // 1 the title waits for a button, 0 the logos / the title's animation run, -1 not an app intro
static std::atomic<int> cdIntroSkip(0);
static bool cdIntroTap  = false;
static bool cdIntroSeen = false;
static std::chrono::steady_clock::time_point cdIntroSince;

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

// type id of an object by its script name, ignoring case and spaces ("Touch Start" = "TouchStart"); -1 if the stage has none
static int CdTypeId(const char *name)
{
    auto norm = [](const char *in, char *out) {
        int n = 0;
        for (; *in && n < 0x3f; ++in)
            if (*in != ' ')
                out[n++] = (char)tolower((unsigned char)*in);
        out[n] = 0;
    };
    char want[0x40], have[0x40];
    norm(name, want);
    for (int t = 1; t < OBJECT_COUNT; ++t) {
        norm(typeNames[t], have);
        if (have[0] && !strcmp(have, want))
            return t;
    }
    return -1;
}

static void CdPlace(int index, int type, int drawOrder)
{
    Entity &e      = objectEntityList[index];
    e.type         = (byte)type;
    e.propertyValue = 0;
    e.direction    = FLIP_NONE;
    e.frame        = 0;
    e.priority     = PRIORITY_BOUNDS;
    e.rotation     = 0;
    e.state        = 0;
    e.drawOrder    = (byte)drawOrder;
    e.scale        = 0x200;
    e.inkEffect    = INK_NONE;
    e.alpha        = 0xFF;
    for (int k = 0; k < 8; ++k)
        e.values[k] = 0;
}

// Title/Sega.txt -> CWLogo -> Sonic -> Logo (puts the "touch start" object next to it when its animation ends). The first tap
// does what the rest of that sequence would do: the music, the background and clouds, the finished logo and the start prompt.
static void CdIntroInit();
static void CdIntroFrame()
{
    int idle = 0;
    if (activeStageList != STAGELIST_PRESENTATION || stageListPosition != 0 || Engine.gameMode != ENGINE_MAINGAME) {
        cdIntroIdle.store(0);
        return;
    }
    int sega = CdTypeId("Sega"), cw = CdTypeId("CWLogo"), sonic = CdTypeId("Sonic"), logo = CdTypeId("Logo");
    int start = CdTypeId("TouchStart");
    if (start < 0)
        start = CdTypeId("Start");
    int chain = -1, startAt = -1;
    for (int i = 0; i < ENTITY_COUNT; ++i) {
        int t = objectEntityList[i].type;
        if (t <= 0)
            continue;
        if (chain < 0 && (t == sega || t == cw || t == sonic || t == logo))
            chain = i;
        if (t == start)
            startAt = i;
    }
    if (chain < 0 && startAt < 0) { // the stage is still loading
        cdIntroIdle.store(0);
        return;
    }
    if (cdIntroSkip.load() && startAt < 0 && chain >= 0 && logo > 0 && start > 0) {
        Entity &c = objectEntityList[chain];
        printf("sonic123: intro: first tap, from %s state %d\n", typeNames[c.type], c.state);
        bool musicOn = c.type == logo || (c.type == sonic && c.state > 0);
        if (c.type != logo && chain >= 2) { // the title's background and clouds (Sonic.txt, at its turning end)
            CdPlace(chain - 2, CdTypeId("Background"), 0);
            CdPlace(chain - 1, CdTypeId("Clouds"), 3);
            activeTileLayers[2] = 9;
        }
        if (!musicOn) { // Sonic.txt's setup end: the player and the title music
            SetGlobalVariableByName("LampPost.Check", 0);
            playerListPos = 0;
            PlayMusic(GetGlobalVariableByName("Options.Soundtrack"));
        }
        int x = c.XPos, y = c.YPos;
        CdPlace(chain, logo, 3);
        objectEntityList[chain].XPos  = x;
        objectEntityList[chain].YPos  = y;
        objectEntityList[chain].state = 2; // LOGO_SONIC_RESET: the finished logo
        if (chain + 1 < ENTITY_COUNT) { // Logo.txt puts the prompt at the next entity
            CdPlace(chain + 1, start, 3);
            objectEntityList[chain + 1].XPos = SCREEN_CENTERX << 16;
            objectEntityList[chain + 1].YPos = 200 << 16;
            startAt = chain + 1;
        }
        SetFade(255, 255, 255, 0);
    }
    if (startAt >= 0)
        idle = 1;
    if (idle) {
        cdIntroSkip.store(0);
        auto now = std::chrono::steady_clock::now();
        if (!cdIntroSeen) {
            cdIntroSeen  = true;
            cdIntroSince = now;
            printf("sonic123: intro: the title waits\n");
        }
        // left alone, the intro hands over to the menu (the title's own demo would take about 26 s)
        else if (std::chrono::duration_cast<std::chrono::seconds>(now - cdIntroSince).count() >= 9 && !(cdState.load() & S123CD_ENDED))
            TF_EmbedEnd("the intro waited on its title");
    }
    cdIntroIdle.store(idle);
}

// every running frame
void TF_EmbedFrame()
{
    int w = cdWidth.exchange(0);
    if (w > 0)
        TF_ResizeScreen(w);
    if (!tfAppMenuCfg)
        return;
    static bool introInit = false;
    if (!introInit) {
        introInit = true;
        CdIntroInit();
    }
    if (cdIntroTap)
        CdIntroFrame();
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
void S123_CdRequest(int r)
{
    if (r == 6) // the intro's first tap
        cdIntroSkip.store(1);
    else
        cdRequest.store(r);
}
// the app's tap intro is on: NativeStart "intro 2"
static void CdIntroInit()
{
    cdIntroTap = tfAppMenuCfg && !strncasecmp(tfNativeStartCfg, "intro 2", 7);
    if (cdIntroTap)
        cdIntroIdle.store(0);
}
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
        case 20: return cdIntroIdle.load(); // the intro: 1 the title waits for a button, 0 it animates, -1 no app intro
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

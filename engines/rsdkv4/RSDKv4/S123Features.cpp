// sonic123: gameplay features of the web and Android builds (#6 fast-forward, #8 skip the act end, #7 zoom out).
// Engine code stays under the decompilation's licence; this file is part of the sonic123 changes (marked "sonic123").
//
// Fast-forward (#6)
//   Runs several whole engine steps (input, game logic, drawing) per shown frame and shows the last one, so the game
//   logic is the same as at normal speed. Held (Tab, gamepad R1, an on-screen button) or toggled (F, gamepad R3).
//   Speed 2x..4x (setting, default 3x). Music keeps its normal speed and pitch: the stream is clocked by the audio device,
//   not by the game steps (as in our Sonic CD and Sonic Mania builds). Sound effects play as the steps ask for them, at
//   most one start per sound per shown frame.
//
// Skip the act end (#8)
//   The sign post spin, the capsule, the score tally ("Act Finish") and the special stage results ("Special Finish") are
//   run by the game's own scripts at 32 steps per shown frame until the next stage loads. Score, time / ring bonuses,
//   extra lives, continues, emeralds and the save are therefore counted exactly as without the skip (the scripts do it),
//   only faster. Data.rsdk (the game's bytecode) is not changed; the engine finds these objects by their type names.
//   Modes: off, on press (Start or jump), automatic. While Sonic 1's sign post spins the player can still reach a giant
//   ring: then only Start skips and the automatic mode waits until the player has no control. During an act end Start
//   skips instead of pausing.
//
// Zoom out (#7)
//   Zone stages can render a 1.25x or 1.5x bigger screen (300 / 360 lines, the width grows by the same factor) that is
//   shown in the same place, so more of the level is visible. Everything that sizes itself from the screen follows: the
//   camera, object activation (OBJECT_BORDER_*), tile layers, parallax, water, the scripts' screen.xsize / xcenter.
//   Screen-space overlays laid out for 240 lines are re-anchored while zoomed: the title card, act results and game over
//   text are scaled to the taller screen (positions and rectangles; sprites keep their pixel size), the HUD's lower half
//   (lives) moves to the bottom. Touch input stays in the unzoomed layout. Special stages, menus, the title and the pause
//   menu (drawn by the engine, not the software screen) are not zoomed. A change applies at once in a running zone (the
//   camera keeps its centre) and waits while the game is paused.
//   Boss acts (#116, "allow zoom out in boss fights" off): the boss latch below puts the view back to the default before the
//   player reaches a boss and holds it there until the next stage load.

#include "RetroEngine.hpp"

#if RETRO_PLATFORM == RETRO_ANDROID
#include <android/log.h>
#define printf(...) __android_log_print(ANDROID_LOG_INFO, "sonic123", __VA_ARGS__) // logcat
#else
#define printf(...) (printf(__VA_ARGS__), fflush(stdout)) // logs reach a pipe / file at once
#endif

#if !RETRO_USE_ORIGINAL_CODE

#include <algorithm>
#include <atomic>
#ifdef __EMSCRIPTEN__
#include <emscripten.h>
#endif
#if RETRO_PLATFORM == RETRO_ANDROID
#include <jni.h>
#endif

#if RETRO_USING_SDL2
bool getControllerButton(byte buttonID); // Input.cpp
#endif

// ---------------------------------------------------------------- settings
static int ffSpeed  = 3;
static int skipMode = S123_SKIP_PRESS;
static int zoomCfg  = 0;
static std::atomic<int> jumpVol(100); // #46: percent of the sound effect volume for Jump.wav
// keyboard (SDL scancodes) and gamepad (SDL game controller buttons, see Input.hpp for ZL / ZR) bindings; -1 = none
static int keyFF       = 43; // SDL_SCANCODE_TAB, hold
#if RETRO_PLATFORM == RETRO_ANDROID
static int keyFFToggle = -1; // #34: no toggle on Android (fast-forward only while held)
#else
static int keyFFToggle = 9; // SDL_SCANCODE_F
#endif
static int keyZoom     = 25; // SDL_SCANCODE_V (Shift+V goes back)
static int padFF       = 10; // SDL_CONTROLLER_BUTTON_RIGHTSHOULDER, hold
#if RETRO_PLATFORM == RETRO_ANDROID
static int padFFToggle = -1; // #34
#else
static int padFFToggle = 8; // SDL_CONTROLLER_BUTTON_RIGHTSTICK
#endif
static int padZoom     = 9;  // SDL_CONTROLLER_BUTTON_LEFTSHOULDER
static int padMap      = 4;  // SDL_CONTROLLER_BUTTON_BACK: level map (#10, web; the Android app reads Select itself)

static int Clamp(int v, int lo, int hi) { return v < lo ? lo : v > hi ? hi : v; }

void S123_ReadSettings(IniParser *ini)
{
    int v;
    if (ini->GetInteger("sonic123", "FastForwardSpeed", &v))
        ffSpeed = Clamp(v, S123_FF_SPEED_MIN, S123_FF_SPEED_MAX);
    if (ini->GetInteger("sonic123", "SkipActEnd", &v))
        skipMode = Clamp(v, S123_SKIP_OFF, S123_SKIP_AUTO);
    if (ini->GetInteger("sonic123", "Zoom", &v))
        zoomCfg = Clamp(v, 0, S123_ZOOM_COUNT - 1);
    if (ini->GetInteger("sonic123", "JumpVolume", &v))
        jumpVol.store(Clamp(v, 0, 100));
    ini->GetInteger("sonic123", "KeyFastForward", &keyFF);
    ini->GetInteger("sonic123", "KeyFastForwardToggle", &keyFFToggle);
    ini->GetInteger("sonic123", "KeyZoom", &keyZoom);
    ini->GetInteger("sonic123", "PadFastForward", &padFF);
    ini->GetInteger("sonic123", "PadFastForwardToggle", &padFFToggle);
    ini->GetInteger("sonic123", "PadZoom", &padZoom);
    ini->GetInteger("sonic123", "PadMap", &padMap);
#if RETRO_PLATFORM == RETRO_ANDROID
    // #34: on Android fast-forward runs only while held (the on-screen button, the gamepad's R1, Tab): no toggle key / button
    keyFFToggle = padFFToggle = -1;
#endif
    S123_SidekickReadSettings(ini); // #12
}

void S123_WriteSettings(IniParser *ini)
{
    ini->SetComment("sonic123", "FFComment", "Fast-forward speed 2-8 (hold Tab / gamepad R1, toggle F / R3)");
    ini->SetInteger("sonic123", "FastForwardSpeed", ffSpeed);
    ini->SetComment("sonic123", "SkipComment", "Skip the act end (sign post, capsule, score tally, special stage results): 0 off, 1 on press, 2 automatic");
    ini->SetInteger("sonic123", "SkipActEnd", skipMode);
    ini->SetComment("sonic123", "ZoomComment", "Zoom out in zone stages: 0 default, 1 = 1.25x, 2 = 1.5x (V / gamepad L1 cycles)");
    ini->SetInteger("sonic123", "Zoom", zoomCfg);
    ini->SetComment("sonic123", "JumpVolumeComment", "Volume of the jump sound only, percent of the sound effect volume (0-100)");
    ini->SetInteger("sonic123", "JumpVolume", jumpVol.load());
    ini->SetComment("sonic123", "BindComment", "Bindings: SDL scancodes (keys) and SDL game controller buttons (pads), -1 = none");
    ini->SetInteger("sonic123", "KeyFastForward", keyFF);
    ini->SetInteger("sonic123", "KeyFastForwardToggle", keyFFToggle);
    ini->SetInteger("sonic123", "KeyZoom", keyZoom);
    ini->SetInteger("sonic123", "PadFastForward", padFF);
    ini->SetInteger("sonic123", "PadFastForwardToggle", padFFToggle);
    ini->SetInteger("sonic123", "PadZoom", padZoom);
    ini->SetInteger("sonic123", "PadMap", padMap);
    S123_SidekickWriteSettings(ini); // #12
}

// ---------------------------------------------------------------- requests (any thread)
static std::atomic<int> reqFFHeld(0);    // on-screen hold button
static std::atomic<int> reqFFToggle(-2); // -2 none, -1 flip, 0 / 1
static std::atomic<int> reqFFSpeed(0);
static std::atomic<int> reqSkipMode(-1);
static std::atomic<int> reqSkip(0);
static std::atomic<int> reqZoom(-1);
static std::atomic<int> reqZoomCycle(0);
static std::atomic<int> bossZoomAllowed(1); // #116: the engine's own default is "allowed"; the app sets 0 (Allow zoom out in boss fights: off)
static std::atomic<int> reqMusicVol(-1), reqSfxVol(-1); // #60
static std::atomic<int> wantSpindash(-1); // #67: s123spindash= / live, -1 = leave the game's option
static int argMusicVol = -1, argSfxVol = -1;             // #60: s123musicvol= / s123sfxvol=, applied after settings.ini
static std::atomic<int> stateBits(0);

void S123_SetFastForwardHeld(bool held) { reqFFHeld.store(held ? 1 : 0); }
void S123_SetFastForwardToggle(int on) { reqFFToggle.store(on < 0 ? -1 : (on ? 1 : 0)); }
void S123_SetFastForwardSpeed(int speed) { reqFFSpeed.store(Clamp(speed, S123_FF_SPEED_MIN, S123_FF_SPEED_MAX)); }
void S123_SetSkipMode(int mode) { reqSkipMode.store(Clamp(mode, S123_SKIP_OFF, S123_SKIP_AUTO)); }
void S123_RequestSkip() { reqSkip.store(1); }
void S123_SetZoom(int level) { reqZoom.store(Clamp(level, 0, S123_ZOOM_COUNT - 1)); }
void S123_SetJumpVolume(int percent) { jumpVol.store(Clamp(percent, 0, 100)); }
int S123_JumpVolume() { return jumpVol.load(); }
bool S123_IsJumpSfx(const char *f, const char *name)
{
    // the file name is only kept where the sound needed no conversion, the script's name (SfxName[Jump]) is always set
    const char *b = f;
    for (const char *c = f; *c; ++c)
        if (*c == '/' || *c == '\\')
            b = c + 1;
    return !strcasecmp(b, "Jump.wav") || !strcasecmp(name, "Jump");
}
void S123_SetMusicVolume(int percent) { reqMusicVol.store(Clamp(percent, 0, 100)); }
void S123_SetSfxVolume(int percent) { reqSfxVol.store(Clamp(percent, 0, 100)); }
int S123_GetEmeralds() { return GetGlobalVariableByName("specialStage.emeralds"); }
void S123_SetSpindash(int on) { wantSpindash.store(on ? 1 : 0); }
void S123_SetBossZoom(int allow) { bossZoomAllowed.store(allow ? 1 : 0); }
void S123_CycleZoom(int dir) { reqZoomCycle.fetch_add(dir < 0 ? -1 : 1); }
int S123_GetState() { return stateBits.load(); }

// ---------------------------------------------------------------- test aids (engine arguments)
// s123ff=0|1 (toggle at start), s123ffspeed=N, s123skip=0|1|2, s123zoom=0|1|2: this run only, override settings.ini.
// s123list=<stage list> with s123stage=: quick start into another list (1 regular, 2 bonus, 3 special).
// s123warp=<TypeName>[:dx[:dy]]: 30 steps after a stage starts, put player 0 dx, dy pixels from the first object of that
//   type (names without spaces, e.g. SignPost:-120:0, AnimalPrison:0:-64, GoalBlock:-40:0) and keep it there for a few
//   frames (so a test reaches an act end in seconds).
//   s123warp=@x:y[:slot] puts object slot (default 0; 1 = the sidekick, #12) at that position (y < 0: from the bottom of the
//   stage, e.g. @600:-8 drops it out of the level).
static int argFFToggle = -1, argFFSpeed = 0, argSkip = -1, argZoom = -1;
static char warpType[0x40];
static int warpDX = 0, warpDY = 0, warpCountdown = -1;
int s123QuickList = -1; // Object.cpp
// s123walk=<TypeName>:<from>:<to>[:<dy>[:<speed>[:<fall>]]]: carries player 0 past the first object of that type, from x offset <from> to <to>
//   (a straight line at the object's y + dy, speed pixels per step, default 12; from > to goes left), so a test approaches a boss at
//   a known speed. The level's solids are ignored, the camera and all scripts run as usual. s123walkthen=back returns to <from>;
//   s123walkthen=fight drops the player onto the object in a jump until the object is gone (a boss is beaten by its own script),
//   then goes to the capsule on foot (d-pad and jump); a player who falls <fall> (160) pixels below the line is put back up.
// s123post=1 (with s123walk=): first touches the last checkpoint left of that object and drops out of the level, so the walk starts from
//   there after a real respawn (<from> is not used).
static char walkType[0x40];
static bool walkPost = false;
static int walkFrom = 0, walkTo = 0, walkDY = 0, walkSpeed = 12, walkFall = 160, walkThen = 0;

bool S123_ParseArgument(const char *a)
{
    if (!strncmp(a, "s123ff=", 7))
        argFFToggle = atoi(a + 7) ? 1 : 0;
    else if (!strncmp(a, "s123ffspeed=", 12))
        argFFSpeed = Clamp(atoi(a + 12), S123_FF_SPEED_MIN, S123_FF_SPEED_MAX);
    else if (!strncmp(a, "s123skip=", 9))
        argSkip = Clamp(atoi(a + 9), S123_SKIP_OFF, S123_SKIP_AUTO);
    else if (!strncmp(a, "s123zoom=", 9))
        argZoom = Clamp(atoi(a + 9), 0, S123_ZOOM_COUNT - 1);
    else if (!strncmp(a, "s123bosszoom=", 13)) // #116: 0 = the view snaps to the default in boss fights, 1 = stays zoomed (this run)
        bossZoomAllowed.store(atoi(a + 13) ? 1 : 0);
    else if (!strncmp(a, "s123jumpvol=", 12)) // #46: this run only, overrides settings.ini
        jumpVol.store(Clamp(atoi(a + 12), 0, 100));
    else if (!strncmp(a, "s123musicvol=", 13)) // #60: this run's music volume, 0..100
        argMusicVol = Clamp(atoi(a + 13), 0, 100);
    else if (!strncmp(a, "s123sfxvol=", 11)) // #60: this run's sound effect volume, 0..100
        argSfxVol = Clamp(atoi(a + 11), 0, 100);
    else if (!strncmp(a, "s123spindash=", 13)) // #67: Sonic 1's spin dash option, this run
        wantSpindash.store(atoi(a + 13) ? 1 : 0);
    else if (!strncmp(a, "s123list=", 9))
        s123QuickList = atoi(a + 9);
    else if (!strncmp(a, "s123warp=", 9)) {
        StrCopy(warpType, a + 9);
        char *c = strchr(warpType, ':');
        if (c) {
            *c = 0;
            warpDX   = atoi(c + 1);
            char *d = strchr(c + 1, ':');
            if (d)
                warpDY = atoi(d + 1);
        }
    }
    else if (!strncmp(a, "s123walk=", 9)) {
        if (sscanf(a + 9, "%63[^:]:%d:%d:%d:%d:%d", walkType, &walkFrom, &walkTo, &walkDY, &walkSpeed, &walkFall) < 3 || walkSpeed < 1)
            walkType[0] = 0;
    }
    else if (!strncmp(a, "s123post=", 9))
        walkPost = atoi(a + 9) != 0;
    else if (!strncmp(a, "s123walkthen=", 13))
        walkThen = !strcmp(a + 13, "back") ? 1 : !strcmp(a + 13, "fight") ? 2 : 0;
    else if (S123_SidekickParseArgument(a)) // #12: s123sidekick=, s123swap=
        return true;
    else
        return S123_MapParseArgument(a); // sonic123 (#10): s123maptest=
    return true;
}

// ---------------------------------------------------------------- per-frame state
static bool started     = false;
static bool ffToggle    = false;
static bool ffActive    = false;
static bool skipping    = false;
static bool skippable   = false; // an act end runs (S123_STATE_SKIPPABLE)
static int frameSteps   = 1;
static bool lastStep    = true;
static int zoomLevel    = 0; // wanted level (setting / keys)
static int zoomApplied  = 0; // level of the current screen size
static int zoomBaseW    = 0; // unzoomed width while zoomed
static bool zoomSuspend = false;
static bool bossLatch   = false; // #116: the player came near a boss of this stage; only the next stage load clears it
static byte sfxPlayed[SFX_COUNT];
static long long stepCount = 0, shownCount = 0;

static const int zoomH[S123_ZOOM_COUNT] = { SCREEN_YSIZE_BASE, 300, 360 };

static bool KeyHeld(int scancode)
{
#if RETRO_USING_SDL2
    int length       = 0;
    const byte *keys = SDL_GetKeyboardState(&length);
    return scancode > 0 && scancode < length && keys[scancode];
#else
    return false;
#endif
}

static bool PadHeld(int button)
{
#if RETRO_USING_SDL2
    return button >= 0 && getControllerButton(button);
#else
    return false;
#endif
}

// #116: with "allow zoom out in boss fights" off the view is held at the default (zoom level 0) from the approach to a boss to the
// next stage load; the level the player picked (zoomLevel) is untouched and shows again there. Only zone stages count (ZoomWanted).
static bool BossZoomHeld()
{
    return bossLatch && !bossZoomAllowed.load() && activeStageList == STAGELIST_REGULAR;
}

// the launcher intro: the music start in logcat (this file's printf goes to logcat)
void S123_IntroMusicLog(const char *file) { printf("sonic123: intro: music start %s\n", file); }

// ---- the boss latch (#116) ----
// The act layouts place every boss and most arena parts as objects, so where the bosses are is known as soon as a stage is loaded:
// S123_LayoutLoaded records these anchors, S123_StepBegin tests the player's distance to them before every engine step.
// The type names come from the object lists of both games' stages; every zone boss is an "Eggman" (or its arena part), the final
// zones add MechaSonic and DeathEggRobot. Types of a zone are loaded in all its acts: only placed objects count.
static bool IsBossType(const char *name)
{
    static const char *words[] = { "eggman", "boss", "mechasonic", "deathegg" };
    char l[0x40];
    int i = 0;
    for (; name[i] && i < 0x3F; ++i) l[i] = (name[i] >= 'A' && name[i] <= 'Z') ? name[i] + 32 : name[i];
    l[i] = 0;
    for (const char *w : words)
        if (strstr(l, w))
            return true;
    return false;
}

struct BossAnchor {
    int slot, type, x, y, priority;
};
static BossAnchor bossAnchors[ENTITY_COUNT];
static int bossAnchorCount = 0;
static bool bossType[OBJECT_COUNT];
static bool bossUpdated    = false; // a boss object ran its update in this stage
static long long stageStep = 0;     // engine steps since the stage load

static void DumpEntities(const char *when)
{
    static const bool dump = getenv("S123_DUMP_ENTITIES") != NULL; // test aid: all objects at a stage's start and at the first boss update
    if (!dump)
        return;
    printf("sonic123: entities %s, bounds x %d %d y %d %d, scroll %d %d\n", when, newXBoundary1, newXBoundary2, newYBoundary1, newYBoundary2,
           xScrollOffset, yScrollOffset);
    for (int e = 0; e < ENTITY_COUNT; ++e) {
        Entity *o = &objectEntityList[e];
        if (o->type)
            printf("sonic123: entity %s %d:%d %d %s %d prio %d %d %d state %d values %d %d %d %d %d %d %d %d\n", when, activeStageList, stageListPosition, e,
                   typeNames[o->type], o->propertyValue, o->priority, o->xpos >> 16, o->ypos >> 16, o->state, o->values[0], o->values[1],
                   o->values[2], o->values[3], o->values[4], o->values[5], o->values[6], o->values[7]);
    }
}

static void SetBossLatch(const char *why)
{
    if (bossLatch)
        return;
    bossLatch = true;
    printf("sonic123: boss latch on (%s), stage %d:%d step %lld player (%d, %d)%s\n", why, activeStageList, stageListPosition, stageStep,
           objectEntityList[0].xpos >> 16, objectEntityList[0].ypos >> 16, bossZoomAllowed.load() ? ", zoom allowed: not held" : "");
}

static void FindBossAnchors()
{
    bossAnchorCount = 0;
    bossUpdated     = false;
    stageStep       = 0;
    for (int t = 0; t < OBJECT_COUNT; ++t) bossType[t] = t && IsBossType(typeNames[t]);
    if (activeStageList != STAGELIST_REGULAR)
        return; // never zoomed
    for (int e = 0; e < ENTITY_COUNT; ++e) {
        Entity *ent = &objectEntityList[e];
        if (!bossType[ent->type])
            continue;
        bossAnchors[bossAnchorCount++] = { e, ent->type, ent->xpos >> 16, ent->ypos >> 16, ent->priority };
    }
    printf("sonic123: boss anchors: %d in stage %d:%d\n", bossAnchorCount, activeStageList, stageListPosition);
}

// The buffer is computed for the largest zoom, whatever the zoom is now. An object is active up to 0x80 (y: 0x100) outside the
// screen, and the player is at most one screen away from the far edge (camera at a level bound): beyond a screen + border the boss
// cannot run. 64 px more than that cover the player's fastest step and the camera's lag.
static const int BOSS_MARGIN = 64;

static void CheckBossAnchors()
{
    if (bossLatch || !bossAnchorCount || Engine.gameMode != ENGINE_MAINGAME || stageMode != STAGEMODE_NORMAL || activeStageList != STAGELIST_REGULAR)
        return;
    int maxH = zoomH[S123_ZOOM_COUNT - 1];
    int maxW = S123_BaseScreenWidth() * maxH / SCREEN_YSIZE_BASE;
    if (maxW > SCREEN_XSIZE_MAX)
        maxW = SCREEN_XSIZE_MAX;
    const int rangeX = maxW + 0x80 + BOSS_MARGIN, rangeY = maxH + 0x100 + BOSS_MARGIN;
    const int px = objectEntityList[0].xpos >> 16, py = objectEntityList[0].ypos >> 16;
    const int cx = xScrollOffset + SCREEN_XSIZE / 2, cy = yScrollOffset + SCREEN_YSIZE / 2;
    for (int i = 0; i < bossAnchorCount; ++i) {
        const BossAnchor &a = bossAnchors[i];
        if (a.priority == PRIORITY_INACTIVE)
            continue;
        bool always = a.priority == PRIORITY_ACTIVE || a.priority == PRIORITY_ALWAYS || a.priority == PRIORITY_ACTIVE_SMALL;
        bool anyY   = a.priority == PRIORITY_XBOUNDS || a.priority == PRIORITY_XBOUNDS_DESTROY; // active at any height
        bool player = abs(a.x - px) < rangeX && (anyY || abs(a.y - py) < rangeY);
        // a camera away from the player (cutscene); half a screen less, as the distance is from the middle of the view
        bool camera = abs(a.x - cx) < rangeX - maxW / 2 && (anyY || abs(a.y - cy) < rangeY - maxH / 2);
        if (always || player || camera) {
            char why[0xA0];
            snprintf(why, sizeof(why), "%s: %s at (%d, %d), distance %d %d, buffer %d %d", always ? "boss runs from the start" : player ? "near" : "camera near",
                     typeNames[a.type], a.x, a.y, abs(a.x - px), abs(a.y - py), rangeX, rangeY);
            SetBossLatch(why);
            return;
        }
    }
}

// ProcessObjects, before an object's update: the first boss update is logged (the view must be at the default by then). A boss that no
// anchor announced (made by a script) sets the latch here; the view follows at the next step.
void S123_ObjectUpdate(int slot)
{
    if (bossUpdated || !bossType[objectEntityList[slot].type] || activeStageList != STAGELIST_REGULAR)
        return;
    bossUpdated = true;
    printf("sonic123: first boss update: %s slot %d step %lld, latch %s, screen %dx%d\n", typeNames[objectEntityList[slot].type], slot, stageStep,
           bossLatch ? "on" : "OFF", SCREEN_XSIZE, SCREEN_YSIZE);
    DumpEntities("boss");
    SetBossLatch("boss object runs");
}

// the boss music is a fallback for the anchors: it can only set the latch. No other music, the boss' defeat included, clears it.
void S123_MusicStarted(const char *file)
{
    const char *base = file;
    for (const char *c = file; *c; ++c)
        if (*c == '/' || *c == '\\')
            base = c + 1;
    if (IsBossType(base))
        SetBossLatch("boss music");
}

static void PublishState()
{
    int s = (ffActive ? S123_STATE_FF_ACTIVE : 0) | (ffToggle ? S123_STATE_FF_TOGGLED : 0) | (skipping ? S123_STATE_SKIPPING : 0) | (skippable ? S123_STATE_SKIPPABLE : 0)
            | (zoomApplied ? S123_STATE_ZOOMED : 0) | (zoomLevel << 8) | (ffSpeed << 12) | (bossLatch ? S123_STATE_BOSS : 0)
            | (BossZoomHeld() ? S123_STATE_ZOOM_LOCKED : 0)
            | (S123_SidekickAvailable() ? S123_STATE_SWAP_AVAILABLE : 0) | (S123_SidekickReady() ? S123_STATE_SWAP_READY : 0)
            | (S123_SidekickSwapped() ? S123_STATE_SWAPPED : 0) | (S123_SidekickInfo(9) ? S123_STATE_SIDEKICK_STILL : 0);
    stateBits.store(s);
    static bool held = false;
    if (held != BossZoomHeld()) {
        held = !held;
        printf("sonic123: boss zoom hold %s\n", held ? "on" : "off");
    }
}

#ifdef __EMSCRIPTEN__
static void WebNotify()
{
    // the page's buttons follow keys and gamepad buttons (Module.s123State(state) if the page defines it)
    static int last = -1;
    int s           = stateBits.load();
    if (s != last) {
        last = s;
        EM_ASM({ if (Module.s123State) Module.s123State($0); }, s);
    }
}
#endif

// ---------------------------------------------------------------- zoom (#7)
static int ZoomWanted()
{
    bool inZone = activeStageList == STAGELIST_REGULAR
                  && (Engine.gameMode == ENGINE_MAINGAME || Engine.gameMode == ENGINE_INITPAUSE || Engine.gameMode == ENGINE_EXITPAUSE);
    return inZone && !BossZoomHeld() ? zoomLevel : 0;
}

static void ZoomResize(int level)
{
    int baseW = zoomApplied ? zoomBaseW : SCREEN_XSIZE;
    int h     = zoomH[level];
    int w     = level ? ((baseW * h + SCREEN_YSIZE_BASE / 2) / SCREEN_YSIZE_BASE) & ~1 : baseW;
    if (w > SCREEN_XSIZE_MAX)
        w = SCREEN_XSIZE_MAX & ~1;
    if (w != SCREEN_XSIZE || h != SCREEN_YSIZE) {
        S123_SetSoftwareScreen(w, h);
        printf("sonic123: zoom %d: screen %dx%d (unzoomed width %d)\n", level, SCREEN_XSIZE, SCREEN_YSIZE, baseW);
    }
    zoomBaseW   = level ? baseW : 0;
    zoomApplied = level;
}

static void ZoomFrame()
{
    int want = ZoomWanted();
    if (want == zoomApplied || zoomSuspend)
        return;
    if (activeStageList == STAGELIST_REGULAR && Engine.gameMode != ENGINE_MAINGAME)
        return; // paused in a zone: the paused picture stays as it is
    if (Engine.gameMode == ENGINE_MAINGAME && activeStageList == STAGELIST_REGULAR && stageMode != STAGEMODE_NORMAL)
        return; // a live change only between normal frames of a running zone (a load picks the size itself)
    ZoomResize(want);
}

int S123_SignPostCenterX(bool leftEdge)
{
    if (stageMode == STAGEMODE_2P || strcmp(typeNames[objectEntityList[objectEntityPos].type], "SignPost"))
        return SCREEN_CENTERX;
    return leftEdge ? SCREEN_XSIZE - S123_SIGNPOST_HALFWIDTH : S123_SIGNPOST_HALFWIDTH;
}

// The camera's middle line as the 240-line view would have it. The two only differ where the taller view is held by the level's top or
// bottom: there the smaller one goes on after its target (within 32 lines while scrollTracking, see SetPlayerScreenPosition).
static int BaseCameraY()
{
    if (cameraTarget < 0 || cameraEnabled != 1)
        return cameraYPos;
    const Entity *target = &objectEntityList[cameraTarget];
    const int targetY = cameraAdjustY + (target->ypos >> 16), slack = target->scrollTracking ? 32 : 0;
    if (cameraYPos <= curYBoundary1 + SCREEN_SCROLL_UP && targetY + slack < cameraYPos)
        return std::max(targetY + slack, curYBoundary1 + SCREEN_YSIZE_BASE / 2 - 16);
    if (cameraYPos >= curYBoundary2 - SCREEN_SCROLL_DOWN && targetY - slack > cameraYPos)
        return std::min(targetY - slack, curYBoundary2 - SCREEN_YSIZE_BASE / 2 - 16);
    return cameraYPos;
}

int S123_ScriptCameraY()
{
    const Entity *ent = &objectEntityList[objectEntityPos];
    if (!zoomApplied || strcmp(typeNames[ent->type], "VerticalWrap"))
        return cameraYPos;
    // a wider view also runs the object from further away: only where the unzoomed view would
    const int fromMiddle = abs((ent->xpos >> 16) - (xScrollOffset + SCREEN_CENTERX));
    return fromMiddle < zoomBaseW / 2 + 0x80 ? BaseCameraY() : cameraYPos;
}

int S123_ScriptScreenYOffset()
{
    if (!zoomApplied || !bossType[objectEntityList[objectEntityPos].type])
        return yScrollOffset;
    const int look = cameraTarget < 0 ? 0 : objectEntityList[cameraTarget].lookPosY;
    const int y    = BaseCameraY() + look - (SCREEN_YSIZE_BASE / 2 - 16);
    return cameraShakeY + std::max(curYBoundary1, std::min(y, curYBoundary2 - SCREEN_YSIZE_BASE));
}

bool S123_ZoomApplied() { return zoomApplied != 0; }
int S123_BaseScreenWidth() { return zoomApplied ? zoomBaseW : SCREEN_XSIZE; }

// SetupViewport / SetScreenDimensions recompute the screen from the display: they run on the unzoomed size, then the
// zoom is made again from the (maybe new) unzoomed width.
static int suspendedLevel = 0;
void S123_ZoomSuspend()
{
    if (zoomSuspend)
        return;
    suspendedLevel = zoomApplied;
    if (zoomApplied) {
        int baseW        = zoomBaseW;
        zoomApplied      = 0;
        zoomBaseW        = 0;
        SCREEN_YSIZE     = SCREEN_YSIZE_BASE;
        OBJECT_BORDER_Y2 = SCREEN_YSIZE_BASE + 0x100;
        OBJECT_BORDER_Y4 = SCREEN_YSIZE_BASE + 0x80;
        SetScreenSize(baseW, (baseW + 9) & -0x8);
    }
    zoomSuspend = true;
}

void S123_ZoomResume()
{
    if (!zoomSuspend)
        return;
    zoomSuspend = false;
    if (suspendedLevel)
        ZoomResize(suspendedLevel);
}

// screen-space layout of overlay objects (by type name, cached per stage)
static signed char anchorCache[OBJECT_COUNT];
static bool anchorCacheValid = false;

static int AnchorOf(int type)
{
    if (!anchorCacheValid) {
        memset(anchorCache, -1, sizeof(anchorCache));
        anchorCacheValid = true;
    }
    if (type <= 0 || type >= OBJECT_COUNT)
        return S123_ANCHOR_NONE;
    if (anchorCache[type] < 0) {
        const char *n = typeNames[type];
        int a         = S123_ANCHOR_NONE;
        if (!strcmp(n, "TitleCard") || !strcmp(n, "ActFinish") || !strcmp(n, "DeathEvent"))
            a = S123_ANCHOR_SCALE;
        else if (!strcmp(n, "HUD"))
            a = S123_ANCHOR_HUD;
        anchorCache[type] = (signed char)a;
    }
    return anchorCache[type];
}

static inline int CurAnchor()
{
    if (!zoomApplied || objectEntityPos < 0 || objectEntityPos >= ENTITY_COUNT * 2)
        return S123_ANCHOR_NONE;
    return AnchorOf(objectEntityList[objectEntityPos].type);
}

int S123_ZoomScreenY(int y)
{
    switch (CurAnchor()) {
        default: return y;
        case S123_ANCHOR_SCALE: return y * SCREEN_YSIZE / SCREEN_YSIZE_BASE;
        case S123_ANCHOR_HUD: return y >= SCREEN_YSIZE_BASE / 2 ? y + SCREEN_YSIZE - SCREEN_YSIZE_BASE : y;
    }
}

void S123_ZoomScreenRect(int &y, int &h)
{
    switch (CurAnchor()) {
        default: return;
        case S123_ANCHOR_SCALE: {
            int y2 = (y + h) * SCREEN_YSIZE / SCREEN_YSIZE_BASE;
            y      = y * SCREEN_YSIZE / SCREEN_YSIZE_BASE;
            h      = y2 - y;
            return;
        }
        case S123_ANCHOR_HUD: y = S123_ZoomScreenY(y); return;
    }
}

// the scaled overlays lay themselves out for 240 lines
int S123_ScriptScreenYSize() { return CurAnchor() == S123_ANCHOR_SCALE ? SCREEN_YSIZE_BASE : SCREEN_YSIZE; }
int S123_ScriptScreenYCenter() { return CurAnchor() == S123_ANCHOR_SCALE ? SCREEN_YSIZE_BASE / 2 : SCREEN_CENTERY; }

void S123_ZoomTouchRect(int *r)
{
    // touches are mapped to the unzoomed screen (RetroEngine.cpp); rectangles the scripts build from screen.* follow
    if (!zoomApplied)
        return;
    for (int i = 0; i < 4; i += 2) {
        if (r[i] == SCREEN_XSIZE)
            r[i] = zoomBaseW;
        else if (r[i] == SCREEN_CENTERX)
            r[i] = zoomBaseW / 2;
        if (r[i + 1] == SCREEN_YSIZE)
            r[i + 1] = SCREEN_YSIZE_BASE;
        else if (r[i + 1] == SCREEN_CENTERY)
            r[i + 1] = SCREEN_YSIZE_BASE / 2;
    }
}

int S123_ZoomPaletteEnd(int endLine)
{
    // scripts and the engine write palette banks "to the bottom" as 240 or 256 lines
    if (SCREEN_YSIZE > SCREEN_YSIZE_BASE && (endLine == SCREEN_YSIZE_BASE || endLine == 256))
        return SCREEN_YSIZE;
    return endLine;
}

void S123_ZoomDrawBegin()
{
    if (!zoomApplied)
        return;
    // deformation tables are periodic (256); scripts fill them up to 576 entries, a zoomed screen reads further
    const int from = DEFORM_STORE + 320;
    int *tables[4] = { bgDeformationData0, bgDeformationData1, bgDeformationData2, bgDeformationData3 };
    for (int t = 0; t < 4; ++t)
        for (int i = from; i < DEFORM_COUNT; ++i) tables[t][i] = tables[t][i - DEFORM_STORE];
}

// ---------------------------------------------------------------- act end (#8)
// ACTEND_OPEN: only Start skips (Sonic 1's sign post spin while the player can still reach a giant ring); ACTEND_LOCKED:
// nothing left to play, jump skips too and the automatic mode skips
enum ActEndStates { ACTEND_NONE, ACTEND_OPEN, ACTEND_LOCKED };
static int typeActFinish = -1, typeSpecialFinish = -1, typeSignPost = -1, typeAnimalPrison = -1;
static bool typesValid = false;

static int TypeID(const char *name)
{
    for (int t = 1; t < OBJECT_COUNT; ++t)
        if (!strcmp(typeNames[t], name))
            return t;
    return -1;
}

static int ActEndState()
{
    if (Engine.gameMode != ENGINE_MAINGAME || stageMode != STAGEMODE_NORMAL)
        return ACTEND_NONE;
    if (!typesValid) {
        typeActFinish     = TypeID("ActFinish");
        typeSpecialFinish = TypeID("SpecialFinish");
        typeSignPost      = TypeID("SignPost");
        typeAnimalPrison  = TypeID("AnimalPrison");
        typesValid        = true;
    }
    bool found = false, open = false;
    for (int e = 0; e < ENTITY_COUNT; ++e) {
        Entity *ent = &objectEntityList[e];
        int t       = ent->type;
        if (!t)
            continue;
        if (t == typeActFinish || t == typeSpecialFinish)
            return ACTEND_LOCKED; // results on screen
        if (timeEnabled)
            continue; // the sign post and the capsule stop the timer
        if (t == typeSignPost) {
            int s = ent->state;
            // Sonic 1: 1 spinning (the player still has control: a giant ring can still be reached), 2-4 handing over to the
            //          results, 5 = SBZ2 transition
            // Sonic 2: 1 spinning, 2 player leaves, 6 finished (3 / 4 are the 2P versus states)
            if (Engine.gameType == GAME_SONIC1 ? (s >= 1 && s <= 4) : (s == 1 || s == 2 || s == 6)) {
                found = true;
                open |= Engine.gameType == GAME_SONIC1 && s == 1;
            }
        }
        else if (t == typeAnimalPrison && ent->state >= 1) {
            found = true;
        }
    }
    if (!found)
        return ACTEND_NONE;
    bool control = objectEntityList[0].controlMode != CONTROLMODE_NONE && objectEntityList[0].type != OBJ_TYPE_BLANKOBJECT;
    return open && control ? ACTEND_OPEN : ACTEND_LOCKED;
}

static void BeginSkip(const char *why)
{
    skipping = true;
    printf("sonic123: skipping the act end (%s), stage %d:%d\n", why, activeStageList, stageListPosition);
}

// ---------------------------------------------------------------- engine hooks
static void ApplyRequests()
{
    int v;
    if ((v = reqFFSpeed.exchange(0)) > 0 && v != ffSpeed) {
        ffSpeed = v;
        printf("sonic123: fast-forward speed %dx\n", ffSpeed);
    }
    if ((v = reqFFToggle.exchange(-2)) != -2)
        ffToggle = v < 0 ? !ffToggle : v != 0;
    if ((v = reqSkipMode.exchange(-1)) >= 0 && v != skipMode) {
        skipMode = v;
        printf("sonic123: skip act end mode %d\n", skipMode);
    }
    if ((v = reqZoom.exchange(-1)) >= 0) {
        zoomLevel = zoomCfg = v;
        printf("sonic123: zoom level %d\n", zoomLevel);
    }
    {
        // #60: the volumes the app wants (argument, then live changes). The game sets its own from the save RAM at startup, so they are
        // kept: whenever the engine's value differs it is set again
        int m = reqMusicVol.exchange(-1), f = reqSfxVol.exchange(-1);
        if (m >= 0)
            argMusicVol = m;
        if (f >= 0)
            argSfxVol = f;
        if ((argMusicVol >= 0 && argMusicVol != bgmVolume) || (argSfxVol >= 0 && argSfxVol != sfxVolume)) {
            SetGameVolumes(argMusicVol >= 0 ? argMusicVol : bgmVolume, argSfxVol >= 0 ? argSfxVol : sfxVolume);
            if (m >= 0 || f >= 0) {
                WriteSettings(); // saved at once
                printf("sonic123: music volume %d, sfx volume %d\n", bgmVolume, sfxVolume);
            }
        }
    }
    {
        // #67: Sonic 1's spin dash option lives in the save RAM (value 35, spindashEnabled); the game reads it when the player is set up and
        // in its options menu. Kept at the wanted value (the start-up of the game sets it from the file), saved when it changes.
        // test aid: S123_TEST_SPINDASH_AT=<step>:<0|1> switches the option live that many steps after the start (as the pause tile does)
        static int testStep = 0;
        static const char *testAt = getenv("S123_TEST_SPINDASH_AT");
        if (testAt && ++testStep == atoi(testAt)) {
            const char *c = strchr(testAt, ':');
            if (c) S123_SetSpindash(atoi(c + 1));
        }
        int sd = wantSpindash.load();
        // the player script reads the option through the game's global "options.spindash" (a copy of the save RAM value that the game
        // loads at the start and when its options menu changes it): a live change must set that copy too, or the act keeps its old rule
        // The game derives the rest of the original-moves rules from it when it starts up (speed caps, spike behaviour) and gives the
        // player its flags (value 33, bit 0 = spin dash) when the player is set up: a live change does the same by hand.
        if (sd >= 0 && Engine.gameType == GAME_SONIC1 && GetGlobalVariableByName("options.spindash") != sd) {
            SetGlobalVariableByName("options.spindash", sd);
            SetGlobalVariableByName("options.speedCap", sd ? 0 : 1);
            SetGlobalVariableByName("options.airSpeedCap", sd ? 0 : 1);
            SetGlobalVariableByName("options.spikeBehavior", sd ? 0 : 1);
            if (objectEntityList[0].type != 0) {
                if (sd) objectEntityList[0].values[33] |= 1;
                else objectEntityList[0].values[33] &= ~1;
            }
        }
        if (sd >= 0 && Engine.gameType == GAME_SONIC1 && saveRAM[35] != sd) {
            saveRAM[35] = sd;
            WriteSaveRAMData();
            printf("sonic123: spin dash %s\n", sd ? "on" : "off");
        }
    }
    { // test aid: S123_TEST_BOSSZOOM_AT=<frame>:<0|1>[,<frame>:<0|1>] switches "allow zoom out in boss fights" live, as the pause sheet does
        static int frame = 0;
        static const char *at = getenv("S123_TEST_BOSSZOOM_AT");
        ++frame;
        for (const char *c = at; c; c = strchr(c, ',') ? strchr(c, ',') + 1 : NULL)
            if (atoi(c) == frame && strchr(c, ':')) {
                S123_SetBossZoom(atoi(strchr(c, ':') + 1));
                printf("sonic123: test: zoom in boss fights %d\n", bossZoomAllowed.load());
            }
    }
    if (getenv("S123_DUMP_GLOBALS")) { // test aid: the global variables whose name has "pin" / "ash" (spin dash), when they change
        static int last[GLOBALVAR_COUNT]; static bool lastInit = false; if (!lastInit) { lastInit = true; for (int i = 0; i < GLOBALVAR_COUNT; ++i) last[i] = -99999; }
        for (int i = 0; i < globalVariablesCount; ++i) {
            const char *nm = globalVariableNames[i];
            if ((strstr(nm, "pin") || strstr(nm, "ash") || strstr(nm, "Pin")) && globalVariables[i] != last[i]) {
                last[i] = globalVariables[i];
                printf("sonic123: global %s = %d\n", nm, globalVariables[i]);
            }
        }
    }
    if (getenv("S123_DUMP_PLAYER")) { // test aid: player 1's script values and all globals once, 400 steps in
        static int dn = 0;
        if (++dn == 400) {
            for (int i = 0; i < 48; ++i) printf("sonic123: pv %d = %d\n", i, objectEntityList[0].values[i]);
            for (int i = 0; i < 64; ++i) printf("sonic123: sr %d = %d\n", i, saveRAM[i]);
            for (int i = 0; i < globalVariablesCount; ++i) printf("sonic123: gv %s = %d\n", globalVariableNames[i], globalVariables[i]);
            printf("sonic123: pstate %d type %d\n", objectEntityList[0].state, objectEntityList[0].type);
        }
    }
    if (getenv("S123_TRACE_BOUNDS")) { // test aid: player 1, the camera and the level's x bounds every 10 steps (act ends)
        static int n = 0;
        if (++n % 10 == 0)
            printf("sonic123: bounds n %d stage %d x %d y %d xvel %d state %d ctrl %d scroll %d screen %d cur %d %d new %d %d mode %d\n", n, stageListPosition,
                   objectEntityList[0].xpos >> 16, objectEntityList[0].ypos >> 16, objectEntityList[0].xvel, objectEntityList[0].state,
                   objectEntityList[0].controlMode, xScrollOffset, SCREEN_XSIZE, curXBoundary1, curXBoundary2, newXBoundary1, newXBoundary2, stageMode);
    }
    if (getenv("S123_TRACE_STATE")) { // test aid: emeralds, the spin dash option and player 1's position / speed every 6 steps
        static int n = 0, lastEm = -1, lastSd = -1;
        static const int every = atoi(getenv("S123_TRACE_STATE")) >= 2 ? 1 : 6; // 2: every step (input traces)
        if (++n % every == 0 || GetGlobalVariableByName("specialStage.emeralds") != lastEm || saveRAM[35] != lastSd) {
            lastEm = GetGlobalVariableByName("specialStage.emeralds");
            lastSd = saveRAM[35];
            printf("sonic123: state emeralds %d spindash %d x %d xvel %d y %d yvel %d anim %d down %d jump %d\n", lastEm, lastSd, objectEntityList[0].xpos >> 16, objectEntityList[0].xvel, objectEntityList[0].ypos >> 16, objectEntityList[0].yvel, objectEntityList[0].animation, objectEntityList[0].down, objectEntityList[0].jumpPress);
        }
    }
    if ((v = reqZoomCycle.exchange(0)) != 0) {
        zoomLevel = zoomCfg = ((zoomLevel + v) % S123_ZOOM_COUNT + S123_ZOOM_COUNT) % S123_ZOOM_COUNT;
        printf("sonic123: zoom level %d\n", zoomLevel);
    }
}

#if RETRO_USING_SDL2
// key / gamepad button presses for the toggles; SDL may call this on another thread (Android: the UI thread)
static int S123_EventWatch(void *, SDL_Event *e)
{
    if (e->type == SDL_KEYDOWN && !e->key.repeat) {
        int sc = e->key.keysym.scancode;
        if (keyFFToggle > 0 && sc == keyFFToggle)
            S123_SetFastForwardToggle(-1);
        else if (keyZoom > 0 && sc == keyZoom)
            S123_CycleZoom((e->key.keysym.mod & KMOD_SHIFT) ? -1 : 1);
        else
            S123_SidekickKey(sc); // #12
    }
    else if (e->type == SDL_CONTROLLERBUTTONDOWN) {
        int b = e->cbutton.button;
        if (padFFToggle >= 0 && b == padFFToggle)
            S123_SetFastForwardToggle(-1);
        else if (padZoom >= 0 && b == padZoom)
            S123_CycleZoom(1);
        else if (padMap >= 0 && b == padMap)
            S123_RequestMap(); // #10
        else
            S123_SidekickPad(b); // #12
    }
    return 1;
}
#endif

int S123_FrameBegin()
{
    if (!started) {
        started = true;
#if RETRO_USING_SDL2
        SDL_AddEventWatch(S123_EventWatch, NULL);
#endif
        if (argFFSpeed)
            ffSpeed = argFFSpeed;
        if (argSkip >= 0)
            skipMode = argSkip;
        if (argZoom >= 0)
            zoomCfg = argZoom;
        if (argFFToggle >= 0)
            ffToggle = argFFToggle;
        zoomLevel = zoomCfg;
        printf("sonic123: fast-forward %dx, skip act end %d, zoom %d\n", ffSpeed, skipMode, zoomLevel);
    }
    ApplyRequests();

    // the toggles come from SDL events (S123_EventWatch): a tap shorter than a frame still counts
    bool held = KeyHeld(keyFF) || PadHeld(padFF) || reqFFHeld.load();

    ZoomFrame();

    bool inGame = Engine.gameMode == ENGINE_MAINGAME && !Engine.masterPaused && !(Engine.focusState & 1);
    if (skipping && (!inGame || ActEndState() == ACTEND_NONE)) {
        skipping = false;
        printf("sonic123: act end skip over\n");
    }
    bool ff = inGame && (held || ffToggle);
    if (ff != ffActive)
        printf("sonic123: fast-forward %s\n", ff ? "on" : "off");
    ffActive = ff;

    frameSteps = skipping ? 32 : ffActive ? ffSpeed : 1;
    if (frameSteps > 1)
        memset(sfxPlayed, 0, sizeof(sfxPlayed));
    lastStep = true;
    ++shownCount;
    PublishState();
#ifdef __EMSCRIPTEN__
    WebNotify();
#endif
    return frameSteps;
}

// s123walk= (test aid)
static void WalkStep()
{
    static int pos = 0, phase = 0, tick = 0, lastHit = -1; // phase: 0 waits for the timer, 1 there, 2 back, 3 fight, 4 done
    if (!walkType[0] || phase == 4 || Engine.gameMode != ENGINE_MAINGAME || stageMode != STAGEMODE_NORMAL)
        return;
    int t = TypeID(walkType), slot = -1;
    for (int e = 0; e < ENTITY_COUNT && t > 0 && slot < 0; ++e)
        if (objectEntityList[e].type == t)
            slot = e;
    static int ax = 0, ay = 0, fromY = 0, start = 0;
    static bool respawned = false;
    Entity *p = &objectEntityList[0];
    if (walkPost) {
        static int post = -1, wait = 0;
        if (!timeEnabled || slot < 0)
            return;
        for (int e = 0; e < ENTITY_COUNT && post < 0; ++e) {
            const char *name = typeNames[objectEntityList[e].type];
            if ((!strcmp(name, "LampPost") || !strcmp(name, "StarPost")) && objectEntityList[e].xpos < objectEntityList[slot].xpos
                && (ax == 0 || objectEntityList[e].xpos > ax)) {
                ax = objectEntityList[e].xpos;
                ay = objectEntityList[e].ypos;
            }
        }
        post = 1;
        if (!ax || ++wait > 60) { // the way to the checkpoint is over (or there is none): die there
            if (ax)
                p->ypos = (curYBoundary2 + 200) << 16;
            else
                printf("sonic123: walk: no checkpoint before %s\n", walkType);
            respawned = ax != 0;
            walkPost  = false;
            tick      = 0;
            return;
        }
        if (wait == 1) {
            cameraXPos    = ax >> 16;
            cameraYPos    = ay >> 16;
            curXBoundary1 = newXBoundary1 = 0;
            curXBoundary2 = newXBoundary2 = stageLayouts[0].xsize << 7;
            curYBoundary1 = newYBoundary1 = 0;
            curYBoundary2 = newYBoundary2 = stageLayouts[0].ysize << 7;
            printf("sonic123: walk: checkpoint at (%d, %d)\n", ax >> 16, ay >> 16);
        }
        p->xpos = ax + ((wait - 30) << 16);
        p->ypos = ay;
        p->xvel = p->yvel = p->speed = 0;
        return;
    }
    if (respawned && !phase && stageStep > 200)
        return; // still dying; the walk starts early in the reloaded stage
    if (!phase) {
        if (!timeEnabled || ++tick < 10 || slot < 0)
            return;
        ax    = objectEntityList[slot].xpos >> 16;
        ay    = (objectEntityList[slot].ypos >> 16) + walkDY;
        phase = 1;
        pos   = respawned ? (p->xpos >> 16) - ax : walkFrom;
        start = pos;
        fromY = respawned ? p->ypos >> 16 : ay;
        printf("sonic123: walk: starts %d from %s (%d, %d)\n", pos, walkType, ax, ay);
    }
    if (phase == 1 && pos == start && !respawned) { // the camera and its bounds jump there too
        cameraXPos    = ax + pos;
        cameraYPos    = ay;
        curXBoundary1 = newXBoundary1 = 0;
        curXBoundary2 = newXBoundary2 = stageLayouts[0].xsize << 7;
        curYBoundary1 = newYBoundary1 = 0;
        curYBoundary2 = newYBoundary2 = stageLayouts[0].ysize << 7;
    }
    if (phase <= 2) {
        int to  = phase == 1 ? walkTo : walkFrom;
        int dif = to - pos;
        pos += abs(dif) <= walkSpeed ? dif : dif > 0 ? walkSpeed : -walkSpeed;
        p->xpos = (ax + pos) << 16;
        p->ypos = (start == walkTo ? ay : ay + (int)((long long)(fromY - ay) * (pos - walkTo) / (start - walkTo))) << 16;
        p->xvel = p->yvel = p->speed = 0;
        if (pos == to) {
            tick  = 0;
            phase = phase == 2 ? 4 : walkThen == 1 ? 2 : walkThen == 2 ? 3 : 4;
            printf("sonic123: walk: at %d from %s, step %lld, scroll %d %d\n", pos, walkType, stageStep, xScrollOffset, yScrollOffset);
        }
        return;
    }
    if (phase == 5) { // the timer stopped before the object ran (Scrap Brain 2: the results come first): walk on
        inputDevice[INPUT_RIGHT].hold = true;
        return;
    }
    // fight
    if (!timeEnabled) {
        printf("sonic123: walk: fight over, player (%d, %d), screen %dx%d, step %lld\n", p->xpos >> 16, p->ypos >> 16, SCREEN_XSIZE, SCREEN_YSIZE,
               stageStep);
        phase = TypeID("AnimalPrison") > 0 && walkThen == 2 && lastHit < 0 ? 5 : 4;
        return;
    }
    static int since = 0, count = 0; // steps since the boss' state changed, state changes
    p->values[0] = 50;               // rings
    int c = tick++ % 48;
    if (slot >= 0 && objectEntityList[slot].state != lastHit) {
        lastHit = objectEntityList[slot].state;
        since   = 0;
        ++count;
        printf("sonic123: walk: %s state %d, step %lld\n", walkType, lastHit, stageStep);
    }
    static int score = -1;
    static bool beaten = false;
    if (score < 0)
        score = GetGlobalVariableByName("player.score");
    beaten |= GetGlobalVariableByName("player.score") >= score + 1000; // what a beaten boss gives
    if (slot < 0 || beaten || (++since > 500 && count > 2)) { // gone or beaten
        // on foot to the capsule, with nothing but the d-pad and the jump button: right until it is there, a jump when held up or beside it
        static int capsule = -1, lastX = 0, stuck = 0;
        static bool there  = false;
        if (capsule < 0) {
            for (int e = 0, prison = TypeID("AnimalPrison"); e < ENTITY_COUNT && prison > 0; ++e)
                if (objectEntityList[e].type == prison && (capsule < 0 || objectEntityList[e].propertyValue == 0))
                    capsule = e;
            printf("sonic123: walk: %s beaten, player (%d, %d), capsule (%d, %d), step %lld\n", walkType, p->xpos >> 16, p->ypos >> 16,
                   capsule < 0 ? 0 : objectEntityList[capsule].xpos >> 16, capsule < 0 ? 0 : objectEntityList[capsule].ypos >> 16, stageStep);
            if (capsule < 0)
                capsule = 0;
        }
        if ((p->ypos >> 16) > ay + walkFall && capsule > 0 && p->yvel > 0 && (p->xpos >> 16) < (objectEntityList[capsule].xpos >> 16) - 200) { // beaten over a pit
            p->xpos = ax << 16;
            p->ypos = (ay - 100) << 16;
            p->yvel = 0;
            printf("sonic123: walk: back up at (%d, %d)\n", ax, ay - 100);
        }
        int dx = capsule > 0 ? (objectEntityList[capsule].xpos - p->xpos) >> 16 : 1000;
        stuck  = (p->xpos >> 16) == lastX ? stuck + 1 : 0;
        lastX  = p->xpos >> 16;
        if (abs(dx) < 96 && !there) {
            there = true;
            printf("sonic123: walk: at the capsule on foot, player (%d, %d), screen %dx%d, step %lld\n", p->xpos >> 16, p->ypos >> 16, SCREEN_XSIZE,
                   SCREEN_YSIZE, stageStep);
        }
        if (abs(dx) > 4)
            inputDevice[dx > 0 ? INPUT_RIGHT : INPUT_LEFT].hold = true;
        if (stuck > 8 || (abs(dx) < 80 && tick % 60 < 25)) {
            inputDevice[INPUT_BUTTONA].press = tick % 60 == 0 || stuck == 9;
            inputDevice[INPUT_BUTTONA].hold  = true;
        }
        return;
    }
    else if (count == 1) { // the fight has not begun: walk on
        inputDevice[INPUT_RIGHT].hold = true;
        return;
    }
    // jump, then fall onto the target from above, every 48 steps
    if (c < 4)
        inputDevice[INPUT_BUTTONA].press = !c, inputDevice[INPUT_BUTTONA].hold = true;
    int top = objectEntityList[slot].ypos >> 16; // not into the lava / pit a boss hides in
    if (top > ay + 32)
        top = ay + 32;
    if (c == 6 || (p->ypos >> 16) > top + 64) {
        p->xpos = objectEntityList[slot].xpos;
        p->ypos = (top - 72) << 16;
        p->xvel = p->speed = 0;
        p->yvel = 4 << 16;
    }
    if (p->yvel)
        p->animation = 10; // the jump of both games' player: over a pit there is no ground to jump from
}

void S123_StepBegin(int s, int n)
{
    ++stepCount;
    S123_SidekickStep(); // #12: the swap happens between two engine steps
    lastStep = s >= n - 1;
    // a stage load or leaving the game ends the extra steps: this step is shown
    if (n > 1 && (Engine.gameMode != ENGINE_MAINGAME || stageMode != STAGEMODE_NORMAL))
        lastStep = true;

    // (waits for the timer to run in a zone, i.e. until the title card is over, then pins the player for 8 steps)
    if (warpCountdown > 0 && Engine.gameMode == ENGINE_MAINGAME && stageMode == STAGEMODE_NORMAL
        && (warpCountdown < 30 || timeEnabled || activeStageList != STAGELIST_REGULAR) && --warpCountdown <= 8) {
        int t = TypeID(warpType);
        if (warpType[0] == '@') { // absolute position (#12)
            t       = -1;
            int slot  = warpDY == 1 ? 1 : 0;
            Entity *w = &objectEntityList[slot];
            int x = atoi(warpType + 1), y = warpDX;
            if (y < 0)
                y += stageLayouts[0].ysize << 7;
            w->xpos = x << 16;
            w->ypos = y << 16;
            w->xvel = w->yvel = w->speed = 0;
            if (!slot) {
                cameraXPos = x;
                cameraYPos = y;
            }
            if (!warpCountdown)
                printf("sonic123: warp: slot %d to (%d, %d)\n", slot, x, y);
        }
        for (int e = 0; t > 0 && e < ENTITY_COUNT; ++e) {
            if (objectEntityList[e].type == t) {
                objectEntityList[0].xpos = objectEntityList[e].xpos + (warpDX << 16);
                objectEntityList[0].ypos = objectEntityList[e].ypos + (warpDY << 16);
                objectEntityList[0].xvel = objectEntityList[0].yvel = objectEntityList[0].speed = 0;
                // the camera and its bounds jump there too (falling below the old bottom bound would kill the player)
                cameraXPos    = objectEntityList[0].xpos >> 16;
                cameraYPos    = objectEntityList[0].ypos >> 16;
                // (the stage moves its bounds with objects along the way: open them to the whole stage)
                curXBoundary1 = newXBoundary1 = 0;
                curXBoundary2 = newXBoundary2 = stageLayouts[0].xsize << 7;
                curYBoundary1 = newYBoundary1 = 0;
                curYBoundary2 = newYBoundary2 = stageLayouts[0].ysize << 7;
                if (!warpCountdown)
                    printf("sonic123: warp: player to %s (%d, %d)\n", warpType, objectEntityList[0].xpos >> 16, objectEntityList[0].ypos >> 16);
                break;
            }
        }
        if (t <= 0 && warpType[0] != '@' && !warpCountdown)
            printf("sonic123: warp: no object type %s\n", warpType);
        if (!warpCountdown)
            warpType[0] = 0; // once
    }

    WalkStep();

    // #116: before the objects of this step run (the extra steps of fast-forward too), and the view changes at once
    if (Engine.gameMode == ENGINE_MAINGAME && stageMode == STAGEMODE_NORMAL)
        ++stageStep;
    CheckBossAnchors();
    if (BossZoomHeld())
        ZoomFrame();

    if (skipMode == S123_SKIP_OFF || skipping) {
        skippable = false;
        return;
    }
    int st    = ActEndState();
    skippable = st != ACTEND_NONE;
    if (st == ACTEND_NONE) {
        reqSkip.store(0);
        return;
    }
    bool start = inputDevice[INPUT_START].press || reqSkip.exchange(0);
    bool jump  = inputDevice[INPUT_BUTTONA].press || inputDevice[INPUT_BUTTONB].press || inputDevice[INPUT_BUTTONC].press;
    if (start)
        inputDevice[INPUT_START].press = false; // Start skips here, it does not pause
    if (skipMode == S123_SKIP_AUTO && st == ACTEND_LOCKED)
        BeginSkip("automatic");
    else if (start)
        BeginSkip("start");
    else if (jump && st == ACTEND_LOCKED)
        BeginSkip("jump");
}

bool S123_StepIsLast() { return lastStep; }

bool S123_SfxAllowed(int sfx)
{
    if (frameSteps <= 1 || sfx < 0 || sfx >= SFX_COUNT)
        return true;
    if (sfxPlayed[sfx])
        return false;
    sfxPlayed[sfx] = 1;
    return true;
}

void S123_StageLoad()
{
    S123_SidekickStageLoad(); // #12
    if (bossLatch)
        printf("sonic123: boss latch off (stage load)\n");
    bossLatch        = false; // #116: the only place that clears it
    bossAnchorCount  = 0;
    typesValid       = false;
    anchorCacheValid = false;
    if (skipping) {
        skipping = false;
        printf("sonic123: act end skip over (stage load)\n");
    }
    if (zoomSuspend)
        return;
    int want = ZoomWanted();
    if (want != zoomApplied)
        ZoomResize(want);
}

// LoadStageFiles, between the act layout and the objects' start-up scripts. Those place arena parts by the screen's width (Star Light
// 3's boss moves by half of what a zoom adds), so a stage with a boss runs them at the default view while the hold applies; the preferred
// zoom is back in S123_StageStarted unless the stage starts at its boss.
void S123_LayoutLoaded()
{
    FindBossAnchors();
    if (bossAnchorCount && !bossZoomAllowed.load() && zoomApplied && !zoomSuspend)
        ZoomResize(0);
}

void S123_StageStarted()
{
    S123_MapStageStarted(); // #10
    DumpEntities("load");
    for (int i = 0; i < bossAnchorCount; ++i) { // #116: the start-up scripts may have moved them
        BossAnchor &a = bossAnchors[i];
        Entity *ent   = &objectEntityList[a.slot];
        a.x           = ent->xpos >> 16;
        a.y           = ent->ypos >> 16;
        a.priority    = ent->priority;
        printf("sonic123: boss anchor %s slot %d (%d, %d) priority %d\n", typeNames[a.type], a.slot, a.x, a.y, a.priority);
    }
    CheckBossAnchors(); // a stage that starts at a boss is at the default view before its first step
    ZoomFrame();
    if (warpType[0] && activeStageList != STAGELIST_PRESENTATION) {
        warpCountdown = 30;
    }
}

// ---------------------------------------------------------------- web (exported to the page as Module._s123_*)
#ifdef __EMSCRIPTEN__
extern "C" {
EMSCRIPTEN_KEEPALIVE void s123_set_ff_held(int held) { S123_SetFastForwardHeld(held != 0); }
EMSCRIPTEN_KEEPALIVE void s123_set_ff_toggle(int on) { S123_SetFastForwardToggle(on); }
EMSCRIPTEN_KEEPALIVE void s123_set_ff_speed(int speed) { S123_SetFastForwardSpeed(speed); }
EMSCRIPTEN_KEEPALIVE void s123_set_skip_mode(int mode) { S123_SetSkipMode(mode); }
EMSCRIPTEN_KEEPALIVE void s123_request_skip() { S123_RequestSkip(); }
EMSCRIPTEN_KEEPALIVE void s123_set_zoom(int level) { S123_SetZoom(level); }
EMSCRIPTEN_KEEPALIVE void s123_cycle_zoom(int dir) { S123_CycleZoom(dir); }
EMSCRIPTEN_KEEPALIVE void s123_set_boss_zoom(int allow) { S123_SetBossZoom(allow); }
EMSCRIPTEN_KEEPALIVE int s123_boss_zoom() { return bossZoomAllowed.load(); }
EMSCRIPTEN_KEEPALIVE void s123_set_music_volume(int percent) { S123_SetMusicVolume(percent); }
EMSCRIPTEN_KEEPALIVE void s123_set_sfx_volume(int percent) { S123_SetSfxVolume(percent); }
EMSCRIPTEN_KEEPALIVE int s123_music_volume() { return bgmVolume; }
EMSCRIPTEN_KEEPALIVE int s123_sfx_volume() { return sfxVolume; }
EMSCRIPTEN_KEEPALIVE int s123_emeralds() { return S123_GetEmeralds(); }
EMSCRIPTEN_KEEPALIVE void s123_set_spindash(int on) { S123_SetSpindash(on); }
EMSCRIPTEN_KEEPALIVE void s123_set_jump_volume(int percent) { S123_SetJumpVolume(percent); }
EMSCRIPTEN_KEEPALIVE int s123_jump_volume() { return S123_JumpVolume(); }
EMSCRIPTEN_KEEPALIVE int s123_state() { return S123_GetState(); }
// test probe: 0 engine steps, 1 shown frames, 2 score, 3 lives, 4 stage list, 5 stage position, 6 skipping, 7 zoom applied,
// 8 screen width, 9 screen height, 10 continues, 11 stage mode, 12 player x, 13 player y, 14 active objects, 15 game mode,
// 16 active objects outside the unzoomed activation range, 17 objects (active or not) in the band between the unzoomed and
// the current activation range, 18 / 19 the activation borders OBJECT_BORDER_X2 / Y2, 20.. the sidekick switch
// (S123_SidekickInfo(n - 20))
EMSCRIPTEN_KEEPALIVE int s123_info(int what)
{
    switch (what) {
        case 0: return (int)stepCount;
        case 1: return (int)shownCount;
        case 2: return GetGlobalVariableByName("player.score");
        case 3: return GetGlobalVariableByName("player.lives");
        case 4: return activeStageList;
        case 5: return stageListPosition;
        case 6: return skipping;
        case 7: return zoomApplied;
        case 8: return SCREEN_XSIZE;
        case 9: return SCREEN_YSIZE;
        case 10: return GetGlobalVariableByName("player.continues");
        case 11: return stageMode;
        case 12: return objectEntityList[0].xpos >> 16;
        case 13: return objectEntityList[0].ypos >> 16;
        case 14: {
            int n = 0;
            for (int e = 0; e < ENTITY_COUNT; ++e) n += objectEntityList[e].type && processObjectFlag[e];
            return n;
        }
        case 15: return Engine.gameMode;
        case 16:   // active objects beyond the unzoomed screen's activation range (only a zoomed screen has them)
        case 17: { // all objects there that the current (zoomed) range covers: 16 should equal 17 (#25: GHZ 1's start has none)
            int baseW = S123_BaseScreenWidth(), cx = xScrollOffset + SCREEN_XSIZE / 2, cy = yScrollOffset + SCREEN_YSIZE / 2, n = 0;
            for (int e = 0; e < ENTITY_COUNT; ++e) {
                Entity *ent = &objectEntityList[e];
                bool bounded = ent->priority == PRIORITY_BOUNDS || ent->priority == PRIORITY_XBOUNDS
                               || ent->priority == PRIORITY_XBOUNDS_DESTROY || ent->priority == PRIORITY_BOUNDS_SMALL;
                if (!ent->type || !bounded || (what == 16 && !processObjectFlag[e]))
                    continue;
                int x = ent->xpos >> 16, y = ent->ypos >> 16, dx = abs(x - cx), dy = abs(y - cy);
                if (what == 17) { // inside the current range of its kind
                    bool small = ent->priority == PRIORITY_BOUNDS_SMALL, xonly = ent->priority != PRIORITY_BOUNDS && !small;
                    int x1 = small ? OBJECT_BORDER_X3 : OBJECT_BORDER_X1, x2 = small ? OBJECT_BORDER_X4 : OBJECT_BORDER_X2;
                    int y1 = small ? OBJECT_BORDER_Y3 : OBJECT_BORDER_Y1, y2 = small ? OBJECT_BORDER_Y4 : OBJECT_BORDER_Y2;
                    if (!(x > xScrollOffset - x1 && x < xScrollOffset + x2 && (xonly || (y > yScrollOffset - y1 && y < yScrollOffset + y2))))
                        continue;
                }
                n += dx > baseW / 2 + 0x80 || dy > SCREEN_YSIZE_BASE / 2 + 0x100;
            }
            return n;
        }
        case 18: return OBJECT_BORDER_X2;
        case 19: return OBJECT_BORDER_Y2;
        default: return what >= 20 ? S123_SidekickInfo(what - 20) : 0;
    }
}
}
#endif

// ---------------------------------------------------------------- Android (dev.awkto.sonic123.RsdkActivity natives)
#if RETRO_PLATFORM == RETRO_ANDROID
extern "C" {
JNIEXPORT void JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeSetFastForwardHeld(JNIEnv *, jclass, jboolean held) { S123_SetFastForwardHeld(held); }
JNIEXPORT void JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeSetFastForwardToggle(JNIEnv *, jclass, jint on) { S123_SetFastForwardToggle(on); }
JNIEXPORT void JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeSetFastForwardSpeed(JNIEnv *, jclass, jint speed) { S123_SetFastForwardSpeed(speed); }
JNIEXPORT void JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeSetSkipMode(JNIEnv *, jclass, jint mode) { S123_SetSkipMode(mode); }
JNIEXPORT void JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeRequestSkip(JNIEnv *, jclass) { S123_RequestSkip(); }
JNIEXPORT void JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeSetZoom(JNIEnv *, jclass, jint level) { S123_SetZoom(level); }
JNIEXPORT void JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeSetBossZoom(JNIEnv *, jclass, jint allow) { S123_SetBossZoom(allow); }
JNIEXPORT void JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeCycleZoom(JNIEnv *, jclass, jint dir) { S123_CycleZoom(dir); }
JNIEXPORT void JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeSetMusicVolume(JNIEnv *, jclass, jint percent) { S123_SetMusicVolume(percent); }
JNIEXPORT void JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeSetSfxVolume(JNIEnv *, jclass, jint percent) { S123_SetSfxVolume(percent); }
JNIEXPORT jint JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeGetEmeralds(JNIEnv *, jclass) { return S123_GetEmeralds(); }
JNIEXPORT void JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeSetSpindash(JNIEnv *, jclass, jboolean on) { S123_SetSpindash(on); }
JNIEXPORT void JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeSetJumpVolume(JNIEnv *, jclass, jint percent) { S123_SetJumpVolume(percent); }
JNIEXPORT jint JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeGetState(JNIEnv *, jclass) { return S123_GetState(); }
}
#endif

#endif

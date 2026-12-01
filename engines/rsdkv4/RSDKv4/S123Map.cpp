// sonic123: level map (#10), the engine side of the in-game map overlay (web page and Android app) and of the standalone map
// page (web/map.html). A port of the Sonic CD app's map (RSDKv3) to RSDKv4; Sonic 1 and Sonic 2 have one layout per act, so the
// time-period parts are gone. Everything is drawn on the player's device from their own Data.rsdk, at runtime:
//  - tiles: the foreground in 128x128 chunks of 16x16 tiles read straight from the layout, chunk table, tileset and palette,
//    with box-filtered mip levels for zoomed-out views
//  - objects: each one drawn alone by its own draw script into an offscreen screen (twice, on black and on white, so the alpha
//    can be recovered), cropped and deduplicated by pixel hash ("stamps")
//  - backdrop: the engine's own parallax / background layer code for one still view
//  - the player (and a sidekick) as the game draws them
// The map only reads the game: the game loop is parked while it is open, every engine variable a draw script or the background
// code can touch is saved before and restored after, script opcodes with effects outside that state do nothing, sounds are not
// played and the scripts get private random numbers while the map draws (the s123maptest= self test checks a state hash).
// Engine code stays under the decompilation's licence; this file is part of the sonic123 changes (marked "sonic123").
// The C API is exported to JavaScript on the web (Module._s123_map_*) and through JNI on Android (dev.awkto.sonic123.MapNative).

#include "RetroEngine.hpp"

#if RETRO_PLATFORM == RETRO_ANDROID
#include <android/log.h>
#include <jni.h>
#define printf(...) __android_log_print(ANDROID_LOG_INFO, "sonic123", __VA_ARGS__) // logcat
#else
#define printf(...) (printf(__VA_ARGS__), fflush(stdout))
#endif

#if !RETRO_USE_ORIGINAL_CODE

#include <string>
#include <vector>
#include <unordered_map>
#include <atomic>

#ifdef __EMSCRIPTEN__
#include <emscripten.h>
#define S123MAP_API extern "C" EMSCRIPTEN_KEEPALIVE
#else
#define S123MAP_API extern "C"
#endif

typedef unsigned int uint32;

bool s123MapCapturing           = false;
static volatile bool mapPaused  = false; // requested by the platform
static volatile bool mapAck     = false; // the loop is parked (safe to read the game from another thread)
static bool mapParked           = false;
static bool mapSoundPaused      = false;
static unsigned mapRandState    = 1;
static int mapLoading           = 0, mapLoadFrames = 0;
static int mapTestFrames        = -1, mapTestCountdown = -1; // s123maptest=
static bool mapTestExit         = false;

static std::atomic<int> reqMap(0);  // a gamepad button asked for the map (web: the page opens it)

static inline double MapNowMs() { return SDL_GetPerformanceCounter() * 1000.0 / SDL_GetPerformanceFrequency(); }

int S123_MapRand()
{
    mapRandState = mapRandState * 1103515245u + 12345u;
    return (mapRandState >> 16) & 0x7FFF;
}

static void MapSelfTest();
extern "C" int s123_map_in_stage();

static void Park()
{
    if (!mapParked) {
        mapParked      = true;
        mapSoundPaused = PauseSound();
    }
    mapAck = true;
}

static void Unpark()
{
    if (!mapParked)
        return;
    mapParked = false;
    mapAck    = false;
    if (mapSoundPaused)
        ResumeSound();
    mapSoundPaused = false;
}

// RetroEngine::Run, start of a frame. Parked: nothing runs or draws while the map reads the game.
void S123_RequestMap() { reqMap.store(1); }

bool S123_MapFrame()
{
#ifdef __EMSCRIPTEN__
    if (reqMap.exchange(0) && !mapPaused && s123_map_in_stage()) // the page parks the loop at once (s123_map_pause)
        EM_ASM({ if (Module.s123OpenMap) Module.s123OpenMap(); });
#else
    reqMap.store(0);
#endif
    if (mapPaused) {
        Park();
#ifndef __EMSCRIPTEN__
        SDL_Delay(16);
#endif
        return true;
    }
    Unpark();
    if (mapLoading)
        ++mapLoadFrames;
    if (mapTestCountdown > 0 && Engine.gameMode == ENGINE_MAINGAME && stageMode == STAGEMODE_NORMAL && --mapTestCountdown == 0) {
        MapSelfTest();
        if (mapTestExit)
            exit(0);
    }
    return false;
}

// s123maptest=<frames>[:exit]: <frames> normal stage frames after each stage start, run the map self test (open, capture every
// object, render the foreground at every mip level, backdrop, close) and print timings and the engine state hash before / after
bool S123_MapParseArgument(const char *a)
{
    if (strncmp(a, "s123maptest=", 12))
        return false;
    mapTestFrames = atoi(a + 12);
    mapTestExit   = strstr(a, ":exit") != NULL;
    return true;
}

void S123_MapStageStarted()
{
    if (mapTestFrames > 0 && activeStageList == STAGELIST_REGULAR)
        mapTestCountdown = mapTestFrames;
}

// ---------------------------------------------------------------------------------------------------------------- helpers

static std::string mapJson;

static void JStr(std::string &s, const char *v)
{
    s += '"';
    for (const char *c = v; *c; ++c) {
        if (*c == '"' || *c == '\\')
            s += '\\';
        if ((byte)*c >= 0x20)
            s += *c;
    }
    s += '"';
}
static void JInt(std::string &s, long long v) { s += std::to_string(v); }

static inline uint32 Rgba565(ushort c)
{
    uint32 r = ((c >> 11) & 0x1F) << 3, g = ((c >> 5) & 0x3F) << 2, b = (c & 0x1F) << 3;
    r |= r >> 5;
    g |= g >> 6;
    b |= b >> 5;
    return 0xFF000000u | (b << 16) | (g << 8) | r; // little-endian RGBA bytes
}

static int TypeIdOf(const char *name)
{
    for (int t = 1; t < OBJECT_COUNT; ++t)
        if (!strcmp(typeNames[t], name))
            return t;
    return -1;
}

// "GREEN HILL ZONE 1" / "2" (the next acts only carry their number) -> zone name and act number of a regular stage
static void StageTitle(int pos, std::string &zone, int &act)
{
    act    = 0;
    zone   = "";
    int p  = pos;
    auto numeric = [](const char *n) {
        for (; *n == ' '; ++n) {}
        if (!*n)
            return false;
        for (; *n; ++n)
            if ((*n < '0' || *n > '9') && *n != ' ')
                return false;
        return true;
    };
    while (p > 0 && numeric(stageList[STAGELIST_REGULAR][p].name)) --p;
    std::string n = stageList[STAGELIST_REGULAR][p].name;
    while (!n.empty() && n.back() == ' ') n.pop_back();
    size_t sp = n.find_last_of(' ');
    if (sp != std::string::npos && numeric(n.c_str() + sp + 1)) {
        act = atoi(n.c_str() + sp + 1);
        n   = n.substr(0, sp);
    }
    zone = n;
    if (p != pos)
        act = atoi(stageList[STAGELIST_REGULAR][pos].name);
}

// ---------------------------------------------------------------------------------------------------------------- the act

struct MapScene {
    bool on = false;
    std::vector<uint32> tileAvg;  // per tile: r | g << 8 | b << 16 | coverage (0..255) << 24
    std::vector<uint32> blockAvg; // per tile, 4x4 blocks of 4x4 px (same format), unflipped
    std::vector<int> objs;        // entity slots on the map
    std::vector<int> objStamp;    // per objs[i]: stamp id, -1 = draws nothing, -2 = not captured yet
};
static MapScene ms;

struct MapStamp {
    int ox, oy, w, h;
    std::vector<uint32> px;
};
static std::vector<MapStamp> stamps;
static std::unordered_map<unsigned long long, int> stampIndex;
static size_t stampsReported = 0;
static MapStamp playerStamp[2];
static bool playerStampOk[2] = { false, false };

static void FreeScene()
{
    ms.tileAvg.clear();
    ms.tileAvg.shrink_to_fit();
    ms.blockAvg.clear();
    ms.blockAvg.shrink_to_fit();
    ms.objs.clear();
    ms.objStamp.clear();
    ms.on = false;
    stamps.clear();
    stamps.shrink_to_fit();
    stampIndex.clear();
    stampsReported = 0;
}

static void BuildTileAvg()
{
    const ushort *pal = fullPalette[0];
    ms.tileAvg.assign(TILE_COUNT, 0);
    ms.blockAvg.assign(TILE_COUNT * 16, 0);
    for (int t = 0; t < TILE_COUNT; ++t) {
        const byte *p = tilesetGFXData + (t << 8);
        uint32 r = 0, g = 0, b = 0, n = 0;
        for (int i = 0; i < TILE_DATASIZE; ++i) {
            if (!p[i])
                continue;
            uint32 c = Rgba565(pal[p[i]]);
            r += c & 0xFF, g += (c >> 8) & 0xFF, b += (c >> 16) & 0xFF, ++n;
        }
        if (!n)
            continue;
        ms.tileAvg[t] = (r / n) | ((g / n) << 8) | ((b / n) << 16) | ((n * 255 / TILE_DATASIZE) << 24);
        for (int k = 0; k < 16; ++k) {
            uint32 br = 0, bg = 0, bb = 0, bn = 0;
            for (int y = 0; y < 4; ++y)
                for (int x = 0; x < 4; ++x) {
                    byte i = p[((k >> 2) * 4 + y) * 16 + (k & 3) * 4 + x];
                    if (!i)
                        continue;
                    uint32 c = Rgba565(pal[i]);
                    br += c & 0xFF, bg += (c >> 8) & 0xFF, bb += (c >> 16) & 0xFF, ++bn;
                }
            if (bn)
                ms.blockAvg[t * 16 + k] = (br / bn) | ((bg / bn) << 8) | ((bb / bn) << 16) | ((bn * 255 / 16) << 24);
        }
    }
}

static void SelectScene()
{
    FreeScene();
    ms.on = true;
    BuildTileAvg();
    for (int e = 32; e < ENTITY_COUNT; ++e) // 0-31: players, HUD, title card, ...
        if (objectEntityList[e].type)
            ms.objs.push_back(e);
    ms.objStamp.assign(ms.objs.size(), -2);
}

// ---------------------------------------------------------------------------------------------------------------- state guard

// scalar engine state a script may write (stage.*, screen.*, camera, timers, fades, ...) and the screen size the capture changes
static int *const guardInts[] = {
    &xScrollOffset, &yScrollOffset, &objectEntityPos, &curObjectType, &jumpTableStackPos, &functionStackPos, &foreachStackPos,
    &waterDrawPos, &waterLevel, &lastXSize, &lastYSize, &SCREEN_XSIZE, &SCREEN_CENTERX, &SCREEN_YSIZE, &SCREEN_SCROLL_LEFT,
    &SCREEN_SCROLL_RIGHT, &OBJECT_BORDER_X1, &OBJECT_BORDER_X2, &OBJECT_BORDER_X3, &OBJECT_BORDER_X4, &OBJECT_BORDER_Y2,
    &OBJECT_BORDER_Y4, &GFX_LINESIZE, &GFX_LINESIZE_MINUSONE, &GFX_LINESIZE_DOUBLE, &GFX_FRAMEBUFFERSIZE, &GFX_FBUFFERMINUSONE,
    &stageMode, &Engine.gameMode, &cameraTarget, &cameraStyle, &cameraEnabled, &cameraAdjustY, &cameraXPos, &cameraYPos,
    &cameraShift, &cameraLockedY, &cameraShakeX, &cameraShakeY, &cameraLag, &cameraLagStyle, &curXBoundary1, &newXBoundary1,
    &curYBoundary1, &newYBoundary1, &curXBoundary2, &curYBoundary2, &newXBoundary2, &newYBoundary2, &frameCounter,
    &stageMilliseconds, &stageSeconds, &stageMinutes, &fadeMode, &paletteMode, &activeStageList, &stageListPosition,
};
#define GUARD_INTS ((int)(sizeof(guardInts) / sizeof(guardInts[0])))

// everything a draw script (or the background layer code) may change, saved before the map draws and put back after
struct MapGuard {
    std::vector<Entity> ents;
    int globals[GLOBALVAR_COUNT];
    ScriptEngine eng;
    ushort pal[PALETTE_COUNT][PALETTE_COLOR_COUNT];
    PaletteEntry pal32[PALETTE_COUNT][PALETTE_COLOR_COUNT];
    byte line[SCREEN_YSIZE_MAX];
    std::vector<DrawListEntry> drawLists;
    std::vector<SpriteFrame> frames;
    int frameCount;
    ushort *activePal;
    PaletteEntry *activePal32;
    ushort *frameBuffer;
    int ints[GUARD_INTS + 3];
    LineScroll h, v;
    std::vector<byte> layerHdr;
};

static void GuardSave(MapGuard &g)
{
    g.ents.assign(objectEntityList, objectEntityList + ENTITY_COUNT * 2);
    memcpy(g.globals, globalVariables, sizeof(g.globals));
    g.eng = scriptEng;
    memcpy(g.pal, fullPalette, sizeof(g.pal));
    memcpy(g.pal32, fullPalette32, sizeof(g.pal32));
    memcpy(g.line, gfxLineBuffer, sizeof(g.line));
    g.drawLists.assign(drawListEntries, drawListEntries + DRAWLAYER_COUNT);
    g.frames.assign(scriptFrames, scriptFrames + SPRITEFRAME_COUNT);
    g.frameCount  = scriptFrameCount;
    g.activePal   = activePalette;
    g.activePal32 = activePalette32;
    g.frameBuffer = Engine.frameBuffer;
    for (int i = 0; i < GUARD_INTS; ++i) g.ints[i] = *guardInts[i];
    g.h        = hParallax;
    g.v        = vParallax;
    size_t hdr = sizeof(TileLayer) - offsetof(TileLayer, parallaxFactor);
    g.layerHdr.resize(hdr * LAYER_COUNT);
    for (int i = 0; i < LAYER_COUNT; ++i) memcpy(&g.layerHdr[hdr * i], &stageLayouts[i].parallaxFactor, hdr);
    // the scalars below are bools / bytes
    g.ints[GUARD_INTS] = timeEnabled | (pauseEnabled << 1) | (tLayerMidPoint << 8) | (fadeA << 16);
    memcpy(&g.ints[GUARD_INTS + 1], activeTileLayers, 4);
    g.ints[GUARD_INTS + 2] = fadeR | (fadeG << 8) | (fadeB << 16);
}

static void GuardRestore(MapGuard &g)
{
    memcpy(objectEntityList, g.ents.data(), sizeof(objectEntityList));
    memcpy(globalVariables, g.globals, sizeof(g.globals));
    scriptEng = g.eng;
    memcpy(fullPalette, g.pal, sizeof(g.pal));
    memcpy(fullPalette32, g.pal32, sizeof(g.pal32));
    memcpy(gfxLineBuffer, g.line, sizeof(g.line));
    memcpy(drawListEntries, g.drawLists.data(), sizeof(drawListEntries));
    memcpy(scriptFrames, g.frames.data(), sizeof(scriptFrames));
    scriptFrameCount   = g.frameCount;
    activePalette      = g.activePal;
    activePalette32    = g.activePal32;
    Engine.frameBuffer = g.frameBuffer;
    for (int i = 0; i < GUARD_INTS; ++i) *guardInts[i] = g.ints[i];
    hParallax  = g.h;
    vParallax  = g.v;
    size_t hdr = sizeof(TileLayer) - offsetof(TileLayer, parallaxFactor);
    for (int i = 0; i < LAYER_COUNT; ++i) memcpy(&stageLayouts[i].parallaxFactor, &g.layerHdr[hdr * i], hdr);
    timeEnabled    = g.ints[GUARD_INTS] & 1;
    pauseEnabled   = (g.ints[GUARD_INTS] >> 1) & 1;
    tLayerMidPoint = (g.ints[GUARD_INTS] >> 8) & 0xFF;
    fadeA          = (g.ints[GUARD_INTS] >> 16) & 0xFF;
    memcpy(activeTileLayers, &g.ints[GUARD_INTS + 1], 4);
    fadeR = g.ints[GUARD_INTS + 2] & 0xFF;
    fadeG = (g.ints[GUARD_INTS + 2] >> 8) & 0xFF;
    fadeB = (g.ints[GUARD_INTS + 2] >> 16) & 0xFF;
}

// ---------------------------------------------------------------------------------------------------------------- object stamps

#define CAP_W (512)
#define CAP_H (SCREEN_YSIZE_BASE) // also while the game is zoomed (#7)
static ushort *capFB[2] = { NULL, NULL };

static void ScreenSize(int w)
{
    SCREEN_XSIZE          = w;
    SCREEN_CENTERX        = w / 2;
    SCREEN_SCROLL_LEFT    = SCREEN_CENTERX - 8;
    SCREEN_SCROLL_RIGHT   = SCREEN_CENTERX + 8;
    OBJECT_BORDER_X2      = w + 0x80;
    OBJECT_BORDER_X4      = w + 0x20;
    SCREEN_YSIZE          = CAP_H;
    OBJECT_BORDER_Y2      = CAP_H + 0x100;
    OBJECT_BORDER_Y4      = CAP_H + 0x80;
    GFX_LINESIZE          = w;
    GFX_LINESIZE_MINUSONE = w - 1;
    GFX_LINESIZE_DOUBLE   = 2 * w;
    GFX_FRAMEBUFFERSIZE   = SCREEN_YSIZE * w;
    GFX_FBUFFERMINUSONE   = SCREEN_YSIZE * w - 1;
}

static int typeMonitor = -1;

// Draw the entity in `slot` alone with its draw script into the capture screen (entity at the centre), twice (black / white
// background), and crop the result to out. Returns false if it drew nothing. Needs the capture setup (CaptureBegin).
static bool CaptureSlot(int slot, MapStamp &out)
{
    Entity *ent = &objectEntityList[slot];
    int type    = ent->type;
    if (!type)
        return false;
    ObjectScript &os = objectScriptList[type];
    if (scriptCode[os.eventDraw.scriptCodePtr] <= 0)
        return false;
    Entity backup = *ent;
    int cx = ent->xpos >> 16, cy = ent->ypos >> 16;
    for (int pass = 0; pass < 2; ++pass) {
        ushort fill = pass ? 0xFFFF : 0x0000;
        ushort *fb  = capFB[pass];
        for (int i = 0; i < CAP_W * CAP_H; ++i) fb[i] = fill;
        Engine.frameBuffer = fb;
        *ent               = backup;
        xScrollOffset   = cx - CAP_W / 2;
        yScrollOffset   = cy - CAP_H / 2;
        objectEntityPos = slot;
        activePalette   = fullPalette[0];
        activePalette32 = fullPalette32[0];
        ProcessScript(os.eventDraw.scriptCodePtr, os.eventDraw.jumpTablePtr, EVENT_DRAW);
    }
    *ent = backup;

    int x0 = CAP_W, y0 = CAP_H, x1 = -1, y1 = -1;
    for (int y = 0; y < CAP_H; ++y) {
        const unsigned long long *a = (const unsigned long long *)(capFB[0] + y * CAP_W), *b = (const unsigned long long *)(capFB[1] + y * CAP_W);
        int rx0 = -1, rx1 = -1;
        for (int k = 0; k < CAP_W / 4; ++k) {
            if (a[k] == 0 && b[k] == ~0ULL)
                continue;
            for (int j = 0; j < 4; ++j) {
                int x = k * 4 + j;
                if (capFB[0][y * CAP_W + x] == 0 && capFB[1][y * CAP_W + x] == 0xFFFF)
                    continue;
                if (rx0 < 0)
                    rx0 = x;
                rx1 = x;
            }
        }
        if (rx0 < 0)
            continue;
        if (rx0 < x0)
            x0 = rx0;
        if (rx1 > x1)
            x1 = rx1;
        if (y < y0)
            y0 = y;
        y1 = y;
    }
    if (x1 < 0)
        return false;
    int w = x1 - x0 + 1, h = y1 - y0 + 1;
    if (w >= CAP_W && h >= CAP_H)
        return false; // a screen effect (water surface, fade, foreground overlay), not a thing on the map
    out.ox = x0 - CAP_W / 2;
    out.oy = y0 - CAP_H / 2;
    out.w  = w;
    out.h  = h;
    out.px.resize((size_t)w * h);
    for (int y = 0; y < h; ++y)
        for (int x = 0; x < w; ++x) {
            int i     = (x0 + x) + (y0 + y) * CAP_W;
            ushort bk = capFB[0][i], wh = capFB[1][i];
            uint32 px;
            if (bk == wh)
                px = Rgba565(bk);
            else { // blended: alpha from the difference of the two backgrounds (green has the most bits)
                int gb = (bk >> 5) & 0x3F, gw = (wh >> 5) & 0x3F;
                int a  = 255 - ((gw - gb) * 255) / 63;
                if (a <= 0)
                    px = 0;
                else {
                    if (a > 255)
                        a = 255;
                    int r = ((((bk >> 11) & 0x1F) << 3) * 255) / a, g = ((gb << 2) * 255) / a, bl = (((bk & 0x1F) << 3) * 255) / a;
                    px = ((uint32)a << 24) | ((uint32)(bl > 255 ? 255 : bl) << 16) | ((uint32)(g > 255 ? 255 : g) << 8) | (uint32)(r > 255 ? 255 : r);
                }
            }
            out.px[x + y * w] = px;
        }
    return true;
}

static void CaptureBegin(MapGuard &g)
{
    if (!capFB[0]) {
        capFB[0] = new ushort[CAP_W * CAP_H];
        capFB[1] = new ushort[CAP_W * CAP_H];
    }
    GuardSave(g);
    ScreenSize(CAP_W);
    memset(gfxLineBuffer, 0, sizeof(gfxLineBuffer));
    s123MapCapturing = true;
    mapRandState     = 1;
    typeMonitor      = TypeIdOf("Monitor");
}

static void CaptureEnd(MapGuard &g)
{
    s123MapCapturing = false;
    GuardRestore(g);
}

static int AddStamp(MapStamp &s)
{
    unsigned long long h = 1469598103934665603ULL;
    const byte *p        = (const byte *)s.px.data();
    for (size_t i = 0; i < s.px.size() * 4; ++i) h = (h ^ p[i]) * 1099511628211ULL;
    int meta[4] = { s.ox, s.oy, s.w, s.h };
    for (int i = 0; i < 4; ++i) h = (h ^ (unsigned)meta[i]) * 1099511628211ULL;
    auto it = stampIndex.find(h);
    if (it != stampIndex.end())
        return it->second;
    int id = (int)stamps.size();
    stamps.push_back(std::move(s));
    stampIndex[h] = id;
    return id;
}

// ---------------------------------------------------------------------------------------------------------------- tile rendering

static inline int ChunkTile(const TileLayer &L, int wx, int wy) // index into tiles128x128 or -1
{
    int cx = wx >> 7, cy = wy >> 7;
    if (wx < 0 || wy < 0 || cx >= L.xsize || cy >= L.ysize)
        return -1;
    ushort c = L.tiles[cx + (cy << 8)];
    if (c >= 0x200)
        return -1;
    return (c << 6) + (((wy & 0x7F) >> 4) << 3) + ((wx & 0x7F) >> 4);
}

static inline byte PixAt(const TileLayer &L, int wx, int wy)
{
    int ti = ChunkTile(L, wx, wy);
    if (ti < 0)
        return 0;
    int x = wx & 0xF, y = wy & 0xF;
    byte d = tiles128x128.direction[ti];
    if (d & FLIP_X)
        x = 15 - x;
    if (d & FLIP_Y)
        y = 15 - y;
    return tilesetGFXData[((tiles128x128.tileIndex[ti] & 0x3FF) << 8) + (y << 4) + x];
}

static inline int TileAt(const TileLayer &L, int wx, int wy) // tile index or -1
{
    int ti = ChunkTile(L, wx, wy);
    return ti < 0 ? -1 : tiles128x128.tileIndex[ti] & 0x3FF;
}

static inline uint32 BlockAt(const TileLayer &L, int wx, int wy) // 4x4 px block average (see BuildTileAvg), 0 = empty
{
    int ti = ChunkTile(L, wx, wy);
    if (ti < 0)
        return 0;
    int bx = (wx & 0xF) >> 2, by = (wy & 0xF) >> 2;
    byte d = tiles128x128.direction[ti];
    if (d & FLIP_X)
        bx = 3 - bx;
    if (d & FLIP_Y)
        by = 3 - by;
    return ms.blockAvg[((tiles128x128.tileIndex[ti] & 0x3FF) << 4) + (by << 2) + bx];
}

// ---------------------------------------------------------------------------------------------------------------- C API

extern "C" {

// engine booted and stage lists available
S123MAP_API int s123_map_ready() { return stageListCount[STAGELIST_REGULAR] > 0 && Engine.frameBuffer != NULL; }

// a zone stage is running (the map has something to show); not the menus, a special stage or a stage load
S123MAP_API int s123_map_in_stage()
{
    return Engine.gameMode == ENGINE_MAINGAME && activeStageList == STAGELIST_REGULAR && stageMode != STAGEMODE_LOAD
           && objectEntityList[0].type != 0 && stageLayouts[0].xsize > 0 && !mapLoading;
}

// silence music and sound effects (standalone map page)
S123MAP_API void s123_map_mute()
{
    masterVolume = 0;
    bgmVolume    = 0;
    sfxVolume    = 0;
}

// Park / resume the main loop. Returns 1 once the loop is parked (the other calls are then safe). On the web the page calls this
// between two frames, so it parks at once; on Android the engine thread parks at the start of its next frame.
S123MAP_API int s123_map_pause(int on)
{
    mapPaused = on != 0;
#if RETRO_PLATFORM != RETRO_ANDROID
    if (on) // same thread as the loop: park / unpark now
        Park();
    else
        Unpark();
#endif
    return mapAck;
}

// the regular stage list: [[name, folder, id, zone, act], ...] (index = stage list position)
S123MAP_API const char *s123_map_stages()
{
    mapJson = "[";
    for (int i = 0; i < stageListCount[STAGELIST_REGULAR]; ++i) {
        SceneInfo &s = stageList[STAGELIST_REGULAR][i];
        std::string zone;
        int act;
        StageTitle(i, zone, act);
        if (i)
            mapJson += ',';
        mapJson += '[';
        JStr(mapJson, s.name);
        mapJson += ',';
        JStr(mapJson, s.folder);
        mapJson += ',';
        JStr(mapJson, s.id);
        mapJson += ',';
        JStr(mapJson, zone.c_str());
        mapJson += ',';
        JInt(mapJson, act);
        mapJson += ']';
    }
    mapJson += ']';
    return mapJson.c_str();
}

// standalone page: load a stage of the regular list
S123MAP_API void s123_map_load(int pos)
{
    if (pos < 0 || pos >= stageListCount[STAGELIST_REGULAR])
        return;
    activeStageList   = STAGELIST_REGULAR;
    stageListPosition = pos;
    stageMode         = STAGEMODE_LOAD;
    Engine.gameMode   = ENGINE_MAINGAME;
    mapLoading        = 1;
    mapLoadFrames     = 0;
    s123_map_pause(0);
}

// standalone page: 0 = loading, 1 = loaded and parked
S123MAP_API int s123_map_status()
{
    if (!mapLoading)
        return 1;
    if (Engine.gameMode != ENGINE_MAINGAME || stageMode == STAGEMODE_LOAD || !objectEntityList[0].type) {
        mapLoadFrames = 0;
        return 0;
    }
    if (mapLoadFrames < 8) // a few frames so the startup objects and palettes settle
        return 0;
    mapLoading = 0;
    s123_map_pause(1);
    return 1;
}

static void PlayerJson(std::string &s, int slot, int k)
{
    Entity &p = objectEntityList[slot];
    s += "{\"ok\":";
    s += p.type ? "true" : "false";
    s += ",\"x\":";
    JInt(s, p.xpos >> 16);
    s += ",\"y\":";
    JInt(s, p.ypos >> 16);
    s += ",\"dir\":";
    JInt(s, p.direction);
    if (playerStampOk[k]) {
        s += ",\"stamp\":[";
        JInt(s, playerStamp[k].ox);
        s += ',';
        JInt(s, playerStamp[k].oy);
        s += ',';
        JInt(s, playerStamp[k].w);
        s += ',';
        JInt(s, playerStamp[k].h);
        s += ']';
    }
    s += '}';
}

// Open the map on the stage being played (the loop must be parked). JSON: stage, player (+ sidekick), layers and objects
// (their sprites come from s123_map_capture in batches).
S123MAP_API const char *s123_map_open()
{
    FreeScene();
    SelectScene();
    SceneInfo &sc = stageList[activeStageList][stageListPosition];
    std::string zone;
    int act = 0;
    if (activeStageList == STAGELIST_REGULAR)
        StageTitle(stageListPosition, zone, act);
    else
        zone = sc.name;
    // the player as the game draws him right now; Tails following Sonic (same object type in slot 1) too
    int t1        = objectEntityList[1].type;
    bool sidekick = t1 && (t1 == objectEntityList[0].type || !strcmp(typeNames[t1], "Player2Object"));
    playerStampOk[0] = playerStampOk[1] = false;
    if (objectEntityList[0].type && Engine.gameMode == ENGINE_MAINGAME) {
        MapGuard g;
        CaptureBegin(g);
        playerStampOk[0] = CaptureSlot(0, playerStamp[0]);
        if (sidekick)
            playerStampOk[1] = CaptureSlot(1, playerStamp[1]);
        CaptureEnd(g);
    }
    std::string &s = mapJson;
    s              = "{\"list\":";
    JInt(s, activeStageList);
    s += ",\"pos\":";
    JInt(s, stageListPosition);
    s += ",\"name\":";
    JStr(s, sc.name);
    s += ",\"folder\":";
    JStr(s, sc.folder);
    s += ",\"zone\":";
    JStr(s, zone.c_str());
    s += ",\"act\":";
    JInt(s, act);
    s += ",\"game\":";
    JInt(s, Engine.gameType);
    // water: the level the game uses now (scripts move it), if the act has water above its bottom
    int water = -1;
    for (int t = 1; t < OBJECT_COUNT; ++t)
        if (strstr(typeNames[t], "Water") && waterLevel > 0 && waterLevel < (stageLayouts[0].ysize << 7))
            water = waterLevel;
    s += ",\"water\":";
    JInt(s, water);
    s += ",\"player\":";
    PlayerJson(s, 0, 0);
    if (sidekick) {
        s += ",\"sidekick\":";
        PlayerJson(s, 1, 1);
    }
    s += ",\"layers\":[";
    bool first = true;
    for (int l = 0; l < LAYER_COUNT; ++l) {
        TileLayer &L = stageLayouts[l];
        if (!L.xsize || !L.ysize)
            continue;
        int slot = -1;
        for (int k = 0; k < 4; ++k)
            if (activeTileLayers[k] == l)
                slot = k;
        if (!first)
            s += ',';
        first = false;
        s += "{\"index\":";
        JInt(s, l);
        s += ",\"type\":";
        JInt(s, L.type);
        s += ",\"slot\":";
        JInt(s, slot);
        s += ",\"w\":";
        JInt(s, L.xsize * CHUNK_SIZE);
        s += ",\"h\":";
        JInt(s, L.ysize * CHUNK_SIZE);
        s += '}';
    }
    s += "],\"objects\":[";
    for (size_t i = 0; i < ms.objs.size(); ++i) {
        const Entity &e = objectEntityList[ms.objs[i]];
        if (i)
            s += ',';
        s += '[';
        JStr(s, typeNames[e.type]);
        s += ',';
        JInt(s, e.xpos >> 16);
        s += ',';
        JInt(s, e.ypos >> 16);
        s += ',';
        JInt(s, ms.objs[i]);
        s += ',';
        JInt(s, e.propertyValue);
        s += ',';
        JInt(s, e.state);
        s += ',';
        JInt(s, e.drawOrder);
        s += ']';
    }
    s += "]}";
    return s.c_str();
}

// pixels of the player (k = 0) or the sidekick (k = 1), RGBA
S123MAP_API void s123_map_player_stamp(int k, uint32 *out)
{
    if (k >= 0 && k < 2 && playerStampOk[k])
        memcpy(out, playerStamp[k].px.data(), playerStamp[k].px.size() * 4);
}

// Draw objects [first, first + count) of the open list. JSON: {"done":n,"objs":[[i,stamp],...],"stamps":[[id,ox,oy,w,h],...]}
// (stamp -1 = draws nothing; stamps lists the new ones, their pixels come from s123_map_stamp).
S123MAP_API const char *s123_map_capture(int first, int count)
{
    std::string &s = mapJson;
    s              = "{\"done\":";
    int n          = (int)ms.objs.size();
    if (first < 0)
        first = 0;
    int last = first + count < n ? first + count : n;
    if (!ms.on || first >= n) {
        s += "0,\"objs\":[],\"stamps\":[]}";
        return s.c_str();
    }
    MapGuard g;
    CaptureBegin(g);
    MapStamp st;
    for (int i = first; i < last; ++i) ms.objStamp[i] = CaptureSlot(ms.objs[i], st) ? AddStamp(st) : -1;
    CaptureEnd(g);
    JInt(s, last - first);
    s += ",\"objs\":[";
    for (int i = first; i < last; ++i) {
        if (i > first)
            s += ',';
        s += '[';
        JInt(s, i);
        s += ',';
        JInt(s, ms.objStamp[i]);
        s += ']';
    }
    s += "],\"stamps\":[";
    for (size_t k = stampsReported; k < stamps.size(); ++k) {
        if (k > stampsReported)
            s += ',';
        s += '[';
        JInt(s, (long long)k);
        s += ',';
        JInt(s, stamps[k].ox);
        s += ',';
        JInt(s, stamps[k].oy);
        s += ',';
        JInt(s, stamps[k].w);
        s += ',';
        JInt(s, stamps[k].h);
        s += ']';
    }
    stampsReported = stamps.size();
    s += "]}";
    return s.c_str();
}

S123MAP_API void s123_map_stamp(int id, uint32 *out)
{
    if (id >= 0 && id < (int)stamps.size())
        memcpy(out, stamps[id].px.data(), stamps[id].px.size() * 4);
}

// Render a w x h texel region of a tile layer into out (RGBA8888, transparent = 0). Each texel covers (1 << shift)^2 world
// pixels starting at world px,py. shift 0 = exact; 1 = 2x2 box filter; 2-3 from 4x4 px block averages; 4-6 from tile averages.
S123MAP_API void s123_map_render(int layerID, int px, int py, int w, int h, int shift, uint32 *out)
{
    memset(out, 0, sizeof(uint32) * w * h);
    if (!ms.on || layerID < 0 || layerID >= LAYER_COUNT || shift < 0 || shift > 6)
        return;
    const TileLayer &L = stageLayouts[layerID];
    if (!L.xsize || !L.ysize)
        return;
    const ushort *pal = fullPalette[0];
    if (shift == 0) {
        for (int y = 0; y < h; ++y)
            for (int x = 0; x < w; ++x) {
                byte i = PixAt(L, px + x, py + y);
                if (i)
                    out[x + y * w] = Rgba565(pal[i]);
            }
        return;
    }
    if (shift == 1) {
        for (int y = 0; y < h; ++y)
            for (int x = 0; x < w; ++x) {
                uint32 r = 0, g = 0, b = 0, cnt = 0;
                int bx = px + (x << 1), by = py + (y << 1);
                for (int sy = 0; sy < 2; ++sy)
                    for (int sx = 0; sx < 2; ++sx) {
                        byte i = PixAt(L, bx + sx, by + sy);
                        if (!i)
                            continue;
                        uint32 c = Rgba565(pal[i]);
                        r += c & 0xFF, g += (c >> 8) & 0xFF, b += (c >> 16) & 0xFF, ++cnt;
                    }
                if (cnt)
                    out[x + y * w] = ((cnt * 255 / 4) << 24) | ((b / cnt) << 16) | ((g / cnt) << 8) | (r / cnt);
            }
        return;
    }
    if (shift <= 3) { // from the 4x4 block averages: 1 or 2x2 blocks per texel
        int nb = shift == 2 ? 1 : 2;
        for (int y = 0; y < h; ++y)
            for (int x = 0; x < w; ++x) {
                uint32 r = 0, g = 0, b = 0, a = 0;
                int bx = px + (x << shift), by = py + (y << shift);
                for (int sy = 0; sy < nb; ++sy)
                    for (int sx = 0; sx < nb; ++sx) {
                        uint32 c = BlockAt(L, bx + (sx << 2), by + (sy << 2)), ca = c >> 24;
                        if (!ca)
                            continue;
                        r += (c & 0xFF) * ca, g += ((c >> 8) & 0xFF) * ca, b += ((c >> 16) & 0xFF) * ca, a += ca;
                    }
                if (a)
                    out[x + y * w] = ((a / (nb * nb)) << 24) | ((b / a) << 16) | ((g / a) << 8) | (r / a);
            }
        return;
    }
    int tiles = (1 << shift) >> 4; // tiles per texel side (1, 2, 4)
    for (int y = 0; y < h; ++y)
        for (int x = 0; x < w; ++x) {
            uint32 r = 0, g = 0, b = 0, a = 0;
            int bx = px + (x << shift), by = py + (y << shift);
            for (int ty = 0; ty < tiles; ++ty)
                for (int tx = 0; tx < tiles; ++tx) {
                    int t = TileAt(L, bx + (tx << 4), by + (ty << 4));
                    if (t < 0)
                        continue;
                    uint32 c = ms.tileAvg[t], ca = c >> 24;
                    if (!ca)
                        continue;
                    r += (c & 0xFF) * ca, g += ((c >> 8) & 0xFF) * ca, b += ((c >> 16) & 0xFF) * ca, a += ca;
                }
            if (a)
                out[x + y * w] = ((a / (tiles * tiles)) << 24) | ((b / a) << 16) | ((g / a) << 8) | (r / a);
        }
}

// Backdrop: the engine's own background layer code (parallax included) draws every background layer for one view with the
// camera at camX,camY into out (w <= CAP_W, h <= 240, RGBA). All state it moves is put back.
S123MAP_API void s123_map_backdrop(int camX, int camY, int w, int h, uint32 *out)
{
    if (w > CAP_W)
        w = CAP_W;
    if (h > CAP_H)
        h = CAP_H;
    memset(out, 0, sizeof(uint32) * w * h);
    if (!ms.on)
        return;
    MapGuard g;
    CaptureBegin(g);
    ScreenSize(w);
    memcpy(gfxLineBuffer, g.line, sizeof(gfxLineBuffer)); // the palette banks per line as the game set them
    ushort *fb = capFB[0];
    memset(fb, 0, sizeof(ushort) * w * SCREEN_YSIZE);
    Engine.frameBuffer = fb;
    xScrollOffset      = camX;
    yScrollOffset      = camY;
    waterDrawPos       = SCREEN_YSIZE;
    for (int slot = 0; slot < 4; ++slot) {
        int l = activeTileLayers[slot];
        if (l <= 0 || l >= LAYER_COUNT)
            continue; // the foreground (0) is the map itself; >= LAYER_COUNT = unused slot
        lastXSize = -1;
        lastYSize = -1;
        switch (stageLayouts[l].type) {
            case LAYER_HSCROLL: DrawHLineScrollLayer(slot); break;
            case LAYER_VSCROLL: DrawVLineScrollLayer(slot); break;
            default: break; // 3D layers are effects
        }
    }
    for (int y = 0; y < h; ++y)
        for (int x = 0; x < w; ++x) out[x + y * w] = Rgba565(fb[x + y * w]);
    CaptureEnd(g);
}

S123MAP_API void s123_map_close()
{
    FreeScene();
    for (int k = 0; k < 2; ++k) {
        playerStamp[k].px.clear();
        playerStamp[k].px.shrink_to_fit();
        playerStampOk[k] = false;
    }
    delete[] capFB[0];
    delete[] capFB[1];
    capFB[0] = capFB[1] = NULL;
}

// test probe: 0 parked, 1 loading, 2 objects listed, 3 stamps made
S123MAP_API int s123_map_info(int what)
{
    switch (what) {
        case 0: return mapAck;
        case 1: return mapLoading;
        case 2: return (int)ms.objs.size();
        case 3: return (int)stamps.size();
        default: return 0;
    }
}

} // extern "C"

// ---------------------------------------------------------------------------------------------------------------- self test

static unsigned long long MapStateHash()
{
    unsigned long long h = 1469598103934665603ULL;
    auto H               = [&](const void *d, size_t n) {
        const byte *p = (const byte *)d;
        for (size_t i = 0; i < n; ++i) h = (h ^ p[i]) * 1099511628211ULL;
    };
    H(objectEntityList, sizeof(objectEntityList));
    H(globalVariables, sizeof(globalVariables));
    H(&scriptEng, sizeof(scriptEng));
    H(scriptCode, scriptCodePos * sizeof(int));
    H(jumpTable, jumpTablePos * sizeof(int));
    H(typeNames, sizeof(typeNames));
    H(scriptFrames, sizeof(scriptFrames));
    H(animFrames, animFrameCount * sizeof(SpriteFrame));
    H(animationList, animationCount * sizeof(SpriteAnimation));
    H(gfxSurface, sizeof(gfxSurface));
    H(graphicData, gfxDataPosition);
    H(fullPalette, sizeof(fullPalette));
    H(gfxLineBuffer, sizeof(gfxLineBuffer));
    H(drawListEntries, sizeof(drawListEntries));
    H(tilesetGFXData, sizeof(tilesetGFXData));
    H(&tiles128x128, sizeof(tiles128x128));
    H(bgDeformationData0, sizeof(bgDeformationData0));
    H(bgDeformationData2, sizeof(bgDeformationData2));
    for (int i = 0; i < LAYER_COUNT; ++i) {
        H(stageLayouts[i].tiles, sizeof(stageLayouts[i].tiles));
        H(&stageLayouts[i].parallaxFactor, sizeof(TileLayer) - offsetof(TileLayer, parallaxFactor));
    }
    H(&hParallax, sizeof(hParallax));
    H(&vParallax, sizeof(vParallax));
    for (int i = 0; i < GUARD_INTS; ++i) H(guardInts[i], sizeof(int));
    int sc[] = { scriptCodePos, jumpTablePos, scriptFrameCount, gfxDataPosition, animationCount, animFrameCount, timeEnabled, pauseEnabled,
                 tLayerMidPoint, activeTileLayers[0], activeTileLayers[1], activeTileLayers[2], activeTileLayers[3], (int)(activePalette - &fullPalette[0][0]) };
    H(sc, sizeof(sc));
    // rand() is not hashed (reading it would move it); the map never calls it while capturing
    return h;
}

static void MapSelfTest()
{
    unsigned long long h0 = MapStateHash();
    double t0             = MapNowMs();
    s123_map_pause(1);
    const char *open = s123_map_open();
    double tOpen     = MapNowMs() - t0;
    int nObjs        = (int)ms.objs.size();
    printf("sonic123: map open %.2f ms, %d objects, %.200s\n", tOpen, nObjs, open);
    std::vector<uint32> buf(256 * 256), back(424 * 240);
    double tc = MapNowMs();
    for (int f = 0; f < nObjs; f += 48) s123_map_capture(f, 48);
    double tCap = MapNowMs() - tc;
    int drawn   = 0;
    for (size_t k = 0; k < ms.objStamp.size(); ++k) drawn += ms.objStamp[k] >= 0;
    size_t bytes = 0;
    for (auto &st : stamps) bytes += st.px.size() * 4;
    printf("sonic123: map capture %.1f ms for %d objects (%.3f ms each), %d drawn, %d unique stamps (%.0f KB)\n", tCap, nObjs,
           nObjs ? tCap / nObjs : 0.0, drawn, (int)stamps.size(), bytes / 1024.0);
    for (int sh = 0; sh <= 6; ++sh) {
        double tr = MapNowMs();
        int reps  = 4;
        for (int r = 0; r < reps; ++r) s123_map_render(0, (r * 256) << sh, 0, 256, 256, sh, buf.data());
        printf("sonic123: map render 256x256 shift %d: %.2f ms\n", sh, (MapNowMs() - tr) / reps);
    }
    double tb = MapNowMs();
    s123_map_backdrop((objectEntityList[0].xpos >> 16) - 212, (objectEntityList[0].ypos >> 16) - 120, 424, 240, back.data());
    printf("sonic123: map backdrop 424x240 %.2f ms\n", MapNowMs() - tb);
    if (const char *dir = getenv("S123_MAP_DUMP")) { // raw RGBA of the backdrop, for looking at (never commit)
        char path[0x200];
        snprintf(path, sizeof(path), "%s/%s%s_backdrop_424x240.rgba", dir, stageList[activeStageList][stageListPosition].folder,
                 stageList[activeStageList][stageListPosition].id);
        if (FILE *f = fopen(path, "wb")) {
            fwrite(back.data(), 4, back.size(), f);
            fclose(f);
        }
    }
    if (getenv("S123_MAP_TYPES")) { // type names of the act, input of tools/gen-object-groups.py (names only)
        std::string t;
        for (int i = 1; i < OBJECT_COUNT; ++i)
            if (typeNames[i][0])
                t += std::string(t.empty() ? "" : "|") + typeNames[i];
        printf("sonic123: map types %s\n", t.c_str());
    }
    s123_map_close();
    s123_map_pause(0);
    unsigned long long h1 = MapStateHash();
    printf("sonic123: map selftest %d:%d total %.1f ms, state hash before %016llx after %016llx %s\n", activeStageList, stageListPosition,
           MapNowMs() - t0, h0, h1, h0 == h1 ? "SAME" : "DIFFERENT");
}

// ---------------------------------------------------------------------------------------------------------------- Android JNI

#if RETRO_PLATFORM == RETRO_ANDROID
extern "C" {
#define MAPJNI(ret, name) JNIEXPORT ret JNICALL Java_dev_awkto_sonic123_MapNative_##name
static void ToArgb(jint *dst, const uint32 *src, size_t n)
{
    // Android bitmaps want ARGB ints; the map's pixels are RGBA bytes
    for (size_t i = 0; i < n; ++i) {
        uint32 c = src[i];
        dst[i]   = (jint)((c & 0xFF00FF00u) | ((c & 0xFF) << 16) | ((c >> 16) & 0xFF));
    }
}
MAPJNI(jboolean, nativePause)(JNIEnv *, jclass, jboolean on) { return s123_map_pause(on) ? JNI_TRUE : JNI_FALSE; }
MAPJNI(jboolean, nativeInStage)(JNIEnv *, jclass) { return s123_map_in_stage() ? JNI_TRUE : JNI_FALSE; }
MAPJNI(jstring, nativeOpen)(JNIEnv *env, jclass) { return env->NewStringUTF(s123_map_open()); }
MAPJNI(jstring, nativeCapture)(JNIEnv *env, jclass, jint first, jint count) { return env->NewStringUTF(s123_map_capture(first, count)); }
MAPJNI(void, nativeStamp)(JNIEnv *env, jclass, jint id, jintArray out)
{
    if (id < 0 || id >= (int)stamps.size() || env->GetArrayLength(out) < (jsize)stamps[id].px.size())
        return;
    std::vector<jint> tmp(stamps[id].px.size());
    ToArgb(tmp.data(), stamps[id].px.data(), tmp.size());
    env->SetIntArrayRegion(out, 0, (jsize)tmp.size(), tmp.data());
}
MAPJNI(void, nativePlayerStamp)(JNIEnv *env, jclass, jint k, jintArray out)
{
    if (k < 0 || k > 1 || !playerStampOk[k] || env->GetArrayLength(out) < (jsize)playerStamp[k].px.size())
        return;
    std::vector<jint> tmp(playerStamp[k].px.size());
    ToArgb(tmp.data(), playerStamp[k].px.data(), tmp.size());
    env->SetIntArrayRegion(out, 0, (jsize)tmp.size(), tmp.data());
}
MAPJNI(void, nativeRender)(JNIEnv *env, jclass, jint layer, jint px, jint py, jint w, jint h, jint shift, jintArray out)
{
    std::vector<uint32> b((size_t)w * h);
    s123_map_render(layer, px, py, w, h, shift, b.data());
    ToArgb((jint *)b.data(), b.data(), b.size());
    env->SetIntArrayRegion(out, 0, w * h, (const jint *)b.data());
}
MAPJNI(void, nativeBackdrop)(JNIEnv *env, jclass, jint camX, jint camY, jint w, jint h, jintArray out)
{
    std::vector<uint32> b((size_t)w * h);
    s123_map_backdrop(camX, camY, w, h, b.data());
    ToArgb((jint *)b.data(), b.data(), b.size());
    env->SetIntArrayRegion(out, 0, w * h, (const jint *)b.data());
}
MAPJNI(void, nativeClose)(JNIEnv *, jclass) { s123_map_close(); }
}
#endif

#endif

// sonic123 (#12): sidekick switch for Sonic & Tails in Sonic 1 and Sonic 2 (2013 scripts, bytecode in Data.rsdk).
// Engine code stays under the decompilation's licence; this file is part of the sonic123 changes (marked "sonic123").
//
// How it works
//   The game runs player 1 in object slot 0 (type "Player Object", or "Tails Object" when Tails plays alone) and the CPU
//   sidekick in slot 1 (type "Player 2 Object", whose script is Tails' follow AI, his fly-in respawn and the delayed copy of
//   player 1's input). Everything else in the game (camera, rings, hits that cost rings, a death that costs a life, sign
//   posts, capsules, bosses, title cards, the act results) looks at slot 0.
//   A swap exchanges the two characters between the slots: the controlled character always sits in slot 0, so the game
//   treats it as player 1 everywhere, and the other one is driven by the sidekick script in slot 1. Tails in slot 0 becomes
//   a "Tails Object" (the game's own solo Tails, tails drawn by his script); Sonic in slot 1 runs the "Player 2 Object" script,
//   i.e. the game's own sidekick AI follows Tails, or (setting "stands still") gets no input at all.
//   What stays with the slot, i.e. with the player and not with the character: rings, shield (the shield objects follow their
//   slot), invincibility, speed shoes; the sidekick's AI state. Physics are recomputed for both by the game's own
//   Player_UpdatePhysicsState. Data.rsdk is not changed.
//
//   The bytecode has no names: the script functions and states we need are found by where the scripts use them (the
//   "Player 2 Object" startup sets the sidekick's input function and jump ability, its update calls the respawn function,
//   and so on, see FindIds). If anything is not found, the switch stays off (logged).
//
// Details
//   - Tails as player 1 uses the game's own player-1 Tails jump ability (flying); Sonic as sidekick gets the do-nothing input
//     function as his jump ability (no CPU Super Sonic, no shield moves), as the sidekick Tails' flight only reacts to input.
//   - The sidekick script only follows a leader of type "Player Object": while it runs for Sonic, slot 0 shows that type.
//   - Sonic flying back in (respawn after being off screen for 4 s, or after dying) is drawn curled up.
//   - Possible while the player has control in a zone and the sidekick is on screen: not in special / bonus stages, not
//     during title cards or the act end (the timer stops), not while either character is dying, flying in, in a tube or a
//     transport (no tile collisions), carried by Tails, transforming or Super, in debug mode, or in 2P versus. A press at
//     another time is ignored.
//   - The choice survives a stage load: after the next act, a special stage or a lost life you play Tails again as soon as
//     the stage gives control. Leaving to the menus resets it.
//   - Death: the controlled character is player 1, so its death costs a life (as Sonic's does in the original); the sidekick
//     respawns next to you (as Tails does).

#include "RetroEngine.hpp"

#if RETRO_PLATFORM == RETRO_ANDROID
#include <android/log.h>
#define printf(...) __android_log_print(ANDROID_LOG_INFO, "sonic123", __VA_ARGS__)
#else
#define printf(...) (printf(__VA_ARGS__), fflush(stdout))
#endif

#if !RETRO_USE_ORIGINAL_CODE

#include <atomic>
#if RETRO_PLATFORM == RETRO_ANDROID
#include <jni.h>
#endif
#ifdef __EMSCRIPTEN__
#include <emscripten.h>
#endif

// ---------------------------------------------------------------- settings / requests
static int sidekickMode = S123_SIDEKICK_AI;
static int keySwap      = 23; // SDL_SCANCODE_T
static int padSwap      = 3;  // SDL_CONTROLLER_BUTTON_Y (not used by the 2013 games in a zone)
static int argMode = -1, argSwapAt = -1, argRings = -1;
static std::atomic<int> reqSwap(0);
static std::atomic<int> reqMode(-1);

void S123_SwapCharacter() { reqSwap.fetch_add(1); }
void S123_SetSidekickMode(int mode) { reqMode.store(mode == S123_SIDEKICK_STILL ? S123_SIDEKICK_STILL : S123_SIDEKICK_AI); }

void S123_SidekickReadSettings(IniParser *ini)
{
    int v;
    if (ini->GetInteger("sonic123", "SidekickMode", &v))
        sidekickMode = v == S123_SIDEKICK_STILL ? S123_SIDEKICK_STILL : S123_SIDEKICK_AI;
    ini->GetInteger("sonic123", "KeySwap", &keySwap);
    ini->GetInteger("sonic123", "PadSwap", &padSwap);
}

void S123_SidekickWriteSettings(IniParser *ini)
{
    ini->SetComment("sonic123", "SidekickComment", "Sonic & Tails, swap who you control (T / gamepad Y): Sonic then 0 follows you (AI), 1 stands still");
    ini->SetInteger("sonic123", "SidekickMode", sidekickMode);
    ini->SetInteger("sonic123", "KeySwap", keySwap);
    ini->SetInteger("sonic123", "PadSwap", padSwap);
}

bool S123_SidekickParseArgument(const char *a)
{
    if (!strncmp(a, "s123sidekick=", 13))
        argMode = atoi(a + 13) == S123_SIDEKICK_STILL ? S123_SIDEKICK_STILL : S123_SIDEKICK_AI;
    else if (!strncmp(a, "s123swap=", 9))
        argSwapAt = atoi(a + 9);
    else if (!strncmp(a, "s123rings=", 10))
        argRings = atoi(a + 10);
    else
        return false;
    return true;
}

bool S123_SidekickKey(int scancode)
{
    if (keySwap > 0 && scancode == keySwap) {
        S123_SwapCharacter();
        return true;
    }
    return false;
}

bool S123_SidekickPad(int button)
{
    if (padSwap >= 0 && button == padSwap) {
        S123_SwapCharacter();
        return true;
    }
    return false;
}

// ---------------------------------------------------------------- finding the game's types, functions and states
struct SidekickIds {
    bool tried, valid;
    int tPlayer, tPlayer2, tTails;
    int fnPhysics;      // Player_UpdatePhysicsState
    int fnAIFollow;     // Player2_Input_AI_Follow
    int fnNone;         // Player2_Input_None
    int fnTailsAIJump;  // Player2_Action_DblJumpTailsAI (sidekick Tails' jump ability)
    int fnDblJumpTails; // Player_Action_DblJumpTails (player 1 Tails' jump ability)
    int fnRespawn;      // Player2_HandleSidekickRespawn
    int stCarried;      // Player_State_Carried
    int stDeath;        // Player_State_Death
    int stFlyIn;        // Player2_State_FlyToPlayer
    int superLocal;     // Player_superState (a static value: local[n]), -1 unknown
};
static SidekickIds ids;

static int opCall, opEqual, opIfEqual, opIfNotEqual, opCheckNotEqual, varState, varValue32, varValue44, varLocal;
static int entryCount = 0;
static int entries[FUNCTION_COUNT + OBJECT_COUNT * 3];

static int TypeID(const char *name)
{
    for (int t = 1; t < OBJECT_COUNT; ++t)
        if (!strcmp(typeNames[t], name))
            return t;
    return -1;
}

static bool ValidFn(int fn) { return fn >= 0 && fn < FUNCTION_COUNT && scriptFunctionList[fn].ptr.scriptCodePtr < scriptCodePos; }

// the code of a function / event runs up to the next entry point (a function ends with "return", which can also come earlier)
static void CollectEntries()
{
    entryCount = 0;
    for (int f = 0; f < FUNCTION_COUNT; ++f)
        if (scriptFunctionList[f].ptr.scriptCodePtr < scriptCodePos)
            entries[entryCount++] = scriptFunctionList[f].ptr.scriptCodePtr;
    for (int t = 0; t < OBJECT_COUNT; ++t) {
        ObjectScript *s = &objectScriptList[t];
        int p[3]        = { s->eventUpdate.scriptCodePtr, s->eventDraw.scriptCodePtr, s->eventStartup.scriptCodePtr };
        for (int i = 0; i < 3; ++i)
            if (p[i] < scriptCodePos)
                entries[entryCount++] = p[i];
    }
}

static int CodeEnd(int start)
{
    int end = scriptCodePos;
    for (int i = 0; i < entryCount; ++i)
        if (entries[i] > start && entries[i] < end)
            end = entries[i];
    return end;
}

static bool IsVar(const S123ScriptArg &a, int var) { return a.kind == 1 && a.var == var; }
static bool IsSlotVar(const S123ScriptArg &a, int var, int slot) { return IsVar(a, var) && a.arrMode == 1 && !a.arrIsVar && a.arrValue == slot; }
static bool IsConst(const S123ScriptArg &a) { return a.kind == 2; }

// calls fn(op) for each instruction of the code at start; fn returns false to stop
template <typename F> static void Walk(int start, F fn)
{
    if (start < 0 || start >= scriptCodePos)
        return;
    int end = CodeEnd(start);
    S123ScriptOp op;
    for (int p = start, n = 0; p >= 0 && p < end && n < 20000; ++n) {
        int next = S123_ScriptDecode(p, &op);
        if (!fn(op))
            return;
        p = next;
    }
}

static int FnStart(int fn) { return ValidFn(fn) ? scriptFunctionList[fn].ptr.scriptCodePtr : -1; }

static void FindIds()
{
    memset(&ids, -1, sizeof(ids));
    ids.tried = true;
    ids.valid = false;
    ids.tPlayer  = TypeID("PlayerObject");
    ids.tPlayer2 = TypeID("Player2Object");
    ids.tTails   = TypeID("TailsObject");
    if (ids.tPlayer <= 0 || ids.tPlayer2 <= 0 || ids.tTails <= 0)
        return; // a menu, special stage, ... (or another game)

    opCall          = S123_ScriptOpcode("CallFunction");
    opEqual         = S123_ScriptOpcode("Equal");
    opIfEqual       = S123_ScriptOpcode("IfEqual");
    opIfNotEqual    = S123_ScriptOpcode("IfNotEqual");
    opCheckNotEqual = S123_ScriptOpcode("CheckNotEqual");
    varState        = S123_ScriptVariable("object.state");
    varValue32      = S123_ScriptVariable("object.value32");
    varValue44      = S123_ScriptVariable("object.value44");
    varLocal        = S123_ScriptVariable("local");
    CollectEntries();

    // "Player 2 Object" startup: the first call is Player_UpdatePhysicsState; the sidekick's input function is set to
    // Player2_Input_None (Continue scene) or Player2_Input_AI_Follow (last), its jump ability to the AI version (last)
    ObjectScript *p2 = &objectScriptList[ids.tPlayer2];
    int noneFirst = -1;
    Walk(p2->eventStartup.scriptCodePtr, [&](const S123ScriptOp &op) {
        if (op.opcode == opCall && ids.fnPhysics < 0 && IsConst(op.args[0]))
            ids.fnPhysics = op.args[0].value;
        if (op.opcode == opEqual && IsVar(op.args[0], varValue44) && IsConst(op.args[1])) {
            if (noneFirst < 0)
                noneFirst = op.args[1].value;
            ids.fnAIFollow = op.args[1].value;
        }
        if (op.opcode == opEqual && IsVar(op.args[0], varValue32) && IsConst(op.args[1]))
            ids.fnTailsAIJump = op.args[1].value;
        return true;
    });
    // Player2_Action_DblJumpTailsAI: CheckNotEqual(p2InputFunction, Player2_Input_None) ... CallFunction(Player_Action_DblJumpTails)
    Walk(FnStart(ids.fnTailsAIJump), [&](const S123ScriptOp &op) {
        if (op.opcode == opCheckNotEqual && ids.fnNone < 0 && IsVar(op.args[0], varValue44) && IsConst(op.args[1]))
            ids.fnNone = op.args[1].value;
        if (op.opcode == opCall && IsConst(op.args[0]))
            ids.fnDblJumpTails = op.args[0].value;
        return true;
    });
    // Player2_Input_AI_Follow calls Player2_GetDelayedInput first, which checks player 1's state for Player_State_Carried
    // (if ==) and Player_State_Death (if !=)
    int fnDelayed = -1;
    Walk(FnStart(ids.fnAIFollow), [&](const S123ScriptOp &op) {
        if (op.opcode == opCall && IsConst(op.args[0])) {
            fnDelayed = op.args[0].value;
            return false;
        }
        return true;
    });
    Walk(FnStart(fnDelayed), [&](const S123ScriptOp &op) {
        // (If* ops: jump table index, a, b)
        if (op.opcode == opIfEqual && ids.stCarried < 0 && IsSlotVar(op.args[1], varState, 0) && IsConst(op.args[2]))
            ids.stCarried = op.args[2].value;
        if (op.opcode == opIfNotEqual && ids.stDeath < 0 && IsSlotVar(op.args[1], varState, 0) && IsConst(op.args[2]))
            ids.stDeath = op.args[2].value;
        return true;
    });
    // the update's last call is Player2_HandleSidekickRespawn, whose first state change is Player2_State_FlyToPlayer
    Walk(p2->eventUpdate.scriptCodePtr, [&](const S123ScriptOp &op) {
        if (op.opcode == opCall && IsConst(op.args[0]))
            ids.fnRespawn = op.args[0].value;
        return true;
    });
    Walk(FnStart(ids.fnRespawn), [&](const S123ScriptOp &op) {
        if (op.opcode == opEqual && IsVar(op.args[0], varState) && op.args[0].arrMode == 0 && IsConst(op.args[1])) {
            ids.stFlyIn = op.args[1].value;
            return false;
        }
        return true;
    });
    // Player_UpdatePhysicsState reads Player_superState (the first static value it uses)
    Walk(FnStart(ids.fnPhysics), [&](const S123ScriptOp &op) {
        for (int i = 0; i < op.count; ++i) {
            if (IsVar(op.args[i], varLocal) && op.args[i].arrMode == 1 && !op.args[i].arrIsVar) {
                ids.superLocal = op.args[i].arrValue;
                return false;
            }
        }
        return true;
    });

    ids.valid = ValidFn(ids.fnPhysics) && ValidFn(ids.fnAIFollow) && ValidFn(ids.fnNone) && ValidFn(ids.fnTailsAIJump)
                && ValidFn(ids.fnDblJumpTails) && ValidFn(ids.fnRespawn) && ids.fnNone != ids.fnAIFollow && (noneFirst < 0 || noneFirst == ids.fnNone)
                && ids.stCarried >= 0 && ids.stDeath >= 0 && ValidFn(ids.stFlyIn);
    if (getenv("S123_DUMP_OBJECTS")) {
        // test aid: every object type of the stage with its first instance (warp targets), the water level, Sonic's animations
        printf("sonic123: stage %d:%d water %d\n", activeStageList, stageListPosition, waterLevel);
        for (int t = 1; t < OBJECT_COUNT; ++t) {
            int n = 0, first = -1;
            for (int e = 0; e < ENTITY_COUNT; ++e)
                if (objectEntityList[e].type == t && n++ == 0)
                    first = e;
            if (typeNames[t][0] && first >= 0)
                printf("sonic123: object %s x%d at %d,%d\n", typeNames[t], n, objectEntityList[first].xpos >> 16, objectEntityList[first].ypos >> 16);
        }
        AnimationFile *af = objectScriptList[ids.tPlayer].animFile;
        for (int i = 0; af && i < af->animCount; ++i) printf("sonic123: %s anim %d %s\n", af->fileName, i, animationList[af->aniListOffset + i].name);
    }
    printf("sonic123: sidekick switch %s (types %d %d %d, physics %d, follow %d, none %d, tails jump %d / %d, respawn %d, carried %d, "
           "death %d, fly-in %d, super local[%d])\n",
           ids.valid ? "ready" : "unavailable: the scripts are not as expected", ids.tPlayer, ids.tPlayer2, ids.tTails, ids.fnPhysics,
           ids.fnAIFollow, ids.fnNone, ids.fnTailsAIJump, ids.fnDblJumpTails, ids.fnRespawn, ids.stCarried, ids.stDeath, ids.stFlyIn,
           ids.superLocal);
}

// ---------------------------------------------------------------- state
static bool wantSwapped = false; // the player's choice (kept across stage loads)
static bool swapped     = false; // Tails is in slot 0 now
static bool available = false, ready = false;
static int cooldown      = 0;
static int sonicJump     = -1;   // Sonic's player-1 jump ability, restored on the way back
static bool masquerade   = false;
static int swapCount     = 0;
static int timeSteps     = 0;    // steps since the stage timer started (test aid s123swap=)
static ObjectScript tailsScriptSaved;
static AnimationFile *p2AnimSaved = NULL;

static const int ANI_JUMPING = 10;

static bool SuperActive()
{
    if (ids.superLocal < 0 || ids.superLocal >= SCRIPTCODE_COUNT)
        return false;
    int s = scriptCode[ids.superLocal];
    return s == 1 || s == 2; // SUPERSTATE_SUPER, SUPERSTATE_FADEOUT / UNTRANSFORM
}

static bool Available()
{
    if (!ids.valid || Engine.gameMode != ENGINE_MAINGAME || activeStageList != STAGELIST_REGULAR)
        return false;
    Entity *a = &objectEntityList[0], *b = &objectEntityList[1];
    int p1Type = swapped ? ids.tTails : ids.tPlayer;
    return b->type == ids.tPlayer2 && b->values[16] == 1 && (a->type == p1Type || (a->type != ids.tPlayer && a->type != ids.tTails));
}

static int notReady = 0; // why not (test probe): 1 stage, 2 types, 3 player 1 control, 4 player 1 collisions, 5 sidekick,
                          // 6 states, 7 super, 8 cooldown, 9 sidekick off screen

static bool Ready()
{
    notReady = 1;
    if (!available || stageMode != STAGEMODE_NORMAL || !timeEnabled || Engine.masterPaused)
        return false;
    Entity *a = &objectEntityList[0], *b = &objectEntityList[1];
    notReady = 2;
    if (a->type != (swapped ? ids.tTails : ids.tPlayer) || b->type != ids.tPlayer2 || b->values[16] != 1)
        return false; // debug mode, a death event, ...
    notReady = 3;
    if (a->controlMode != CONTROLMODE_NORMAL)
        return false; // no control (cutscenes, the act end)
    notReady = 4;
    if (!a->tileCollisions || !a->objectInteractions || a->values[34])
        return false; // in a tube / transport, dying, transforming
    notReady = 5;
    if (!b->tileCollisions || !b->objectInteractions || b->values[34])
        return false; // dying, flying in
    notReady = 6;
    if (a->state == ids.stCarried || a->state == ids.stDeath || b->state == ids.stDeath || b->state == ids.stFlyIn)
        return false;
    notReady = 7;
    if (SuperActive())
        return false;
    notReady = 9;
    // the sidekick is on screen (taking over a character far away would move the camera there)
    int bx = (b->xpos >> 16) - xScrollOffset, by = (b->ypos >> 16) - yScrollOffset;
    if (bx < -16 || bx > SCREEN_XSIZE + 16 || by < -16 || by > SCREEN_YSIZE + 16)
        return false;
    notReady = 8;
    if (cooldown > 0)
        return false;
    notReady = 0;
    return true;
}

static void ClearInput(Entity *e) { e->up = e->down = e->left = e->right = e->jumpPress = e->jumpHold = 0; }

static void DoSwap()
{
    Entity *a = &objectEntityList[0], *b = &objectEntityList[1];
    Entity was0 = *a, was1 = *b;
    *a = was1;
    *b = was0;
    // the player's part stays in the slot: rings, speed shoes, invincibility, debug selection, fly-carry timer, shield,
    // sidekick flag and the sidekick's AI state; the control mode too
    static const int keep[] = { 0, 6, 7, 16, 17, 36, 37, 43, 44, 45, 46, 47 };
    for (unsigned k = 0; k < sizeof(keep) / sizeof(keep[0]); ++k) {
        a->values[keep[k]] = was0.values[keep[k]];
        b->values[keep[k]] = was1.values[keep[k]];
    }
    a->controlMode = was0.controlMode;
    b->controlMode = was1.controlMode;
    b->type        = ids.tPlayer2;

    ObjectScript *tailsScript = &objectScriptList[ids.tTails], *p2Script = &objectScriptList[ids.tPlayer2];
    if (!swapped) {
        // Tails becomes player 1: a "Tails Object" with player 1's flight, drawn with the sidekick's animations and tail frames
        a->type        = ids.tTails;
        sonicJump      = was0.values[32];
        a->values[32]  = ids.fnDblJumpTails;
        b->values[32]  = ids.fnNone;
        tailsScriptSaved         = *tailsScript;
        p2AnimSaved              = p2Script->animFile;
        tailsScript->animFile        = p2Script->animFile;
        tailsScript->frameListOffset = p2Script->frameListOffset;
        tailsScript->frameCount      = p2Script->frameCount;
        tailsScript->spriteSheetID   = p2Script->spriteSheetID;
        p2Script->animFile           = objectScriptList[ids.tPlayer].animFile; // Sonic's
    }
    else {
        a->type       = ids.tPlayer;
        a->values[32] = sonicJump >= 0 ? sonicJump : a->values[32];
        b->values[32] = ids.fnTailsAIJump;
        *tailsScript       = tailsScriptSaved;
        p2Script->animFile = p2AnimSaved;
    }
    swapped = !swapped;

    // the sidekick: a fresh start of its input function; standing still means no input at all
    b->values[43] = 0; // respawn timer
    b->values[45] = 0; // auto jump timer
    bool still    = swapped && sidekickMode == S123_SIDEKICK_STILL;
    b->values[44] = still ? ids.fnNone : ids.fnAIFollow;
    if (still)
        ClearInput(b);
    a->visible = 1;
    b->visible = 1;
    // speed shoes went with the slot, being underwater with the character: the game's own physics for both
    S123_CallScriptFunction(ids.fnPhysics, 0);
    S123_CallScriptFunction(ids.fnPhysics, 1);
    // the camera's jump offset belongs to the character now in slot 0
    cameraAdjustY = a->animation == ANI_JUMPING ? a->values[30] : 0;
    cooldown      = 10;
    ++swapCount;
    printf("sonic123: sidekick switch: you control %s now (Sonic %s)\n", swapped ? "Tails" : "Sonic",
           swapped ? (sidekickMode == S123_SIDEKICK_STILL ? "stands still" : "follows you") : "is player 1");
}

void S123_SidekickStageLoad()
{
    // ClearScriptData resets the scripts' animation files and frames; the stage builds both players fresh (Sonic in slot 0)
    ids.tried   = false;
    ids.valid   = false;
    swapped     = false;
    masquerade  = false;
    available   = ready = false;
    cooldown    = 0;
    timeSteps   = 0;
    if (activeStageList == STAGELIST_PRESENTATION)
        wantSwapped = false; // back to the menus: start the next game as Sonic
}

void S123_SidekickStep()
{
    int v;
    if ((v = reqMode.exchange(-1)) >= 0 && v != sidekickMode) {
        sidekickMode = v;
        printf("sonic123: sidekick mode %s\n", v == S123_SIDEKICK_STILL ? "stands still" : "AI");
        if (swapped) {
            Entity *b     = &objectEntityList[1];
            bool still    = sidekickMode == S123_SIDEKICK_STILL;
            b->values[44] = still ? ids.fnNone : ids.fnAIFollow;
            if (still)
                ClearInput(b);
        }
    }
    if (argMode >= 0) {
        sidekickMode = argMode;
        argMode      = -1;
    }
    if (Engine.gameMode != ENGINE_MAINGAME) {
        reqSwap.store(0);
        available = ready = false;
        return;
    }
    if (!ids.tried && stageMode == STAGEMODE_NORMAL)
        FindIds();
    if (cooldown > 0)
        --cooldown;
    timeSteps = timeEnabled ? timeSteps + 1 : 0;

    available = Available();
    ready     = available && Ready();
    int req   = reqSwap.exchange(0);
    if (argSwapAt >= 0 && timeSteps == argSwapAt) { // test aid: swap that many steps after the timer starts (first stage)
        req       = 1;
        argSwapAt = -1;
    }
    if (argRings >= 0 && timeSteps == 1 && ids.valid) // test aid: rings at every stage start (tests survive a badnik)
        objectEntityList[0].values[0] = argRings;
    if (req && ready) {
        wantSwapped = !swapped;
        DoSwap();
    }
    else if (!req && ready && wantSwapped != swapped && timeEnabled) {
        DoSwap(); // after a stage load: Tails again
    }
    else if (req) {
        printf("sonic123: sidekick switch not possible now (%d)\n", notReady);
    }
}

void S123_SidekickPreUpdate(int slot)
{
    // the sidekick script follows (and respawns next to) a leader of type "Player Object" only
    if (slot == 1 && swapped && objectEntityList[0].type == ids.tTails) {
        objectEntityList[0].type = ids.tPlayer;
        masquerade               = true;
    }
}

void S123_SidekickPostUpdate(int slot)
{
    if (slot != 1 || !swapped)
        return;
    if (masquerade) {
        if (objectEntityList[0].type == ids.tPlayer)
            objectEntityList[0].type = ids.tTails;
        masquerade = false;
    }
    Entity *b = &objectEntityList[1];
    if (b->type != ids.tPlayer2)
        return;
    if (b->state == ids.stFlyIn) {
        // Sonic has no flying animation: curled up while he comes back
        b->animation = b->prevAnimation = ANI_JUMPING;
    }
    else if (sidekickMode == S123_SIDEKICK_STILL) {
        // standing still: no input function (the fly-in ends with the follow AI) and no input (the fly-in state copies
        // player 1's delayed input)
        if (b->values[44] != ids.fnNone)
            b->values[44] = ids.fnNone;
        ClearInput(b);
    }
}

bool S123_SidekickAvailable() { return available; }
bool S123_SidekickReady() { return ready; }
bool S123_SidekickSwapped() { return swapped; }

int S123_SidekickInfo(int what)
{
    Entity *b = &objectEntityList[1];
    switch (what) {
        case 0: return (available ? 1 : 0) | (ready ? 2 : 0) | (swapped ? 4 : 0) | (wantSwapped ? 8 : 0) | (ids.valid ? 16 : 0);
        case 1: return swapCount;
        case 2: return objectEntityList[0].propertyValue; // character in slot 0 (0 Sonic, 1 Tails)
        case 3: return b->xpos >> 16;
        case 4: return b->ypos >> 16;
        case 5: return b->propertyValue;
        case 6: return xScrollOffset + SCREEN_CENTERX; // camera centre
        case 7: return yScrollOffset + SCREEN_CENTERY;
        case 8: return objectEntityList[0].values[0]; // rings
        case 9: return sidekickMode;
        case 10: return b->state == ids.stFlyIn;
        case 11: return objectEntityList[0].type == ids.tTails ? 1 : objectEntityList[0].type == ids.tPlayer ? 0 : -1;
        case 12: return b->values[44] == ids.fnNone ? 1 : b->values[44] == ids.fnAIFollow ? 2 : 3; // sidekick input: none / AI / other
        case 13: return b->up | b->down << 1 | b->left << 2 | b->right << 3 | b->jumpPress << 4 | b->jumpHold << 5;
        case 14: return notReady;
        default: return 0;
    }
}

// ---------------------------------------------------------------- web / Android entry points
#ifdef __EMSCRIPTEN__
extern "C" {
EMSCRIPTEN_KEEPALIVE void s123_swap_character() { S123_SwapCharacter(); }
EMSCRIPTEN_KEEPALIVE void s123_set_sidekick_mode(int mode) { S123_SetSidekickMode(mode); }
EMSCRIPTEN_KEEPALIVE int s123_sidekick_info(int what) { return S123_SidekickInfo(what); }
}
#endif

#if RETRO_PLATFORM == RETRO_ANDROID
extern "C" {
JNIEXPORT void JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeSwapCharacter(JNIEnv *, jclass) { S123_SwapCharacter(); }
JNIEXPORT void JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeSetSidekickMode(JNIEnv *, jclass, jint mode) { S123_SetSidekickMode(mode); }
}
#endif

#endif

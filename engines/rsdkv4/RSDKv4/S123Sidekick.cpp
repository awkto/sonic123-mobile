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
//   - Sonic coming back (respawn after being off screen for 4 s, or after dying; #31): instead of the sidekick's fly-in he falls
//     in from above the screen at the player's x, through the level (no collisions) down to the player's height, then
//     lands with the game's own air state and animations. (While player 1 dies he keeps the curled-up fly-in.)
//   - Carrying Sonic (#32): the game's carry (Player_HandleFlyCarry) only lets the sidekick Tails carry player 1. With
//     Tails as player 1, the engine does the same with the roles swapped: while Tails flies and Sonic touches the spot
//     below him (the game's grab box), Sonic hangs on and is moved along with tile collisions (the carried character's
//     movement, as in the script); the AI Sonic jumps up into Tails' arms when Tails flies above him. He lets go when Tails
//     stops flying (lands, gets hurt), when the player presses down + jump, or when he bumps into something; then 30
//     frames without a catch (the game's flyCarryTimer). Tails shows his lift animations meanwhile.
//   - HUD and act end (#38): while you play Tails, the HUD's life icon / name and the act results ("TAILS GOT THROUGH")
//     are drawn as for Tails (their scripts read stage.playerListPos; the act results' frames come from its own startup
//     run once more with the Tails value).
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
static std::atomic<int> noAssist(0); // #47
static std::atomic<int> flightCancel(0); // #87
static int argTraceFlight = 0;
static bool TraceFlight() { return argTraceFlight || getenv("S123_TRACE_FLIGHT"); } // test aid: env S123_TRACE_FLIGHT, or the argument s123traceflight=1 (Android)

void S123_SwapCharacter() { reqSwap.fetch_add(1); }
void S123_SetNoFlightAssist(int on) { noAssist.store(on ? 1 : 0); }
int S123_NoFlightAssist() { return noAssist.load(); }
void S123_SetFlightCancel(int on) { flightCancel.store(on ? 1 : 0); }
int S123_FlightCancel() { return flightCancel.load(); }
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
    else if (!strncmp(a, "s123noflightassist=", 19))
        noAssist.store(atoi(a + 19) ? 1 : 0);
    else if (!strncmp(a, "s123traceflight=", 16))
        argTraceFlight = atoi(a + 16);
    else if (!strncmp(a, "s123flightcancel=", 17))
        flightCancel.store(atoi(a + 17) ? 1 : 0);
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
    // sonic123 (#31, #32)
    int stAir;          // Player_State_Air (the fly-in's end state)
    int stFly;          // Player_State_Fly (Player_State_Carried checks the carrier for it)
    int grabStates[8];  // the states Player_HandleFlyCarry may catch a character in (Ground, Roll, Air, RollJump, LookUp, Crouch)
    int grabStateCount;
    int aniWalk, aniJump, aniHang;                                       // Sonic's (sidekick) animations
    int aniFly, aniFlyTired, aniSwim, aniSwimTired;                      // Tails'
    int aniLiftUp, aniLiftDown, aniLiftTired, aniSwimLift;
    int aniTailsJump;   // Tails' own "Jumping" (flight cancel, #87)
    bool carry;         // everything for #32 found
    // sonic123 (#38)
    int tHud, tActFinish;
};
static SidekickIds ids;

static int opCall, opEqual, opIfEqual, opIfNotEqual, opCheckEqual, opCheckNotEqual, varState, varValue32, varValue44, varLocal;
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

// sonic123 (#31, #32): an animation of an animation file by its name (-1 if not there)
static int AnimByName(AnimationFile *af, const char *name)
{
    for (int i = 0; af && i < af->animCount; ++i)
        if (!strcmp(animationList[af->aniListOffset + i].name, name))
            return i;
    return -1;
}

static int AnimFrames(AnimationFile *af, int anim)
{
    return af && anim >= 0 && anim < af->animCount ? animationList[af->aniListOffset + anim].frameCount : 0;
}

static void PrepareActFinish();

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
    opCheckEqual    = S123_ScriptOpcode("CheckEqual");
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

    // sonic123 (#31): the fly-in ends in Player_State_Air (its only state change)
    Walk(FnStart(ids.stFlyIn), [&](const S123ScriptOp &op) {
        if (op.opcode == opEqual && IsVar(op.args[0], varState) && op.args[0].arrMode == 0 && IsConst(op.args[1])) {
            ids.stAir = op.args[1].value;
            return false;
        }
        return true;
    });
    // sonic123 (#32): Player_State_Carried starts with "if player[1].state != Player_State_Fly"
    Walk(FnStart(ids.stCarried), [&](const S123ScriptOp &op) {
        if (op.opcode == opIfNotEqual && IsSlotVar(op.args[1], varState, 1) && IsConst(op.args[2])) {
            ids.stFly = op.args[2].value;
            return false;
        }
        return true;
    });
    // Player_HandleFlyCarry: the function that sets player[0].state = Player_State_Carried; the states it checks player 1 for
    ids.grabStateCount = 0;
    for (int f = 0; f < FUNCTION_COUNT && ids.grabStateCount == 0 && ids.stCarried >= 0; ++f) {
        bool setsCarried = false;
        Walk(FnStart(f), [&](const S123ScriptOp &op) {
            if (op.opcode == opEqual && IsSlotVar(op.args[0], varState, 0) && IsConst(op.args[1]) && op.args[1].value == ids.stCarried)
                setsCarried = true;
            return !setsCarried;
        });
        if (!setsCarried || f == ids.stCarried)
            continue;
        Walk(FnStart(f), [&](const S123ScriptOp &op) {
            if (op.opcode == opCheckEqual && IsSlotVar(op.args[0], varState, 0) && IsConst(op.args[1]) && ids.grabStateCount < 8
                && op.args[1].value != ids.stCarried)
                ids.grabStates[ids.grabStateCount++] = op.args[1].value;
            return true;
        });
    }
    AnimationFile *sonicAnims = objectScriptList[ids.tPlayer].animFile, *tailsAnims = objectScriptList[ids.tPlayer2].animFile;
    ids.aniWalk      = AnimByName(sonicAnims, "Walking");
    ids.aniJump      = AnimByName(sonicAnims, "Jumping");
    ids.aniHang      = AnimByName(sonicAnims, "Hanging");
    ids.aniFly       = AnimByName(tailsAnims, "Flying");
    ids.aniFlyTired  = AnimByName(tailsAnims, "Flying Tired");
    ids.aniSwim      = AnimByName(tailsAnims, "Swimming");
    ids.aniSwimTired = AnimByName(tailsAnims, "Swimming Tired");
    ids.aniLiftUp    = AnimByName(tailsAnims, "Fly Lift Up");
    ids.aniLiftDown  = AnimByName(tailsAnims, "Fly Lift Down");
    ids.aniLiftTired = AnimByName(tailsAnims, "Fly Lift Tired");
    ids.aniSwimLift  = AnimByName(tailsAnims, "Swim Lift");
    ids.aniTailsJump = AnimByName(tailsAnims, "Jumping");
    if (ids.aniTailsJump < 0)
        ids.aniTailsJump = ids.aniJump;
    ids.carry = ValidFn(ids.stFly) && ValidFn(ids.stAir) && ids.grabStateCount > 0 && ids.aniHang >= 0 && ids.aniJump >= 0 && ids.aniFly >= 0
                && ids.aniLiftUp >= 0;
    ids.tHud       = TypeID("HUD");
    ids.tActFinish = TypeID("ActFinish");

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
           "death %d, fly-in %d, super local[%d]; air %d, fly %d, %d grab states, carry %s, hud %d, act finish %d)\n",
           ids.valid ? "ready" : "unavailable: the scripts are not as expected", ids.tPlayer, ids.tPlayer2, ids.tTails, ids.fnPhysics,
           ids.fnAIFollow, ids.fnNone, ids.fnTailsAIJump, ids.fnDblJumpTails, ids.fnRespawn, ids.stCarried, ids.stDeath, ids.stFlyIn,
           ids.superLocal, ids.stAir, ids.stFly, ids.grabStateCount, ids.carry ? "ready" : "off", ids.tHud, ids.tActFinish);
    if (ids.valid)
        PrepareActFinish();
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

// sonic123 (#31): Sonic falling back in
static bool fallIn = false;
// sonic123 (#32): Sonic carried by Tails
enum { CARRY_NONE, CARRY_JUMP, CARRY_HELD };
static int carry          = CARRY_NONE;
static int carryTimer     = 0;  // frames without a catch after a release (the game's flyCarryTimer: 30)
static int jumpInFrames   = 0;
static int carryCount     = 0;  // test probe
static int tailsAnimSaved = -1, tailsFrameSaved = 0;
// sonic123 (#38): the act results' frames as for Tails
static int finishOffsetSonic = -1, finishOffsetTails = -1;

static const int PLAYER_TAILS_A = 1; // stage.playerListPos of Tails alone (the 2013 scripts' PLAYER_TAILS_A)

// Runs the act results' startup once more with Tails as the player (its frames depend on stage.playerListPos); the new frames
// are appended to the script frames and used while you play Tails. Stage loads clear them with all the others.
static void PrepareActFinish()
{
    finishOffsetSonic = finishOffsetTails = -1;
    if (ids.tActFinish <= 0)
        return;
    ObjectScript *os = &objectScriptList[ids.tActFinish];
    if (scriptCode[os->eventStartup.scriptCodePtr] <= 0 || scriptFrameCount + 64 >= SPRITEFRAME_COUNT)
        return;
    Entity savedEntity = objectEntityList[TEMPENTITY_START];
    ScriptEngine savedEng = scriptEng;
    int savedPos = objectEntityPos, savedType = curObjectType, savedList = playerListPos;
    int savedOffset = os->frameListOffset, savedCount = os->frameCount, savedSheet = os->spriteSheetID;

    objectEntityPos                        = TEMPENTITY_START;
    curObjectType                          = ids.tActFinish;
    objectEntityList[TEMPENTITY_START].type = ids.tActFinish;
    playerListPos                          = PLAYER_TAILS_A;
    int first                              = scriptFrameCount;
    ProcessScript(os->eventStartup.scriptCodePtr, os->eventStartup.jumpTablePtr, EVENT_SETUP);
    int count = scriptFrameCount - first;

    playerListPos                    = savedList;
    curObjectType                    = savedType;
    objectEntityPos                  = savedPos;
    scriptEng                        = savedEng;
    objectEntityList[TEMPENTITY_START] = savedEntity;
    os->frameListOffset              = savedOffset;
    os->frameCount                   = savedCount;
    os->spriteSheetID                = savedSheet;
    if (count != savedCount) {
        printf("sonic123: act results as Tails: %d frames, not %d: off\n", count, savedCount);
        scriptFrameCount = first;
        return;
    }
    finishOffsetSonic = savedOffset;
    finishOffsetTails = first;
}

static void ApplyActFinishFrames()
{
    if (ids.tActFinish > 0 && finishOffsetTails >= 0)
        objectScriptList[ids.tActFinish].frameListOffset = swapped ? finishOffsetTails : finishOffsetSonic;
}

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
    if (fallIn || carry != CARRY_NONE)
        return false; // sonic123 (#31, #32): falling back in, jumping into Tails' arms or carried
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
    fallIn         = false;
    carry          = CARRY_NONE;
    carryTimer     = 0;
    tailsAnimSaved = -1;
    ApplyActFinishFrames(); // #38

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
    fallIn      = false;
    carry       = CARRY_NONE;
    carryTimer  = 0;
    tailsAnimSaved    = -1;
    finishOffsetSonic = finishOffsetTails = -1;
    available   = ready = false;
    cooldown    = 0;
    timeSteps   = 0;
    if (activeStageList == STAGELIST_PRESENTATION)
        wantSwapped = false; // back to the menus: start the next game as Sonic
}

static bool TailsFlying(const Entity *a);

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
    // sonic123 (#47): no flight assist. The CPU Tails (slot 1) flies in play by his own jump ability (Player2_Action_DblJumpTailsAI), which is
    // what lets him follow in the air and carry player 1; the do-nothing function replaces it, so he walks and jumps only. His respawn
    // (the script's fly-in state after being left behind) is a state of its own and stays as the game has it.
    // Tails as player 1 (alone, or after the switch) has another ability and is not touched.
    {
        // live switch (#67): put the CPU Tails' own ability back when the option is turned off (not while Sonic is the sidekick)
        static bool replaced = false;
        if (swapped)
            replaced = false;
        if (ids.valid && noAssist.load() && objectEntityList[1].values[32] == ids.fnTailsAIJump) {
            objectEntityList[1].values[32] = ids.fnNone;
            replaced = true;
        }
        else if (ids.valid && !noAssist.load() && replaced && !swapped) {
            if (objectEntityList[1].values[32] == ids.fnNone)
                objectEntityList[1].values[32] = ids.fnTailsAIJump;
            replaced = false;
        }
        if (!ids.valid)
            replaced = false;
    }
    if (ids.valid && TraceFlight()) { // test aid: player 1's flight / jump ability and the CPU sidekick's fly-in and flight, on every change
        static int lastFly = -1, lastAbility = -2, lastFlyIn = -1, lastAbility2 = -2;
        int fly = TailsFlying(&objectEntityList[0]), ability = objectEntityList[0].values[32], flyIn = (objectEntityList[1].state == ids.stFlyIn) | (objectEntityList[1].state == ids.stFly) << 1;
        int ability2 = objectEntityList[1].values[32];
        if (fly != lastFly || ability != lastAbility || flyIn != lastFlyIn || ability2 != lastAbility2)
            printf("sonic123: flight trace: flying %d, jump ability %d (flight %d, none %d), y %d, type %d; sidekick fly-in/flying bits %d, sidekick ability %d (CPU flight %d)\n", fly, ability, ids.fnDblJumpTails,
                   ids.fnNone, objectEntityList[0].ypos >> 16, objectEntityList[0].type, flyIn, ability2, ids.fnTailsAIJump);
        lastFly = fly;
        lastAbility = ability;
        lastFlyIn = flyIn;
        lastAbility2 = ability2;
    }
}

// ---------------------------------------------------------------- sonic123 (#31): Sonic falls back in
static int RestoredInput() { return sidekickMode == S123_SIDEKICK_STILL ? ids.fnNone : ids.fnAIFollow; }

// the sidekick script just started its fly-in (respawn): Sonic falls in from above the screen at player 1's x instead
static void StartFallIn(Entity *a, Entity *b)
{
    b->state          = ids.stAir;
    b->xpos           = a->xpos;
    b->ypos           = (yScrollOffset - 48) << 16;
    b->xvel = b->yvel = b->speed = 0;
    b->gravity        = 1; // GRAVITY_AIR
    b->tileCollisions = 0; // through the level down to player 1's height
    b->objectInteractions = 0;
    b->controlLock    = 0;
    b->angle = b->rotation = 0;
    b->collisionPlane = a->collisionPlane;
    b->direction      = a->direction;
    b->animation      = ids.aniWalk;
    b->visible        = 1;
    b->values[43]     = 0;           // respawn timer
    b->values[44]     = ids.fnNone;  // no input while falling
    ClearInput(b);
    fallIn = true;
}

static void UpdateFallIn(Entity *a, Entity *b, bool post)
{
    if (b->state != ids.stAir) { // something else took over (player 1 died: the fly-in again, ...)
        b->tileCollisions = b->objectInteractions = 1;
        fallIn = false;
        return;
    }
    if (!post) {
        // drift towards player 1's x
        int dx  = (a->xpos - b->xpos) >> 3;
        b->xvel = dx > 0x80000 ? 0x80000 : dx < -0x80000 ? -0x80000 : dx;
        ClearInput(b);
        return;
    }
    b->animation = ids.aniWalk;
    // at player 1's height: the level's collisions again, and his input; he lands with the game's own states
    if (b->ypos >= a->ypos - 0x100000 || a->type != ids.tTails || a->state == ids.stDeath) {
        b->tileCollisions = b->objectInteractions = 1;
        b->values[44]     = RestoredInput();
        fallIn            = false;
    }
}

// ---------------------------------------------------------------- sonic123 (#32): Tails carries Sonic
static bool TailsFlying(const Entity *a) { return a->type == ids.tTails && a->state == ids.stFly && a->gravity == 1; }

static bool GrabState(int st)
{
    for (int i = 0; i < ids.grabStateCount; ++i)
        if (ids.grabStates[i] == st)
            return true;
    return false;
}

static void EndCarry(Entity *b, int timer)
{
    b->values[44] = RestoredInput();
    carry         = CARRY_NONE;
    carryTimer    = timer;
}

static void ReleaseSonic(Entity *b, bool jumpOff)
{
    // as Player_State_Carried: down + jump is a small jump off, otherwise he just drops
    b->state   = ids.stAir;
    b->gravity = 1;
    b->xvel = b->yvel = 0;
    if (jumpOff) {
        b->yvel      = b->values[25] == 0x3800 ? -0x40000 : -0x20000; // gravityStrength: 0x3800 out of water
        b->animation = ids.aniJump;
    }
    EndCarry(b, 30);
}

static int carryX, carryY;

static void UpdateCarry(Entity *a, Entity *b)
{
    if (carryTimer > 0)
        --carryTimer;

    if (carry == CARRY_HELD) {
        bool jumpOff = a->down && a->jumpPress;
        if (b->state != ids.fnNone) {
            EndCarry(b, 30); // hurt, dying, grabbed by an object, ...
        }
        else if (!TailsFlying(a) || jumpOff) {
            ReleaseSonic(b, jumpOff);
        }
        else {
            // moved along by his own movement with tile collisions (as Player_HandleFlyCarry moves player 1)
            carryX        = a->xpos & 0xFFFF0000;
            carryY        = (a->ypos & 0xFFFF0000) + 0x1F0000;
            b->xpos      &= 0xFFFF0000;
            b->ypos      &= 0xFFFF0000;
            b->xvel       = carryX - b->xpos;
            b->yvel       = carryY - b->ypos;
            b->speed      = a->speed;
            b->gravity    = 1;
            b->direction  = a->direction;
            b->animation  = ids.aniHang;
            b->collisionPlane = a->collisionPlane;
            ClearInput(b);
        }
        return;
    }

    bool sonicFree = b->type == ids.tPlayer2 && !fallIn && b->tileCollisions && b->objectInteractions && !b->values[34] && GrabState(b->state);
    if (carry == CARRY_JUMP) {
        // the AI Sonic jumping up into Tails' arms: hold jump, steer under Tails
        ++jumpInFrames;
        bool missed = b->yvel > 0 && b->ypos > a->ypos + 0x400000;
        if (!TailsFlying(a) || !sonicFree || sidekickMode == S123_SIDEKICK_STILL || jumpInFrames > 90 || (jumpInFrames > 4 && b->gravity == 0)
            || missed) {
            EndCarry(b, 60);
        }
        else {
            ClearInput(b);
            b->jumpHold = 1;
            int dx      = a->xpos - b->xpos;
            b->right    = dx > 0x40000;
            b->left     = dx < -0x40000;
        }
    }
    else if (carryTimer == 0 && sidekickMode == S123_SIDEKICK_AI && sonicFree && TailsFlying(a) && b->gravity == 0) {
        // Tails flies above Sonic, within a jump: jump into his arms
        int dx = abs(a->xpos - b->xpos), dy = b->ypos - a->ypos;
        if (dx < 0x300000 && dy > 0x280000 && dy < 0x700000 && a->yvel <= 0x20000) {
            carry        = CARRY_JUMP;
            jumpInFrames = 0;
            b->values[44] = ids.fnNone; // the input is ours now
            ClearInput(b);
            b->jumpPress = b->jumpHold = 1;
            b->right     = a->xpos - b->xpos > 0x40000;
            b->left      = a->xpos - b->xpos < -0x40000;
        }
    }

    // the catch (Player_HandleFlyCarry with the roles swapped): Sonic touches the spot below flying Tails
    if (carryTimer > 0 || !sonicFree || !TailsFlying(a) || b->down)
        return;
    if (b->gravity == 0 && a->yvel > 0)
        return; // a standing character is caught only while Tails does not go down (as the script)
    int dx = a->xpos - b->xpos, dy = a->ypos + 0x1F0000 - b->ypos;
    if (b->animation == ids.aniJump)
        dy += 0x50000;
    bool reach = carry == CARRY_JUMP ? (abs(dx) <= 0xC0000 && dy >= -0x100000 && dy <= 0x80000) : (abs(dx) <= 0x80000 && abs(dy) <= 0x80000);
    if (!reach)
        return;
    b->state     = ids.fnNone; // a state that does nothing: the carry moves him
    b->animation = ids.aniHang;
    b->xpos      = (a->xpos & 0xFFFF0000);
    b->ypos      = (a->ypos & 0xFFFF0000) + 0x1F0000;
    b->xvel = b->yvel = b->speed = 0;
    b->gravity    = 1;
    b->direction  = a->direction;
    b->values[44] = ids.fnNone;
    ClearInput(b);
    carryX = b->xpos;
    carryY = b->ypos;
    carry  = CARRY_HELD;
    ++carryCount;
    PlaySfxByName("Catch", 0);
}

// Tails shows his lift animations while carrying (the script picks them only when the sidekick Tails carries player 1)
static int LiftAnim(const Entity *a)
{
    int an = a->animation;
    if (an == ids.aniFly)
        return a->yvel < 0 ? ids.aniLiftUp : (ids.aniLiftDown >= 0 ? ids.aniLiftDown : ids.aniLiftUp);
    if (an == ids.aniFlyTired && ids.aniLiftTired >= 0)
        return ids.aniLiftTired;
    if ((an == ids.aniSwim || an == ids.aniSwimTired) && an >= 0 && ids.aniSwimLift >= 0)
        return ids.aniSwimLift;
    return -1;
}

// ---------------------------------------------------------------- sonic123 (#87): Tails flight cancel
// The Tails the player controls (type TailsObject in slot 0) flies from his jump ability (entity value 32 = ids.fnDblJumpTails, called while he is
// in the air and curled). With the option on, Down + Jump while he flies puts him back in the air state with his jump animation, and his ability is
// the do-nothing function until he is on the ground again, so he falls with the normal jump physics and cannot start a new flight. Down held in the
// air also keeps the ability off, so Down + Jump does not start a flight in the first place. The slot's own ability is put back on landing and when
// the option is turned off. Off (the default) touches nothing.
static bool fcOwned = false, fcLatched = false; // we replaced his ability / he cancelled and has not landed yet

static void FlightCancelPre(Entity *a)
{
    if (!ids.valid)
        return;
    bool on  = flightCancel.load() != 0 && a->type == ids.tTails && Engine.gameMode == ENGINE_MAINGAME;
    bool air = a->gravity == 1;
    if (!air)
        fcLatched = false;
    bool block = on && air && (fcLatched || (a->down && a->state != ids.stFly));
    if (block && !fcOwned && a->values[32] == ids.fnDblJumpTails) {
        a->values[32] = ids.fnNone;
        fcOwned       = true;
    }
    else if (!block && fcOwned) {
        if (a->values[32] == ids.fnNone && a->type == ids.tTails)
            a->values[32] = ids.fnDblJumpTails;
        fcOwned = false;
    }
}

static void FlightCancelPost(Entity *a)
{
    if (!ids.valid || !flightCancel.load() || !TailsFlying(a) || !a->down || !a->jumpPress)
        return;
    a->state = ids.stAir;
    if (ids.aniTailsJump >= 0)
        a->animation = ids.aniTailsJump;
    a->frame = 0;
    if (a->values[32] == ids.fnDblJumpTails) {
        a->values[32] = ids.fnNone;
        fcOwned       = true;
    }
    fcLatched = true;
    if (TraceFlight())
        printf("sonic123: flight cancel\n");
}

void S123_SidekickPreUpdate(int slot)
{
    if (slot == 0)
        FlightCancelPre(&objectEntityList[0]);
    if (!swapped)
        return;
    Entity *a = &objectEntityList[0], *b = &objectEntityList[1];
    if (slot == 0 && tailsAnimSaved >= 0) {
        // Tails' own flying animation back for his script (it continues frame and timer)
        a->animation = a->prevAnimation = tailsAnimSaved;
        a->frame     = tailsFrameSaved;
        tailsAnimSaved = -1;
    }
    if (slot != 1)
        return;
    if (b->type == ids.tPlayer2) {
        if (fallIn)
            UpdateFallIn(a, b, false);
        else if (ids.carry)
            UpdateCarry(a, b);
    }
    // the sidekick script follows (and respawns next to) a leader of type "Player Object" only
    if (objectEntityList[0].type == ids.tTails) {
        objectEntityList[0].type = ids.tPlayer;
        masquerade               = true;
    }
}

void S123_SidekickPostUpdate(int slot)
{
    if (slot == 0)
        FlightCancelPost(&objectEntityList[0]);
    if (!swapped)
        return;
    Entity *a = &objectEntityList[0], *b = &objectEntityList[1];
    if (slot == 0) {
        int lift = carry == CARRY_HELD ? LiftAnim(a) : -1;
        AnimationFile *af = objectScriptList[ids.tTails].animFile;
        if (lift >= 0 && AnimFrames(af, lift) > 0) {
            tailsAnimSaved  = a->animation;
            tailsFrameSaved = a->frame;
            a->animation = a->prevAnimation = lift;
            a->frame %= AnimFrames(af, lift);
        }
        return;
    }
    if (slot != 1)
        return;
    if (masquerade) {
        if (objectEntityList[0].type == ids.tPlayer)
            objectEntityList[0].type = ids.tTails;
        masquerade = false;
    }
    if (b->type != ids.tPlayer2)
        return;
    if (b->state == ids.stFlyIn) {
        if (ids.stAir >= 0 && ids.aniWalk >= 0 && a->type == ids.tTails && a->state != ids.stDeath && !fallIn) {
            StartFallIn(a, b); // #31
        }
        else {
            // player 1 is dying: Sonic has no flying animation, curled up while he comes back
            b->animation = b->prevAnimation = ANI_JUMPING;
        }
    }
    else if (fallIn) {
        UpdateFallIn(a, b, true);
    }
    else if (carry == CARRY_HELD) {
        // he bumped into something or landed: he lets go (as Player_HandleFlyCarry: the carried position differs)
        if ((b->xpos & 0xFFFF0000) != carryX || (b->ypos & 0xFFFF0000) != carryY || b->gravity == 0) {
            b->state = ids.stAir;
            EndCarry(b, 30);
        }
        b->xvel = b->yvel = 0;
        b->animation = ids.aniHang;
    }
    if (sidekickMode == S123_SIDEKICK_STILL && !fallIn && carry != CARRY_HELD && b->state != ids.stFlyIn) {
        // standing still: no input function (the fly-in ends with the follow AI) and no input (the fly-in state copies
        // player 1's delayed input)
        if (b->values[44] != ids.fnNone)
            b->values[44] = ids.fnNone;
        ClearInput(b);
    }
}

// sonic123 (#38): while you play Tails, the HUD and the act results are drawn for Tails (they read stage.playerListPos)
int S123_SidekickDrawBegin(int type)
{
    if (!swapped || type <= 0 || (type != ids.tHud && type != ids.tActFinish))
        return -1;
    int saved     = playerListPos;
    playerListPos = PLAYER_TAILS_A;
    return saved;
}

void S123_SidekickDrawEnd(int saved)
{
    if (saved >= 0)
        playerListPos = saved;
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
        case 10: return b->state == ids.stFlyIn || fallIn; // coming back (flying in, or falling in: #31)
        case 11: return objectEntityList[0].type == ids.tTails ? 1 : objectEntityList[0].type == ids.tPlayer ? 0 : -1;
        case 25: return b->values[32] == ids.fnNone ? 1 : b->values[32] == ids.fnTailsAIJump ? 2 : 0; // #67: the CPU Tails' jump ability: none / his flight / other
        case 26: return saveRAM[35]; // #67: Sonic 1's spin dash option
        case 27: return b->values[32]; // test probes #67
        case 28: return ids.fnNone;
        case 29: return ids.fnTailsAIJump;
        case 24: return objectEntityList[0].values[32] == ids.fnNone ? 1 : objectEntityList[0].values[32] == ids.fnDblJumpTails ? 2 : 0; // #47: player 1's jump ability: none / Tails' flight / other
        case 12: return b->values[44] == ids.fnNone ? 1 : b->values[44] == ids.fnAIFollow ? 2 : 3; // sidekick input: none / AI / other
        case 13: return b->up | b->down << 1 | b->left << 2 | b->right << 3 | b->jumpPress << 4 | b->jumpHold << 5;
        case 14: return notReady;
        case 15: return fallIn; // sonic123 (#31, #32, #38)
        case 16: return carry;
        case 17: return carryCount;
        case 18: return b->animation;
        case 19: return objectEntityList[0].animation;
        case 20: return TailsFlying(&objectEntityList[0]);
        case 21: return ids.carry;
        case 22: return finishOffsetTails >= 0 ? (objectScriptList[ids.tActFinish].frameListOffset == finishOffsetTails ? 2 : 1) : 0;
        case 23: { // the HUD is drawn as for Tails
            int saved = S123_SidekickDrawBegin(ids.tHud);
            S123_SidekickDrawEnd(saved);
            return saved >= 0;
        }
        default: return 0;
    }
}

// ---------------------------------------------------------------- web / Android entry points
#ifdef __EMSCRIPTEN__
extern "C" {
EMSCRIPTEN_KEEPALIVE void s123_swap_character() { S123_SwapCharacter(); }
EMSCRIPTEN_KEEPALIVE void s123_set_sidekick_mode(int mode) { S123_SetSidekickMode(mode); }
EMSCRIPTEN_KEEPALIVE void s123_set_no_flight_assist(int on) { S123_SetNoFlightAssist(on); }
EMSCRIPTEN_KEEPALIVE void s123_set_flight_cancel(int on) { S123_SetFlightCancel(on); }
EMSCRIPTEN_KEEPALIVE int s123_no_flight_assist() { return S123_NoFlightAssist(); }
EMSCRIPTEN_KEEPALIVE int s123_flight_cancel() { return S123_FlightCancel(); }
EMSCRIPTEN_KEEPALIVE int s123_sidekick_info(int what) { return S123_SidekickInfo(what); }
}
#endif

#if RETRO_PLATFORM == RETRO_ANDROID
extern "C" {
JNIEXPORT void JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeSwapCharacter(JNIEnv *, jclass) { S123_SwapCharacter(); }
JNIEXPORT void JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeSetSidekickMode(JNIEnv *, jclass, jint mode) { S123_SetSidekickMode(mode); }
JNIEXPORT void JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeSetNoFlightAssist(JNIEnv *, jclass, jint on) { S123_SetNoFlightAssist(on); }
JNIEXPORT void JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeSetFlightCancel(JNIEnv *, jclass, jint on) { S123_SetFlightCancel(on); }
}
#endif

#endif

#ifndef S123SIDEKICK_H
#define S123SIDEKICK_H
// sonic123 (#12): sidekick switch for Sonic & Tails (Sonic 1 and Sonic 2), see S123Sidekick.cpp.
//
// API for the platform layers (any thread; applied by the engine at its next step):
//   S123_SwapCharacter()        swap which character the player controls (ignored while a swap is not possible)
//   S123_SetSidekickMode(mode)  what Sonic does while you control Tails: S123_SIDEKICK_AI or S123_SIDEKICK_STILL (saved)
//   S123_GetState()             (S123Features.hpp) has S123_STATE_SWAP_AVAILABLE / _SWAP_READY / _SWAPPED

#if !RETRO_USE_ORIGINAL_CODE

enum S123SidekickModes {
    S123_SIDEKICK_AI    = 0, // Sonic follows you with the game's own sidekick AI (the one Tails uses)
    S123_SIDEKICK_STILL = 1, // Sonic stays where he is (he still flies back in next to you when left far behind, as Tails does)
};

void S123_SwapCharacter();
void S123_SetSidekickMode(int mode);
void S123_SetNoFlightAssist(int on); // sonic123 (#47): the CPU Tails never flies: no flight, no carrying, and he returns without the fly-in; Tails as player 1 flies as usual
int S123_NoFlightAssist();
void S123_SetFlightCancel(int on); // sonic123 (#87): Down + Jump while the Tails you play flies drops him into a normal fall (no new flight until he lands); 0 = the game as it was
int S123_FlightCancel();

// state for S123_GetState (S123Features.cpp)
bool S123_SidekickAvailable(); // playing Sonic & Tails in a zone: show the swap button
bool S123_SidekickReady();     // a swap would happen now
bool S123_SidekickSwapped();   // the player controls Tails

// settings.ini [sonic123] SidekickMode, KeySwap, PadSwap
class IniParser;
void S123_SidekickReadSettings(IniParser *ini);
void S123_SidekickWriteSettings(IniParser *ini);
bool S123_SidekickParseArgument(const char *arg); // test aids: s123sidekick=0|1, s123swap=<steps after the title card>, s123rings=N, s123noflightassist=0|1, s123flightcancel=0|1
bool S123_SidekickKey(int scancode);              // S123_EventWatch: the swap key / pad button (true if it was one)
bool S123_SidekickPad(int button);

// engine hooks
void S123_SidekickStep();               // S123_StepBegin: requests, the swap itself
void S123_SidekickStageLoad();          // a stage load (S123_StageLoad)
void S123_SidekickPreUpdate(int slot);  // ProcessObjects / ProcessFrozenObjects, around each object's update script
void S123_SidekickPostUpdate(int slot);
int S123_SidekickInfo(int what);        // test probe (web s123_info 20..)
int S123_SidekickDrawBegin(int type);   // sonic123 (#38): DrawObjectList, around each object's draw script (HUD / act results as Tails)
void S123_SidekickDrawEnd(int saved);

// Script.cpp: bytecode reading and calling a script function from the engine
#define S123_SCRIPTOP_ARGS (12)
struct S123ScriptArg {
    int kind;     // SCRIPTVAR_VAR 1, SCRIPTVAR_INTCONST 2, SCRIPTVAR_STRCONST 3
    int arrMode;  // VARARR_NONE 0 (this object), _ARRAY 1 (object[n]), _ENTNOPLUS1 2 (object[+n]), _ENTNOMINUS1 3 (object[-n])
    int arrIsVar; // the index is arrayPos<arrValue>
    int arrValue;
    int var;      // variable id (S123_ScriptVariable)
    int value;    // int constant
};
struct S123ScriptOp {
    int opcode; // S123_ScriptOpcode
    int count;
    S123ScriptArg args[S123_SCRIPTOP_ARGS];
};
int S123_ScriptOpcode(const char *name);   // "CallFunction", "Equal", "IfEqual", "CheckEqual", ... (-1 unknown)
int S123_ScriptVariable(const char *name); // "object.state", "object.value44", "local", ... (-1 unknown)
int S123_ScriptDecode(int ptr, S123ScriptOp *op);
bool S123_CallScriptFunction(int fn, int entityPos);

#endif

#endif

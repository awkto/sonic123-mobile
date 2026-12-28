#ifndef S123FEATURES_H
#define S123FEATURES_H
// sonic123: gameplay features shared by the web and Android builds (S123Features.cpp):
//   #6 fast-forward (hold / toggle, speed 2x..4x), #8 skip the end-of-act waiting, #7 zoom out (zone stages only).
//
// API for the platform layers (the Android activity through JNI, the web page through exported functions, keys and
// gamepad buttons inside the engine). Every setter may be called from any thread: requests are queued and applied by the
// engine at the start of its next frame.

#if !RETRO_USE_ORIGINAL_CODE

enum S123SkipModes {
    S123_SKIP_OFF   = 0, // the act end runs as in the original
    S123_SKIP_PRESS = 1, // Start or jump skips it (only Start while Sonic 1's sign post spins)
    S123_SKIP_AUTO  = 2, // skipped as soon as the player has no control
};

#define S123_ZOOM_COUNT  (3)  // 0 = the game's own view, 1 = 1.25x, 2 = 1.5x (width and height; 1.56x / 2.25x the area)
#define S123_FF_SPEED_MIN (2)
#define S123_FF_SPEED_MAX (8)

// state bits of S123_GetState() (for on-screen buttons)
enum S123StateBits {
    S123_STATE_FF_ACTIVE  = 1 << 0, // the game runs fast now (held or toggled, and in a stage)
    S123_STATE_FF_TOGGLED = 1 << 1, // the toggle is on
    S123_STATE_SKIPPING   = 1 << 2, // an act end is being skipped now
    S123_STATE_SKIPPABLE  = 1 << 3, // an act end is running and can be skipped (S123_SKIP_PRESS)
    S123_STATE_ZOOMED     = 1 << 4, // the screen is zoomed now (the level is in bits 8..11)
    // #12 sidekick switch (S123Sidekick.hpp)
    S123_STATE_SWAP_AVAILABLE = 1 << 5, // playing Sonic & Tails in a zone: show the swap button
    S123_STATE_SWAP_READY     = 1 << 6, // a swap would happen now (else the press is ignored: title card, act end, tubes, ...)
    S123_STATE_SWAPPED        = 1 << 7, // the player controls Tails (Sonic is the sidekick)
    S123_STATE_SIDEKICK_STILL = 1 << 16, // the setting: Sonic stands still (else he follows with the AI)
    S123_STATE_BOSS           = 1 << 17, // the boss latch is on: the player came near a boss of this stage (stays on until the next stage load)
    S123_STATE_ZOOM_LOCKED    = 1 << 18, // the zoom is held at the default view for it (S123_STATE_BOSS and zoom in boss fights off)
};

// ---- public API ----
void S123_SetFastForwardHeld(bool held);  // an on-screen "hold" button (ORed with the keys / pad buttons)
void S123_SetFastForwardToggle(int on);   // 1 on, 0 off, -1 flip
void S123_SetFastForwardSpeed(int speed); // 2..8 (the settings offer 2, 3, 4)
void S123_SetSkipMode(int mode);          // S123SkipModes
void S123_RequestSkip();                  // as pressing Start during an act end (on-screen button)
void S123_SetZoom(int level);             // 0..S123_ZOOM_COUNT-1, used in zone stages
void S123_SetJumpVolume(int percent);    // 0..100: share of the sound effect volume for the jump sound (Jump.wav) only; any thread, applies at once
int S123_JumpVolume();                   // current share (audio thread)
bool S123_IsJumpSfx(const char *sfxFile, const char *sfxName); // the sound file is Jump.wav, or the script's name for it is Jump
void S123_SetMusicVolume(int percent);   // 0..100: engine music volume (settings.ini [Audio] BGMVolume, saved at once); any thread, applied next frame
void S123_SetSfxVolume(int percent);     // 0..100: engine sound effect volume ([Audio] SFXVolume); the jump volume scales on top of it
int S123_GetEmeralds();                  // #66: the live emerald bitmask (bit i = emerald i): the script global specialStage.emeralds
void S123_SetSpindash(int on);           // #67: Sonic 1: the game's own spin dash option (save RAM value 35), 0 off / 1 on; any thread, kept for the run, saved
void S123_CycleZoom(int dir);             // 0 -> 1 -> 2 -> 0 (dir -1 goes back)
void S123_SetBossZoom(int allow);         // #116: 1 = zoom stays in boss fights (the engine's default), 0 = the default view from the approach to a boss to the next stage load
void S123_IntroMusicLog(const char *file); // the launcher intro: the music start in logcat (no sound on a test machine)
void S123_MusicStarted(const char *file); // PlayMusic: boss music sets the boss latch (fallback, a name with "boss")
int S123_GetState();                      // S123StateBits | zoom level << 8 | fast-forward speed << 12 (bits 12..15)

// ---- settings.ini [sonic123] ----
class IniParser;
void S123_ReadSettings(IniParser *ini);
void S123_WriteSettings(IniParser *ini);
bool S123_ParseArgument(const char *arg); // engine arguments: s123ff=, s123skip=, s123zoom=, test aids (see .cpp)

// ---- engine hooks ----
int S123_FrameBegin();             // RetroEngine::Run, before the engine steps of a shown frame: how many steps to run
void S123_StepBegin(int s, int n); // before step s of n (after ProcessInput): skip trigger, the Start press it takes
void S123_ObjectUpdate(int slot);  // ProcessObjects, before an object's update script: the first boss update (#116)
bool S123_StepIsLast();            // this step is shown: render it (RenderScene, TransferRetroBuffer)
bool S123_SfxAllowed(int sfx);     // PlaySfx: one start per sound per shown frame while steps run fast
void S123_StageLoad();             // ProcessStage, start of a stage load (the new stage's list / position are set)
void S123_LayoutLoaded();           // LoadStageFiles, act layout loaded, before the start-up scripts: boss anchors (#116)
void S123_StageStarted();          // ProcessStage, after a stage load (test aids)
extern int s123QuickList;          // quick start stage list (test aid s123list=), Object.cpp

// zoom (#7)
// screen-space layout of the object whose script runs (objectEntityPos), by type name: title card / results / game over
// are scaled to the zoomed height, the HUD's lower half is anchored to the bottom
enum S123ZoomAnchors { S123_ANCHOR_NONE, S123_ANCHOR_SCALE, S123_ANCHOR_HUD };
int S123_ZoomScreenY(int y);                 // a screen y of the 240-line layout for the current object
void S123_ZoomScreenRect(int &y, int &h);
int S123_ScriptScreenYSize();                // screen.ysize / screen.ycenter as the current object sees them
int S123_ScriptScreenYCenter();
void S123_ZoomTouchRect(int *r);             // CheckTouchRect: x1 y1 x2 y2 in the unzoomed layout
int S123_ZoomPaletteEnd(int endLine);        // SetActivePalette: "to the bottom" of the zoomed screen
void S123_ZoomDrawBegin();                   // DrawStageGFX: deformation tables long enough for a zoomed screen
bool S123_ZoomApplied();
// screen.xcenter as scripts read it on a screen wider than 424 px. The SignPost puts the level's right edge at sign + xcenter and ends the act
// when the leaving player is past that. Sonic 2's stops him at sign + 212 + 40 (half of 424 as a number): wider than 504 px (zoomed out, or
// a very wide display) he never got there. Sonic 1's stops him at sign + xcenter + 40: on a wide view that is over the pit at the end of Scrap
// Brain 2, or past the end of the level. For that object the right edge stays at sign + 212, as on a 424 px screen, and the left one (the
// script subtracts xcenter: leftEdge) goes a whole screen to the left of it.
#define S123_SIGNPOST_HALFWIDTH (212)
int S123_SignPostCenterX(bool leftEdge);
// screen.cameraY and screen.yoffset as scripts compare them (<, <=, >, >=) in a zoomed view, which stops earlier at the level's top and bottom. Two kinds of
// objects wait for a camera height that only the 240-line view reaches, so they get that view's value: VerticalWrap (Labyrinth 3, wraps the
// level at cameraY <= 120 and >= 0x878) and the bosses (Green Hill 3 starts at yoffset > 678).
int S123_ScriptCameraY();
int S123_ScriptScreenYOffset();
void S123_ZoomSuspend();                     // SetupViewport / SetScreenDimensions: base size while they run
void S123_ZoomResume();
int S123_BaseScreenWidth();                  // the unzoomed width (touch mapping)

// Drawing.cpp: software screen w x h shown in the same place on the display (GL retro buffer texture and coords)
void S123_SetSoftwareScreen(int w, int h);

#endif

#endif

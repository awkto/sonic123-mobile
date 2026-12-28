// SPDX-License-Identifier: MIT
// sonic123: mobile gameplay features for Sonic 3 A.I.R.
//
//  - Fast-forward (#6): hold or toggle, speed 2x / 3x / 4x (setting). Uses the engine's own simulation
//    speed (Simulation::setSpeed, the same mechanism as the dev-mode speed keys and the cutscene skip),
//    audio keeps playing in real time, so music pitch and tempo stay normal.
//  - Skip end-of-level waiting (#8): off / on button press / automatic (setting). The waits themselves are
//    skipped in the game scripts (scripts/standalone/sonic123.lemon and the hooks marked "sonic123"),
//    this class only provides the setting to them.
//  - No zoom out (#7, #22): A.I.R. draws levels through the Mega Drive's 512 x 256 planes and a 224-line scroll
//    buffer, so a picture that keeps its shape cannot grow beyond 1.07x, and 240 lines overran the scroll
//    buffer into the object collision list (#22: hang, frozen bottom lines). See docs/air.md "Zoom".
//  - Picture shape (#23): wide (400 x 224, the A.I.R. default; desktop, web, Android landscape) or portrait
//    (the Mega Drive's 320 x 224 in levels, never narrower (#26); elsewhere 400 x 224 letterboxed; Android
//    portrait), set by the platform layer. Always 224 lines.
//  - Sidekick switch (#12): with Sonic & Tails, swap which character you control; Sonic then follows you with the
//    game's sidekick AI or stands still (setting). The swap itself is done by the scripts
//    (scripts/sonic123/sidekick.lemon); this class takes the requests (key T, gamepad left stick button, the C / JNI
//    entry points), holds the setting and publishes the state the scripts report.
//  - Pocket for a second shield: the rules are in the scripts (scripts/sonic123/pocket.lemon); this class holds the mode
//    (-s123pocket=, live setter; not saved here), takes the presses and publishes which shield is in the pocket.
//
// Inputs (desktop / web): F or Tab held = fast-forward, Shift+F = toggle fast-forward, T = sidekick switch, C = pocket.
// Gamepad: right shoulder (R) held = fast-forward, left shoulder (L) = toggle fast-forward (only while no
// active mod uses L/R itself), left stick button = sidekick switch, right stick button = pocket. Android on-screen buttons and the web page call the C entry points below.

#pragma once

#include <atomic>

class JsonSerializer;
namespace lemon
{
	class Module;
}


namespace sonic123
{
	class Features
	{
	public:
		static const constexpr int MIN_SCREEN_WIDTH = 320;	// The Mega Drive's width: the scripts' getScreenExtend() is unsigned (#26)
		static const constexpr int MAX_SCREEN_HEIGHT = 224;	// The scripts' per-line scroll buffer ends there (#22)
		static const constexpr int SHAPE_WIDE = 0;
		static const constexpr int SHAPE_4_3 = 1;

		static Features& instance();

		// Settings (saved in settings.json, object "Sonic123"; also in the Options menu, Tweaks tab)
		int mFastForwardSpeed = 3;		// 2, 3 or 4
		int mSkipWaiting = 1;			// 0 = off, 1 = on button press, 2 = automatic
		int mJumpVolume = 100;			// #48: volume of the jump sound only, percent of the sound effect volume (0..100)
		int mSidekickMode = 0;			// #12: what Sonic does while you play Tails: 0 = follows you (AI), 1 = stands still

		// Requests from other threads (Android UI thread via JNI, web page) -- applied in "update"
		std::atomic<int> mExternalHold { 0 };		// On-screen fast-forward button held
		std::atomic<int> mToggleRequests { 0 };
		std::atomic<int> mRequestedSpeed { -1 };
		std::atomic<int> mRequestedSkipWaiting { -1 };
		std::atomic<int> mRequestedShape { -1 };
		std::atomic<int> mRequestedBossZoom { -1 };	// #116: 1 = zoom stays in boss fights, 0 = the view goes to 1x near a boss, until the act is over
		std::atomic<int> mRequestedZoom { -1 };		// #79: zoom in percent (100 = off, 125), see Zoom.h
		std::atomic<int> mRequestedJumpVolume { -1 };
		std::atomic<int> mRequestedMusicVolume { -1 };	// #60: 0..100, A.I.R.'s own Music volume option (settings.json Audio.MusicVolume)
		std::atomic<int> mRequestedSoundVolume { -1 };	// #60: 0..100, A.I.R.'s Sound volume option (Audio.SoundVolume)
		int mArgMusicVolume = -1, mArgSoundVolume = -1;	// #60: -s123musicvol= / -s123sfxvol= (this run only, not saved)
		int mArgSkipWaiting = -1;					// #70: -s123skip= (this run only, not saved)
	#if defined(PLATFORM_WEB)
		bool mDesktopApp = false;					// Runs inside the desktop app (DesktopEmbed.cpp)
		int mCutsceneSkipMode = -1;					// Desktop app (DesktopEmbed.cpp): skippable cutscenes apart from mSkipWaiting, -1 = the same
		int mFillAspect = 0;						// Desktop app: level width follows the window (width / height in permille), 0 = off
	#endif
		int mArgJumpVolume = -1;					// #48: -s123jumpvol= (this run only, not saved)
		std::atomic<int> mSkipRequest { 0 };		// On-screen Skip button pressed (#24), taken by the scripts
		int mSkippableFrames = 0;					// > 0 while a skippable wait runs (set by the scripts each frame)	// SHAPE_WIDE / SHAPE_4_3 (not saved: the platform layer sets it)
		std::atomic<int> mDebugAction { 0 };		// Test hook, see sonic123_debugAction
		std::atomic<int> mDebugValues[2] = { {0}, {0} };	// Test hook sonic123_debugWarp
		std::atomic<int> mSwapRequests { 0 };		// #12: swap requests not yet taken by the scripts
		std::atomic<int> mRequestedSidekickMode { -1 };
		std::atomic<int> mSwapReset { 0 };			// #12: the main menu was shown: forget the swap wish
		std::atomic<int> mSidekickState { 0 };		// #12: published by the scripts, see sonic123_getSidekickState
		std::atomic<int> mSwapCount { 0 };

		// Pocket for a second shield
		std::atomic<int> mPocketMode { 0 };			// 0 = off, 1 = kept through the acts of a zone, 2 = kept in the next zones too
		std::atomic<int> mPocketRequests { 0 };		// Presses not yet taken by the scripts
		std::atomic<int> mPocketReset { 0 };		// The main menu was shown: the next game starts with an empty pocket
		std::atomic<int> mPocketHeld { 0 };			// Published by the scripts, see sonic123_pocketHeld

		// State published for other threads
		std::atomic<int> mPublishedState { 0 };		// Bit 0: fast-forward active, bit 1: toggled on, bit 2: in a normal level (map available), bit 3: map open, bit 4: a skippable wait runs, bit 5: a boss is near or was reached in this act (#116, BossLatch.h), bit 6: the zoom is held at 1x for it, bits 8..15: 0 (was the zoom level), bits 16..23: speed, bits 24..31: skip mode

	public:
		void update(float timeElapsed);		// Called once per application frame (game thread)
		void serialize(JsonSerializer& serializer);
		void registerScriptBindings(lemon::Module& module);

		bool isFastForwarding() const	{ return mFastForwardActive; }
		void getScreenSizeInLevels(int& width, int& height) const;
		void getScreenSizeOutsideLevels(int& width, int& height) const;

		// Called from the game scripts
		void setLevelContext(bool inLevel);

		void applyScreenSize();				// After a change of the zoom

		// #70: upstream's skippable cutscenes (Game::isInSkippableCutscene), called by Game each simulation frame while one runs:
		// true when they should run fast now: skip setting "automatic", or "on button press" and the on-screen Skip was pressed
		bool wantsCutsceneSkip();
		int getCutsceneSkipMode() const;

	private:
		void updateInput();
		void updateFastForward();
		void applyJumpVolume();
		void publishState();

	private:
		bool mCutsceneSkipLatched = false;	// #70: Skip was pressed during this cutscene
		bool mFastForwardToggled = false;
		bool mFastForwardActive = false;
		float mAppliedSpeed = 1.0f;
		bool mLevelContext = false;		// True while a normal level is running (set by the scripts)
		int mLevelSettleFrames = 0;		// Frames left before a new level gets its 4:3 size
		uint32 mLastLogFrame = 0;			// Android test log (Features.cpp)
		int mShape = SHAPE_WIDE;
		int mAppliedScreenWidth = 0;
		int mAppliedScreenHeight = 0;
		bool mSettingsChanged = false;
		float mSaveTimeout = 0.0f;

		// Previous key states for edge detection
		bool mPrevKeyF = false;
		bool mPrevPadL = false;
		bool mPrevKeyT = false;
		bool mPrevPadL3 = false;
		bool mPrevKeyC = false;
		bool mPrevPadR3 = false;
		int mPocketRequestAge = 0;
	};
}


// Plain C entry points for platform code (Android JNI wrappers in Features.cpp, web page via Module.ccall).
// All of these are safe to call from any thread.
extern "C"
{
	void sonic123_setFastForwardHeld(int held);		// On-screen button: 1 while held, 0 on release
	void sonic123_toggleFastForward();
	void sonic123_setFastForwardSpeed(int speed);		// 2..4
	void sonic123_setScreenShape(int shape);
	void sonic123_setZoom(int percent);				// #79: levels only, 100 (default, off) .. 160; 125 = 1.25x (400 x 280); live
	void sonic123_setBossZoom(int allowed);			// #116: 1 = zoom stays in boss fights (the engine's default), 0 = held at 1x from before the fight to the end of the act
	int  sonic123_getZoom();							// Current zoom in percent
	void sonic123_resumeFromFocusLoss();				// #30: leave the "Tap to continue" pause (any thread)
	void sonic123_requestSkip();						// As pressing a button during a skippable wait (on-screen Skip, #24)			// 0 wide (default), 1 4:3 (Android portrait)
	void sonic123_setSkipWaiting(int mode);
	void sonic123_setJumpVolume(int percent);			// #48: 0..100, the jump sound only (saved)
	int  sonic123_getJumpVolume();
	void sonic123_setMusicVolume(int percent);		// #60: 0..100 (saved)
	void sonic123_setSoundVolume(int percent);		// #60: 0..100 (saved); the jump volume scales on top
	int  sonic123_getMusicVolume();
	int  sonic123_getSoundVolume();			// 0 off, 1 on press, 2 automatic
	int  sonic123_getState();							// See Features::mPublishedState (bit 2: map available, bit 3: map open)
	int  sonic123_getSkipWaiting();
	void sonic123_debugAction(int action);				// For tests: 1 act end like after a boss, 3 Launch Base 2 finished (#28), 4 leave a bonus stage (#35),
														// 6 the final boss is defeated (#38)
	void sonic123_debugPoke(int address, int bytes, int value);	// For tests (#28): write 1/2/4 bytes of game RAM (0xffffXXXX, pass XXXX)
	int  sonic123_debugPeek(int address, int bytes);	// For tests (#38): read 1/2/4 bytes of game RAM (0xffffXXXX, pass XXXX)
	void sonic123_debugNextZone(int zoneAct);			// For tests (#38): go on to that zone/act as after a finished zone
	void sonic123_debugWarp(int x, int y);				// For tests (#12): restart the level at a checkpoint at x, y				// For tests: 1 = act end like after a boss (signpost spawner)
	int  sonic123_debugInfo(int what);					// For tests: 0 game timer (frames), 1 score/10, 2 lives, 3 screen width,
														// 4 simulation speed x100, 5 zone/act, 6 game mode, 7 continues, 8 emeralds (bits), 9 frame number,
														// 10 rings, 11 apparent zone/act, 12 results state (bit 0 waiting, bit 1 done), 13 screen height,
														// #12: 14 sidekick state, 15/16 player 1 x/y, 17/18 sidekick x/y, 19/20 camera x/y,
														// 21/22 player 1 / sidekick character, 23 sidekick AI routine, 24 swaps,
														// 25/26 player 1 / sidekick base state, 27 sidekick control flags, 28 screen width,
														// 29/30 player 1 / sidekick flags, 31 player 1 input,
														// 32..38 see Features.cpp, 39 collision list size (#22: must stay even, < 0x80),
														// 40..43 carrying, sidekick / player 1 state, sidekick y velocity (#31, #32), 44 skippable cutscene running (#70), 45 player 1 x speed, 46 control override

	// #12 sidekick switch (Sonic & Tails)
	void sonic123_swapCharacter();						// Swap who you control (ignored while not possible, see the state)
	void sonic123_setSidekickMode(int mode);			// What Sonic does while you play Tails: 0 follows (AI), 1 stands still (saved)
	int  sonic123_getSidekickState();					// Bit 0 available (playing Sonic & Tails in a zone: show the button),
														// bit 1 a swap would happen now, bit 2 you control Tails, bit 3 the wish (kept across
														// level restarts), bit 4 the setting "stands still", bits 8..15 why not possible now

	// Pocket for a second shield
	void sonic123_setPocket(int mode);					// 0 off (default), 1 kept through the acts of a zone, 2 kept in the next zones too; live, not saved
	int  sonic123_getPocket();							// The mode
	int  sonic123_pocketHeld();							// The shield in the pocket: 0 none, 1 blue, 2 bubble, 3 fire, 4 lightning
	void sonic123_usePocket();							// The pocket button was pressed: swap the worn and the pocketed shield
}

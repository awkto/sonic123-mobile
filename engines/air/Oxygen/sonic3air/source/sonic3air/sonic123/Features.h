// SPDX-License-Identifier: MIT
// sonic123: mobile gameplay features for Sonic 3 A.I.R.
//
//  - Fast-forward (#6): hold or toggle, speed 2x / 3x / 4x (setting). Uses the engine's own simulation
//    speed (Simulation::setSpeed, the same mechanism as the dev-mode speed keys and the cutscene skip),
//    audio keeps playing in real time, so music pitch and tempo stay normal.
//  - Skip end-of-level waiting (#8): off / on button press / automatic (setting). The waits themselves are
//    skipped in the game scripts (scripts/standalone/sonic123.lemon and the hooks marked "sonic123"),
//    this class only provides the setting to them.
//  - Zoom out (#7): levels 0 / 1 / 2 (setting + hotkey). Widens the game screen in normal levels only
//    (special stages, bonus stages, menus and Competition Mode keep the default width).
//  - Sidekick switch (#12): with Sonic & Tails, swap which character you control; Sonic then follows you with the
//    game's sidekick AI or stands still (setting). The swap itself is done by the scripts
//    (scripts/sonic123/sidekick.lemon); this class takes the requests (key T, gamepad left stick button, the C / JNI
//    entry points), holds the setting and publishes the state the scripts report.
//
// Inputs (desktop / web): F or Tab held = fast-forward, Shift+F = toggle fast-forward, V = next zoom level.
// Gamepad: right shoulder (R) held = fast-forward, left shoulder (L) = toggle fast-forward (only while no
// active mod uses L/R itself). Android on-screen buttons and the web page call the C entry points below.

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
		static const constexpr int NUM_ZOOM_LEVELS = 3;
		static const constexpr int MAX_SCREEN_WIDTH = 496;	// 512 pixel wide VDP plane minus one 16 pixel tile column

		static Features& instance();

		// Settings (saved in settings.json, object "Sonic123"; also in the Options menu, Tweaks tab)
		int mFastForwardSpeed = 3;		// 2, 3 or 4
		int mSkipWaiting = 1;			// 0 = off, 1 = on button press, 2 = automatic
		int mZoomLevel = 0;				// 0 = default view, 1, 2 = zoomed out
		int mSidekickMode = 0;			// #12: what Sonic does while you play Tails: 0 = follows you (AI), 1 = stands still

		// Requests from other threads (Android UI thread via JNI, web page) -- applied in "update"
		std::atomic<int> mExternalHold { 0 };		// On-screen fast-forward button held
		std::atomic<int> mToggleRequests { 0 };
		std::atomic<int> mZoomCycleRequests { 0 };
		std::atomic<int> mRequestedZoomLevel { -1 };
		std::atomic<int> mRequestedSpeed { -1 };
		std::atomic<int> mRequestedSkipWaiting { -1 };
		std::atomic<int> mDebugAction { 0 };		// Test hook, see sonic123_debugAction
		std::atomic<int> mSwapRequests { 0 };		// #12: swap requests not yet taken by the scripts
		std::atomic<int> mRequestedSidekickMode { -1 };
		std::atomic<int> mSwapReset { 0 };			// #12: the main menu was shown: forget the swap wish
		std::atomic<int> mSidekickState { 0 };		// #12: published by the scripts, see sonic123_getSidekickState
		std::atomic<int> mSwapCount { 0 };

		// State published for other threads
		std::atomic<int> mPublishedState { 0 };		// Bit 0: fast-forward active, bit 1: toggled on, bits 8..15: zoom level, bits 16..23: speed

	public:
		void update(float timeElapsed);		// Called once per application frame (game thread)
		void serialize(JsonSerializer& serializer);
		void registerScriptBindings(lemon::Module& module);

		bool isFastForwarding() const	{ return mFastForwardActive; }
		int getScreenWidthForZoom(int zoomLevel) const;

		// Called from the game scripts
		void setZoomContext(bool zoomable);
		uint16_t getPlaneDrawWidth() const;

	private:
		void updateInput();
		void updateFastForward();
		void applyZoom(bool showMessage);
		void publishState();

	private:
		bool mFastForwardToggled = false;
		bool mFastForwardActive = false;
		float mAppliedSpeed = 1.0f;
		bool mZoomContext = false;		// True while a normal level is running (set by the scripts)
		int mAppliedScreenWidth = 0;
		bool mSettingsChanged = false;
		float mSaveTimeout = 0.0f;

		// Previous key states for edge detection
		bool mPrevKeyF = false;
		bool mPrevKeyV = false;
		bool mPrevPadL = false;
		bool mPrevKeyT = false;
		bool mPrevPadL3 = false;
	};
}


// Plain C entry points for platform code (Android JNI wrappers in Features.cpp, web page via Module.ccall).
// All of these are safe to call from any thread.
extern "C"
{
	void sonic123_setFastForwardHeld(int held);		// On-screen button: 1 while held, 0 on release
	void sonic123_toggleFastForward();
	void sonic123_setFastForwardSpeed(int speed);		// 2..4
	void sonic123_cycleZoom();							// 0 -> 1 -> 2 -> 0
	void sonic123_setZoomLevel(int level);				// 0..2
	void sonic123_setSkipWaiting(int mode);			// 0 off, 1 on press, 2 automatic
	int  sonic123_getState();							// See Features::mPublishedState
	int  sonic123_getSkipWaiting();
	void sonic123_debugAction(int action);				// For tests: 1 = act end like after a boss (signpost spawner)
	int  sonic123_debugInfo(int what);					// For tests: 0 game timer (frames), 1 score/10, 2 lives, 3 screen width,
														// 4 simulation speed x100, 5 zone/act, 6 game mode, 7 continues, 8 emeralds (bits), 9 frame number,
														// 10 rings, 11 apparent zone/act, 12 results state (bit 0 waiting, bit 1 done),
														// #12: 13 sidekick state, 14/15 player 1 x/y, 16/17 sidekick x/y, 18/19 camera x/y,
														// 20/21 player 1 / sidekick character, 22 sidekick AI routine, 23 swaps,
														// 24/25 player 1 / sidekick base state, 26 sidekick control flags, 27 screen width

	// #12 sidekick switch (Sonic & Tails)
	void sonic123_swapCharacter();						// Swap who you control (ignored while not possible, see the state)
	void sonic123_setSidekickMode(int mode);			// What Sonic does while you play Tails: 0 follows (AI), 1 stands still (saved)
	int  sonic123_getSidekickState();					// Bit 0 available (playing Sonic & Tails in a zone: show the button),
														// bit 1 a swap would happen now, bit 2 you control Tails, bit 3 the wish (kept across
														// level restarts), bit 4 the setting "stands still", bits 8..15 why not possible now
}

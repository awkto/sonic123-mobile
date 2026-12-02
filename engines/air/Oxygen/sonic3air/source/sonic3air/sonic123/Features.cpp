// SPDX-License-Identifier: MIT
// sonic123: fast-forward, skip end-of-level waiting and zoom levels -- see Features.h

#include "sonic3air/pch.h"
#include "sonic3air/sonic123/Features.h"
#include "sonic3air/sonic123/Map.h"
#include "sonic3air/sonic123/MenuBridge.h"	// #28: sonic123_menuGetState for debugInfo
#include "sonic3air/Game.h"

#include "oxygen/application/Application.h"
#include "oxygen/application/input/InputManager.h"
#include "oxygen/application/video/VideoOut.h"
#include "oxygen/helper/JsonSerializer.h"
#include "oxygen/simulation/CodeExec.h"
#include "oxygen/simulation/EmulatorInterface.h"
#include "oxygen/simulation/LogDisplay.h"
#include "oxygen/simulation/Simulation.h"

#include <lemon/program/function/FunctionWrapper.h>
#include <lemon/program/Module.h>
#include <lemon/program/ModuleBindingsBuilder.h>

#if defined(PLATFORM_WEB)
	#include <emscripten.h>
	#define SONIC123_EXPORT EMSCRIPTEN_KEEPALIVE
#else
	#define SONIC123_EXPORT
#endif
#if defined(PLATFORM_ANDROID)
	#include <android/log.h>
#endif


namespace sonic123
{
	namespace
	{
		int clampSpeed(int speed)		{ return (speed < 2) ? 2 : (speed > 4) ? 4 : speed; }
		int clampZoom(int level)		{ return (level < 0) ? 0 : (level >= Features::NUM_ZOOM_LEVELS) ? Features::NUM_ZOOM_LEVELS - 1 : level; }
		int clampSkip(int mode)			{ return (mode < 0) ? 0 : (mode > 2) ? 2 : mode; }

		// Script bindings
		uint8 scriptGetSkipWaitingMode()					{ return (uint8)Features::instance().mSkipWaiting; }
		void scriptSetZoomContext(uint8 zoomable)			{ Features::instance().setZoomContext(zoomable != 0); }
		uint16 scriptGetPlaneDrawWidth()					{ return Features::instance().getPlaneDrawWidth(); }
		uint16 scriptGetPlaneDrawRows()					{ return Features::instance().getPlaneDrawRows(); }
		uint8 scriptIsFastForwarding()					{ return Features::instance().isFastForwarding() ? 1 : 0; }

		// #12 sidekick switch (scripts/sonic123/sidekick.lemon)
		uint16 scriptGetDebugValue(uint8 index)			{ return (uint16)Features::instance().mDebugValues[index & 1].load(); }
		uint8 scriptTakeSwapRequest()						{ return Features::instance().mSwapRequests.exchange(0) > 0 ? 1 : 0; }
		uint8 scriptTakeSwapReset()						{ return Features::instance().mSwapReset.exchange(0) ? 1 : 0; }
		uint8 scriptGetSidekickMode()						{ return (uint8)Features::instance().mSidekickMode; }
		void scriptSetSidekickState(uint8 bits, uint8 reason)
		{
			Features& f = Features::instance();
			f.mSidekickState.store((bits & 0x0f) | (f.mSidekickMode ? 0x10 : 0) | ((int)reason << 8));
		}
		void scriptOnSwapped(uint8 swapped)
		{
			++Features::instance().mSwapCount;
			LogDisplay::instance().setLogDisplay(String(swapped ? "Playing Tails" : "Playing Sonic"), 1.0f);
		}
		void scriptMarkSkippable()						{ Features::instance().mSkippableFrames = 10; }
		uint8 scriptTakeSkipRequest()					{ return Features::instance().mSkipRequest.exchange(0) ? 1 : 0; }
	}


	Features& Features::instance()
	{
		static Features features;
		return features;
	}

	void Features::update(float timeElapsed)
	{
		// Level map (#10): opens / closes between two frames, pauses the game while open
		Map::instance().update(mZoomContext && Game::hasInstance() && !Game::instance().isInMainMenuMode());

		// Apply requests from other threads
		{
			const int speed = mRequestedSpeed.exchange(-1);
			if (speed >= 0 && clampSpeed(speed) != mFastForwardSpeed)
			{
				mFastForwardSpeed = clampSpeed(speed);
				mSettingsChanged = true;
			}
			const int sidekick = mRequestedSidekickMode.exchange(-1);
			if (sidekick >= 0 && (sidekick ? 1 : 0) != mSidekickMode)
			{
				mSidekickMode = sidekick ? 1 : 0;
				mSettingsChanged = true;
			}
			const int skip = mRequestedSkipWaiting.exchange(-1);
			if (skip >= 0 && clampSkip(skip) != mSkipWaiting)
			{
				mSkipWaiting = clampSkip(skip);
				mSettingsChanged = true;
			}
			for (int toggles = mToggleRequests.exchange(0); toggles > 0; --toggles)
				mFastForwardToggled = !mFastForwardToggled;

			const int shape = mRequestedShape.exchange(-1);
			if (shape >= 0 && shape != mShape)
			{
				mShape = (shape == SHAPE_4_3) ? SHAPE_4_3 : SHAPE_WIDE;
				applyZoom(false);
			}

			int zoom = mRequestedZoomLevel.exchange(-1);
			const int cycles = mZoomCycleRequests.exchange(0);
			if (cycles > 0)
				zoom = ((zoom >= 0 ? zoom : mZoomLevel) + cycles) % NUM_ZOOM_LEVELS;
			if (zoom >= 0 && clampZoom(zoom) != mZoomLevel)
			{
				mZoomLevel = clampZoom(zoom);
				mSettingsChanged = true;
				applyZoom(true);
			}
		}

		// Test hook: run a script function between two frames (as the dev-mode debug keys do)
		const int debugAction = mDebugAction.exchange(0);
		if (debugAction == 1 && mZoomContext)
		{
			Application::instance().getSimulation().getCodeExec().executeScriptFunction("Sonic123.debugActEnd", false);
		}
		else if (debugAction == 2 && mZoomContext)
		{
			// #12 test hook: restart the level at a checkpoint at (mDebugValues[0], mDebugValues[1])
			Application::instance().getSimulation().getCodeExec().executeScriptFunction("Sonic123.debugWarp", false);
		}
		else if (debugAction == 3 && mZoomContext)
		{
			// #28 test hook: Launch Base 2 finished as after its final boss (scripts/sonic123/sonic123.lemon)
			Application::instance().getSimulation().getCodeExec().executeScriptFunction("Sonic123.debugFinishLaunchBase", false);
		}

		if (mLevelSettleFrames > 0 && --mLevelSettleFrames == 0)
			applyZoom(false);

		if (!Map::instance().isOpen())		// Keys pressed while the map is open belong to the map
			updateInput();
		updateFastForward();
		applyZoom(false);		// Also catches changes made in the Options menu

		// Save changed settings (a bit delayed, so that cycling through values does not write the file each time)
		if (mSettingsChanged)
		{
			mSettingsChanged = false;
			mSaveTimeout = 1.0f;
		}
		if (mSaveTimeout > 0.0f)
		{
			mSaveTimeout -= timeElapsed;
			if (mSaveTimeout <= 0.0f)
				Configuration::instance().saveSettings();
		}

		publishState();

	#if defined(PLATFORM_ANDROID)
		// Test aid (tests/air-start-android.sh): player 1's lives, position and routine every 2 seconds in a level, in logcat
		if (mZoomContext && Map::isLevelReady())
		{
			const uint32 frame = Application::instance().getSimulation().getFrameNumber();
			if (frame / 120 != mLastLogFrame / 120)
			{
				EmulatorInterface& emu = EmulatorInterface::instance();
				__android_log_print(ANDROID_LOG_INFO, "sonic123", "sonic123: level %04x frame %u lives %d player %d,%d routine %d camera %d,%d screen %dx%d",
									emu.readMemory16(0xfffffe10), frame, emu.readMemory8(0xfffffe12), emu.readMemory16(0xffffb010), emu.readMemory16(0xffffb014),
									emu.readMemory8(0xffffb005), emu.readMemory16(0xffffee78), emu.readMemory16(0xffffee7c), mAppliedScreenWidth, mAppliedScreenHeight);
			}
			mLastLogFrame = frame;
		}
	#endif
	}

	void Features::updateInput()
	{
		// Keyboard: F or Tab held = fast-forward, Shift+F = toggle, V = next zoom level
		const bool keyF = FTX::keyState(SDLK_f);
		const bool keyV = FTX::keyState(SDLK_v);
		const bool shift = FTX::keyState(SDLK_LSHIFT) || FTX::keyState(SDLK_RSHIFT);
		const bool anyModifier = FTX::keyState(SDLK_LCTRL) || FTX::keyState(SDLK_RCTRL) || FTX::keyState(SDLK_LALT) || FTX::keyState(SDLK_RALT);

		if (keyF && !mPrevKeyF && shift && !anyModifier)
		{
			mFastForwardToggled = !mFastForwardToggled;
		}
		if (keyV && !mPrevKeyV && !anyModifier)
		{
			mZoomLevel = (mZoomLevel + 1) % NUM_ZOOM_LEVELS;
			mSettingsChanged = true;
			applyZoom(true);
		}
		mPrevKeyF = keyF;
		mPrevKeyV = keyV;

		// #12: T swaps Sonic and Tails (the scripts check whether that is possible now)
		const bool keyT = FTX::keyState(SDLK_t);
		if (keyT && !mPrevKeyT && !anyModifier)
			++mSwapRequests;
		mPrevKeyT = keyT;

		// #12: gamepad left stick button swaps too (not one of A.I.R.'s mappable buttons: read from SDL directly)
		bool padL3 = false;
		for (int i = 0; i < SDL_NumJoysticks(); ++i)
		{
			if (!SDL_IsGameController(i))
				continue;
			SDL_GameController* controller = SDL_GameControllerFromInstanceID(SDL_JoystickGetDeviceInstanceID(i));
			if (nullptr != controller && SDL_GameControllerGetButton(controller, SDL_CONTROLLER_BUTTON_LEFTSTICK))
				padL3 = true;
		}
		if (padL3 && !mPrevPadL3)
			++mSwapRequests;
		mPrevPadL3 = padL3;

		// #12: forget the swap wish in the main menu (the next game starts as Sonic)
		if (Game::hasInstance() && Game::instance().isInMainMenuMode())
			mSwapReset.store(1);

		// Gamepad: L toggles (R is read as "held" in updateFastForward)
		bool padL = false;
		InputManager& inputManager = InputManager::instance();
		if (!inputManager.isUsingControlsLR())
		{
			padL = inputManager.getController(0).L.isPressed();
			if (padL && !mPrevPadL)
				mFastForwardToggled = !mFastForwardToggled;
		}
		mPrevPadL = padL;
	}

	void Features::updateFastForward()
	{
		InputManager& inputManager = InputManager::instance();
		const bool shift = FTX::keyState(SDLK_LSHIFT) || FTX::keyState(SDLK_RSHIFT);
		bool held = (mExternalHold.load() != 0);
		held = held || (FTX::keyState(SDLK_f) && !shift) || FTX::keyState(SDLK_TAB);
		if (!inputManager.isUsingControlsLR())
			held = held || inputManager.getController(0).R.isPressed();

		Simulation& simulation = Application::instance().getSimulation();
		const bool allowed = simulation.isRunning() && Game::hasInstance() && !Game::instance().isInMainMenuMode() && !Game::instance().isInTimeAttackMode();
		const bool wantActive = allowed && (held || mFastForwardToggled);

		// Only touch the speed while it is the normal speed or the one we set: a speed of 0 means paused
		// (pause menu, options), other values come from the dev-mode speed keys or the cutscene skip.
		const float currentSpeed = simulation.getSpeed();
		const bool managed = (currentSpeed > 0.0f) && (currentSpeed == simulation.getDefaultSpeed() || currentSpeed == mAppliedSpeed);
		if (managed)
		{
			const float wanted = wantActive ? (float)mFastForwardSpeed : simulation.getDefaultSpeed();
			if (currentSpeed != wanted)
				simulation.setSpeed(wanted);
			mAppliedSpeed = wanted;
		}
		mFastForwardActive = wantActive && managed;

		if (mFastForwardActive)
		{
			// Small indicator in the lower left corner while fast-forwarding
			LogDisplay::instance().setLogDisplay(String(0, ">> %dx", mFastForwardSpeed), 0.3f);
		}
	}

	void Features::getScreenSizeForZoom(int zoomLevel, int& width, int& height) const
	{
		// The base size is the configured game screen (400 x 224) or, for the portrait ("4:3") shape, the Mega Drive's
		// 320 x 224. Zooming out grows width and height by the same factor, so the picture keeps its shape; the height is
		// limited by the 256 pixel high VDP planes (see MAX_SCREEN_HEIGHT).
		// Widths are multiples of 16, like the dev-mode widths (320..496), so the shapes are within 2 % of their
		// target: 320 x 224 and 336 x 240 for portrait, 432 x 240 for the zoomed wide screen.
		// Never narrower than 320 (MIN_SCREEN_WIDTH): the game scripts use getScreenExtend() = (width - 320) / 2 as an
		// unsigned value, a narrower screen makes it about 32760 (#26: 304 pixels moved the left level border of Tails'
		// and Knuckles' AIZ 1 start far to the right, and the player died there again and again).
		const Vec2i& screen = Configuration::instance().mGameScreen;
		const int baseHeight = screen.y;
		const float aspect = (mShape == SHAPE_4_3) ? ((float)MIN_SCREEN_WIDTH / 224.0f) : (float)screen.x / (float)baseHeight;
		height = (clampZoom(zoomLevel) > 0 && baseHeight < MAX_SCREEN_HEIGHT) ? MAX_SCREEN_HEIGHT : baseHeight;
		width = (int)(aspect * height / 16.0f + 0.5f) * 16;		// Nearest multiple of 16
		if (mShape != SHAPE_4_3 && height == baseHeight)
			width = screen.x;
		width = std::max(width, MIN_SCREEN_WIDTH);
		width = std::min(width, MAX_SCREEN_WIDTH);
	}

	void Features::getScreenSizeOutsideLevels(int& width, int& height) const
	{
		// Menus, title, special and bonus stages: always the configured size (400 x 224), also in the 4:3 shape
		// (letterboxed in the portrait band). Booting with a narrower screen left wrong patterns in AIZ 1's
		// animated plant tiles on Android.
		const Vec2i& screen = Configuration::instance().mGameScreen;
		width = screen.x;
		height = screen.y;
	}

	void Features::setZoomContext(bool zoomable)
	{
		// A level loads with the default screen size and gets its zoom / 4:3 size about a second later (behind the
		// title card): loading AIZ 1 with a narrower screen left the animated plant tiles with wrong patterns
		if (zoomable && !mZoomContext)
			mLevelSettleFrames = 60;
		mZoomContext = zoomable;
		applyZoom(false);
	}

	uint16_t Features::getPlaneDrawWidth() const
	{
		// While a level is running, the plane contents get prepared for the next zoom level as well, so that
		// zooming out during the game (hotkey cycles 0 -> 1 -> 2) finds the newly visible columns already drawn.
		// Not always for the widest level: wider rows take more space in the plane update buffer at 0xfffff100.
		const int screenWidth = (int)VideoOut::instance().getScreenWidth();
		if (!mZoomContext)
			return (uint16_t)screenWidth;
		int width, height;
		getScreenSizeForZoom(std::min(mZoomLevel + 1, NUM_ZOOM_LEVELS - 1), width, height);
		return (uint16_t)std::max(screenWidth, width);
	}

	uint16_t Features::getPlaneDrawRows() const
	{
		// 15 rows of 16 pixels cover 224 lines at any camera position, 240 lines need 16 (the whole plane height)
		return mZoomContext ? 0x10 : 0x0f;
	}

	void Features::applyZoom(bool showMessage)
	{
		int width, height;
		if (mZoomContext && mLevelSettleFrames <= 0)
			getScreenSizeForZoom(mZoomLevel, width, height);
		else
			getScreenSizeOutsideLevels(width, height);
		VideoOut& videoOut = VideoOut::instance();
		// Do not fight against other code changing the resolution (dev mode): only apply when our value changed
		if (width != mAppliedScreenWidth || height != mAppliedScreenHeight)
		{
			videoOut.setScreenSize(width, height);
			mAppliedScreenWidth = width;
			mAppliedScreenHeight = height;
		}

		if (showMessage)
		{
			if (mZoomContext)
				LogDisplay::instance().setLogDisplay(String(0, "Zoom %d (%d x %d)", mZoomLevel, width, height), 1.5f);
			else
				LogDisplay::instance().setLogDisplay(String(0, "Zoom %d (applies in levels)", mZoomLevel), 1.5f);
		}
	}

	void Features::publishState()
	{
		if (mSkippableFrames > 0)
			--mSkippableFrames;
		const int state = (mFastForwardActive ? 0x01 : 0) | (mFastForwardToggled ? 0x02 : 0) | (mZoomLevel << 8) | (mFastForwardSpeed << 16) | (mSkipWaiting << 24)
						| ((mZoomContext && Map::isLevelReady()) ? 0x04 : 0) | (Map::instance().isOpen() ? 0x08 : 0)		// Bit 2: in a normal level (map available), bit 3: map open
						| (mSkippableFrames > 0 ? 0x10 : 0);		// Bit 4: a skippable wait runs (on-screen Skip, #24)
		mPublishedState.store(state);
	}

	void Features::serialize(JsonSerializer& serializer)
	{
		if (serializer.beginObject("Sonic123"))
		{
			serializer.serialize("FastForwardSpeed", mFastForwardSpeed);
			serializer.serialize("SkipWaiting", mSkipWaiting);
			serializer.serialize("ZoomLevel", mZoomLevel);
			serializer.serialize("SidekickMode", mSidekickMode);
			serializer.endObject();
		}
		if (serializer.isReading())
		{
			mFastForwardSpeed = clampSpeed(mFastForwardSpeed);
			mSkipWaiting = clampSkip(mSkipWaiting);
			mZoomLevel = clampZoom(mZoomLevel);
			mSidekickMode = (mSidekickMode == 1) ? 1 : 0;
		}
		publishState();
	}

	void Features::registerScriptBindings(lemon::Module& module)
	{
		lemon::ModuleBindingsBuilder builder(module);
		const BitFlagSet<lemon::Function::Flag> defaultFlags(lemon::Function::Flag::ALLOW_INLINE_EXECUTION);

		builder.addNativeFunction("Sonic123Native.getSkipWaitingMode", lemon::wrap(&scriptGetSkipWaitingMode), defaultFlags);
		builder.addNativeFunction("Sonic123Native.setZoomContext", lemon::wrap(&scriptSetZoomContext), defaultFlags)
			.setParameters("zoomable");
		builder.addNativeFunction("Sonic123Native.getPlaneDrawWidth", lemon::wrap(&scriptGetPlaneDrawWidth), defaultFlags);
		builder.addNativeFunction("Sonic123Native.getPlaneDrawRows", lemon::wrap(&scriptGetPlaneDrawRows), defaultFlags);
		builder.addNativeFunction("Sonic123Native.isFastForwarding", lemon::wrap(&scriptIsFastForwarding), defaultFlags);
		builder.addNativeFunction("Sonic123Native.getDebugValue", lemon::wrap(&scriptGetDebugValue), defaultFlags)
			.setParameters("index");
		builder.addNativeFunction("Sonic123Native.takeSwapRequest", lemon::wrap(&scriptTakeSwapRequest), defaultFlags);
		builder.addNativeFunction("Sonic123Native.takeSwapReset", lemon::wrap(&scriptTakeSwapReset), defaultFlags);
		builder.addNativeFunction("Sonic123Native.getSidekickMode", lemon::wrap(&scriptGetSidekickMode), defaultFlags);
		builder.addNativeFunction("Sonic123Native.setSidekickState", lemon::wrap(&scriptSetSidekickState), defaultFlags)
			.setParameters("bits", "reason");
		builder.addNativeFunction("Sonic123Native.onSwapped", lemon::wrap(&scriptOnSwapped), defaultFlags)
			.setParameters("swapped");
		builder.addNativeFunction("Sonic123Native.markSkippable", lemon::wrap(&scriptMarkSkippable), defaultFlags);
		builder.addNativeFunction("Sonic123Native.takeSkipRequest", lemon::wrap(&scriptTakeSkipRequest), defaultFlags);
	}
}


extern "C"
{
	SONIC123_EXPORT void sonic123_setFastForwardHeld(int held)	{ sonic123::Features::instance().mExternalHold.store(held ? 1 : 0); }
	SONIC123_EXPORT void sonic123_toggleFastForward()			{ ++sonic123::Features::instance().mToggleRequests; }
	SONIC123_EXPORT void sonic123_setFastForwardSpeed(int speed)	{ sonic123::Features::instance().mRequestedSpeed.store(speed); }
	SONIC123_EXPORT void sonic123_cycleZoom()					{ ++sonic123::Features::instance().mZoomCycleRequests; }
	SONIC123_EXPORT void sonic123_setZoomLevel(int level)		{ sonic123::Features::instance().mRequestedZoomLevel.store(level); }
	SONIC123_EXPORT void sonic123_setSkipWaiting(int mode)		{ sonic123::Features::instance().mRequestedSkipWaiting.store(mode); }
	SONIC123_EXPORT void sonic123_requestSkip()					{ sonic123::Features::instance().mSkipRequest.store(1); }
	SONIC123_EXPORT void sonic123_setScreenShape(int shape)		{ sonic123::Features::instance().mRequestedShape.store(shape); }
	SONIC123_EXPORT int  sonic123_getState()					{ return sonic123::Features::instance().mPublishedState.load(); }
	SONIC123_EXPORT int  sonic123_getSkipWaiting()				{ return (sonic123::Features::instance().mPublishedState.load() >> 24) & 0xff; }

	SONIC123_EXPORT void sonic123_debugAction(int action)		{ sonic123::Features::instance().mDebugAction.store(action); }
	SONIC123_EXPORT void sonic123_debugWarp(int x, int y)
	{
		sonic123::Features& f = sonic123::Features::instance();
		f.mDebugValues[0].store(x);
		f.mDebugValues[1].store(y);
		f.mDebugAction.store(2);
	}

	// #28 test hook: write game RAM 0xffff0000 + (address & 0xffff) (rings, positions) between two frames of the web build (single-threaded there)
	SONIC123_EXPORT void sonic123_debugPoke(int address, int bytes, int value)
	{
		if (!EmulatorInterface::hasInstance())
			return;
		EmulatorInterface& emu = EmulatorInterface::instance();
		const uint32 a = 0xffff0000 | (uint32)(address & 0xffff);
		if (bytes == 1)			emu.writeMemory8(a, (uint8)value);
		else if (bytes == 2)	emu.writeMemory16(a, (uint16)value);
		else if (bytes == 4)	emu.writeMemory32(a, (uint32)value);
	}

	SONIC123_EXPORT void sonic123_swapCharacter()				{ ++sonic123::Features::instance().mSwapRequests; }
	SONIC123_EXPORT void sonic123_setSidekickMode(int mode)	{ sonic123::Features::instance().mRequestedSidekickMode.store(mode == 1 ? 1 : 0); }
	SONIC123_EXPORT int  sonic123_getSidekickState()			{ return sonic123::Features::instance().mSidekickState.load(); }

	// Read-only diagnostics for automated tests (not thread-safe in a strict sense, values may be one frame old)
	SONIC123_EXPORT int sonic123_debugInfo(int what)
	{
		if (!EmulatorInterface::hasInstance())
			return -1;
		EmulatorInterface& emu = EmulatorInterface::instance();
		switch (what)
		{
			case 0:  return emu.readMemory8(0xfffffe23) * 3600 + emu.readMemory8(0xfffffe24) * 60 + emu.readMemory8(0xfffffe25);
			case 1:  return (int)emu.readMemory32(0xfffffe26);
			case 2:  return emu.readMemory8(0xfffffe12);
			case 3:  return (int)VideoOut::instance().getScreenWidth();
			case 4:  return (int)(Application::instance().getSimulation().getSpeed() * 100.0f + 0.5f);
			case 5:  return emu.readMemory16(0xfffffe10);
			case 6:  return emu.readMemory8(0xfffff600);
			case 7:  return emu.readMemory8(0xfffffe18);
			case 8:
			{
				int bits = 0;
				for (int i = 0; i < 7; ++i)
					bits |= (emu.readMemory8(0xffffffb2 + i) & 0x03) << (i * 2);
				return bits;
			}
			case 9:  return (int)Application::instance().getSimulation().getFrameNumber();
			case 10: return emu.readMemory16(0xfffffe20);		// Rings
			case 11: return emu.readMemory16(0xffffee4e);		// Apparent zone/act (shown on title cards and results)
			case 12: return (emu.readMemory8(0xfffffaa8) ? 1 : 0) | (emu.readMemory8(0xfffffaaa) ? 2 : 0);	// Bit 0: waiting for results, bit 1: results done
			case 13: return (int)VideoOut::instance().getScreenHeight();
			// #12 sidekick switch
			case 14: return sonic123_getSidekickState();
			case 15: return emu.readMemory16(0xffffb000 + 0x10);
			case 16: return emu.readMemory16(0xffffb000 + 0x14);
			case 17: return emu.readMemory16(0xffffb04a + 0x10);
			case 18: return emu.readMemory16(0xffffb04a + 0x14);
			case 19: return emu.readMemory16(0xffffee78);		// Camera x
			case 20: return emu.readMemory16(0xffffee7c);		// Camera y
			case 21: return emu.readMemory8(0xffffb000 + 0x38);
			case 22: return emu.readMemory8(0xffffb04a + 0x38);
			case 23: return emu.readMemory16(0xfffff708);		// tails.ai_routine (drives Sonic while he is the sidekick)
			case 24: return sonic123::Features::instance().mSwapCount.load();
			case 25: return emu.readMemory8(0xffffb000 + 0x05);
			case 26: return emu.readMemory8(0xffffb04a + 0x05);
			case 27: return emu.readMemory8(0xffffb04a + 0x2e);
			case 28: return (int)VideoOut::instance().getScreenWidth();
			case 29: return emu.readMemory8(0xffffb000 + 0x2a);	// Player 1 flags (0x40 under water, 0x02 in the air)
			case 30: return emu.readMemory8(0xffffb04a + 0x2a);
			case 31: return emu.readMemory16(0xfffff602);			// control.player1 (player 1's input this frame)
			// #28 game rules
			case 32: return emu.readMemory16(0xffffffae);			// global.lock_on_state (S&K alone if not 0)
			case 33: return emu.readMemory8(0xffffffb0);			// Chaos Emeralds
			case 34: return emu.readMemory8(0xffffffb1);			// Super Emeralds
			case 35: return emu.readMemory16(0xffffff0a);			// levelselect.characters
			case 36: return emu.readMemory8(0xfffffa88);			// outro.ending_type (in the outro)
			case 37: return emu.readMemory8(0xffffffbb);			// global.sk_bluespheres
			case 38: return sonic123_menuGetState();				// The app bridge's state (MenuBridge.h)
			default: return -1;
		}
	}
}


#if defined(PLATFORM_ANDROID)
	#include <jni.h>

	// JNI wrappers for org.eukaryot.sonic3air.Sonic123Native (static native methods)
	extern "C"
	{
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_setFastForwardHeld(JNIEnv*, jclass, jboolean held)	{ sonic123_setFastForwardHeld(held ? 1 : 0); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_toggleFastForward(JNIEnv*, jclass)					{ sonic123_toggleFastForward(); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_setFastForwardSpeed(JNIEnv*, jclass, jint speed)		{ sonic123_setFastForwardSpeed(speed); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_cycleZoom(JNIEnv*, jclass)							{ sonic123_cycleZoom(); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_setZoomLevel(JNIEnv*, jclass, jint level)			{ sonic123_setZoomLevel(level); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_setSkipWaiting(JNIEnv*, jclass, jint mode)			{ sonic123_setSkipWaiting(mode); }
		JNIEXPORT jint JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_getState(JNIEnv*, jclass)							{ return sonic123_getState(); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_swapCharacter(JNIEnv*, jclass)						{ sonic123_swapCharacter(); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_setSidekickMode(JNIEnv*, jclass, jint mode)		{ sonic123_setSidekickMode(mode); }
		JNIEXPORT jint JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_getSidekickState(JNIEnv*, jclass)					{ return sonic123_getSidekickState(); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_requestSkip(JNIEnv*, jclass)						{ sonic123_requestSkip(); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_setScreenShape(JNIEnv*, jclass, jint shape)		{ sonic123_setScreenShape(shape); }
	}
#endif

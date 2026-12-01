// SPDX-License-Identifier: MIT
// sonic123: fast-forward, skip end-of-level waiting and zoom levels -- see Features.h

#include "sonic3air/pch.h"
#include "sonic3air/sonic123/Features.h"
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
		uint8 scriptIsFastForwarding()					{ return Features::instance().isFastForwarding() ? 1 : 0; }

		// #12 sidekick switch (scripts/sonic123/sidekick.lemon)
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
	}


	Features& Features::instance()
	{
		static Features features;
		return features;
	}

	void Features::update(float timeElapsed)
	{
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
		if (mDebugAction.exchange(0) == 1 && mZoomContext)
		{
			Application::instance().getSimulation().getCodeExec().executeScriptFunction("Sonic123.debugActEnd", false);
		}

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

	int Features::getScreenWidthForZoom(int zoomLevel) const
	{
		const int baseWidth = Configuration::instance().mGameScreen.x;
		const int maxWidth = std::max(baseWidth, MAX_SCREEN_WIDTH);
		return std::min(baseWidth + clampZoom(zoomLevel) * 48, maxWidth);
	}

	void Features::setZoomContext(bool zoomable)
	{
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
		return (uint16_t)std::max(screenWidth, getScreenWidthForZoom(std::min(mZoomLevel + 1, NUM_ZOOM_LEVELS - 1)));
	}

	void Features::applyZoom(bool showMessage)
	{
		const int width = mZoomContext ? getScreenWidthForZoom(mZoomLevel) : Configuration::instance().mGameScreen.x;
		VideoOut& videoOut = VideoOut::instance();
		if (width != mAppliedScreenWidth || (int)videoOut.getScreenWidth() != width)
		{
			// Do not fight against other code changing the resolution (dev mode): only apply when our value changed
			if (width != mAppliedScreenWidth)
				videoOut.setScreenSize(width, Configuration::instance().mGameScreen.y);
			mAppliedScreenWidth = width;
		}

		if (showMessage)
		{
			if (mZoomContext)
				LogDisplay::instance().setLogDisplay(String(0, "Zoom %d (%d x %d)", mZoomLevel, width, Configuration::instance().mGameScreen.y), 1.5f);
			else
				LogDisplay::instance().setLogDisplay(String(0, "Zoom %d (applies in levels)", mZoomLevel), 1.5f);
		}
	}

	void Features::publishState()
	{
		const int state = (mFastForwardActive ? 0x01 : 0) | (mFastForwardToggled ? 0x02 : 0) | (mZoomLevel << 8) | (mFastForwardSpeed << 16) | (mSkipWaiting << 24);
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
		builder.addNativeFunction("Sonic123Native.isFastForwarding", lemon::wrap(&scriptIsFastForwarding), defaultFlags);
		builder.addNativeFunction("Sonic123Native.takeSwapRequest", lemon::wrap(&scriptTakeSwapRequest), defaultFlags);
		builder.addNativeFunction("Sonic123Native.takeSwapReset", lemon::wrap(&scriptTakeSwapReset), defaultFlags);
		builder.addNativeFunction("Sonic123Native.getSidekickMode", lemon::wrap(&scriptGetSidekickMode), defaultFlags);
		builder.addNativeFunction("Sonic123Native.setSidekickState", lemon::wrap(&scriptSetSidekickState), defaultFlags)
			.setParameters("bits", "reason");
		builder.addNativeFunction("Sonic123Native.onSwapped", lemon::wrap(&scriptOnSwapped), defaultFlags)
			.setParameters("swapped");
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
	SONIC123_EXPORT int  sonic123_getState()					{ return sonic123::Features::instance().mPublishedState.load(); }
	SONIC123_EXPORT int  sonic123_getSkipWaiting()				{ return (sonic123::Features::instance().mPublishedState.load() >> 24) & 0xff; }

	SONIC123_EXPORT void sonic123_debugAction(int action)		{ sonic123::Features::instance().mDebugAction.store(action); }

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
			// #12 sidekick switch
			case 13: return sonic123_getSidekickState();
			case 14: return emu.readMemory16(0xffffb000 + 0x10);
			case 15: return emu.readMemory16(0xffffb000 + 0x14);
			case 16: return emu.readMemory16(0xffffb04a + 0x10);
			case 17: return emu.readMemory16(0xffffb04a + 0x14);
			case 18: return emu.readMemory16(0xffffee78);		// Camera x
			case 19: return emu.readMemory16(0xffffee7c);		// Camera y
			case 20: return emu.readMemory8(0xffffb000 + 0x38);
			case 21: return emu.readMemory8(0xffffb04a + 0x38);
			case 22: return emu.readMemory16(0xfffff708);		// tails.ai_routine (drives Sonic while he is the sidekick)
			case 23: return sonic123::Features::instance().mSwapCount.load();
			case 24: return emu.readMemory8(0xffffb000 + 0x05);
			case 25: return emu.readMemory8(0xffffb04a + 0x05);
			case 26: return emu.readMemory8(0xffffb04a + 0x2e);
			case 27: return (int)VideoOut::instance().getScreenWidth();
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
	}
#endif

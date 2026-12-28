// SPDX-License-Identifier: MIT
// sonic123: fast-forward, skip end-of-level waiting, picture shape -- see Features.h

#include "sonic3air/pch.h"
#include "sonic3air/sonic123/Features.h"
#include "sonic3air/sonic123/BossLatch.h"
#include "sonic3air/sonic123/Map.h"
#include "sonic3air/sonic123/MenuBridge.h"	// #28: sonic123_menuGetState for debugInfo
#include "sonic3air/sonic123/Zoom.h"	// zoom spike (#78)
#include "sonic3air/Game.h"

#include "oxygen/application/Application.h"
#include "oxygen/application/audio/AudioPlayer.h"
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
		int clampPercent(int v)			{ return (v < 0) ? 0 : (v > 100) ? 100 : v; }
		int clampSkip(int mode)			{ return (mode < 0) ? 0 : (mode > 2) ? 2 : mode; }
		int clampPocket(int mode)		{ return (mode < 0 || mode > 2) ? 0 : mode; }

		// Script bindings
		uint8 scriptGetSkipWaitingMode()					{ return (uint8)Features::instance().mSkipWaiting; }
		void scriptSetLevelContext(uint8 inLevel)			{ Features::instance().setLevelContext(inLevel != 0); }
		uint8 scriptIsFastForwarding()					{ return Features::instance().isFastForwarding() ? 1 : 0; }

		// Boss zoom latch
		void scriptBossGameMode(uint8 gameMode)							{ BossLatch::instance().onGameModeStart(gameMode); }
		void scriptBossLevelInit(uint8 normalLevel)						{ BossLatch::instance().onLevelInit(normalLevel != 0); }
		void scriptBossObjectsLoaded(uint32 objectTable, uint32 typeTable)	{ BossLatch::instance().onObjectsLoaded(objectTable, typeTable); }
		void scriptBossUpdate()											{ BossLatch::instance().update(); }
		void scriptBossInit(uint32 address)								{ BossLatch::instance().onBossInit(address); }
		uint16 scriptGetDeathMarginY()									{ return BossLatch::instance().getDeathMarginY(); }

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
			LogDisplay::instance().setLogDisplay(String((swapped & 1) ? "Playing Tails" : (swapped & 2) ? "Playing Knuckles" : "Playing Sonic"), 1.0f);
		}

		// Pocket for a second shield (scripts/sonic123/pocket.lemon)
		uint8 scriptGetPocketMode()						{ return (uint8)clampPocket(Features::instance().mPocketMode.load()); }
		uint8 scriptTakePocketRequest()					{ return (Features::instance().mPocketRequests.exchange(0) & 1) ? 1 : 0; }		// Two presses in one frame cancel out
		uint8 scriptTakePocketReset()					{ return Features::instance().mPocketReset.exchange(0) ? 1 : 0; }
		void scriptSetPocketHeld(uint8 shield)			{ Features::instance().mPocketHeld.store(shield); }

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
		Map::instance().update(mLevelContext && Game::hasInstance() && !Game::instance().isInMainMenuMode());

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
			if (mArgSkipWaiting >= 0)		// -s123skip=, after settings.json was read
			{
				mSkipWaiting = clampSkip(mArgSkipWaiting);
				mArgSkipWaiting = -1;
			}
			if (mArgJumpVolume >= 0)		// -s123jumpvol=, after settings.json was read
			{
				mJumpVolume = mArgJumpVolume;
				mArgJumpVolume = -1;
				applyJumpVolume();
			}
			Configuration& config = Configuration::instance();
			if (mArgMusicVolume >= 0 || mArgSoundVolume >= 0)		// -s123musicvol= / -s123sfxvol=, after settings.json was read
			{
				if (mArgMusicVolume >= 0)
					config.mAudio.mMusicVolume = (float)mArgMusicVolume / 100.0f;
				if (mArgSoundVolume >= 0)
					config.mAudio.mSoundVolume = (float)mArgSoundVolume / 100.0f;
				mArgMusicVolume = mArgSoundVolume = -1;
			}
			const int musicVolume = mRequestedMusicVolume.exchange(-1);
			if (musicVolume >= 0)
			{
				config.mAudio.mMusicVolume = (float)clampPercent(musicVolume) / 100.0f;
				mSettingsChanged = true;
			}
			const int soundVolume = mRequestedSoundVolume.exchange(-1);
			if (soundVolume >= 0)
			{
				config.mAudio.mSoundVolume = (float)clampPercent(soundVolume) / 100.0f;
				mSettingsChanged = true;
			}
			const int jumpVolume = mRequestedJumpVolume.exchange(-1);
			if (jumpVolume >= 0 && clampPercent(jumpVolume) != mJumpVolume)
			{
				mJumpVolume = clampPercent(jumpVolume);
				applyJumpVolume();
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

			const int bossZoomRequest = mRequestedBossZoom.exchange(-1);
			if (bossZoomRequest >= 0)
			{
				Zoom::instance().setBossZoomAllowed(bossZoomRequest != 0);
				applyScreenSize();
			}

			const int zoomRequest = mRequestedZoom.exchange(-1);
			if (zoomRequest >= 0)
			{
				Zoom::instance().setFactor((float)zoomRequest / 100.0f);
				applyScreenSize();
			}

			const int shape = mRequestedShape.exchange(-1);
			if (shape >= 0 && shape != mShape)
			{
				mShape = (shape == SHAPE_4_3) ? SHAPE_4_3 : SHAPE_WIDE;
				applyScreenSize();
			}
		}

		// Test hook: run a script function between two frames (as the dev-mode debug keys do)
		const int debugAction = mDebugAction.exchange(0);
		if (debugAction == 1 && mLevelContext)
		{
			Application::instance().getSimulation().getCodeExec().executeScriptFunction("Sonic123.debugActEnd", false);
		}
		else if (debugAction == 2 && mLevelContext)
		{
			// #12 test hook: restart the level at a checkpoint at (mDebugValues[0], mDebugValues[1])
			Application::instance().getSimulation().getCodeExec().executeScriptFunction("Sonic123.debugWarp", false);
		}
		else if (debugAction == 3 && mLevelContext)
		{
			// #28 test hook: Launch Base 2 finished as after its final boss (scripts/sonic123/sonic123.lemon)
			Application::instance().getSimulation().getCodeExec().executeScriptFunction("Sonic123.debugFinishLaunchBase", false);
		}
		else if (debugAction == 4 && Game::hasInstance() && !Game::instance().isInMainMenuMode())
		{
			// #35 test hook: leave a bonus stage as at its end (scripts/sonic123/sonic123.lemon)
			Application::instance().getSimulation().getCodeExec().executeScriptFunction("Sonic123.debugLeaveBonusStage", false);
		}
		else if (debugAction == 5 && mLevelContext)
		{
			// #38 test hook: go on to zone/act mDebugValues[0] as the game does after a zone (scripts/sonic123/endings.lemon)
			Application::instance().getSimulation().getCodeExec().executeScriptFunction("Sonic123.debugNextZone", false);
		}
		else if (debugAction == 6 && Game::hasInstance() && !Game::instance().isInMainMenuMode())
		{
			// #38 test hook: the current final boss is defeated (scripts/sonic123/endings.lemon)
			Application::instance().getSimulation().getCodeExec().executeScriptFunction("Sonic123.debugBossDefeated", false);
		}

		if (mLevelSettleFrames > 0 && --mLevelSettleFrames == 0)
			applyScreenSize();
		if (Game::hasInstance() && Game::instance().isInMainMenuMode())
		{
			BossLatch::instance().clear("main menu");
			mPocketReset.store(1);
			mPocketHeld.store(0);
		}
		Zoom::instance().update();

		if (!Map::instance().isOpen())		// Keys pressed while the map is open belong to the map
			updateInput();
		updateFastForward();
		applyScreenSize();

		// A pocket press the scripts did not take (pause, loading, a menu) is forgotten, it must not act when the game goes on
		if (mPocketRequests.load() == 0)
			mPocketRequestAge = 0;
		else if (++mPocketRequestAge > 10)
			mPocketRequests.store(0);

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
		if (mLevelContext && Map::isLevelReady())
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
		// Keyboard: F or Tab held = fast-forward, Shift+F = toggle (not on Android, #34)
		const bool keyF = FTX::keyState(SDLK_f);
		const bool shift = FTX::keyState(SDLK_LSHIFT) || FTX::keyState(SDLK_RSHIFT);
		const bool anyModifier = FTX::keyState(SDLK_LCTRL) || FTX::keyState(SDLK_RCTRL) || FTX::keyState(SDLK_LALT) || FTX::keyState(SDLK_RALT);

	#if !defined(PLATFORM_ANDROID)		// #34: on Android fast-forward runs only while held (no Shift+F / L toggle)
		if (keyF && !mPrevKeyF && shift && !anyModifier)
		{
			mFastForwardToggled = !mFastForwardToggled;
		}
	#endif
		mPrevKeyF = keyF;

		// #12: T swaps Sonic and Tails (the scripts check whether that is possible now)
		const bool keyT = FTX::keyState(SDLK_t);
		if (keyT && !mPrevKeyT && !anyModifier)
			++mSwapRequests;
		mPrevKeyT = keyT;

		// #12: gamepad left stick button swaps too (not one of A.I.R.'s mappable buttons: read from SDL directly)
		bool padL3 = false, padR3 = false;
		for (int i = 0; i < SDL_NumJoysticks(); ++i)
		{
			if (!SDL_IsGameController(i))
				continue;
			SDL_GameController* controller = SDL_GameControllerFromInstanceID(SDL_JoystickGetDeviceInstanceID(i));
			if (nullptr != controller && SDL_GameControllerGetButton(controller, SDL_CONTROLLER_BUTTON_LEFTSTICK))
				padL3 = true;
			if (nullptr != controller && SDL_GameControllerGetButton(controller, SDL_CONTROLLER_BUTTON_RIGHTSTICK))
				padR3 = true;
		}
		if (padL3 && !mPrevPadL3)
			++mSwapRequests;
		mPrevPadL3 = padL3;

		// Pocket: C, or the gamepad's right stick button (E is L by default, which toggles fast-forward)
		const bool keyC = FTX::keyState(SDLK_c);
		if ((keyC && !mPrevKeyC && !anyModifier) || (padR3 && !mPrevPadR3))
			++mPocketRequests;
		mPrevKeyC = keyC;
		mPrevPadR3 = padR3;

		// #12: forget the swap wish in the main menu (the next game starts as Sonic)
		if (Game::hasInstance() && Game::instance().isInMainMenuMode())
			mSwapReset.store(1);

		// Gamepad: L toggles, not on Android (R is read as "held" in updateFastForward)
		bool padL = false;
		InputManager& inputManager = InputManager::instance();
		if (!inputManager.isUsingControlsLR())
		{
			padL = inputManager.getController(0).L.isPressed();
		#if !defined(PLATFORM_ANDROID)
			if (padL && !mPrevPadL)
				mFastForwardToggled = !mFastForwardToggled;
		#endif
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

	void Features::getScreenSizeInLevels(int& width, int& height) const
	{
		// The configured game screen (400 x 224) or, for the portrait ("4:3") shape, the Mega Drive's 320 x 224.
		// Never narrower than 320 (MIN_SCREEN_WIDTH): the game scripts use getScreenExtend() = (width - 320) / 2 as an
		// unsigned value, a narrower screen makes it about 32760 (#26: 304 pixels moved the left level border of Tails'
		// and Knuckles' AIZ 1 start far to the right, and the player died there again and again).
		// Never taller than 224 (#22): the scripts keep one horizontal scroll offset per line in RAM 0xffffe000..0xffffe37f;
		// the next bytes are the object collision list, which more lines overwrite (see docs/air.md "Zoom").
		const Vec2i& screen = Configuration::instance().mGameScreen;
		width = (mShape == SHAPE_4_3) ? MIN_SCREEN_WIDTH : std::max(screen.x, MIN_SCREEN_WIDTH);
		height = std::min(screen.y, MAX_SCREEN_HEIGHT);
		if (Zoom::instance().getFactor() > 1.0f)
		{
			// Zoom spike (#78, -s123zoom=): the scripts keep 224 lines (getScreenHeight() reports 224), the render target is taller
			width = std::max(width, 400);
			height = Zoom::instance().getScreenHeightInLevels();
		}
	#if defined(PLATFORM_WEB)
		if (mFillAspect > 0)
		{
			// Desktop app, "Fill": as wide as the window, in the range and steps upstream's dev mode allows (320 .. 496, 16 pixels)
			const int wanted = (height * mFillAspect / 1000 + 8) / 16 * 16;
			width = std::max(MIN_SCREEN_WIDTH + 0, std::min(wanted, 496));
		}
	#endif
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

	void Features::setLevelContext(bool inLevel)
	{
		// A level loads with the default screen size and gets its 4:3 size about a second later (behind the
		// title card): loading AIZ 1 with a narrower screen left the animated plant tiles with wrong patterns
		if (inLevel && !mLevelContext)
			mLevelSettleFrames = 60;
		mLevelContext = inLevel;
		applyScreenSize();
	}

	void Features::applyScreenSize()
	{
		int width, height;
		if (mLevelContext && mLevelSettleFrames <= 0)
			getScreenSizeInLevels(width, height);
		else
			getScreenSizeOutsideLevels(width, height);
		// Do not fight against other code changing the resolution (dev mode): only apply when our value changed
		if (width != mAppliedScreenWidth || height != mAppliedScreenHeight)
		{
			VideoOut::instance().setScreenSize(width, height);
			mAppliedScreenWidth = width;
			mAppliedScreenHeight = height;
		}
	}

	int Features::getCutsceneSkipMode() const
	{
	#if defined(PLATFORM_WEB)
		if (mCutsceneSkipMode >= 0)
			return mCutsceneSkipMode;
	#endif
		return mSkipWaiting;
	}

	bool Features::wantsCutsceneSkip()
	{
		const int mode = getCutsceneSkipMode();
		if (mode >= 2)
			return true;
		if (mode == 1 && mSkipRequest.exchange(0))
			mCutsceneSkipLatched = true;
		return mode == 1 && mCutsceneSkipLatched;
	}

	void Features::publishState()
	{
		if (mSkippableFrames > 0)
			--mSkippableFrames;

		// #70: a skippable cutscene (upstream's) is a skippable wait too, until Skip was pressed
		const bool inCutscene = Game::hasInstance() && Game::instance().hasSkippableCutscene();
		if (!inCutscene)
			mCutsceneSkipLatched = false;
		else if (getCutsceneSkipMode() == 1 && !mCutsceneSkipLatched)
			mSkippableFrames = std::max(mSkippableFrames, 1);
		const bool inPocketGame = mPocketMode.load() != 0 && EmulatorInterface::hasInstance() && (EmulatorInterface::instance().readMemory8(0xfffff600) & 0x7f) == 0x0c;
		const int state = (mFastForwardActive ? 0x01 : 0) | (mFastForwardToggled ? 0x02 : 0) | (mFastForwardSpeed << 16) | (mSkipWaiting << 24)
						| ((mLevelContext && Map::isLevelReady()) ? 0x04 : 0) | (Map::instance().isOpen() ? 0x08 : 0)		// Bit 2: in a normal level (map available), bit 3: map open
						| (Zoom::instance().isBossActive() ? 0x20 : 0) | (Zoom::instance().isHeldForBoss() ? 0x40 : 0)		// Bit 5: a boss is near or was reached in this act, bit 6: the zoom is held at 1x for it (#116)
						| (mSkippableFrames > 0 ? 0x10 : 0)		// Bit 4: a skippable wait runs (on-screen Skip, #24)
						| (inPocketGame ? 0x80 : 0);			// Bit 7: the pocket is on and a level or bonus stage runs (on-screen Pocket)
		mPublishedState.store(state);
	}

	void Features::applyJumpVolume()
	{
		AudioPlayer::setKeyVolumeScale(0x62, (float)mJumpVolume / 100.0f);		// 0x62 = SFX_JUMP
	}

	void Features::serialize(JsonSerializer& serializer)
	{
		if (serializer.beginObject("Sonic123"))
		{
			serializer.serialize("FastForwardSpeed", mFastForwardSpeed);
			serializer.serialize("SkipWaiting", mSkipWaiting);
			serializer.serialize("SidekickMode", mSidekickMode);
			serializer.serialize("JumpVolume", mJumpVolume);
			serializer.endObject();
		}
		if (serializer.isReading())
		{
			mFastForwardSpeed = clampSpeed(mFastForwardSpeed);
			mSkipWaiting = clampSkip(mSkipWaiting);
			mSidekickMode = (mSidekickMode == 1) ? 1 : 0;
			mJumpVolume = clampPercent(mJumpVolume);
			applyJumpVolume();
		}
		publishState();
	}

	void Features::registerScriptBindings(lemon::Module& module)
	{
		lemon::ModuleBindingsBuilder builder(module);
		const BitFlagSet<lemon::Function::Flag> defaultFlags(lemon::Function::Flag::ALLOW_INLINE_EXECUTION);

		builder.addNativeFunction("Sonic123Native.getSkipWaitingMode", lemon::wrap(&scriptGetSkipWaitingMode), defaultFlags);
		builder.addNativeFunction("Sonic123Native.setLevelContext", lemon::wrap(&scriptSetLevelContext), defaultFlags)
			.setParameters("inLevel");
		builder.addNativeFunction("Sonic123Native.bossGameMode", lemon::wrap(&scriptBossGameMode), defaultFlags)
			.setParameters("gameMode");
		builder.addNativeFunction("Sonic123Native.bossLevelInit", lemon::wrap(&scriptBossLevelInit), defaultFlags)
			.setParameters("normalLevel");
		builder.addNativeFunction("Sonic123Native.bossObjectsLoaded", lemon::wrap(&scriptBossObjectsLoaded), defaultFlags)
			.setParameters("objectTable", "typeTable");
		builder.addNativeFunction("Sonic123Native.bossUpdate", lemon::wrap(&scriptBossUpdate), defaultFlags);
		builder.addNativeFunction("Sonic123Native.bossInit", lemon::wrap(&scriptBossInit), defaultFlags)
			.setParameters("address");
		builder.addNativeFunction("Sonic123Native.getDeathMarginY", lemon::wrap(&scriptGetDeathMarginY), defaultFlags);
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
		builder.addNativeFunction("Sonic123Native.getPocketMode", lemon::wrap(&scriptGetPocketMode), defaultFlags);
		builder.addNativeFunction("Sonic123Native.takePocketRequest", lemon::wrap(&scriptTakePocketRequest), defaultFlags);
		builder.addNativeFunction("Sonic123Native.takePocketReset", lemon::wrap(&scriptTakePocketReset), defaultFlags);
		builder.addNativeFunction("Sonic123Native.setPocketHeld", lemon::wrap(&scriptSetPocketHeld), defaultFlags)
			.setParameters("shield");
		builder.addNativeFunction("Sonic123Native.markSkippable", lemon::wrap(&scriptMarkSkippable), defaultFlags);
		builder.addNativeFunction("Sonic123Native.takeSkipRequest", lemon::wrap(&scriptTakeSkipRequest), defaultFlags);
	}
}


extern "C"
{
	SONIC123_EXPORT void sonic123_setFastForwardHeld(int held)	{ sonic123::Features::instance().mExternalHold.store(held ? 1 : 0); }
	SONIC123_EXPORT void sonic123_toggleFastForward()			{ ++sonic123::Features::instance().mToggleRequests; }
	SONIC123_EXPORT void sonic123_setFastForwardSpeed(int speed)	{ sonic123::Features::instance().mRequestedSpeed.store(speed); }
	SONIC123_EXPORT void sonic123_setJumpVolume(int percent)	{ sonic123::Features::instance().mRequestedJumpVolume.store(percent); }
	SONIC123_EXPORT void sonic123_setMusicVolume(int percent)	{ sonic123::Features::instance().mRequestedMusicVolume.store(percent); }
	SONIC123_EXPORT void sonic123_setSoundVolume(int percent)	{ sonic123::Features::instance().mRequestedSoundVolume.store(percent); }
	SONIC123_EXPORT int sonic123_getMusicVolume()				{ return (int)(Configuration::instance().mAudio.mMusicVolume * 100.0f + 0.5f); }
	SONIC123_EXPORT int sonic123_getSoundVolume()				{ return (int)(Configuration::instance().mAudio.mSoundVolume * 100.0f + 0.5f); }
	SONIC123_EXPORT int sonic123_getJumpVolume()				{ return sonic123::Features::instance().mJumpVolume; }
	SONIC123_EXPORT void sonic123_setSkipWaiting(int mode)		{ sonic123::Features::instance().mRequestedSkipWaiting.store(mode); }
	SONIC123_EXPORT void sonic123_requestSkip()					{ sonic123::Features::instance().mSkipRequest.store(1); }
	SONIC123_EXPORT void sonic123_setScreenShape(int shape)		{ sonic123::Features::instance().mRequestedShape.store(shape); }
	SONIC123_EXPORT void sonic123_setZoom(int percent)			{ sonic123::Features::instance().mRequestedZoom.store(percent); }
	SONIC123_EXPORT void sonic123_setBossZoom(int allowed)		{ sonic123::Features::instance().mRequestedBossZoom.store(allowed != 0 ? 1 : 0); }
	SONIC123_EXPORT int  sonic123_getBossZoom()					{ return sonic123::Zoom::instance().isBossZoomAllowed() ? 1 : 0; }
	SONIC123_EXPORT int  sonic123_getZoom()						{ return (int)(sonic123::Zoom::instance().getFactor() * 100.0f + 0.5f); }
	SONIC123_EXPORT void sonic123_resumeFromFocusLoss()			{ Application::instance().requestResumeFromFocusLoss(); }	// #30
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

	// #38 test hook: read game RAM 0xffff0000 + (address & 0xffff) (objects of the boss fights)
	SONIC123_EXPORT int sonic123_debugPeek(int address, int bytes)
	{
		if (!EmulatorInterface::hasInstance())
			return -1;
		EmulatorInterface& emu = EmulatorInterface::instance();
		const uint32 a = 0xffff0000 | (uint32)(address & 0xffff);
		if (bytes == 1)			return emu.readMemory8(a);
		else if (bytes == 2)	return emu.readMemory16(a);
		else					return (int)emu.readMemory32(a);
	}
	SONIC123_EXPORT void sonic123_debugNextZone(int zoneAct)
	{
		sonic123::Features& f = sonic123::Features::instance();
		f.mDebugValues[0].store(zoneAct);
		f.mDebugAction.store(5);
	}

	SONIC123_EXPORT void sonic123_swapCharacter()				{ ++sonic123::Features::instance().mSwapRequests; }
	SONIC123_EXPORT void sonic123_setSidekickMode(int mode)	{ sonic123::Features::instance().mRequestedSidekickMode.store(mode == 1 ? 1 : 0); }
	SONIC123_EXPORT int  sonic123_getSidekickState()			{ return sonic123::Features::instance().mSidekickState.load(); }

	SONIC123_EXPORT void sonic123_setPocket(int mode)			{ sonic123::Features::instance().mPocketMode.store(sonic123::clampPocket(mode)); }
	SONIC123_EXPORT int  sonic123_getPocket()					{ return sonic123::Features::instance().mPocketMode.load(); }
	SONIC123_EXPORT int  sonic123_pocketHeld()					{ return (sonic123_getPocket() != 0) ? sonic123::Features::instance().mPocketHeld.load() : 0; }
	SONIC123_EXPORT void sonic123_usePocket()					{ ++sonic123::Features::instance().mPocketRequests; }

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
			case 39: return emu.readMemory16(0xffffe380);			// #22: collision list size (twice the objects), right after the scroll buffer
			// #31, #32 sidekick polish
			case 40: return emu.readMemory8(0xfffff73e);			// tails.carrying
			case 41: return emu.readMemory8(0xffffb04a + 0x20);	// sidekick's state (animation): 0 running, 2 rolling, 0x22 Sonic hanging on Tails
			case 42: return emu.readMemory8(0xffffb000 + 0x20);	// player 1's state: Tails 0x20 / 0x21 flying, 0x22 / 0x23 / 0x27 carrying
			case 43: return (int16)emu.readMemory16(0xffffb04a + 0x1a);	// sidekick's y velocity
			// #70: upstream's skippable cutscene runs, #74: the player's x speed, player 1's control_override
			case 44: return (Game::hasInstance() && Game::instance().hasSkippableCutscene()) ? 1 : 0;
			case 45: return (int16)emu.readMemory16(0xffffb000 + 0x18);
			case 46: return emu.readMemory8(0xfffff7ca);		// player1.control_override
			case 60: return (int)VideoOut::instance().getScreenHeight();	// #79: real render height (280 at 1.25x); case 13 is the same
			case 61: return sonic123_getZoom();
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
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_setSkipWaiting(JNIEnv*, jclass, jint mode)			{ sonic123_setSkipWaiting(mode); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_setMusicVolume(JNIEnv*, jclass, jint percent)			{ sonic123_setMusicVolume(percent); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_setSoundVolume(JNIEnv*, jclass, jint percent)			{ sonic123_setSoundVolume(percent); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_setJumpVolume(JNIEnv*, jclass, jint percent)			{ sonic123_setJumpVolume(percent); }
		JNIEXPORT jint JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_getState(JNIEnv*, jclass)							{ return sonic123_getState(); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_swapCharacter(JNIEnv*, jclass)						{ sonic123_swapCharacter(); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_setSidekickMode(JNIEnv*, jclass, jint mode)		{ sonic123_setSidekickMode(mode); }
		JNIEXPORT jint JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_getSidekickState(JNIEnv*, jclass)					{ return sonic123_getSidekickState(); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_setPocket(JNIEnv*, jclass, jint mode)				{ sonic123_setPocket(mode); }
		JNIEXPORT jint JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_getPocket(JNIEnv*, jclass)							{ return sonic123_getPocket(); }
		JNIEXPORT jint JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_pocketHeld(JNIEnv*, jclass)							{ return sonic123_pocketHeld(); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_usePocket(JNIEnv*, jclass)							{ sonic123_usePocket(); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_requestSkip(JNIEnv*, jclass)						{ sonic123_requestSkip(); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_setScreenShape(JNIEnv*, jclass, jint shape)		{ sonic123_setScreenShape(shape); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_setZoom(JNIEnv*, jclass, jint percent)			{ sonic123_setZoom(percent); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_setBossZoom(JNIEnv*, jclass, jint allowed)		{ sonic123_setBossZoom(allowed); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_resumeFromFocusLoss(JNIEnv*, jclass)				{ sonic123_resumeFromFocusLoss(); }
	}
#endif

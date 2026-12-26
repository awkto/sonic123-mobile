// SPDX-License-Identifier: MIT
// sonic123: what the desktop app's page (desktop/app/engine/s3k/embed.html) needs on top of Features / MenuBridge / Zoom.
// Web build only, and nothing here does anything until the page calls it, so the public web page behaves as before.
//
//  - buttons: the app reads keyboard and gamepads itself and hands over a mask; the engine's own input devices are kept away
//    from it by the page
//  - freeze: stops the whole main loop (the page suspends the sound), so nothing of the game or A.I.R.'s menus runs
//  - A.I.R.'s own game settings (Drop Dash, Super Peel-Out, level layouts, ...) and the soundtrack choice, live
//  - state: values the menus show that the other exports do not have

#include "sonic3air/pch.h"

#if defined(PLATFORM_WEB)

#include "sonic3air/sonic123/Features.h"
#include "sonic3air/ConfigurationImpl.h"
#include "sonic3air/audio/AudioOut.h"
#include "sonic3air/data/SharedDatabase.h"

#include "oxygen/application/input/InputManager.h"
#include "oxygen/simulation/EmulatorInterface.h"

#include <emscripten.h>


namespace sonic123
{
	namespace
	{
		// The app's button bits, as GamePadView.java
		enum Button { UP = 1, DOWN = 2, LEFT = 4, RIGHT = 8, A = 16, B = 32, START = 64, SUPER = 128 };
		const int BUTTON_COUNT = 8;
		const uint32 MIN_PRESS_MS = 34;		// A tap shorter than a simulation frame still counts (two frames at 60 Hz)

		class EmbedInput : public InputFeeder
		{
		public:
			void setButtons(int mask)
			{
				const uint32 now = SDL_GetTicks();
				for (int i = 0; i < BUTTON_COUNT; ++i)
				{
					if ((mask & ~mMask) & (1 << i))
						mHoldUntil[i] = now + MIN_PRESS_MS;
				}
				mMask = mask;
			}

			void updateControls() override
			{
				const uint32 now = SDL_GetTicks();
				int mask = mMask;
				for (int i = 0; i < BUTTON_COUNT; ++i)
				{
					if ((int32)(mHoldUntil[i] - now) > 0)
						mask |= (1 << i);
				}
				InputManager::ControllerScheme& c = mInputManager->accessController(0);
				c.Up.mState	   = (mask & UP) != 0;
				c.Down.mState  = (mask & DOWN) != 0;
				c.Left.mState  = (mask & LEFT) != 0;
				c.Right.mState = (mask & RIGHT) != 0;
				c.A.mState	   = (mask & A) != 0;
				c.B.mState	   = (mask & B) != 0;
				c.Y.mState	   = (mask & SUPER) != 0;		// A.I.R.: Super / Hyper transformation in mid-air, or cancel it
				c.Start.mState = (mask & START) != 0;
			}

		private:
			int mMask = 0;
			uint32 mHoldUntil[BUTTON_COUNT] = { 0 };
		};

		EmbedInput& embedInput()
		{
			static EmbedInput input;
			return input;
		}
	}
}


extern "C"
{
	// Once, after main() has started: from now on player 1 is what sonic123_embedButtons says
	EMSCRIPTEN_KEEPALIVE int sonic123_embedStart()
	{
		if (!InputManager::hasInstance())
			return 0;
		sonic123::embedInput().registerAtInputManager(InputManager::instance());
		sonic123::Features::instance().mDesktopApp = true;
		return 1;
	}

	EMSCRIPTEN_KEEPALIVE void sonic123_embedButtons(int mask)		{ sonic123::embedInput().setButtons(mask); }

	EMSCRIPTEN_KEEPALIVE void sonic123_embedFreeze(int on)
	{
		if (on)
			emscripten_pause_main_loop();
		else
			emscripten_resume_main_loop();
	}

	// A.I.R.'s game settings by id (SharedDatabase::Setting::Type); 0 = not a setting, or too early
	EMSCRIPTEN_KEEPALIVE int sonic123_embedSetSetting(unsigned int id, int value)
	{
		if (!Configuration::hasInstance() || nullptr == SharedDatabase::getSetting(id))
			return 0;
		ConfigurationImpl::instance().mLocalGameSettings.setValue(id, (uint32)value);
		return 1;
	}
	EMSCRIPTEN_KEEPALIVE int sonic123_embedGetSetting(unsigned int id)
	{
		return (Configuration::hasInstance() && nullptr != SharedDatabase::getSetting(id)) ? (int)SharedDatabase::getSettingValue(id) : -1;
	}

	// 0 = original (emulated), 1 = remastered; live, the tune that plays goes on, the next one uses the choice. Returns the choice in force.
	EMSCRIPTEN_KEEPALIVE int sonic123_embedSetSoundtrack(int remastered)
	{
		if (!Configuration::hasInstance() || !AudioOut::hasInstance())
			return -1;
		ConfigurationImpl& config = ConfigurationImpl::instance();
		const int wanted = (remastered != 0 && AudioOut::instance().hasLoadedRemasteredSoundtrack()) ? 1 : 0;
		if (config.mActiveSoundtrack != wanted)
		{
			config.mActiveSoundtrack = wanted;
			AudioOut::instance().onSoundtrackPreferencesChanged();
		}
		return wanted;
	}

	// Skippable cutscenes apart from the act end waits: 0 off, 1 on press, 2 automatic, -1 = as sonic123_setSkipWaiting
	EMSCRIPTEN_KEEPALIVE void sonic123_embedSetCutsceneSkip(int mode)	{ sonic123::Features::instance().mCutsceneSkipMode = (mode < 0 || mode > 2) ? -1 : mode; }

	// Levels as wide as the window: its width / height in permille; 0 = the shape's own width
	EMSCRIPTEN_KEEPALIVE void sonic123_embedSetFill(int permille)		{ sonic123::Features::instance().mFillAspect = (permille < 0) ? 0 : permille; }
}

#endif

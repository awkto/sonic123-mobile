// SPDX-License-Identifier: MIT
// sonic123: the bridge between the app's own menu and A.I.R. -- see MenuBridge.h

#include "sonic3air/pch.h"
#include "sonic3air/sonic123/MenuBridge.h"
#include "sonic3air/sonic123/Features.h"
#include "sonic3air/Game.h"

#include "oxygen/application/Application.h"
#include "oxygen/application/Configuration.h"
#include "sonic3air/audio/AudioOut.h"
#include "oxygen/simulation/EmulatorInterface.h"
#include "oxygen/simulation/Simulation.h"

#include <lemon/program/function/FunctionWrapper.h>
#include <lemon/program/Module.h>
#include <lemon/program/ModuleBindingsBuilder.h>

#include <algorithm>
#include <cstdlib>
#include <cstring>
#include <vector>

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
		const uint32_t SLOTS_SIZE = 0x50;		// 8 slots x 10 bytes
		const uint32_t EXT_SIZE = 0x100;		// 8 slots x 0x20 bytes (score at +0)
		const uint32_t ADDRESS_GAME_MODE = 0xfffff600;

		const char* const OPTION_NAMES[] = { "noflightassist", "flightcancel" };		// Ids of Sonic123Menu.getOption (scripts/sonic123/menu.lemon)
		const int OPTION_COUNT = 2;

		bool startsWith(const std::string& text, const char* prefix)	{ return text.rfind(prefix, 0) == 0; }
	}

	MenuBridge& MenuBridge::instance()
	{
		static MenuBridge bridge;
		return bridge;
	}

	bool MenuBridge::readParameter(const std::string& parameter)
	{
		if (startsWith(parameter, "-s123game="))
		{
			const std::string value = parameter.substr(10);
			mGame = (value == "s3") ? S3 : (value == "sk") ? SK : S3K;
			mActive = true;
			mStartPending = !mIntro;
			return true;
		}
		if (startsWith(parameter, "-s123slots="))
		{
			// a folder (absolute) for the slot file instead of <app data>/sonic123: a launcher hosted in an app keeps its own slots
			const std::string value = parameter.substr(11);
			mSlotsDir.assign(value.begin(), value.end());
			if (!mSlotsDir.empty() && mSlotsDir.back() != L'/')
				mSlotsDir += L'/';
			return true;
		}
		if (startsWith(parameter, "-s123rules="))
		{
			// #28: the game's rules only (no app slots, A.I.R.'s menus stay)
			const std::string value = parameter.substr(11);
			mGame = (value == "s3") ? S3 : (value == "sk") ? SK : S3K;
			return true;
		}
		if (startsWith(parameter, "-s123testfinish="))
		{
			mTestFinishFrames = atoi(parameter.c_str() + 16);
			return true;
		}
		if (startsWith(parameter, "-s123testending="))
		{
			mTestEndingFrames = atoi(parameter.c_str() + 16);
			return true;
		}
		if (startsWith(parameter, "-s123slot="))
		{
			mSlot = atoi(parameter.c_str() + 10);
			if (mSlot < 0 || mSlot > 7)	// sonic123: 4 or 8 slots in the app, the data select's 8
				mSlot = -1;
			return true;
		}
		if (startsWith(parameter, "-s123chars="))
		{
			mChars = atoi(parameter.c_str() + 11);
			if (mChars < 0 || mChars > 4)
				mChars = -1;
			return true;
		}
		if (startsWith(parameter, "-s123zone="))
		{
			mStartZone = atoi(parameter.c_str() + 10);
			if (mStartZone < 0 || mStartZone > 13)
				mStartZone = -1;
			return true;
		}
		if (startsWith(parameter, "-s123opt="))
		{
			// #49: options of the app's slot, names separated by ':' (or '+'), unknown names are ignored
			std::string list = parameter.substr(9);
			mOptions = 0;
			size_t pos = 0;
			while (pos <= list.size())
			{
				size_t end = list.find_first_of(":+", pos);
				if (end == std::string::npos)
					end = list.size();
				const std::string name = list.substr(pos, end - pos);
				for (int i = 0; i < OPTION_COUNT; ++i)
				{
					if (name == OPTION_NAMES[i])
						mOptions |= (1 << i);
				}
				pos = end + 1;
			}
			return true;
		}
		if (startsWith(parameter, "-s123musicvol="))
		{
			Features::instance().mArgMusicVolume = std::max(0, std::min(100, atoi(parameter.c_str() + 14)));	// #60
			return true;
		}
		if (startsWith(parameter, "-s123sfxvol="))
		{
			Features::instance().mArgSoundVolume = std::max(0, std::min(100, atoi(parameter.c_str() + 12)));	// #60
			return true;
		}
		if (startsWith(parameter, "-s123jumpvol="))
		{
			// #48: volume of the jump sound only, 0..100 (percent of the sound effect volume); this run only
			Features::instance().mArgJumpVolume = std::max(0, std::min(100, atoi(parameter.c_str() + 13)));
			return true;
		}
		if (startsWith(parameter, "-s123skip="))
		{
			// #70: skip mode (0 off, 1 on button press, 2 automatic) for act end waits, cutscenes, title cards; this run only
			Features::instance().mArgSkipWaiting = std::max(0, std::min(2, atoi(parameter.c_str() + 10)));
			return true;
		}
		if (startsWith(parameter, "-s123pocket="))
		{
			sonic123_setPocket(atoi(parameter.c_str() + 12));	// Pocket for a second shield: 0 off, 1 same zone, 2 all zones
			return true;
		}
		if (startsWith(parameter, "-s123intro="))
		{
			mIntro = (atoi(parameter.c_str() + 11) != 0);
			mActive = true;
			mStartPending = false;
			return true;
		}
		return false;
	}

	bool MenuBridge::takeStartRequest()
	{
		const bool pending = mStartPending && !mIntro;
		mStartPending = false;
		return pending;
	}

	std::wstring MenuBridge::slotFilePath() const
	{
		static const wchar_t* NAMES[] = { L"slots-s3k.bin", L"slots-s3.bin", L"slots-sk.bin" };
		const std::wstring dir = mSlotsDir.empty() ? Configuration::instance().mGameAppDataPath + L"sonic123/" : mSlotsDir;
		return dir + NAMES[(mGame >= 0 && mGame <= 2) ? mGame : 0];
	}

	void MenuBridge::loadSlots(uint32_t slotsAddress, uint32_t extAddress)
	{
		EmulatorInterface& emu = EmulatorInterface::instance();
		// Defaults: all 8 slots empty (0x80), no extra data -- as InitSaveSlots before it loads the persistent data
		for (uint32_t i = 0; i < SLOTS_SIZE; ++i)
			emu.writeMemory8(slotsAddress + i, (i % 10 == 0) ? 0x80 : 0);
		for (uint32_t i = 0; i < EXT_SIZE; ++i)
			emu.writeMemory8(extAddress + i, 0);

		std::vector<uint8> data;
		if (!FTX::FileSystem->readFile(slotFilePath(), data) || data.size() < SLOTS_SIZE)
			return;
		for (uint32_t i = 0; i < SLOTS_SIZE; ++i)
			emu.writeMemory8(slotsAddress + i, data[i]);
		for (uint32_t i = 0; i < EXT_SIZE && SLOTS_SIZE + i < data.size(); ++i)
			emu.writeMemory8(extAddress + i, data[SLOTS_SIZE + i]);
	}

	void MenuBridge::saveSlots(uint32_t slotsAddress, uint32_t extAddress)
	{
		EmulatorInterface& emu = EmulatorInterface::instance();
		std::vector<uint8> data(SLOTS_SIZE + EXT_SIZE);
		for (uint32_t i = 0; i < SLOTS_SIZE; ++i)
			data[i] = emu.readMemory8(slotsAddress + i);
		for (uint32_t i = 0; i < EXT_SIZE; ++i)
			data[SLOTS_SIZE + i] = emu.readMemory8(extAddress + i);
		const std::wstring path = slotFilePath();
		FTX::FileSystem->createDirectory(mSlotsDir.empty() ? Configuration::instance().mGameAppDataPath + L"sonic123" : mSlotsDir);
	#if defined(PLATFORM_WEB)
		// #28: the web build has no app reading the file, and the IndexedDB sync that each save starts fails when a file it
		// lists is renamed away meanwhile: write it directly
		FTX::FileSystem->saveFile(path, data);
	#else
		// Write next to it and rename, so the app never reads a half written file
		const std::wstring tempPath = path + L".tmp";
		if (FTX::FileSystem->saveFile(tempPath, data))
			FTX::FileSystem->renameFile(tempPath, path);
	#endif
	}

	uint8_t MenuBridge::scriptActive()					{ return (instance().mActive && !instance().mIntro) ? 1 : 0; }
	uint8_t MenuBridge::scriptGetGame()					{ return (uint8_t)instance().mGame; }
	uint8_t MenuBridge::scriptGetSlot()					{ return (instance().mSlot < 0) ? 0xff : (uint8_t)instance().mSlot; }
	uint8_t MenuBridge::scriptGetChars()				{ return (instance().mChars < 0) ? 0xff : (uint8_t)instance().mChars; }
	uint8_t MenuBridge::scriptGetOption(uint8_t option)	{ return (option < OPTION_COUNT && (instance().mOptions & (1 << option))) ? 1 : 0; }
	uint8_t MenuBridge::scriptGetStartZone()			{ return (instance().mStartZone < 0) ? 0xff : (uint8_t)instance().mStartZone; }
	void MenuBridge::scriptLoadSlots(uint32_t slotsAddress, uint32_t extAddress)	{ instance().loadSlots(slotsAddress, extAddress); }
	void MenuBridge::scriptSaveSlots(uint32_t slotsAddress, uint32_t extAddress)	{ instance().saveSlots(slotsAddress, extAddress); }

	// The game's own pause (scripts/maingame/game_pause.lemon, "GamePause.Menu") runs Sonic123Menu.pauseForApp instead of its
	// menu: it keeps the frozen game on screen frame by frame until the app's sheet resumes it or restarts the act
	void MenuBridge::scriptSetPaused(uint8_t paused)
	{
		MenuBridge& b = instance();
		b.mScriptPaused = (paused != 0);
		if (paused)
			b.mState |= 1;
		else
			b.mState &= ~1;
	}

	uint8_t MenuBridge::scriptTakeRequest()
	{
		const int r = instance().mScriptRequest;
		instance().mScriptRequest = 0;
		return (uint8_t)r;
	}

	// #38: an ending started (scripts/sonic123/endings.lemon, Sonic123.onEnding: Sonic's ending zone, Knuckles' ending in Sky Sanctuary)
	void MenuBridge::scriptOnEnding()
	{
		MenuBridge& b = instance();
		if (b.mActive && !b.mIntro && b.mGame == SK)
			b.mSKEnding = true;
	}

	// sonic123 (#113): intro mode, the title script asks for the app's first tap (as a press of Start during the animation) and
	// reports when the title is finished, so the second tap opens the menu
	uint8_t MenuBridge::scriptIntroSkip()				{ return (instance().mIntro && instance().mIntroSkip.load()) ? 1 : 0; }
	void MenuBridge::scriptSetTitleIdle(uint8_t idle)	{ instance().mTitleIdle.store(idle != 0); }

	void MenuBridge::registerScriptBindings(lemon::Module& module)
	{
		lemon::ModuleBindingsBuilder builder(module);
		const BitFlagSet<lemon::Function::Flag> defaultFlags(lemon::Function::Flag::ALLOW_INLINE_EXECUTION);

		builder.addNativeFunction("Sonic123Menu.isActive", lemon::wrap(&scriptActive), defaultFlags);
		builder.addNativeFunction("Sonic123Menu.getGame", lemon::wrap(&scriptGetGame), defaultFlags);
		builder.addNativeFunction("Sonic123Menu.getSlot", lemon::wrap(&scriptGetSlot), defaultFlags);
		builder.addNativeFunction("Sonic123Menu.getCharacters", lemon::wrap(&scriptGetChars), defaultFlags);
		builder.addNativeFunction("Sonic123Menu.getOption", lemon::wrap(&scriptGetOption), defaultFlags)
			.setParameters("option");
		builder.addNativeFunction("Sonic123Menu.getStartZone", lemon::wrap(&scriptGetStartZone), defaultFlags);
		builder.addNativeFunction("Sonic123Menu.loadSlots", lemon::wrap(&scriptLoadSlots), defaultFlags)
			.setParameters("slotsAddress", "extAddress");
		builder.addNativeFunction("Sonic123Menu.saveSlots", lemon::wrap(&scriptSaveSlots), defaultFlags)
			.setParameters("slotsAddress", "extAddress");
		builder.addNativeFunction("Sonic123Menu.setPaused", lemon::wrap(&scriptSetPaused), defaultFlags)
			.setParameters("paused");
		builder.addNativeFunction("Sonic123Menu.takeRequest", lemon::wrap(&scriptTakeRequest), defaultFlags);
		builder.addNativeFunction("Sonic123Menu.introSkip", lemon::wrap(&scriptIntroSkip), defaultFlags);
		builder.addNativeFunction("Sonic123Menu.setTitleIdle", lemon::wrap(&scriptSetTitleIdle), defaultFlags)
			.setParameters("idle");
		builder.addNativeFunction("Sonic123Menu.onEnding", lemon::wrap(&scriptOnEnding), defaultFlags);
	}

	void MenuBridge::update()
	{
		if (!mActive || !EmulatorInterface::hasInstance())
			return;

		const int request = mRequest.exchange(0);
		if (mScriptPaused && (request == 1 || request == 2))
		{
			mScriptRequest = request;		// For Sonic123Menu.pauseForApp
		}
		else if (request == 1 || request == 2)
		{
			resumeGame();
			if (request == 2)
				::Game::instance().restartLevel();
		}

		if (mEnded || mIntro)
			return;
		const uint8 gameMode = EmulatorInterface::instance().readMemory8(ADDRESS_GAME_MODE) & 0x7f;
		const bool inLevel = (gameMode == 0x0c);
		if (request == 3 && inLevel && !mPaused && Application::instance().getSimulation().getSpeed() > 0.0f)
			onGamePaused();		// Back key: pause as Start does
		if (inLevel)
			mState |= 4;
		else
			mState &= ~4;
		// #28: Sonic 3's ending (A.I.R.'s Sonic / Tails ending and credits) is over when the game leaves the level mode
		if (mSonic3Ending && !inLevel)
			endGame(8);
		// #38: the same for Sonic & Knuckles: its endings end with the game going back to the SEGA screen (the slot was saved as
		// complete by the final boss, SaveGameOnLevelFinished)
		if (mSKEnding && !inLevel)
			endGame(8);
		// Back at the data select (e.g. game over without continues) or the title screen: the app's slot screen takes over
		if ((mState & 8) == 0 && (gameMode == 0x4c || gameMode == 0x04) && (mState & 0x10))
			endGame(0);
		if (inLevel)
			mState |= 0x10;		// Bit 4: was in a level (the start went through)
		if (inLevel && mTestFinishFrames > 0 && --mTestFinishFrames == 0)
			Features::instance().mDebugAction.store(3);		// Test aid, see -s123testfinish=
		// Test aid, see -s123testending=: N frames into the first level go to the Death Egg's final boss, then defeat it
		if (inLevel && mTestEndingFrames > 0 && --mTestEndingFrames == 0)
		{
			Features::instance().mDebugValues[0].store(0x1700);
			Features::instance().mDebugAction.store(5);
			mTestEndingBossFrames = 400;
		}
		else if (inLevel && mTestEndingBossFrames > 0 && --mTestEndingBossFrames == 0)
			Features::instance().mDebugAction.store(6);
		// Sonic 3 alone: whatever way the game got into Mushroom Hill (or beyond), it is over here
		if (mGame == S3 && inLevel && (EmulatorInterface::instance().readMemory16(0xfffffe10) >> 8) == 0x07)
			endGame(8);
	}

	bool MenuBridge::onGamePaused()
	{
		if (!mActive || mIntro)
			return false;
		Application::instance().getSimulation().setSpeed(0.0f);
		AudioOut::instance().pauseSoundContext(AudioOut::CONTEXT_INGAME + AudioOut::CONTEXT_MUSIC);
		AudioOut::instance().pauseSoundContext(AudioOut::CONTEXT_INGAME + AudioOut::CONTEXT_SOUND);
		mPaused = true;
		mState |= 1;
		return true;
	}

	void MenuBridge::resumeGame()
	{
		if (!mPaused)
			return;
		mPaused = false;
		mState &= ~1;
		Simulation& simulation = Application::instance().getSimulation();
		simulation.setSpeed(simulation.getDefaultSpeed());
		AudioOut::instance().resumeSoundContext(AudioOut::CONTEXT_INGAME + AudioOut::CONTEXT_MUSIC);
		AudioOut::instance().resumeSoundContext(AudioOut::CONTEXT_INGAME + AudioOut::CONTEXT_SOUND);
	}

	void MenuBridge::endGame(int extraBits)
	{
		if (mEnded)
			return;
		mEnded = true;
		Application::instance().getSimulation().setSpeed(0.0f);
		AudioOut::instance().pauseSoundContext(AudioOut::CONTEXT_INGAME + AudioOut::CONTEXT_MUSIC);
		AudioOut::instance().pauseSoundContext(AudioOut::CONTEXT_INGAME + AudioOut::CONTEXT_SOUND);
		mState |= 2 | extraBits;
	}

	bool MenuBridge::onOpenMainMenu()
	{
		if (!mActive)
			return false;
		// The intro / title screen is over, or a game would return to A.I.R.'s main menu: back to the app instead
		mEnded = true;
		mState |= 2 | (mSonic3Ending ? 8 : 0);
		return true;
	}

	uint16_t MenuBridge::onTriggerNextZone(uint16_t zoneAndAct)
	{
		// Sonic 3 alone ends after Launch Base (the slot was saved as completed in SaveGameOnLevelFinished, scripts/sonic123/menu.lemon).
		// #28: instead of Mushroom Hill, Sonic / Tails go on to the ending. The original Sonic 3 cartridge has its own short ending
		// (a pose after the boss, then a credits text screen) that is not part of the S&K code A.I.R. is made from; A.I.R.'s Sonic / Tails
		// ending (the Tornado, Angel Island rising) with the "Sonic the Hedgehog 3" logo stands in for it. Knuckles has no ending
		// of his own before Mushroom Hill: his run stops here and the app shows that Sonic 3 is complete.
		if (!mIntro && mGame == S3 && (zoneAndAct >> 8) == 0x07)
		{
			const bool knuckles = EmulatorInterface::hasInstance() && (EmulatorInterface::instance().readMemory16(0xffffff0a) & 0xff) >= 3;
			if (!knuckles)
			{
				mSonic3Ending = true;
				return 0x0d01;		// The Sonic / Tails outro, as the Death Egg's final boss triggers it
			}
			if (mActive)
				endGame(8);
		}
		return zoneAndAct;
	}

	bool MenuBridge::overrideSetting(uint32_t settingId, uint32_t& value) const
	{
		// #28: each cartridge's own versions of the tracks that differ between Sonic 3 and Sonic & Knuckles
		// (A.I.R.'s soundtrack settings: 0 = Sonic 3 version, 1 = S&K version)
		if (mGame != S3 && mGame != SK)
			return false;
		switch (settingId)
		{
			case 0x80400201:	// SETTING_AUDIO_EXTRALIFE_JINGLE
			case 0x80400301:	// SETTING_AUDIO_INVINCIBILITY_THEME
			case 0x80400501:	// SETTING_AUDIO_MINIBOSS_THEME
			case 0x80400601:	// SETTING_AUDIO_KNUCKLES_THEME
			case 0x80400a01:	// SETTING_AUDIO_CONTINUE_SCREEN
				value = (mGame == S3) ? 0 : 1;
				return true;
			default:
				return false;
		}
	}
}


extern "C"
{
	SONIC123_EXPORT int sonic123_menuGetState()				{ return sonic123::MenuBridge::instance().mState.load() & 0x0f; }
	SONIC123_EXPORT void sonic123_introSkip()	{ sonic123::MenuBridge::instance().mIntroSkip.store(true); }
	SONIC123_EXPORT void sonic123_menuRequest(int request)	{ sonic123::MenuBridge::instance().mRequest.store(request); }

	// #66, #69: the game's own emerald table (0xffffffb2 + emerald): 0 none, 1 Chaos Emerald, 2 traded at Hidden Palace
	// (not won yet), 3 Super Emerald. Result: bits 0-6 Chaos, bits 8-14 Super (state 3 only), bits 16-22 traded (state 2)
	SONIC123_EXPORT int sonic123_getEmeralds()
	{
		if (!EmulatorInterface::hasInstance())
			return 0;
		EmulatorInterface& emu = EmulatorInterface::instance();
		int bits = 0;
		for (int i = 0; i < 7; ++i)
		{
			const int e = emu.readMemory8(0xffffffb2 + i);
			const int st = e & 3;
			bits |= (st & 1) << i;
			if (st == 3)
				bits |= 1 << (8 + i);
			else if (st == 2)
				bits |= 1 << (16 + i);
		}
		return bits;
	}

	// #67: option 0 of OPTION_NAMES (noflightassist)
	SONIC123_EXPORT void sonic123_setNoFlightAssist(int on)
	{
		if (on)
			sonic123::MenuBridge::instance().mOptions |= 1u;
		else
			sonic123::MenuBridge::instance().mOptions &= ~1u;
	}

	// option 1 of OPTION_NAMES (flightcancel)
	SONIC123_EXPORT void sonic123_setFlightCancel(int on)
	{
		if (on)
			sonic123::MenuBridge::instance().mOptions |= 2u;
		else
			sonic123::MenuBridge::instance().mOptions &= ~2u;
	}

	// The options in force, bit per name of OPTION_NAMES: 1 = noflightassist, 2 = flightcancel
	SONIC123_EXPORT int sonic123_getOptions()		{ return (int)sonic123::MenuBridge::instance().mOptions.load(); }

	SONIC123_EXPORT int sonic123_menuInfo(int what)
	{
		if (!EmulatorInterface::hasInstance())
			return -1;
		EmulatorInterface& emu = EmulatorInterface::instance();
		switch (what)
		{
			case 0:  return emu.readMemory16(0xffffee4e);		// Apparent zone/act (as on the title cards)
			case 1:  return emu.readMemory16(0xffffff0a);		// Characters (levelselect.characters)
			case 2:  return emu.readMemory8(0xfffffe12);		// Lives
			case 3:
			{
				int bits = 0;
				for (int i = 0; i < 7; ++i)
					bits |= (emu.readMemory8(0xffffffb2 + i) & 0x03) << (i * 2);
				return bits;
			}
			case 4:  return (int)emu.readMemory32(0xfffffe26);	// Score
			case 5:  return emu.readMemory8(0xfffff600);		// Game mode
			case 6:  return sonic123::MenuBridge::instance().mTitleIdle.load() ? 1 : 0;		// #113: the intro's title is finished
			default: return -1;
		}
	}
}


#if defined(PLATFORM_ANDROID)
	#include <jni.h>

	// JNI wrappers for org.eukaryot.sonic3air.Sonic123Menu (static native methods)
	extern "C"
	{
		JNIEXPORT jint JNICALL Java_org_eukaryot_sonic3air_Sonic123Menu_nativeState(JNIEnv*, jclass)				{ return sonic123_menuGetState(); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Menu_nativeIntroSkip(JNIEnv*, jclass)			{ sonic123_introSkip(); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Menu_nativeRequest(JNIEnv*, jclass, jint request)	{ sonic123_menuRequest(request); }
		JNIEXPORT jint JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_getEmeralds(JNIEnv*, jclass)					{ return sonic123_getEmeralds(); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_setNoFlightAssist(JNIEnv*, jclass, jboolean on)	{ sonic123_setNoFlightAssist(on ? 1 : 0); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_setFlightCancel(JNIEnv*, jclass, jboolean on)	{ sonic123_setFlightCancel(on ? 1 : 0); }
		JNIEXPORT jint JNICALL Java_org_eukaryot_sonic3air_Sonic123Menu_nativeInfo(JNIEnv*, jclass, jint what)		{ return sonic123_menuInfo(what); }
	}
#endif

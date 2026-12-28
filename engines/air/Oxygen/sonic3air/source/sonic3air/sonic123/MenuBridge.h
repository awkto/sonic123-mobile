// SPDX-License-Identifier: MIT
// sonic123: the bridge between the app's own menu (Sonic Classics, android/) and A.I.R. (#9).
//
// The app starts the engine straight into a game from its save slot screen, skipping the disclaimer, title and
// menus, and shows its own pause sheet instead of A.I.R.'s pause menu. Engine arguments (Android: GameActivity):
//
//   -s123game=s3k|s3|sk   which game: Sonic 3 & Knuckles (from Angel Island), Sonic 3 (ends after Launch Base),
//                         Sonic & Knuckles (from Mushroom Hill). Each has its own slot file.
//   -s123slot=0..7        the save slot; -1 = no save
//   -s123slots=<dir>      the folder (absolute) of the slot file slots-<game>.bin, default <app data>/sonic123; a launcher hosted
//                         in Sonic Classics keeps its own slots there, apart from the Classics cards
//   -s123chars=0..4       new game in that slot (or no save) with these characters (0 Sonic & Tails, 1 Sonic,
//                         2 Tails, 3 Knuckles, 4 Knuckles & Tails); without it the slot is continued
//   -s123zone=<index>     start zone (data select zone index, 0 = Angel Island .. 13 = Doomsday): for a cleared slot,
//                         and Sonic & Knuckles' new games (6 = Mushroom Hill)
//   -s123opt=<name>[:<name>...]  per-slot options (#49), 'noflightassist' = the CPU Tails does not fly or carry in play (no Tails Assist); his respawn fly-in stays (Sonic123Menu.getOption(0));
//                         ':' separates (the web page's ?args= list uses ','), unknown names are ignored; without it all off
//   -s123musicvol=0..100, -s123sfxvol=0..100   music / sound effect volume (#60), A.I.R.'s own Music / Sound volume options; this run only
//   -s123jumpvol=0..100   volume of the jump sound only, percent of the sound effect volume (#48); this run only, the saved
//                         setting (settings.json Sonic123.JumpVolume, Sonic123Native.setJumpVolume) is the default
//   -s123skip=0..2        skip mode for act end waits, skippable cutscenes (#70) and title cards (#71): 0 off, 1 on button press
//                         (the on-screen Skip), 2 automatic; this run only, the saved setting (Sonic123Native.setSkipWaiting) is the default
//   -s123pocket=0..2      pocket for a second shield: 0 off (default), 1 kept through the acts of a zone, 2 kept in the next zones too;
//                         this run only (live: Sonic123Native.setPocket)
//   -s123intro=1          play the original intro and title screen only; ends when it would open the main menu
//   -s123intro=2          the same for the engine; the app (GameMenuHost, IntroStart) ends it when the title gives way to the demo (#108)
//   -s123rules=s3|sk      only the rules of Sonic 3 alone / Sonic & Knuckles alone, without the app's slots and menu (web
//                         page's ?game=; -s123game= sets them too)
//   -s123testfinish=N     test aid (#28): N frames into the first level, finish Launch Base 2 as its final boss does
//   -s123testending=N     test aid: N frames into the first level, go to the Death Egg's final boss and defeat it (the ending, credits)
//
// Rules (#28): Sonic & Knuckles alone sets the original's "S&K alone" flag (scripts/sonic123/menu.lemon, applyGameRules), so the
// scripts translated from the original take their S&K-alone paths. Sonic 3 alone has no such flag in the S&K code: the scripts
// ask Sonic123Menu.isSonic3Alone() where Sonic 3 differs, and the Launch Base 2 ending goes on to A.I.R.'s Sonic / Tails ending
// and credits (zone 0x0d01) instead of Mushroom Hill. Both use the music versions of their own cartridge (overrideSetting).
//
// Save slots: the 8 x 10 byte data select slots (+ 8 x 0x20 bytes of extra data, A.I.R.'s "SRAM_SaveslotsExt") of each game
// live in <app data>/sonic123/slots-<game>.bin (0x50 + 0x100 bytes, raw 68k memory order), which the app reads for its
// slot screen and edits (delete / copy) while the engine is not running. A.I.R.'s own persistent data is not used then.
//
// State for the app (getState): bit 0 = pause requested (the game is paused, the app shows its sheet), bit 1 = the game
// ended (Sonic 3 finished after Launch Base, game over back to the data select, or the intro reached the main menu),
// bit 2 = in a level, bit 3 = the game completed (Sonic 3 after Launch Base; #38: Sonic & Knuckles after its ending and credits).

#pragma once

#include <atomic>
#include <string>

namespace lemon
{
	class Module;
}


namespace sonic123
{
	class MenuBridge
	{
	public:
		enum Game { S3K = 0, S3 = 1, SK = 2 };

		static MenuBridge& instance();

		bool readParameter(const std::string& parameter);	// Engine arguments, see above
		bool isActive() const		{ return mActive; }			// Started from the app's menu: no A.I.R. menus
		bool isIntro() const		{ return mIntro; }
		bool takeStartRequest();								// Once: start into the save slot (GameApp::initialize)

		void registerScriptBindings(lemon::Module& module);
		void update();											// Game thread, once per frame

		// Hooks in the engine (return true when handled here)
		bool onGamePaused();									// GameApp::onGamePaused
		bool onOpenMainMenu();									// GameApp::openMainMenu
		uint16_t onTriggerNextZone(uint16_t zoneAndAct);		// Game::onTriggerNextZone
		bool overrideSetting(uint32_t settingId, uint32_t& value) const;	// Game::useSetting (#28)

		// Called from other threads (JNI)
		std::atomic<int> mState { 0 };
		std::atomic<int> mRequest { 0 };		// 1 resume, 2 restart act, 3 pause (in a level)

		// Script bindings
		int mGame = S3K;
		int mSlot = -1;
		int mChars = -1;
		int mStartZone = -1;
		std::atomic<uint32_t> mOptions { 0 };	// -s123opt=, bit per option name (#49); live changes by sonic123_setNoFlightAssist (#67)

	private:
		std::wstring slotFilePath() const;
		void loadSlots(uint32_t slotsAddress, uint32_t extAddress);
		void saveSlots(uint32_t slotsAddress, uint32_t extAddress);
		void resumeGame();
		void endGame(int extraBits);

		static uint8_t scriptActive();
		static uint8_t scriptGetGame();
		static uint8_t scriptGetSlot();
		static uint8_t scriptGetChars();
		static uint8_t scriptGetOption(uint8_t option);
		static uint8_t scriptGetStartZone();
		static void scriptLoadSlots(uint32_t slotsAddress, uint32_t extAddress);
		static void scriptSaveSlots(uint32_t slotsAddress, uint32_t extAddress);
		static void scriptSetPaused(uint8_t paused);
		static uint8_t scriptTakeRequest();
		static void scriptOnEnding();
		static uint8_t scriptIntroSkip();
		static void scriptSetTitleIdle(uint8_t idle);

	private:
		bool mActive = false;
		bool mIntro = false;
	public:
		std::atomic<bool> mIntroSkip{false};	// the app's first tap in the intro: the title script jumps to the finished title
		std::atomic<bool> mTitleIdle{false};	// the title is finished and waits for a button (intro mode)
	private:
		bool mStartPending = false;
		std::wstring mSlotsDir;			// -s123slots=: the folder of the slot file, with a trailing slash; empty = <app data>/sonic123
		bool mPaused = false;
		bool mEnded = false;
		bool mScriptPaused = false;
		int mScriptRequest = 0;
		bool mSonic3Ending = false;		// #28: Sonic 3 alone is in its ending (after Launch Base 2)
		bool mSKEnding = false;			// #38: Sonic & Knuckles alone is in an ending (Sonic's, Knuckles')
		int mTestFinishFrames = 0;		// #28: -s123testfinish=
		int mTestEndingFrames = 0, mTestEndingBossFrames = 0;	// -s123testending=
	};
}


extern "C"
{
	int  sonic123_menuGetState();
	void sonic123_menuRequest(int request);			// 1 resume, 2 restart act, 3 pause (as the pause button)
	int  sonic123_menuInfo(int what);
	int  sonic123_getEmeralds();					// #66: live, bits 0-6 Chaos Emeralds, bits 8-14 Super Emeralds
	void sonic123_setFlightCancel(int on);		// option flightcancel, live (Down + jump drops Tails out of flight)
	void sonic123_setNoFlightAssist(int on);		// #67: the option noflightassist, live (read by the scripts every time; the fly-in stays)				// 0 zone/act, 1 characters, 2 lives, 3 emeralds (bits), 4 score, 5 game mode
}

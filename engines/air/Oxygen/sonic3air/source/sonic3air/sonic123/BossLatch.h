// SPDX-License-Identifier: MIT
// sonic123: the boss zoom latch. A zoomed-out view can break a boss arena, so the view goes back to 1x before the player reaches
// a boss and stays there until the boss is dealt with (unless "Allow zoom out in boss fights" is on, see Zoom::setBossZoomAllowed).
//
//  - Anchors: each time the scripts build an act's object table (level load and the act 1 -> 2 change without a fade), the boss
//    controllers in it are recorded, with the camera rectangle that starts them where the game has one. Bosses that the level
//    scripts spawn come from a small table (BossLatch.cpp).
//  - Approach test: every simulated frame, before objects are spawned or updated. The distances are those of the largest zoom, so
//    the current zoom never changes the answer.
//  - A boss at the end of an act: the latch ends when the act is gone, that is at the next level load, or, for act 1 -> 2 without a
//    fade, once act 2 has taken over, the results are done and the camera is free. Walking back or beating the boss changes nothing.
//  - A boss in the middle of an act (marked in the tables; if in doubt it counts as one at the end): the latch ends once the boss is
//    beaten, the camera is free and the player has left the arena. It comes on again at the next boss.
//  - level.boss_encounter is still a fallback that can set the latch, never clear it.

#pragma once

#include <cstdint>
#include <string>
#include <vector>


namespace sonic123
{
	class BossLatch
	{
	public:
		static BossLatch& instance();

		// Called from the game scripts
		void onGameModeStart(uint8_t gameMode);
		void onLevelInit(bool normalLevel);
		void onObjectsLoaded(uint32_t objectTable, uint32_t typeTable);		// An act's object table is ready, nothing was spawned from it yet
		void update();														// Each simulated frame, before anything else happens in it
		void onBossInit(uint32_t address);									// Log only: a boss (or cutscene) controller passed its camera test
		inline uint16_t getDeathMarginY() const  { return (uint16_t)mDeathMargin; }

		void clear(const char* reason);

	private:
		struct Anchor
		{
			const char* mName = "";
			int mMinX = 0, mMaxX = 0, mMinY = 0, mMaxY = 0;		// Camera positions that latch
			int mTriggerX = 0, mTriggerY = 0;					// For the log
			bool mFirstActOnly = false;							// The act 1 boss of a zone whose second layout is loaded before it
			bool mMidLevel = false;								// The act goes on after this boss
			bool mBeaten = false;
		};

	private:
		bool isNear(const Anchor& anchor, int& outCameraY) const;
		bool testAnchors();
		void updateMidLevelBoss();
		bool isCameraFree() const;
		bool canReleaseAfterActChange() const;
		void set(const std::string& reason);
		void updateDeathMargin();
		void log(const std::string& text) const;

	private:
		std::vector<Anchor> mAnchors;
		bool mNormalLevel = false;
		bool mLoading = false;				// A level is loading, its objects are not known yet
		bool mLatched = false;
		bool mMidLevel = false;				// Latched only for bosses in the middle of the act
		bool mMidLevelBeaten = false;		// ... and the last one is beaten: waiting for the player to leave
		bool mExtraStage = false;			// Latched, and a bonus or special stage was entered since
		uint16_t mLatchedAct = 0;			// Zone and act as shown to the player
		uint8_t mLatchedCheckpoint = 0;
		bool mPrevEncounter = false;

		int mMargin = 0;
		int mDeathMargin = 0;
	};
}

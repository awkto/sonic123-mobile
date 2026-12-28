// SPDX-License-Identifier: MIT
// sonic123: the boss zoom latch, see BossLatch.h

#include "sonic3air/pch.h"
#include "sonic3air/sonic123/BossLatch.h"
#include "sonic3air/sonic123/Features.h"
#include "sonic3air/sonic123/Zoom.h"

#include "oxygen/application/Application.h"
#include "oxygen/application/Configuration.h"
#include "oxygen/application/video/VideoOut.h"
#include "oxygen/helper/Logging.h"
#include "oxygen/rendering/ZoomMargin.h"
#include "oxygen/simulation/EmulatorInterface.h"
#include "oxygen/simulation/Simulation.h"

#if defined(PLATFORM_ANDROID)
	#include <android/log.h>
#endif


namespace sonic123
{
	namespace
	{
		// Script variables (scripts/_defines/defines_global.lemon)
		const uint32 VAR_CAMERA_X = 0xffffee78, VAR_CAMERA_Y = 0xffffee7c;
		const uint32 VAR_AREA_LEFT = 0xffffee14, VAR_AREA_RIGHT = 0xffffee16, VAR_AREA_BOTTOM = 0xffffee1a;
		const uint32 VAR_VERTICAL_WRAP = 0xffffee18, VAR_HEIGHT_MASK = 0xffffeeaa;
		const uint32 VAR_ZONE_ACT = 0xfffffe10, VAR_ZONE_ACT_SHOWN = 0xffffee4e;
		const uint32 VAR_BOSS_ENCOUNTER = 0xfffff7aa, VAR_CONTROL_OVERRIDE = 0xfffff7ca;
		const uint32 VAR_WAIT_FOR_RESULTS = 0xfffffaa8;
		const uint32 VAR_CHECKPOINT = 0xfffffe2a;
		const uint32 VAR_CHARACTERS = 0xffffff08;			// 0 = Sonic & Tails, 1 = Sonic, 2 = Tails, 3 = Knuckles, 4 = Knuckles & Tails
		const uint32 VAR_PLAYER_Y = 0xffffb014;

		// The buffer. Objects are spawned up to 0x280 pixels right of the camera and 0x200 below it (general/objectspawning.lemon), that is
		// 320 and 288 pixels outside the 320 x 224 window. On top of that: the largest zoomed view and 64 pixels.
		const int VIEW_WIDTH = 400;
		const int MAX_MARGIN_Y = 67;					// (224 * 1.6 - 224) / 2, see Zoom::setFactor
		const int BUFFER_X = (0x280 - 320) + 64;
		const int BUFFER_Y = (0x200 - 224) + 64 + MAX_MARGIN_Y;

		enum Who : uint8 { ANYONE, NOT_KNUCKLES, ONLY_KNUCKLES };

		// Boss controllers in the object tables, by the object's first update address. "mRect": the camera rectangle (min Y, max Y, min X,
		// max X) in ROM that InitBoss tests for it; "mRectOther": the one for Knuckles, or for a subtype other than 0
		enum class Second : uint8 { NONE, KNUCKLES, SUBTYPE };
		struct Controller
		{
			uint32 mAddress;
			const char* mName;
			uint32 mRect = 0;
			Second mSecond = Second::NONE;
			uint32 mRectOther = 0;
			Who mWho = ANYONE;
			bool mFirstActOnly = false;
			bool mMidLevel = false;
		};
		const Controller CONTROLLERS[] =
		{
			{ 0x0684ec, "AIZ1 fire attack", 0, Second::NONE, 0, ANYONE, false, true },
			{ 0x0691a8, "AIZ2 boss" },
			{ 0x069ea0, "HCZ1 boss", 0x069ed2 },
			{ 0x06aeb6, "HCZ2 boss", 0x06ae96, Second::KNUCKLES, 0x06aea6 },
			{ 0x088568, "MGZ1 boss", 0x08859c },
			{ 0x06c698, "MGZ2 boss (Knuckles)", 0x06c688, Second::NONE, 0, ONLY_KNUCKLES },
			{ 0x06d99c, "CNZ1 boss" },
			{ 0x06e47e, "CNZ2 boss", 0x06e46e },
			{ 0x071162, "ICZ1 boss", 0x071142, Second::SUBTYPE, 0x071152, ANYONE, true },
			{ 0x071bce, "ICZ2 boss", 0x071bbe },
			{ 0x08cb56, "LBZ1 boss", 0x08cb96, Second::NONE, 0, NOT_KNUCKLES },
			{ 0x08cdb8, "LBZ1 boss (restart)", 0, Second::NONE, 0, NOT_KNUCKLES },
			{ 0x08cf80, "LBZ1 boss (Knuckles)", 0x08cf70, Second::NONE, 0, ONLY_KNUCKLES },
			{ 0x0738d6, "LBZ2 ball machine", 0x0738c6 },
			{ 0x072ffa, "LBZ2 laser tower", 0x072fea },
			{ 0x075f50, "MHZ2 boss", 0x0769f4 },
			{ 0x06ee68, "FBZ1 boss", 0x06ee98 },
			{ 0x06fd0c, "FBZ2 laser boss", 0x06fcfc },
			{ 0x07764e, "SOZ2 boss" },
			{ 0x0784f0, "LRZ1 boss", 0x0784e0 },
			{ 0x07ddb4, "DEZ1 boss", 0x07dda4 },
			{ 0x07f06c, "DEZ2 boss", 0x07f0be },
		};

		// Bosses the level scripts spawn: the camera positions that do it. Acts that are only a boss fight latch everywhere.
		struct ScriptedBoss
		{
			uint16 mZoneAct;
			const char* mName;
			int mMinX, mMaxX, mMinY, mMaxY;
			Who mWho = ANYONE;
			bool mFirstActOnly = false;
			bool mMidLevel = false;
		};
		const int ANY = 0xffff;
		const ScriptedBoss SCRIPTED_BOSSES[] =
		{
			{ 0x0001, "AIZ1 boss",             0x0f50, 0x10e0, 0x0000, 0x0590, ANYONE, true },	// level_aiz.lemon, upper and lower path
			{ 0x0001, "AIZ2 airship",          0x3fc0, 0x4880, 0x0000, ANY, NOT_KNUCKLES },	// the bombing run up to the boss: split screen and a camera loop made for the normal view (level_aiz.lemon fn04ff3a, aiz2_blimp_sequence.lemon)
			{ 0x0201, "MGZ2 Robotnik 1",       0x06e0, 0x07e0, 0x0520, 0x05a0, ANYONE, false, true },					// level_mgz.lemon fn051504, table 0x23cf58
			{ 0x0201, "MGZ2 Robotnik 2",       0x2f60, 0x3160, 0x0160, 0x0220, ANYONE, false, true },
			{ 0x0201, "MGZ2 Robotnik 3",       0x32c0, 0x33e0, 0x0620, 0x06a0, ANYONE, false, true },
			{ 0x0201, "MGZ2 boss",             0x3a00, 0x3c80, 0x0600, 0x0700, NOT_KNUCKLES },	// level_mgz.lemon fn01c930
			{ 0x0401, "FBZ2 boss",             0x2b30, 0x3400, 0x0000, 0x0660 },					// level_fbz.lemon, fbz_dualplane.lemon
			{ 0x0601, "LBZ2 final bosses",     0x4300, 0x4500, 0x0500, 0x0780 },					// lbz2_mid_boss_cutscene.lemon
			{ 0x0700, "MHZ1 boss",             0x4248, 0x4400, 0x0710, 0x0800 },					// level_mhz.lemon
			{ 0x0800, "SOZ1 boss",             0x4180, 0x4400, 0x0900, 0x0960 },					// level_soz.lemon fn055e96
			{ 0x0a00, "SSZ boss 1",            0x0110, 0x01b0, 0x0700, 0x07c0, ANYONE, false, true },					// level_ssz.lemon
			{ 0x0a00, "SSZ boss 2",            0x1610, 0x16b0, 0x0340, 0x0420 },
			{ 0x0a00, "SSZ Mecha Sonic",       0x1500, 0x1800, 0x0000, 0x0100 },					// teleporter.lemon fn045a72
			{ 0x0a01, "SSZ Mecha Sonic",       0, ANY, 0, ANY },
			{ 0x0c00, "Doomsday",              0, ANY, 0, ANY },
			{ 0x1600, "LRZ boss",              0, ANY, 0, ANY },
			{ 0x1601, "HPZ Knuckles",          0x0fe0, 0x11e0, 0x0180, 0x0480, NOT_KNUCKLES },	// boss_hpz_knuckles.lemon, 0x063cec
		};

		uint8 read8(uint32 address)		{ return EmulatorInterface::instance().readMemory8(address); }
		int read16(uint32 address)		{ return (int)EmulatorInterface::instance().readMemory16(address); }

		bool isPresent(Who who)
		{
			const bool knuckles = (read16(VAR_CHARACTERS) >= 3);
			return (who == ANYONE) || ((who == ONLY_KNUCKLES) == knuckles);
		}
	}


	BossLatch& BossLatch::instance()
	{
		static BossLatch bossLatch;
		return bossLatch;
	}

	void BossLatch::log(const std::string& text) const
	{
		std::stringstream str;
		str << "sonic123 boss: " << text << " | frame " << Application::instance().getSimulation().getFrameNumber() << " act "
			<< rmx::hexString(read16(VAR_ZONE_ACT), 4, "") << " shown " << rmx::hexString(read16(VAR_ZONE_ACT_SHOWN), 4, "")
			<< " camera " << read16(VAR_CAMERA_X) << "," << read16(VAR_CAMERA_Y)
			<< " zoom " << (int)(Zoom::instance().getFactor() * 100.0f + 0.5f) << "% screen "
			<< (int)VideoOut::instance().getScreenWidth() << "x" << (int)VideoOut::instance().getScreenHeight();
	#if defined(PLATFORM_ANDROID)
		__android_log_print(ANDROID_LOG_INFO, "sonic123", "%s", str.str().c_str());
	#else
		RMX_LOG_INFO(str.str());
	#endif
	}

	void BossLatch::set(const std::string& reason)
	{
		mLatched = true;
		mMidLevelBeaten = false;
		mExtraStage = false;
		mLatchedAct = (uint16)read16(VAR_ZONE_ACT_SHOWN);
		mLatchedCheckpoint = read8(VAR_CHECKPOINT) & 0x7f;
		Zoom::instance().setBossActive(true);
		Features::instance().applyScreenSize();
		log("latch on, " + reason);
	}

	void BossLatch::clear(const char* reason)
	{
		if (!mLatched)
			return;
		mLatched = false;
		mMidLevel = false;
		mMidLevelBeaten = false;
		mExtraStage = false;
		Zoom::instance().setBossActive(false);
		Features::instance().applyScreenSize();
		log(std::string("latch off, ") + reason);
	}

	void BossLatch::onGameModeStart(uint8_t gameMode)
	{
		mNormalLevel = false;
		switch (gameMode & 0x7c)
		{
			case 0x34:		// Special stage
			case 0x48:		// Special stage results
				mExtraStage = mLatched;
				break;
			case 0x0c:		// Main game: onLevelInit follows
				break;
			default:
				clear("the game was left");
				break;
		}
	}

	void BossLatch::onLevelInit(bool normalLevel)
	{
		mAnchors.clear();
		mNormalLevel = normalLevel;
		mLoading = normalLevel;
		mPrevEncounter = false;
		mMargin = mDeathMargin = 0;

		const int zoneAct = read16(VAR_ZONE_ACT);
		if (!normalLevel)
		{
			// Bonus stages and the emerald chamber lead back to the level
			if ((zoneAct >= 0x1300 && zoneAct < 0x1600) || zoneAct == 0x1701)
				mExtraStage = mLatched;
			else
				clear("next stage");
		}
		// The old act is still on the screen and fades out now. onObjectsLoaded decides, behind the title card: only then it is known whether
		// the same act is loaded again, and where the player starts
	}

	void BossLatch::onObjectsLoaded(uint32_t objectTable, uint32_t typeTable)
	{
		mAnchors.clear();
		if (!mNormalLevel)
			return;

		EmulatorInterface& emu = EmulatorInterface::instance();
		const int zoneAct = read16(VAR_ZONE_ACT);

		for (int i = 0; i < 0x1000 && emu.readMemory16(objectTable) != 0xffff; ++i, objectTable += 6)
		{
			const uint32 address = emu.readMemory32(typeTable + emu.readMemory8(objectTable + 4) * 4);
			for (const Controller& controller : CONTROLLERS)
			{
				if (controller.mAddress != address || !isPresent(controller.mWho))
					continue;

				const int px = emu.readMemory16(objectTable);
				const int py = emu.readMemory16(objectTable + 2) & 0x0fff;
				uint32 rect = controller.mRect;
				if ((controller.mSecond == Second::KNUCKLES && isPresent(ONLY_KNUCKLES)) || (controller.mSecond == Second::SUBTYPE && emu.readMemory8(objectTable + 5) != 0))
					rect = controller.mRectOther;

				// The object only exists while the camera is near it: one that is never there inside its rectangle is not a boss of this route
				if (rect != 0 && (px + 0x100 < emu.readMemory16(rect + 4) || px - 0x300 > emu.readMemory16(rect + 6)))
					break;

				Anchor& anchor = vectorAdd(mAnchors);
				anchor.mName = controller.mName;
				anchor.mFirstActOnly = controller.mFirstActOnly;
				anchor.mMidLevel = controller.mMidLevel;
				anchor.mTriggerX = px;
				anchor.mTriggerY = py;
				anchor.mMinX = px - VIEW_WIDTH;
				anchor.mMaxX = px;
				anchor.mMinY = py - zoom::WINDOW_HEIGHT;
				anchor.mMaxY = py;
				if (rect != 0)
				{
					// The object may wait far above or below its arena, so only the rectangle tells the height
					anchor.mMinY = emu.readMemory16(rect);
					anchor.mMaxY = emu.readMemory16(rect + 2);
					anchor.mTriggerX = emu.readMemory16(rect + 4);
					anchor.mTriggerY = anchor.mMinY;
					anchor.mMinX = std::min(anchor.mMinX, anchor.mTriggerX);
					anchor.mMaxX = std::max<int>(anchor.mMaxX, emu.readMemory16(rect + 6));
				}
				break;
			}
		}
		for (const ScriptedBoss& boss : SCRIPTED_BOSSES)
		{
			if (boss.mZoneAct != zoneAct || !isPresent(boss.mWho))
				continue;
			Anchor& anchor = vectorAdd(mAnchors);
			anchor.mName = boss.mName;
			anchor.mFirstActOnly = boss.mFirstActOnly;
			anchor.mMidLevel = boss.mMidLevel;
			anchor.mTriggerX = anchor.mMinX = boss.mMinX;
			anchor.mTriggerY = anchor.mMinY = boss.mMinY;
			anchor.mMaxX = boss.mMaxX;
			anchor.mMaxY = boss.mMaxY;
		}
		for (Anchor& anchor : mAnchors)
		{
			anchor.mMinX -= BUFFER_X;
			anchor.mMaxX += BUFFER_X;
			anchor.mMinY -= BUFFER_Y;
			anchor.mMaxY += BUFFER_Y;
			log(std::string(anchor.mMidLevel ? "anchor (mid-level) " : "anchor ") + anchor.mName + " at " + std::to_string(anchor.mTriggerX) + "," + std::to_string(anchor.mTriggerY)
				+ ", latch from camera " + std::to_string(anchor.mMinX) + ".." + std::to_string(anchor.mMaxX) + "," + std::to_string(anchor.mMinY) + ".." + std::to_string(anchor.mMaxY));
		}

		if (mLoading)
		{
			mLoading = false;
			if (mLatched)
			{
				// The same act once more: after a bonus or special stage it goes on where the player was latched. After a lost life the
				// latch stays when the restart is at a checkpoint from behind the point where it went on, else the position decides.
				const bool sameAct = (read16(VAR_ZONE_ACT_SHOWN) == mLatchedAct);
				const bool resumed = mExtraStage || (read8(VAR_CHECKPOINT) & 0x7f) != mLatchedCheckpoint;
				mExtraStage = false;
				mMidLevelBeaten = mMidLevelBeaten && resumed;		// A restart brings the boss back
				if (sameAct && (resumed || testAnchors()))
				{
					log("latch kept, the act was loaded again");
				}
				else
				{
					clear(sameAct ? "restart away from the boss" : "next stage");
				}
			}
		}
		testAnchors();
	}

	bool BossLatch::isNear(const Anchor& anchor, int& outCameraY) const
	{
		const int cameraX = read16(VAR_CAMERA_X);
		if (cameraX < anchor.mMinX || cameraX > anchor.mMaxX || (anchor.mFirstActOnly && (read16(VAR_ZONE_ACT_SHOWN) & 0xff) != 0))
			return false;
		const int wrap = (read16(VAR_VERTICAL_WRAP) & 0x8000) ? (read16(VAR_HEIGHT_MASK) + 1) : 0;
		for (int i = (wrap ? -1 : 0); i <= (wrap ? 1 : 0); ++i)
		{
			outCameraY = (int16)read16(VAR_CAMERA_Y) + i * wrap;
			if (outCameraY >= anchor.mMinY && outCameraY <= anchor.mMaxY)
				return true;
		}
		return false;
	}

	bool BossLatch::testAnchors()
	{
		// Bosses at the end of the act come first: near one of those the latch is there to stay
		for (const bool midLevel : { false, true })
		{
			for (const Anchor& anchor : mAnchors)
			{
				int cameraY = 0;
				if (anchor.mMidLevel != midLevel || anchor.mBeaten || !isNear(anchor, cameraY))
					continue;
				if (!mLatched)
				{
					mMidLevel = midLevel;
					set(std::string("near ") + anchor.mName + (midLevel ? " (mid-level)" : "") + ", distance to its trigger "
						+ std::to_string(anchor.mTriggerX - read16(VAR_CAMERA_X)) + "," + std::to_string(anchor.mTriggerY - cameraY));
				}
				else if (mMidLevel && !midLevel)
				{
					mMidLevel = false;
					log(std::string("latch stays for ") + anchor.mName);
				}
				return true;
			}
		}
		return false;
	}

	bool BossLatch::isCameraFree() const
	{
		// An arena has no room to scroll
		return read8(VAR_BOSS_ENCOUNTER) == 0 && read8(VAR_CONTROL_OVERRIDE) == 0 && read8(VAR_WAIT_FOR_RESULTS) == 0
				&& read16(VAR_AREA_RIGHT) - read16(VAR_AREA_LEFT) > 320;
	}

	bool BossLatch::canReleaseAfterActChange() const
	{
		// Act 1 -> 2 without a fade: the shown act changes with the results, the loaded one before or after them
		const int shown = read16(VAR_ZONE_ACT_SHOWN);
		// (it also changes just before a bonus stage or the emerald chamber is loaded, which is not the end of the act)
		return shown == mLatchedAct + 1 && (mLatchedAct & 0xff) == 0 && shown == read16(VAR_ZONE_ACT) && isCameraFree();
	}

	void BossLatch::updateMidLevelBoss()
	{
		// The scripts clear level.boss_encounter when these bosses are beaten
		if (!mMidLevelBeaten || !isCameraFree())
			return;
		for (const Anchor& anchor : mAnchors)
		{
			int cameraY = 0;
			if (isNear(anchor, cameraY))
				return;
		}
		clear("mid-level boss beaten, the arena was left");
	}

	void BossLatch::update()
	{
		if (!mNormalLevel || mLoading)
			return;

		const bool encounter = (read8(VAR_BOSS_ENCOUNTER) != 0);
		if (encounter != mPrevEncounter)
		{
			log(encounter ? "boss_encounter set" : "boss_encounter cleared");
			mPrevEncounter = encounter;
			if (mLatched && mMidLevel)
			{
				mMidLevelBeaten = !encounter;
				for (Anchor& anchor : mAnchors)
				{
					int cameraY = 0;
					if (!encounter && anchor.mMidLevel && isNear(anchor, cameraY))
						anchor.mBeaten = true;
				}
			}
		}

		if (mLatched && canReleaseAfterActChange())
			clear("act 2 has started");
		testAnchors();
		if (mLatched && mMidLevel)
			updateMidLevelBoss();
		if (encounter && !mLatched)
			set("boss_encounter (no anchor)");

		updateDeathMargin();
	}

	void BossLatch::updateDeathMargin()
	{
		// The death line is below the view, so it comes up when the view gets smaller. A player who is standing in the strip that was
		// visible until now must not die from that: the old line stays until he is above the new one.
		const int margin = zoom::getMarginTop(VideoOut::instance().getScreenHeight());
		if (margin < mMargin)
			mDeathMargin = std::max(mDeathMargin, mMargin);
		mMargin = margin;
		if ((int16)read16(VAR_PLAYER_Y) <= (int16)read16(VAR_AREA_BOTTOM) + zoom::WINDOW_HEIGHT + margin || mDeathMargin < margin)
			mDeathMargin = margin;
	}

	void BossLatch::onBossInit(uint32_t address)
	{
		if (mNormalLevel)
			log("trigger passed by object " + rmx::hexString(address, 6, ""));
	}
}

// SPDX-License-Identifier: MIT
// sonic123: zoom spike (GitLab sonic123-mobile #78), "margin view".
//
// The game scripts keep believing the screen is 224 lines high (their per-line scroll buffer, collision list and object logic stay
// untouched, see docs/air.md "Zoom"). The render target is taller (224 * factor) and the game's picture sits in the middle of it:
//  - rows of the foreground above and below the game window come from the live level layout (a 64 x 64 pattern "margin plane"
//    which the plane shader samples outside the window; inside the window the real VRAM plane is used, so everything the scripts
//    draw stays exact),
//  - sprites and screen-space drawing move down by the margin (VideoOut::collectGeometries),
//  - the background (plane B) is drawn for the 224-line window and scaled up to fill the taller target,
//  - the water line (palette split) is mapped into the taller target.
// Off by default; the temporary argument -s123zoom=1.25 turns it on in levels (width stays 400).

#pragma once

#include <cstdint>
#include <string>


namespace sonic123
{
	class Zoom
	{
	public:
		static Zoom& instance();

		bool readParameter(const std::string& parameter);	// -s123zoom=<factor>

		inline float getFactor() const  { return mFactor; }		// What is shown now: the wanted factor, or 1.0 while a boss holds the view (#116)
		inline float getWantedFactor() const  { return mWantedFactor; }
		void setFactor(float factor);					// Live (levels only take it into account), 1.0 .. 1.6

		// #116 "Allow zoom out in boss fights": off, the view goes back to 1.0 before the fight and the wanted factor returns after the act.
		// The engine's default is "allowed"; the app turns it off (default).
		void setBossZoomAllowed(bool allowed);
		inline bool isBossZoomAllowed() const  { return mBossZoomAllowed; }
		void setBossActive(bool active);				// See BossLatch.h
		inline bool isBossActive() const  { return mBossActive; }
		inline bool isHeldForBoss() const  { return mBossActive && !mBossZoomAllowed; }
		int getScreenHeightInLevels() const;				// 224 when off

		void update();		// Once per application frame: installs the render callbacks, logs diagnostics

	private:
		void fillMargin(uint16_t* bufferA, uint16_t* bufferB, bool& backgroundFromLayout);
		void fillLayer(uint16_t* buffer, int layer, int cameraX, int cameraY);
		int mapSplit(int splitPositionY);

	private:
		void applyEffectiveFactor();

	private:
		float mFactor = 1.0f;					// Effective
		float mWantedFactor = 1.0f;				// What the player picked
		bool mBossZoomAllowed = true;
		bool mBossActive = false;
		bool mInstalled = false;
		bool mLog = false;
		int mFrames = 0;
		uint32_t mLastLogTicks = 0;
		int mLastLogFrames = 0;
		int mMinColSize = 0x7fff, mMaxColSize = 0;
	};
}

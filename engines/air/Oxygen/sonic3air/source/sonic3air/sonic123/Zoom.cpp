// SPDX-License-Identifier: MIT
// sonic123: zoom spike (GitLab sonic123-mobile #78), see Zoom.h

#include "sonic3air/pch.h"
#include "sonic3air/sonic123/Zoom.h"
#include "oxygen/application/video/VideoOut.h"
#include "oxygen/helper/Logging.h"
#include "oxygen/rendering/ZoomMargin.h"
#include "oxygen/rendering/parts/RenderParts.h"
#include "oxygen/simulation/EmulatorInterface.h"


namespace sonic123
{
	namespace
	{
		// RAM addresses of the level layout (scripts/_defines), same as in Map.cpp
		const uint32 RAM_LAYOUT_FG_COLS = 0x8000, RAM_LAYOUT_FG_ROWS = 0x8004, RAM_LAYOUT_ROWS = 0x8008, RAM_BLOCKS = 0x9000;
		const uint32 RAM_CAMERA_FG_X = 0xee80, RAM_CAMERA_FG_Y = 0xee84;
		const uint32 RAM_WATER_ACTIVE = 0xf730, RAM_WATER_LEVEL = 0xf646;
	}


	Zoom& Zoom::instance()
	{
		static Zoom zoom;
		return zoom;
	}

	bool Zoom::readParameter(const std::string& parameter)
	{
		if (parameter.compare(0, 10, "-s123zoom=") == 0)
		{
			const float factor = (float)atof(parameter.c_str() + 10);
			mWantedFactor = (factor >= 1.0f && factor <= 1.6f) ? factor : 1.0f;
			applyEffectiveFactor();
			mLog = true;		// also with -s123zoom=1.0: diagnostics for the baseline run
			return true;
		}
		return false;
	}

	void Zoom::setFactor(float factor)
	{
		mWantedFactor = (factor >= 1.0f && factor <= 1.6f) ? factor : 1.0f;
		applyEffectiveFactor();
	}

	void Zoom::setBossZoomAllowed(bool allowed)
	{
		mBossZoomAllowed = allowed;
		applyEffectiveFactor();
	}

	void Zoom::setBossActive(bool active)
	{
		mBossActive = active;
		applyEffectiveFactor();
	}

	void Zoom::applyEffectiveFactor()
	{
		// #116: a zoomed-out view can break a boss arena or its camera lock: the default view while the boss latch is on (BossLatch.h), the player's factor after it
		mFactor = (mBossActive && !mBossZoomAllowed) ? 1.0f : mWantedFactor;
	}

	int Zoom::getScreenHeightInLevels() const
	{
		// Even margins above and below
		const int margin = (int)((zoom::WINDOW_HEIGHT * mFactor - zoom::WINDOW_HEIGHT) / 2.0f + 0.5f);
		return zoom::WINDOW_HEIGHT + 2 * margin;
	}

	void Zoom::update()
	{
		if (!mInstalled)
		{
			RenderParts::instance().getPlaneManager().setZoomCallbacks(
				[this](uint16* bufferA, uint16* bufferB, bool& backgroundFromLayout) { fillMargin(bufferA, bufferB, backgroundFromLayout); },
				[this](int split) { return mapSplit(split); });
			mInstalled = true;
		}

		if (!mLog)
			return;

		++mFrames;
		EmulatorInterface& emu = EmulatorInterface::instance();
		const int screenHeight = VideoOut::instance().getScreenHeight();
		{
			const int colSize = emu.readMemory16(0xffffe380);	// Object collision list size word, right after the 224-line scroll buffer
			mMinColSize = std::min(mMinColSize, colSize);
			mMaxColSize = std::max(mMaxColSize, colSize);
		}

		if ((mFrames % 300) == 0)
		{
			const uint32 now = SDL_GetTicks();
			const float fps = (mLastLogTicks != 0 && now > mLastLogTicks) ? (float)(mFrames - mLastLogFrames) * 1000.0f / (float)(now - mLastLogTicks) : 0.0f;
			mLastLogTicks = now;
			mLastLogFrames = mFrames;
			RMX_LOG_INFO("sonic123 zoom: frame " << mFrames << " fps " << fps << " screen " << VideoOut::instance().getScreenWidth() << "x" << screenHeight
						 << " zone " << (int)emu.readMemory8(0xfffffe10) << " act " << (int)emu.readMemory8(0xfffffe11)
						 << " cam " << emu.readMemory16(0xffff0000 + RAM_CAMERA_FG_X) << "," << emu.readMemory16(0xffff0000 + RAM_CAMERA_FG_Y)
						 << " player " << emu.readMemory16(0xffffb010) << "," << emu.readMemory16(0xffffb014)
						 << " colsize " << (int)emu.readMemory16(0xffffe380) << " (min " << mMinColSize << " max " << mMaxColSize << ")");
		}
	}

	int Zoom::mapSplit(int splitPositionY)
	{
		// The palette split (water surface) is given in lines of the game window; the render target has the window in its middle
		const int screenHeight = VideoOut::instance().getScreenHeight();
		const int margin = zoom::getMarginTop(screenHeight);
		if (splitPositionY <= 0)
			return splitPositionY;						// Everything below the "surface" = all underwater
		if (splitPositionY < zoom::WINDOW_HEIGHT)
			return splitPositionY + margin;

		// No water line inside the window: the surface may still be inside the bottom margin
		EmulatorInterface& emu = EmulatorInterface::instance();
		if (emu.readMemory8(0xffff0000 + RAM_WATER_ACTIVE) != 0)
		{
			const int line = (int)emu.readMemory16(0xffff0000 + RAM_WATER_LEVEL) - (int)emu.readMemory16(0xffff0000 + RAM_CAMERA_FG_Y);
			if (line >= zoom::WINDOW_HEIGHT && line < zoom::WINDOW_HEIGHT + margin)
				return line + margin;
		}
		return splitPositionY;
	}

	namespace
	{
		enum class BackgroundMode { SCALED, AUTO, LAYOUT };

		// Background per zone (act = -1: all acts). SCALED: plane B of the 224-line window scaled up (parallax stays exact, pixels 1.25x bigger).
		// LAYOUT: margins from the background layout at the background camera, for acts where plane B is gameplay at foreground scale.
		// AUTO: LAYOUT while the scripts have the dual plane collision flag set (HCZ, MGZ, CNZ, FBZ, SOZ switch it per area), else SCALED.
		struct BackgroundEntry { int zone; int act; BackgroundMode mode; };
		const BackgroundEntry BACKGROUND_TABLE[] =
		{
			{ 1, -1, BackgroundMode::AUTO },	// Hydrocity
			{ 2, -1, BackgroundMode::AUTO },	// Marble Garden
			{ 3, -1, BackgroundMode::AUTO },	// Carnival Night
			{ 4, -1, BackgroundMode::AUTO },	// Flying Battery
			{ 8, -1, BackgroundMode::AUTO },	// Sandopolis
		};
		const uint32 RAM_DUALPLANE = 0xf664;
		const uint32 RAM_LAYOUT_BG_COLS = 0x8002, RAM_LAYOUT_BG_ROWS = 0x8006;
		const uint32 RAM_CAMERA_BG_X = 0xee8c, RAM_CAMERA_BG_Y = 0xee90;
	}

	void Zoom::fillLayer(uint16* buffer, int layer, int cameraX, int cameraY)
	{
		EmulatorInterface& emu = EmulatorInterface::instance();
		const uint8* ram = emu.getRam();
		const auto ram16 = [&](uint32 address) -> uint32 { address &= 0xffff; return (uint32)((ram[address] << 8) | ram[(address + 1) & 0xffff]); };
		const auto ram8 = [&](uint32 address) -> uint32 { return ram[address & 0xffff]; };

		const int layoutWidth  = std::min<int>(ram16(layer ? RAM_LAYOUT_BG_COLS : RAM_LAYOUT_FG_COLS), 0x100) * 128;
		const int layoutHeight = std::min<int>(ram16(layer ? RAM_LAYOUT_BG_ROWS : RAM_LAYOUT_FG_ROWS), 0x20) * 128;
		if (layoutWidth <= 0 || layoutHeight <= 0)
		{
			memset(buffer, 0, 64 * 64 * sizeof(uint16));
			return;
		}
		const int chunksX = layoutWidth / 128, chunksY = layoutHeight / 128;

		// Block word of the layout at a world position (without the collision bits), 0 = empty
		const auto getBlockWord = [&](int chunkX, int chunkY, int blockX, int blockY) -> uint32
		{
			const uint32 rowOffset = ram16(RAM_LAYOUT_ROWS + chunkY * 4 + (layer ? 2 : 0));
			const uint32 chunk = ram8(rowOffset + chunkX);
			return ram16(chunk * 0x80 + (blockY & 7) * 16 + (blockX & 7) * 2) & 0x0fff;
		};

		// The foreground margin does not show the level below the camera's bottom limit (boss arenas, act ends), where the level has
		// no wrap; the scripts' death line is moved down by the margin to match (#81).
		// But the terrain at the bottom of the game window goes on into the margin: per 16-pixel column, the layout is shown below the
		// limit as long as its blocks are not empty from the limit down. Otherwise the margin stays see-through where the level
		// continues, e.g. at the start of Angel Island 1, whose bottom limit keeps the camera at the lowest position (#112).
		// A column that has terrain at the limit but ends inside the margin (the lower left corner of the Angel Island 1 start, at
		// camera x = 0) repeats its last block row down to the end of the margin: the see-through spot would show the scaled
		// background there, which is stale pattern data in that act, as a block of garbage.
		int bottomLimit = 0x7fff;
		const int baseX = cameraX - 8;
		int columnBottom[33] = { 0 };		// Per 16-pixel column from baseX & ~15: world Y where the shown foreground ends
		bool columnRepeats[33] = { false };	// Terrain at the limit that ends inside the margin: its last block row is repeated
		if (layer == 0 && ram16(0xee18) != 0xff00)
		{
			bottomLimit = (int)ram16(0xee1a) + zoom::WINDOW_HEIGHT;
			for (int i = 0; i < 33; ++i)
			{
				const int worldX = (baseX & ~15) + i * 16;
				int y = bottomLimit & ~15;
				if (worldX >= 0 && worldX < layoutWidth)
				{
					const int blockX = worldX >> 4;
					while (y < bottomLimit + 128 && y < layoutHeight && (getBlockWord(blockX >> 3, y >> 7, blockX, y >> 4) & 0x03ff) != 0)
						y += 16;
				}
				columnBottom[i] = std::max(y, bottomLimit);
				columnRepeats[i] = (columnBottom[i] > bottomLimit && columnBottom[i] < (bottomLimit & ~15) + 128);
			}
		}

		// The margin plane is 512 x 512 pixels, wrapping like the shader does: plane coordinate p stands for the world coordinate
		// near the camera that is equal to p modulo 512 (this relies on the scroll value of the plane being the camera position
		// modulo 512, which holds in the zones tested)
		const int baseY = cameraY - 64;
		for (int row = 0; row < 64; ++row)
		{
			const int worldY = baseY + ((row * 8 - baseY) & 511);
			uint16* dst = &buffer[row * 64];
			for (int col = 0; col < 64; ++col)
			{
				const int worldX = baseX + ((col * 8 - baseX) & 511);
				const int blockX = worldX >> 4;
				const int qx = (worldX >> 3) & 1;

				int sampleY = worldY;
				int chunkX = blockX >> 3;
				bool valid;
				if (layer == 0)
				{
					valid = (worldX >= 0 && worldY >= 0 && worldX < layoutWidth && worldY < layoutHeight);
					if (valid && worldY >= bottomLimit)
					{
						const int column = (worldX - (baseX & ~15)) >> 4;
						if (column >= 0 && column < 33 && columnRepeats[column] && worldY >= columnBottom[column])
							sampleY = columnBottom[column] - 16 + (worldY & 15);
						else
							valid = (column >= 0 && column < 33 && worldY < columnBottom[column]);
					}
				}
				else
				{
					// The background layout repeats
					chunkX = ((chunkX % chunksX) + chunksX) % chunksX;
					valid = true;
				}
				const int blockY = sampleY >> 4;
				const int qy = (sampleY >> 3) & 1;
				int chunkY = blockY >> 3;
				if (layer != 0)
					chunkY = ((chunkY % chunksY) + chunksY) % chunksY;

				uint16 name = 0;
				if (valid)
				{
					const uint32 blockWord = getBlockWord(chunkX, chunkY, blockX, blockY);

					// Same as fillPlane_DefaultUncropped in level_display.lemon: 2x2 patterns from the block table, block flip bits
					const uint32 base = RAM_BLOCKS + (blockWord & 0x03ff) * 8;
					const uint32 mx = (blockWord & 0x0400) ? 2 : 0;
					const uint32 my = (blockWord & 0x0800) ? 4 : 0;
					const uint32 xorMask = (blockWord & 0x0c00) << 1;
					uint32 address;
					switch (qx + qy * 2)
					{
						case 0:  address = base + mx + my;			break;
						case 1:  address = base + 2 - mx + my;		break;
						case 2:  address = base + 4 + mx - my;		break;
						default: address = base + 6 - mx - my;		break;
					}
					name = (uint16)(ram16(address) ^ xorMask);
				}
				dst[col] = name;
			}
		}
	}

	void Zoom::fillMargin(uint16* bufferA, uint16* bufferB, bool& backgroundFromLayout)
	{
		const int screenHeight = VideoOut::instance().getScreenHeight();
		backgroundFromLayout = false;
		if (zoom::getMarginTop(screenHeight) == 0)
			return;

		EmulatorInterface& emu = EmulatorInterface::instance();
		const uint8* ram = emu.getRam();
		const auto ram16 = [&](uint32 address) -> int { address &= 0xffff; return (int)((ram[address] << 8) | ram[(address + 1) & 0xffff]); };

		fillLayer(bufferA, 0, ram16(RAM_CAMERA_FG_X), ram16(RAM_CAMERA_FG_Y));

		// Background mode of this act
		const int zone = ram[0xfe10], act = ram[0xfe11];
		BackgroundMode mode = BackgroundMode::SCALED;
		for (const BackgroundEntry& entry : BACKGROUND_TABLE)
		{
			if (entry.zone == zone && (entry.act < 0 || entry.act == act))
				mode = entry.mode;
		}
		backgroundFromLayout = (mode == BackgroundMode::LAYOUT) || (mode == BackgroundMode::AUTO && ram[RAM_DUALPLANE] != 0);
		if (backgroundFromLayout)
			fillLayer(bufferB, 1, ram16(RAM_CAMERA_BG_X), ram16(RAM_CAMERA_BG_Y));
	}
}

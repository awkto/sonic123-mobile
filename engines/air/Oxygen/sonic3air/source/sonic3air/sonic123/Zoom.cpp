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
			mFactor = (factor >= 1.0f && factor <= 1.6f) ? factor : 1.0f;
			mLog = true;		// also with -s123zoom=1.0: diagnostics for the baseline run
			return true;
		}
		return false;
	}

	int Zoom::getScreenHeightInLevels() const
	{
		// Even margins above and below
		const int margin = (int)((zoom::WINDOW_HEIGHT * mFactor - zoom::WINDOW_HEIGHT) / 2.0f + 0.5f);
		return zoom::WINDOW_HEIGHT + 2 * margin;
	}

	void Zoom::update()
	{
		if (!mLog)
			return;

		if (!mInstalled && mFactor > 1.0f)
		{
			RenderParts::instance().getPlaneManager().setZoomCallbacks(
				[this](uint16* buffer, int numWords) { fillMargin(buffer, numWords); },
				[this](int split) { return mapSplit(split); });
			mInstalled = true;
		}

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

	void Zoom::fillMargin(uint16* buffer, int)
	{
		const int screenHeight = VideoOut::instance().getScreenHeight();
		if (zoom::getMarginTop(screenHeight) == 0)
			return;

		EmulatorInterface& emu = EmulatorInterface::instance();
		const uint8* ram = emu.getRam();
		const auto ram16 = [&](uint32 address) -> uint32 { address &= 0xffff; return (uint32)((ram[address] << 8) | ram[(address + 1) & 0xffff]); };
		const auto ram8 = [&](uint32 address) -> uint32 { return ram[address & 0xffff]; };

		const int layoutWidth  = std::min<int>(ram16(RAM_LAYOUT_FG_COLS), 0x100) * 128;
		const int layoutHeight = std::min<int>(ram16(RAM_LAYOUT_FG_ROWS), 0x20) * 128;
		const int cameraX = (int)ram16(RAM_CAMERA_FG_X);
		const int cameraY = (int)ram16(RAM_CAMERA_FG_Y);

		// The margin plane is 512 x 512 pixels, wrapping like the shader does: plane coordinate p stands for the world coordinate
		// near the camera that is equal to p modulo 512 (this relies on the scroll value of plane A being the camera position
		// modulo 512, which holds in the zones tested)
		const int baseX = cameraX - 8;
		const int baseY = cameraY - 64;
		for (int row = 0; row < 64; ++row)
		{
			const int worldY = baseY + ((row * 8 - baseY) & 511);
			const int blockY = worldY >> 4;
			const int qy = (worldY >> 3) & 1;
			uint16* dst = &buffer[row * 64];
			for (int col = 0; col < 64; ++col)
			{
				const int worldX = baseX + ((col * 8 - baseX) & 511);
				const int blockX = worldX >> 4;
				const int qx = (worldX >> 3) & 1;

				uint16 name = 0;
				if (worldX >= 0 && worldY >= 0 && worldX < layoutWidth && worldY < layoutHeight)
				{
					const uint32 rowOffset = ram16(RAM_LAYOUT_ROWS + (blockY >> 3) * 4);
					const uint32 chunk = ram8(rowOffset + (blockX >> 3));
					const uint32 blockWord = ram16(chunk * 0x80 + (blockY & 7) * 16 + (blockX & 7) * 2) & 0x0fff;		// Without the collision bits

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
}

// SPDX-License-Identifier: MIT
// sonic123: level map (#10) -- the engine side of the in-game map overlay (web page and Android app).
//
// The map of the act being played is drawn from the game's own state, read from the emulated memory:
//  - foreground and background: the level layout (RAM 0xffff8000: chunk rows), the 128x128 chunks (RAM 0xffff0000,
//    8x8 blocks each), the 16x16 blocks (RAM 0xffff9000, 2x2 VDP patterns each), the 8x8 patterns (VRAM) and the
//    palettes (normal, and the underwater one below the water line). The planes the game renders are only 512x256,
//    so the map does not use them; it renders any region of the act, at mip levels for zoomed-out views.
//  - rings: the act's ring table (ROM / A.I.R.'s ring table) and the ring state table (collected rings are left out)
//  - objects: the act's object layout plus the respawn table (gone = destroyed / collected), names and map groups from
//    MapObjects.inc. Objects that are loaded right now are drawn as the game draws them (sprite mappings + VRAM art);
//    the others reuse the look of a loaded object of the same type, or A.I.R.'s own sprites (monitors, rings), or
//    are a marker.
//  - the player as A.I.R. draws him (character sprite of the current animation frame)
//
// Opening pauses the game (simulation speed 0, in-game sound paused) and takes a snapshot of everything above on the
// game thread, between two frames; all drawing afterwards reads the snapshot only, so the map can be drawn from
// another thread (Android UI) and never changes the game. Closing restores the previous speed and sound.
// Seamless act changes (AIZ 1 -> 2, ICZ, LBZ, ...) need nothing special: the snapshot is of the act as it is now.

#pragma once

#include <atomic>
#include <cstdint>
#include <mutex>
#include <string>
#include <unordered_map>
#include <vector>


namespace sonic123
{
	class Map
	{
	public:
		enum State
		{
			CLOSED = 0,
			OPENING = 1,	// Requested, snapshot on the next game frame
			OPEN = 2,		// Snapshot ready, game paused
			UNAVAILABLE = 3	// Last request failed (not in a level); reset by the next request
		};

		static Map& instance();

		void update(bool inNormalLevel);		// Game thread, once per application frame
		bool isOpen() const  { return mState.load() == OPEN; }
		static bool isLevelReady();				// Game thread: a level is running and loaded

		// Any thread
		int  requestOpen();
		void requestClose();
		int  getState() const  { return mState.load(); }
		const char* getInfoJson();
		void render(int layer, int px, int py, int w, int h, int shift, uint32_t* out, bool argb);
		void getStamp(int id, uint32_t* out, bool argb);

	private:
		struct Stamp
		{
			int mOffsetX = 0, mOffsetY = 0, mWidth = 0, mHeight = 0;
			uint64_t mHash = 0;
			std::vector<uint32_t> mPixels;	// ABGR (RGBA bytes)
		};
		struct Canvas;

		void open();
		void close();
		void takeSnapshot();

		// Snapshot helpers (game thread)
		uint16_t ram16(uint32_t address) const	{ address &= 0xffff; return (uint16_t)((mRam[address] << 8) | mRam[(address + 1) & 0xffff]); }
		uint8_t  ram8(uint32_t address) const	{ return mRam[address & 0xffff]; }
		int  addStamp(Canvas& canvas);
		int  stampFromMapping(uint32_t mappingAddress, int frame, uint16_t artTile, uint8_t renderFlags);
		int  stampFromCustomSprite(const char* key, int offsetX = 0, int offsetY = 0, const char* overlayKey = nullptr);
		int  stampForPlayer(uint32_t objectAddress);

		// Rendering helpers
		uint16_t getBlockWord(int layer, int blockX, int blockY) const;
		void drawBlock(uint16_t blockWord, int variant, uint32_t* out16x16) const;
		const uint32_t* getBlockMip(uint16_t blockWord, int variant, int level);

	private:
		std::atomic<int> mState { CLOSED };
		std::atomic<int> mOpenRequests { 0 };
		std::atomic<int> mCloseRequests { 0 };

		// Pause state
		float mSavedSpeed = 1.0f;
		bool mPausedSound = false;

		// Snapshot (written on the game thread while opening, read by the render functions)
		std::mutex mMutex;
		uint8_t  mRam[0x10000];
		uint8_t  mPatterns[0x800][64];		// Expanded 8x8 patterns, 4 bits per pixel as bytes
		uint32_t mPalette[2][64];			// ABGR: normal, underwater
		uint32_t mBackdropColor = 0;
		int mWidth = 0, mHeight = 0;		// Foreground size in pixels
		int mBgWidth = 0, mBgHeight = 0;
		int mWaterY = -1;
		std::vector<Stamp> mStamps;
		std::unordered_map<uint64_t, int> mStampByHash;
		std::unordered_map<uint32_t, std::vector<uint32_t>> mBlockMips;	// (block word, palette variant) -> mip levels 1..4
		std::string mInfoJson;
	};
}


// Plain C entry points (web page via Module._*, Android via JNI in Map.cpp). Pixels: RGBA bytes, or ARGB ints for Android.
extern "C"
{
	int  sonic123_mapOpen();			// Request: pause and snapshot on the next frame. 0 if not in a normal level.
	int  sonic123_mapState();			// See sonic123::Map::State
	const char* sonic123_mapInfo();		// JSON, valid while open (see Map.cpp)
	void sonic123_mapRender(int layer, int x, int y, int w, int h, int shift, uint32_t* out);	// layer 0 = foreground, 1 = background
	void sonic123_mapStamp(int id, uint32_t* out);
	void sonic123_mapClose();			// Resume the game
}

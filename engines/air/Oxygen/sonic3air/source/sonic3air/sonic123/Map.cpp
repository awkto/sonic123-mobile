// SPDX-License-Identifier: MIT
// sonic123: level map (#10) -- see Map.h

#include "sonic3air/pch.h"
#include "sonic3air/sonic123/Map.h"
#include "sonic3air/audio/AudioOut.h"

#include "oxygen/application/Application.h"
#include "oxygen/application/input/ControlsIn.h"
#include "oxygen/application/video/VideoOut.h"
#include "oxygen/rendering/parts/RenderParts.h"
#include "oxygen/rendering/sprite/ComponentSprite.h"
#include "oxygen/rendering/sprite/PaletteSprite.h"
#include "oxygen/rendering/utils/RenderUtils.h"
#include "oxygen/resources/SpriteCollection.h"
#include "oxygen/simulation/EmulatorInterface.h"
#include "oxygen/simulation/Simulation.h"

#include <chrono>
#include <cstdarg>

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
		struct MapObjectType
		{
			const char* mName;
			int mGroup;
		};
		#include "sonic3air/sonic123/MapObjects.inc"

		const char* GROUP_NAMES[] = { "gimmicks", "rings", "monitors", "giantrings", "checkpoints", "springs", "enemies", "bosses", "hazards", "logic" };
		const int GROUP_MONITORS = 2;
		const int GROUP_CHECKPOINTS = 4;

		// Some RAM addresses (see scripts/_defines)
		const uint32_t RAM_LAYOUT_FG_COLS = 0x8000, RAM_LAYOUT_BG_COLS = 0x8002, RAM_LAYOUT_FG_ROWS = 0x8004, RAM_LAYOUT_BG_ROWS = 0x8006;
		const uint32_t RAM_LAYOUT_ROWS = 0x8008;	// Two words per chunk row: foreground, background
		const uint32_t RAM_BLOCKS = 0x9000;
		const uint32_t OBJECT_TABLE = 0xffffb000, OBJECT_SIZE = 0x4a, OBJECT_COUNT = 110;

		const char* zoneName(int zone, int act)
		{
			static const char* NAMES[] = { "Angel Island", "Hydrocity", "Marble Garden", "Carnival Night", "Flying Battery", "IceCap", "Launch Base",
										   "Mushroom Hill", "Sandopolis", "Lava Reef", "Sky Sanctuary", "Death Egg", "The Doomsday" };
			if (zone >= 0 && zone < 13)
				return NAMES[zone];
			if (zone == 0x16)
				return (act == 0) ? "Lava Reef" : "Hidden Palace";
			if (zone == 0x17)
				return "Hidden Palace";
			return "Zone";
		}

		// HPZ entered through a giant ring loads all its objects at once (no layout pointers to follow)
		bool hasObjectLayout(int zone, int act)	{ return !(zone == 0x17 && act == 1); }

		inline uint32_t abgrToArgb(uint32_t c)	{ return (c & 0xff00ff00) | ((c & 0xff) << 16) | ((c >> 16) & 0xff); }

		// Weighted average of RGBA pixels (straight alpha): color by coverage, alpha = average coverage
		struct Average
		{
			uint32_t r = 0, g = 0, b = 0, a = 0, n = 0;
			inline void add(uint32_t c)
			{
				const uint32_t alpha = c >> 24;
				r += (c & 0xff) * alpha;
				g += ((c >> 8) & 0xff) * alpha;
				b += ((c >> 16) & 0xff) * alpha;
				a += alpha;
				++n;
			}
			inline uint32_t get() const
			{
				if (a == 0 || n == 0)
					return 0;
				return (r / a) | ((g / a) << 8) | ((b / a) << 16) | ((a / n) << 24);
			}
		};

		void appendJsonString(std::string& out, const char* text)
		{
			out += '"';
			for (const char* c = text; *c; ++c)
			{
				if (*c == '"' || *c == '\\')
					out += '\\';
				if ((unsigned char)*c >= 0x20)
					out += *c;
			}
			out += '"';
		}

		void appendf(std::string& out, const char* format, ...)
		{
			char buffer[256];
			va_list args;
			va_start(args, format);
			vsnprintf(buffer, sizeof(buffer), format, args);
			va_end(args);
			out += buffer;
		}
	}


	// Drawing surface for one object stamp (origin = object position)
	struct Map::Canvas
	{
		static const int SIZE = 512, ORIGIN = 256;
		std::vector<uint32_t> mPixels = std::vector<uint32_t>(SIZE * SIZE, 0);

		inline void put(int x, int y, uint32_t color)
		{
			x += ORIGIN;
			y += ORIGIN;
			if (x >= 0 && y >= 0 && x < SIZE && y < SIZE)
				mPixels[x + y * SIZE] = color;
		}
	};


	Map& Map::instance()
	{
		static Map map;
		return map;
	}

	int Map::requestOpen()
	{
		const int state = mState.load();
		if (state == OPEN || state == OPENING)
			return 1;
		mState.store(OPENING);
		++mOpenRequests;
		// The game does not update while "Tap to continue" (paused after a focus loss, e.g. a rotation on Android) is
		// shown; leave that state, the map pauses the game itself
		Application::instance().requestResumeFromFocusLoss();
		return 1;
	}

	void Map::requestClose()
	{
		++mCloseRequests;
	}

	void Map::update(bool inNormalLevel)
	{
		if (mCloseRequests.exchange(0) > 0)
		{
			mOpenRequests.store(0);
			if (mState.load() == OPEN)
				close();
			else if (mState.load() == OPENING)
				mState.store(CLOSED);
		}
		if (mOpenRequests.exchange(0) > 0 && mState.load() == OPENING)
		{
			Simulation& simulation = Application::instance().getSimulation();
			if (inNormalLevel && simulation.isRunning() && isLevelReady())
				open();
			else
				mState.store(UNAVAILABLE);
		}
	}

	bool Map::isLevelReady()
	{
		// A level is running (game mode 0x0c, not while it loads: title card / restart after losing a life set bit 7),
		// with a layout and a main character
		if (!EmulatorInterface::hasInstance())
			return false;
		EmulatorInterface& emu = EmulatorInterface::instance();
		return emu.readMemory8(0xfffff600) == 0x0c && emu.readMemory16(0xffff8000) != 0 && emu.readMemory32(0xffffb000) != 0;
	}

	void Map::open()
	{
		const auto startTime = std::chrono::steady_clock::now();

		// Pause the game, like the pause menu does
		Simulation& simulation = Application::instance().getSimulation();
		mSavedSpeed = simulation.getSpeed();
		mPausedSound = (mSavedSpeed > 0.0f);
		if (mPausedSound)
		{
			simulation.setSpeed(0.0f);
			AudioOut::instance().pauseSoundContext(AudioOut::CONTEXT_INGAME + AudioOut::CONTEXT_MUSIC);
			AudioOut::instance().pauseSoundContext(AudioOut::CONTEXT_INGAME + AudioOut::CONTEXT_SOUND);
		}

		takeSnapshot();
		mState.store(OPEN);

		const double ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - startTime).count();
		RMX_LOG_INFO("sonic123 map: opened in " << ms << " ms, " << mStamps.size() << " stamps, " << mInfoJson.size() << " bytes of info");
	}

	void Map::close()
	{
		if (mPausedSound)
		{
			Simulation& simulation = Application::instance().getSimulation();
			if (simulation.getSpeed() == 0.0f)
				simulation.setSpeed(mSavedSpeed);
			AudioOut::instance().resumeSoundContext(AudioOut::CONTEXT_INGAME + AudioOut::CONTEXT_MUSIC);
			AudioOut::instance().resumeSoundContext(AudioOut::CONTEXT_INGAME + AudioOut::CONTEXT_SOUND);
			mPausedSound = false;
		}
		// Buttons held while the map was open (or used to close it) should not act in the game
		ControlsIn::instance().setAllIgnores();
		mState.store(CLOSED);
	}

	const char* Map::getInfoJson()
	{
		if (mState.load() != OPEN)
			return "{\"ok\":0}";
		return mInfoJson.c_str();
	}


	// ------------------------------------------------------------------------------------------------------------ snapshot

	void Map::takeSnapshot()
	{
		std::lock_guard<std::mutex> lock(mMutex);
		EmulatorInterface& emu = EmulatorInterface::instance();
		PaletteManager& paletteManager = RenderParts::instance().getPaletteManager();

		memcpy(mRam, emu.getRam(), 0x10000);
		const uint8* vram = emu.getVRam();
		for (int i = 0; i < 0x800; ++i)
			RenderUtils::expandPatternDataFromVRAM(mPatterns[i], vram + i * 0x20);
		for (int variant = 0; variant < 2; ++variant)
		{
			const Palette& palette = paletteManager.getMainPalette(variant);
			for (int i = 0; i < 64; ++i)
				mPalette[variant][i] = palette.getEntry(i) | 0xff000000;
		}
		mBackdropColor = paletteManager.getBackdropColor().getABGR32() | 0xff000000;
		mBlockMips.clear();
		mStamps.clear();
		mStampByHash.clear();

		const int zone = ram8(0xfe10), act = ram8(0xfe11);
		const int zoneApparent = ram8(0xee4e), actApparent = ram8(0xee4f);
		mWidth  = std::min<int>(ram16(RAM_LAYOUT_FG_COLS), 0x100) * 128;
		mHeight = std::min<int>(ram16(RAM_LAYOUT_FG_ROWS), 0x20) * 128;
		mBgWidth  = std::min<int>(ram16(RAM_LAYOUT_BG_COLS), 0x100) * 128;
		mBgHeight = std::min<int>(ram16(RAM_LAYOUT_BG_ROWS), 0x20) * 128;
		mWaterY = (ram8(0xf730) != 0) ? (int)ram16(0xf646) : -1;

		// Hash of the layout, chunks and blocks: the views keep their rendered tiles while it stays the same
		uint64_t layoutHash = 0xcbf29ce484222325ull;
		for (int i = 0; i < 0xa800; ++i)
			layoutHash = (layoutHash ^ mRam[i]) * 0x100000001b3ull;

		std::string& json = mInfoJson;
		json.clear();
		appendf(json, "{\"ok\":1,\"key\":\"%04x-%016llx\",\"zone\":%d,\"act\":%d,\"zoneApparent\":%d,\"actApparent\":%d,\"name\":",
				(zone << 8) | act, (unsigned long long)layoutHash, zone, act, zoneApparent, actApparent);
		appendJsonString(json, zoneName(zoneApparent, actApparent));
		appendf(json, ",\"w\":%d,\"h\":%d,\"bg\":[%d,%d,%d,%d],\"camera\":[%d,%d],\"screen\":[%d,%d],\"water\":%d,\"backdrop\":%u",
				mWidth, mHeight, mBgWidth, mBgHeight, ram16(0xee8c), ram16(0xee90), ram16(0xee80), ram16(0xee84),
				VideoOut::instance().getScreenWidth(), VideoOut::instance().getScreenHeight(), mWaterY, abgrToArgb(mBackdropColor) & 0xffffff);

		// Player
		{
			const int px = ram16(0xb010), py = ram16(0xb014);
			const int stamp = stampForPlayer(OBJECT_TABLE);
			appendf(json, ",\"player\":{\"ok\":%d,\"x\":%d,\"y\":%d,\"dir\":%d,\"char\":%d,\"sprite\":%d,\"stamp\":%d}",
					(ram16(0xb000) != 0 || ram16(0xb002) != 0) ? 1 : 0, px, py, ram8(0xb02a) & 1, ram8(0xb038), ram8(0xb022), stamp);
		}

		// Rings: the act's ring table, entry 0 is a sentinel, then (x, y) until x has bit 15 set; state words at 0xffffe700
		int ringStamp = stampFromCustomSprite("ring_00");
		{
			const uint32_t first = emu.readMemory32(0xffffee42);
			const uint16_t firstState = ram16(0xee4a);
			const uint32_t base = first - (uint32_t)((int)firstState - 0xe700) * 2;
			int total = 0, taken = 0;
			json += ",\"rings\":[";
			if (firstState >= 0xe700 && firstState < 0xeb00 && emu.isValidMemoryRegion(base, 4))
			{
				bool comma = false;
				for (int i = 1; i < 0x200; ++i)
				{
					const uint32_t address = base + i * 4;
					if (!emu.isValidMemoryRegion(address, 4))
						break;
					const uint16_t x = emu.readMemory16(address);
					if (x & 0x8000)
						break;
					const uint16_t y = emu.readMemory16(address + 2);
					++total;
					if (ram16(0xe700 + i * 2) != 0)
					{
						++taken;
						continue;
					}
					appendf(json, comma ? ",[%d,%d]" : "[%d,%d]", x, y);
					comma = true;
				}
			}
			appendf(json, "],\"ringsTotal\":%d,\"ringsTaken\":%d,\"ringStamp\":%d", total, taken, ringStamp);
		}

		// Objects
		{
			const bool firstTable = (zone < 0x16 && (zone <= 0x06 || zone >= 0x0e));
			const MapObjectType* types = firstTable ? MAP_OBJECT_TYPES_1 : MAP_OBJECT_TYPES_2;
			const uint32_t typeTable = emu.readMemory32(0xffffef5a);
			const uint32_t begin = emu.readMemory32(0xfffff776);
			const uint16_t respawnBegin = ram16(0xf77c);
			const uint32_t base = begin - (uint32_t)((int)respawnBegin - 0xeb00) * 6;

			// Loaded objects by their respawn entry (only objects from the layout have one)
			std::unordered_map<int, uint32_t> loaded;		// Layout index -> object RAM address
			for (uint32_t k = 0; k < OBJECT_COUNT; ++k)
			{
				const uint32_t address = OBJECT_TABLE + k * OBJECT_SIZE;
				if (emu.readMemory32(address) == 0)
					continue;
				const uint16_t respawn = emu.readMemory16(address + 0x48);
				if (respawn >= 0xeb00 && respawn < 0xee00 && (ram8(respawn) & 0x80))
					loaded[respawn - 0xeb00] = address;
			}

			struct Entry { int x, y, type, subtype, flip, group, state, stamp; uint32_t address; };
			std::vector<Entry> entries;
			if (respawnBegin >= 0xeb00 && respawnBegin < 0xee00 && emu.isValidMemoryRegion(base, 6) && hasObjectLayout(zone, act))
			{
				for (int i = 0; i < 0x300; ++i)
				{
					const uint32_t address = base + i * 6;
					if (!emu.isValidMemoryRegion(address, 6))
						break;
					const uint16_t x = emu.readMemory16(address);
					if (x == 0xffff)
						break;
					const uint16_t yWord = emu.readMemory16(address + 2);
					Entry e;
					e.type = emu.readMemory8(address + 4);
					e.subtype = emu.readMemory8(address + 5);
					e.x = x;
					e.y = yWord & 0x0fff;
					e.flip = (yWord >> 13) & 3;
					e.group = types[e.type].mGroup;
					e.stamp = -1;
					e.address = 0;
					const auto it = loaded.find(i);
					if (it != loaded.end())
					{
						e.state = 1;
						e.address = it->second;
						e.x = emu.readMemory16(e.address + 0x10);
						e.y = emu.readMemory16(e.address + 0x14);
					}
					else
					{
						e.state = (ram8(0xeb00 + i) & 0x80) ? 2 : 0;	// Respawn flag without a loaded object: destroyed / collected
					}
					entries.push_back(e);
				}
			}
			(void)typeTable;

			// Stamps: loaded objects as the game draws them now; others like a loaded one of the same type
			std::unordered_map<int, int> stampByType, stampByTypeAndSubtype;
			for (Entry& e : entries)
			{
				if (e.state != 1)
					continue;
				const uint32_t a = e.address;
				if (e.group == GROUP_MONITORS)
					continue;
				e.stamp = stampFromMapping(emu.readMemory32(a + 0x0c), emu.readMemory8(a + 0x22), emu.readMemory16(a + 0x0a), emu.readMemory8(a + 0x04));
				if (e.stamp >= 0)
				{
					stampByTypeAndSubtype.emplace((e.type << 8) | e.subtype, e.stamp);
					stampByType.emplace(e.type, e.stamp);
				}
			}
			std::unordered_map<int, int> monitorStamps;
			int checkpointStamp = -2;
			for (Entry& e : entries)
			{
				if (e.group == GROUP_MONITORS)
				{
					// A.I.R.'s own monitor sprites, with the item icon
					static const char* ICONS[] = { "monitor_icon_static", nullptr, "monitor_icon_robotnik", "monitor_icon_ring", "monitor_icon_speedshoes",
												   "monitor_icon_fireshield", "monitor_icon_lightningshield", "monitor_icon_bubbleshield",
												   "monitor_icon_invincibility", "monitor_icon_super", "monitor_icon_static", "monitor_icon_classicshield" };
					const int item = (e.subtype < 12) ? e.subtype : 0;
					auto it = monitorStamps.find(item);
					if (it == monitorStamps.end())
					{
						const char* icon = ICONS[item];
						if (item == 1)
						{
							const int character = ram8(0xb038);
							icon = (character == 1) ? "monitor_icon_tails" : (character == 2) ? "monitor_icon_knuckles" : "monitor_icon_sonic";
						}
						it = monitorStamps.emplace(item, stampFromCustomSprite("monitor_s3_intact", 0, 0, icon)).first;
					}
					e.stamp = it->second;
					continue;
				}
				if (e.stamp >= 0)
					continue;
				auto it = stampByTypeAndSubtype.find((e.type << 8) | e.subtype);
				if (it != stampByTypeAndSubtype.end())
				{
					e.stamp = it->second;
					continue;
				}
				it = stampByType.find(e.type);
				if (it != stampByType.end())
				{
					e.stamp = it->second;
					continue;
				}
				if (e.group == GROUP_CHECKPOINTS)
				{
					// The starpost art stays in VRAM in all normal levels
					if (checkpointStamp == -2)
						checkpointStamp = stampFromMapping(0x02d348, 0, 0x05ec, 0);
					e.stamp = checkpointStamp;
				}
			}

			// Names of the types used (indices into "names")
			std::unordered_map<int, int> nameIndex;
			json += ",\"names\":[";
			for (const Entry& e : entries)
			{
				if (nameIndex.count(e.type))
					continue;
				if (!nameIndex.empty())
					json += ',';
				const int index = (int)nameIndex.size();
				nameIndex[e.type] = index;
				appendJsonString(json, types[e.type].mName);
			}
			json += "],\"groups\":[";
			for (int g = 0; g < 10; ++g)
			{
				if (g > 0)
					json += ',';
				appendJsonString(json, GROUP_NAMES[g]);
			}
			// [x, y, name index, group, state (0 not loaded, 1 loaded, 2 gone), stamp (-1 none), type, subtype, flip bits]
			json += "],\"objects\":[";
			bool comma = false;
			for (const Entry& e : entries)
			{
				appendf(json, comma ? ",[%d,%d,%d,%d,%d,%d,%d,%d,%d]" : "[%d,%d,%d,%d,%d,%d,%d,%d,%d]",
						e.x, e.y, nameIndex[e.type], e.group, e.state, e.stamp, e.type, e.subtype, e.flip);
				comma = true;
			}
			json += "]";
		}

		// Stamps: [id, offset x, offset y, width, height]
		json += ",\"stamps\":[";
		for (size_t i = 0; i < mStamps.size(); ++i)
		{
			const Stamp& s = mStamps[i];
			appendf(json, (i > 0) ? ",[%d,%d,%d,%d,%d]" : "[%d,%d,%d,%d,%d]", (int)i, s.mOffsetX, s.mOffsetY, s.mWidth, s.mHeight);
		}
		json += "]}";
	}

	int Map::addStamp(Canvas& canvas)
	{
		int minX = Canvas::SIZE, minY = Canvas::SIZE, maxX = -1, maxY = -1;
		for (int y = 0; y < Canvas::SIZE; ++y)
		{
			const uint32_t* row = &canvas.mPixels[y * Canvas::SIZE];
			for (int x = 0; x < Canvas::SIZE; ++x)
			{
				if (row[x] >> 24)
				{
					minX = std::min(minX, x);
					maxX = std::max(maxX, x);
					minY = std::min(minY, y);
					maxY = std::max(maxY, y);
				}
			}
		}
		if (maxX < 0)
			return -1;

		Stamp stamp;
		stamp.mOffsetX = minX - Canvas::ORIGIN;
		stamp.mOffsetY = minY - Canvas::ORIGIN;
		stamp.mWidth = maxX - minX + 1;
		stamp.mHeight = maxY - minY + 1;
		stamp.mPixels.resize(stamp.mWidth * stamp.mHeight);
		uint64_t hash = 0xcbf29ce484222325ull;
		hash = (hash ^ (uint64_t)(stamp.mOffsetX & 0xffff)) * 0x100000001b3ull;
		hash = (hash ^ (uint64_t)(stamp.mOffsetY & 0xffff)) * 0x100000001b3ull;
		hash = (hash ^ (uint64_t)stamp.mWidth) * 0x100000001b3ull;
		for (int y = 0; y < stamp.mHeight; ++y)
		{
			for (int x = 0; x < stamp.mWidth; ++x)
			{
				const uint32_t c = canvas.mPixels[(minX + x) + (minY + y) * Canvas::SIZE];
				stamp.mPixels[x + y * stamp.mWidth] = c;
				hash = (hash ^ c) * 0x100000001b3ull;
			}
		}
		const auto it = mStampByHash.find(hash);
		if (it != mStampByHash.end())
			return it->second;
		stamp.mHash = hash;
		const int id = (int)mStamps.size();
		mStamps.push_back(std::move(stamp));
		mStampByHash[hash] = id;
		return id;
	}

	int Map::stampFromMapping(uint32_t mappingAddress, int frame, uint16_t artTile, uint8_t renderFlags)
	{
		// Sprite mappings in the ROM (as the original's Draw_Sprite reads them), art from the VRAM snapshot
		if (mappingAddress == 0 || mappingAddress >= 0x400000 || (mappingAddress & 1))
			return -1;
		EmulatorInterface& emu = EmulatorInterface::instance();
		const int16_t offset = (int16_t)emu.readMemory16(mappingAddress + frame * 2);
		const uint32_t frameAddress = mappingAddress + offset;
		if (frameAddress >= 0x400000 - 2)
			return -1;
		const int pieces = emu.readMemory16(frameAddress);
		if (pieces <= 0 || pieces > 0x50 || frameAddress + 2 + pieces * 6 > 0x400000)
			return -1;

		const bool flipX = (renderFlags & 1) != 0;
		const bool flipY = (renderFlags & 2) != 0;
		Canvas canvas;
		for (int p = 0; p < pieces; ++p)
		{
			const uint32_t a = frameAddress + 2 + p * 6;
			int y = (int8_t)emu.readMemory8(a);
			const uint8_t size = emu.readMemory8(a + 1);
			uint16_t pattern = emu.readMemory16(a + 2) + artTile;
			int x = (int16_t)emu.readMemory16(a + 4);
			const int w = ((size >> 2) & 3) + 1, h = (size & 3) + 1;
			if (flipX)
			{
				x = -x - w * 8;
				pattern ^= 0x0800;
			}
			if (flipY)
			{
				y = -y - h * 8;
				pattern ^= 0x1000;
			}

			// One VDP sprite: w x h patterns, column by column
			const bool pfx = (pattern & 0x0800) != 0, pfy = (pattern & 0x1000) != 0;
			const uint32_t* palette = &mPalette[0][((pattern >> 13) & 3) * 16];
			for (int tx = 0; tx < w; ++tx)
			{
				for (int ty = 0; ty < h; ++ty)
				{
					const int sx = pfx ? (w - 1 - tx) : tx, sy = pfy ? (h - 1 - ty) : ty;
					const uint8_t* pixels = mPatterns[(pattern + sx * h + sy) & 0x7ff];
					for (int py = 0; py < 8; ++py)
					{
						for (int px = 0; px < 8; ++px)
						{
							const uint8_t c = pixels[(pfx ? 7 - px : px) + (pfy ? 7 - py : py) * 8];
							if (c)
								canvas.put(x + tx * 8 + px, y + ty * 8 + py, palette[c]);
						}
					}
				}
			}
		}
		return addStamp(canvas);
	}

	int Map::stampFromCustomSprite(const char* key, int offsetX, int offsetY, const char* overlayKey)
	{
		// A.I.R.'s own sprites (sprites/*.json), drawn the way Renderer.drawCustomSprite does with atex 0
		const PaletteManager& paletteManager = RenderParts::instance().getPaletteManager();
		const Palette& palette = paletteManager.getMainPalette(0);
		Canvas canvas;
		bool any = false;
		for (int pass = 0; pass < 2; ++pass)
		{
			const char* k = (pass == 0) ? key : overlayKey;
			if (nullptr == k)
				continue;
			const SpriteCollection::Item* item = SpriteCollection::instance().getSprite(rmx::getMurmur2_64(k));
			for (int redirects = 0; nullptr != item && nullptr != item->mRedirect && redirects < 4; ++redirects)
				item = item->mRedirect;
			if (nullptr == item || nullptr == item->mSprite)
				continue;
			const Vec2i offset = item->mSprite->mOffset;
			if (item->mUsesComponentSprite)
			{
				const Bitmap& bitmap = static_cast<ComponentSprite*>(item->mSprite)->getBitmap();
				for (int y = 0; y < bitmap.getHeight(); ++y)
					for (int x = 0; x < bitmap.getWidth(); ++x)
					{
						const uint32_t c = bitmap.getPixel(x, y);
						if ((c >> 24) >= 0x80)
							canvas.put(offsetX + offset.x + x, offsetY + offset.y + y, c | 0xff000000);
					}
			}
			else
			{
				const PaletteBitmap& bitmap = static_cast<PaletteSprite*>(item->mSprite)->getBitmap();
				for (int y = 0; y < bitmap.getHeight(); ++y)
					for (int x = 0; x < bitmap.getWidth(); ++x)
					{
						const uint8_t index = *bitmap.getPixelPointer(x, y);
						if (index & 0x0f)
							canvas.put(offsetX + offset.x + x, offsetY + offset.y + y, palette.getEntry(index) | 0xff000000);
					}
			}
			any = true;
		}
		return any ? addStamp(canvas) : -1;
	}

	int Map::stampForPlayer(uint32_t objectAddress)
	{
		// The character sprite of the current animation frame, as Standalone.drawCharacterSprite gets it
		EmulatorInterface& emu = EmulatorInterface::instance();
		const uint8_t character = emu.readMemory8(objectAddress + 0x38);
		const uint8_t sprite = emu.readMemory8(objectAddress + 0x22);
		const bool facingLeft = (emu.readMemory8(objectAddress + 0x2a) & 1) != 0;	// char.flags, FACING_LEFT
		const bool isSuper = (character == 1) ? (ram8(0xf667) != 0) : (ram8(0xfe19) != 0);
		const char* name = (character == 0) ? (isSuper ? "character_supersonic" : "character_sonic") : (character == 1) ? "character_tails" : "character_knuckles";
		char key[64];
		snprintf(key, sizeof(key), "%s_0x%02x", name, sprite);

		uint64_t spriteKey = rmx::getMurmur2_64(key);
		if (!SpriteCollection::instance().hasSprite(spriteKey))
		{
			SpriteCollection::ROMSpriteData data;
			data.mPatternsBaseAddress = (character == 0) ? ((sprite >= 0xda) ? 0x140060 : 0x100000) : (character == 1) ? ((sprite >= 0xd1) ? 0x143d00 : 0x3200e0) : 0x1200e0;
			data.mTableAddress  = (character == 0) ? (isSuper ? 0x148378 : 0x148182) : (character == 1) ? 0x14a08a : 0x14bd0a;
			data.mMappingOffset = (character == 0) ? (isSuper ? 0x146816 : 0x146620) : (character == 1) ? 0x148eb8 : 0x14a8d6;
			data.mAnimationSprite = sprite;
			data.mEncoding = SpriteCollection::ROMSpriteEncoding::CHARACTER;
			spriteKey = SpriteCollection::instance().setupSpriteFromROM(emu, data, 0x00).mKey;
		}
		const SpriteCollection::Item* item = SpriteCollection::instance().getSprite(spriteKey);
		for (int redirects = 0; nullptr != item && nullptr != item->mRedirect && redirects < 4; ++redirects)
			item = item->mRedirect;
		if (nullptr == item || nullptr == item->mSprite || item->mUsesComponentSprite)
		{
			RMX_LOG_INFO("sonic123 map: no player sprite for " << key << (item ? (item->mSprite ? " (component sprite)" : " (no sprite)") : " (no item)"));
			return -1;
		}

		const PaletteBitmap& bitmap = static_cast<PaletteSprite*>(item->mSprite)->getBitmap();
		const Vec2i offset = item->mSprite->mOffset;
		const Palette& palette = RenderParts::instance().getPaletteManager().getMainPalette(0);
		Canvas canvas;
		for (int y = 0; y < bitmap.getHeight(); ++y)
			for (int x = 0; x < bitmap.getWidth(); ++x)
			{
				const uint8_t index = *bitmap.getPixelPointer(x, y);
				if (index & 0x0f)
				{
					// A.I.R. gives each character its own palette lines (EXTENDED_CHARACTER_PALETTES in the scripts)
					const int cx = offset.x + x;
					canvas.put(facingLeft ? (-1 - cx) : cx, offset.y + y, palette.getEntry(0x40 + character * 0x20 + index) | 0xff000000);
				}
			}
		return addStamp(canvas);
	}


	// ----------------------------------------------------------------------------------------------------------- rendering

	uint16_t Map::getBlockWord(int layer, int blockX, int blockY) const
	{
		// Returns 0xffff outside the layout
		if (blockX < 0 || blockY < 0)
			return 0xffff;
		int chunkX = blockX >> 3, chunkY = blockY >> 3;
		if (layer == 0)
		{
			if (blockX * 16 >= mWidth || blockY * 16 >= mHeight)
				return 0xffff;
		}
		else
		{
			if (mBgWidth <= 0 || mBgHeight <= 0)
				return 0xffff;
			chunkX %= (mBgWidth / 128);
			chunkY %= (mBgHeight / 128);
		}
		const uint16_t rowOffset = ram16(RAM_LAYOUT_ROWS + chunkY * 4 + (layer ? 2 : 0));
		const uint8_t chunk = ram8(rowOffset + chunkX);
		return ram16(chunk * 0x80 + (blockY & 7) * 16 + (blockX & 7) * 2) & 0x0fff;	// Without the collision bits
	}

	void Map::drawBlock(uint16_t blockWord, int variant, uint32_t* out) const
	{
		// Same as fillPlane_DefaultUncropped in level_display.lemon: 2x2 patterns from the block table, block flip bits
		const uint32_t base = RAM_BLOCKS + (blockWord & 0x03ff) * 8;
		const bool flipX = (blockWord & 0x0400) != 0, flipY = (blockWord & 0x0800) != 0;
		const uint32_t mx = flipX ? 2 : 0, my = flipY ? 4 : 0;
		const uint16_t xorMask = (blockWord & 0x0c00) << 1;
		const uint16_t names[4] = {
			(uint16_t)(ram16(base + mx + my) ^ xorMask),     (uint16_t)(ram16(base + 2 - mx + my) ^ xorMask),
			(uint16_t)(ram16(base + 4 + mx - my) ^ xorMask), (uint16_t)(ram16(base + 6 - mx - my) ^ xorMask) };
		for (int q = 0; q < 4; ++q)
		{
			const uint16_t name = names[q];
			const uint8_t* pixels = mPatterns[name & 0x07ff];
			const uint32_t* palette = &mPalette[variant][((name >> 13) & 3) * 16];
			const bool pfx = (name & 0x0800) != 0, pfy = (name & 0x1000) != 0;
			uint32_t* dst = out + (q & 1) * 8 + (q >> 1) * 8 * 16;
			for (int y = 0; y < 8; ++y)
			{
				const uint8_t* row = pixels + (pfy ? 7 - y : y) * 8;
				for (int x = 0; x < 8; ++x)
				{
					const uint8_t c = row[pfx ? 7 - x : x];
					dst[x + y * 16] = c ? palette[c] : 0;
				}
			}
		}
	}

	const uint32_t* Map::getBlockMip(uint16_t blockWord, int variant, int level)
	{
		// Levels 1..4 = 8x8, 4x4, 2x2, 1x1, stored one after the other (64 + 16 + 4 + 1 pixels)
		static const int OFFSETS[5] = { 0, 0, 64, 80, 84 };
		const uint32_t key = (uint32_t)blockWord | ((uint32_t)variant << 16);
		auto it = mBlockMips.find(key);
		if (it == mBlockMips.end())
		{
			std::vector<uint32_t> mips(85);
			uint32_t full[256];
			drawBlock(blockWord, variant, full);
			const uint32_t* src = full;
			int size = 16;
			for (int l = 1; l <= 4; ++l)
			{
				const int half = size / 2;
				uint32_t* dst = &mips[OFFSETS[l]];
				for (int y = 0; y < half; ++y)
					for (int x = 0; x < half; ++x)
					{
						Average avg;
						avg.add(src[(x * 2) + (y * 2) * size]);
						avg.add(src[(x * 2 + 1) + (y * 2) * size]);
						avg.add(src[(x * 2) + (y * 2 + 1) * size]);
						avg.add(src[(x * 2 + 1) + (y * 2 + 1) * size]);
						dst[x + y * half] = avg.get();
					}
				src = dst;
				size = half;
			}
			it = mBlockMips.emplace(key, std::move(mips)).first;
		}
		return &it->second[OFFSETS[level]];
	}

	void Map::render(int layer, int px, int py, int w, int h, int shift, uint32_t* out, bool argb)
	{
		// Region [px, px + (w << shift)) x [py, py + (h << shift)) of the layer, one output pixel per (1 << shift)^2 level pixels.
		// px / py should be multiples of 16 << max(0, shift - 4) (the views use 256 px chunks, which are).
		memset(out, 0, (size_t)w * h * 4);
		std::lock_guard<std::mutex> lock(mMutex);
		if (mState.load() != OPEN || w <= 0 || h <= 0 || shift < 0 || shift > 8)
			return;

		const auto variantAt = [&](int worldY) { return (layer == 0 && mWaterY >= 0 && worldY >= mWaterY) ? 1 : 0; };
		if (shift <= 4)
		{
			const int bs = 16 >> shift;		// Block size in output pixels
			const int bx0 = px >> 4, by0 = py >> 4;
			const int nbx = (w + bs - 1) / bs, nby = (h + bs - 1) / bs;
			uint32_t full[256];
			for (int by = 0; by < nby; ++by)
			{
				for (int bx = 0; bx < nbx; ++bx)
				{
					const uint16_t word = getBlockWord(layer, bx0 + bx, by0 + by);
					if (word == 0xffff)
						continue;
					const int ox = bx * bs, oy = by * bs;
					const int worldY = (by0 + by) * 16;
					if (shift == 0)
					{
						const int v0 = variantAt(worldY), v1 = variantAt(worldY + 15);
						drawBlock(word, v0, full);
						if (v1 != v0)
						{
							uint32_t under[256];
							drawBlock(word, v1, under);
							for (int y = mWaterY - worldY; y < 16; ++y)
								memcpy(&full[y * 16], &under[y * 16], 64);
						}
						for (int y = 0; y < 16 && oy + y < h; ++y)
							for (int x = 0; x < 16 && ox + x < w; ++x)
								out[(ox + x) + (oy + y) * w] = full[x + y * 16];
					}
					else
					{
						const uint32_t* mip = getBlockMip(word, variantAt(worldY + 8), shift);
						for (int y = 0; y < bs && oy + y < h; ++y)
							for (int x = 0; x < bs && ox + x < w; ++x)
								out[(ox + x) + (oy + y) * w] = mip[x + y * bs];
					}
				}
			}
		}
		else
		{
			const int n = 1 << (shift - 4);		// Blocks per output pixel in each direction
			const int bx0 = px >> 4, by0 = py >> 4;
			for (int y = 0; y < h; ++y)
			{
				for (int x = 0; x < w; ++x)
				{
					Average avg;
					bool any = false;
					for (int j = 0; j < n; ++j)
						for (int i = 0; i < n; ++i)
						{
							const int bx = bx0 + x * n + i, by = by0 + y * n + j;
							const uint16_t word = getBlockWord(layer, bx, by);
							if (word == 0xffff)
								continue;
							avg.add(*getBlockMip(word, variantAt(by * 16 + 8), 4));
							any = true;
						}
					if (any)
						out[x + y * w] = avg.get();
				}
			}
		}

		if (argb)
		{
			for (int i = 0; i < w * h; ++i)
				out[i] = abgrToArgb(out[i]);
		}
	}

	void Map::getStamp(int id, uint32_t* out, bool argb)
	{
		std::lock_guard<std::mutex> lock(mMutex);
		if (id < 0 || id >= (int)mStamps.size())
			return;
		const Stamp& stamp = mStamps[id];
		for (size_t i = 0; i < stamp.mPixels.size(); ++i)
			out[i] = argb ? abgrToArgb(stamp.mPixels[i]) : stamp.mPixels[i];
	}
}


extern "C"
{
	SONIC123_EXPORT int  sonic123_mapOpen()				{ return sonic123::Map::instance().requestOpen(); }
	SONIC123_EXPORT int  sonic123_mapState()			{ return sonic123::Map::instance().getState(); }
	SONIC123_EXPORT const char* sonic123_mapInfo()		{ return sonic123::Map::instance().getInfoJson(); }
	SONIC123_EXPORT void sonic123_mapRender(int layer, int x, int y, int w, int h, int shift, uint32_t* out)	{ sonic123::Map::instance().render(layer, x, y, w, h, shift, out, false); }
	SONIC123_EXPORT void sonic123_mapStamp(int id, uint32_t* out)	{ sonic123::Map::instance().getStamp(id, out, false); }
	SONIC123_EXPORT void sonic123_mapClose()			{ sonic123::Map::instance().requestClose(); }
}


#if defined(PLATFORM_ANDROID)
	#include <jni.h>

	// JNI wrappers for org.eukaryot.sonic3air.Sonic123Native (static native methods); pixels as Android ARGB ints
	extern "C"
	{
		JNIEXPORT jint JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_mapOpen(JNIEnv*, jclass)		{ return sonic123_mapOpen(); }
		JNIEXPORT jint JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_mapState(JNIEnv*, jclass)	{ return sonic123_mapState(); }
		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_mapClose(JNIEnv*, jclass)	{ sonic123_mapClose(); }
		JNIEXPORT jstring JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_mapInfo(JNIEnv* env, jclass)	{ return env->NewStringUTF(sonic123_mapInfo()); }

		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_mapRender(JNIEnv* env, jclass, jint layer, jint x, jint y, jint w, jint h, jint shift, jintArray out)
		{
			if (w <= 0 || h <= 0 || env->GetArrayLength(out) < w * h)
				return;
			std::vector<uint32_t> buffer((size_t)w * h);
			sonic123::Map::instance().render(layer, x, y, w, h, shift, buffer.data(), true);
			env->SetIntArrayRegion(out, 0, w * h, (const jint*)buffer.data());
		}

		JNIEXPORT void JNICALL Java_org_eukaryot_sonic3air_Sonic123Native_mapStamp(JNIEnv* env, jclass, jint id, jint w, jint h, jintArray out)
		{
			if (w <= 0 || h <= 0 || env->GetArrayLength(out) < w * h)
				return;
			std::vector<uint32_t> buffer((size_t)w * h);
			sonic123::Map::instance().getStamp(id, buffer.data(), true);
			env->SetIntArrayRegion(out, 0, w * h, (const jint*)buffer.data());
		}
	}
#endif

// SPDX-License-Identifier: MIT
// sonic123: quick start straight into a zone/act with a chosen character, skipping disclaimer,
// intro, title and menus. Requested with command line arguments (web: callMain arguments from
// the page's ?stage=&char= parameters; Android: intent extras turned into arguments by GameActivity):
//
//   -stage=aiz1      zone short name + act (aiz hcz mgz cnz fbz icz lbz mhz soz lrz ssz dez ddz),
//                    or a raw zone/act value like -stage=0x0601
//   -char=sonic      sonictails (default), sonic, tails, knuckles, knucklestails
//
// The level is started the same way the Act Select menu starts one, so pausing and choosing
// "Exit Game" returns to the main menu.

#pragma once

#include <cctype>
#include <cstdlib>
#include <string>


namespace sonic123
{
	class QuickStart
	{
	public:
		int mZoneAndAct = -1;	// -1 = no quick start
		int mCharacters = 0;	// Same values as the "UseCharacters" dev setting: 0 Sonic & Tails, 1 Sonic, 2 Tails, 3 Knuckles, 4 Knuckles & Tails

		static QuickStart& instance()
		{
			static QuickStart quickStart;
			return quickStart;
		}

		// Returns true if the parameter was a quick start parameter
		bool readParameter(const std::string& parameter)
		{
			if (parameter.rfind("-stage=", 0) == 0)
			{
				mZoneAndAct = parseStage(parameter.substr(7));
				return true;
			}
			if (parameter.rfind("-char=", 0) == 0)
			{
				const int characters = parseCharacters(parameter.substr(6));
				if (characters >= 0)
					mCharacters = characters;
				return true;
			}
			return false;
		}

		static int parseStage(std::string text)
		{
			for (char& ch : text)
				ch = (char)tolower((unsigned char)ch);
			if (text.rfind("0x", 0) == 0)
			{
				const long value = strtol(text.c_str() + 2, nullptr, 16);
				return (value >= 0 && value <= 0xffff) ? (int)value : -1;
			}

			static const char* ZONES[] = { "aiz", "hcz", "mgz", "cnz", "fbz", "icz", "lbz", "mhz", "soz", "lrz", "ssz", "dez", "ddz" };
			if (text.length() < 3)
				return -1;
			const std::string zoneName = text.substr(0, 3);
			const int act = (text.length() > 3) ? (text[3] - '1') : 0;
			if (act < 0 || act > 1)
				return -1;
			for (int zone = 0; zone < (int)(sizeof(ZONES) / sizeof(ZONES[0])); ++zone)
			{
				if (zoneName == ZONES[zone])
					return (zone << 8) | act;
			}
			return -1;
		}

		static int parseCharacters(std::string text)
		{
			for (char& ch : text)
				ch = (char)tolower((unsigned char)ch);
			if (text == "sonictails" || text == "sonic&tails" || text == "st")	 return 0;
			if (text == "sonic" || text == "s")									 return 1;
			if (text == "tails" || text == "t")									 return 2;
			if (text == "knuckles" || text == "k")								 return 3;
			if (text == "knucklestails" || text == "knuckles&tails" || text == "kt") return 4;
			return -1;
		}
	};
}

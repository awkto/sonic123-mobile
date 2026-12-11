/*
*	Part of the Oxygen Engine / Sonic 3 A.I.R. software distribution.
*	Copyright (C) 2017-2026 by Eukaryot
*
*	Published under the GNU GPLv3 open source software license, see license.txt
*	or https://www.gnu.org/licenses/gpl-3.0.en.html
*/

#pragma once

#include "oxygen/application/ArgumentsReader.h"
#include "sonic3air/sonic123/QuickStart.h"	// sonic123
#include "sonic3air/sonic123/MenuBridge.h"	// sonic123
#include "sonic3air/sonic123/Zoom.h"	// sonic123 zoom spike


class GameArgumentsReader : public ArgumentsReader
{
public:
	std::string mUrl;
	bool mPack = false;
	bool mNativize = false;
	bool mDumpCppDefinitions = false;

protected:
	virtual bool readParameter(const std::string& parameter) override
	{
		if (rmx::startsWith(parameter, "sonic3air://"))
		{
			mUrl = parameter;
			return true;
		}
		else if (parameter == "-pack")
		{
			mPack = true;
			return true;
		}
		else if (parameter == "-nativize")
		{
			mNativize = true;
			return true;
		}
		else if (parameter == "-dumpcppdefinitions")
		{
			mDumpCppDefinitions = true;
			return true;
		}
		else if (sonic123::QuickStart::instance().readParameter(parameter))	// sonic123: -stage= / -char=
		{
			return true;
		}
		else if (sonic123::Zoom::instance().readParameter(parameter))	// sonic123 zoom spike: -s123zoom=
		{
			return true;
		}
		else if (sonic123::MenuBridge::instance().readParameter(parameter))	// sonic123: -s123game= etc., the app's menu (#9)
		{
			return true;
		}
		return false;
	}
};

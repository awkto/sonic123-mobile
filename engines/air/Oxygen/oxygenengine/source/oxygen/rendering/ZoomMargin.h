/*
*	sonic123: zoom spike ("margin view", GitLab sonic123-mobile #78).
*	The game scripts keep believing the screen is WINDOW_HEIGHT lines high; the render target is taller and the
*	game's picture sits in the middle of it. The rows above and below ("margins") are drawn by the engine.
*/

#pragma once

namespace zoom
{
	constexpr int WINDOW_HEIGHT = 224;

	// Height of the margin above (and below) the game window, 0 when the screen is not taller than the window
	inline int getMarginTop(int screenHeight)
	{
		return (screenHeight > WINDOW_HEIGHT) ? (screenHeight - WINDOW_HEIGHT) / 2 : 0;
	}

	// What the game scripts see as the screen height (they keep their per-line buffers at 224 lines)
	inline int getScriptHeight(int screenHeight)
	{
		return screenHeight - 2 * getMarginTop(screenHeight);
	}
}

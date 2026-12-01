// SPDX-License-Identifier: MIT
// sonic123: engine entry points for the Android UI (fast-forward, zoom and swap buttons, settings, level map).
// Implemented in libmain (sonic3air/source/sonic3air/sonic123/Features.cpp and Map.cpp). All methods may be called from
// the UI thread at any time after the game library is loaded (GameActivity loads it); the engine applies
// them on its next frame.
package org.eukaryot.sonic3air;

public final class Sonic123Native
{
	private Sonic123Native() {}

	/** On-screen fast-forward button: true on press, false on release. */
	public static native void setFastForwardHeld(boolean held);

	/** Turn fast-forward on or off (stays until toggled again). */
	public static native void toggleFastForward();

	/** Fast-forward speed setting: 2, 3 or 4 (saved in settings.json). */
	public static native void setFastForwardSpeed(int speed);

	/** Next zoom level (0 -> 1 -> 0), saved as setting. */
	public static native void cycleZoom();

	/** Zoom level 0..1, saved as setting. */
	public static native void setZoomLevel(int level);

	/** Picture shape (#23): 0 = wide (A.I.R.'s 400 x 224, landscape), 1 = portrait (320 x 224, never narrower: #26); zoom keeps the shape. */
	public static native void setScreenShape(int shape);

	/** On-screen Skip button (#24): skips the running end-of-level wait, as a button press does (mode "on press"). */
	public static native void requestSkip();

	/** Skip end-of-level waiting: 0 = off, 1 = on button press, 2 = automatic. */
	public static native void setSkipWaiting(int mode);

	/**
	 * Current state, for button highlights: bit 0 = fast-forward active, bit 1 = fast-forward toggled on,
	 * bit 2 = in a normal level (the map can open), bit 3 = map open, bit 4 = a skippable wait runs (#24),
	 * bits 8..15 = zoom level, bits 16..23 = fast-forward speed, bits 24..31 = skip mode.
	 */
	public static native int getState();

	// Level map (#10), see Sonic123MapView. mapOpen() asks the engine to pause and take a snapshot of the act on its
	// next frame; poll mapState() until 2 (open) or 3 (not available here), then read mapInfo() (JSON) and draw with
	// mapRender / mapStamp (ARGB ints) from any one thread; mapClose() resumes the game.
	public static native int mapOpen();
	public static native int mapState();
	public static native String mapInfo();
	public static native void mapRender(int layer, int x, int y, int w, int h, int shift, int[] out);
	public static native void mapStamp(int id, int w, int h, int[] out);
	public static native void mapClose();

	public static boolean isFastForwarding()	{ return (getState() & 0x01) != 0; }
	public static int getZoomLevel()			{ return (getState() >> 8) & 0xff; }

	// #12 sidekick switch (Sonic & Tails): swap who the player controls

	/** Swap button: Tails becomes player 1 (camera follows him), or Sonic again. Ignored while a swap is not possible. */
	public static native void swapCharacter();

	/** What Sonic does while you play Tails: 0 = follows you (the game's sidekick AI), 1 = stands still (saved). */
	public static native void setSidekickMode(int mode);

	/**
	 * Bit 0 = swapping is available (playing Sonic &amp; Tails in a zone: show the button), bit 1 = a swap would happen
	 * now (else dim it: title card, act end, a cutscene, ...), bit 2 = the player controls Tails, bit 4 = setting
	 * "stands still", bits 8..15 = why a swap is not possible now (scripts/sonic123/sidekick.lemon).
	 */
	public static native int getSidekickState();

	public static boolean isSwapAvailable()	{ return (getSidekickState() & 0x01) != 0; }
	public static boolean isSwapReady()		{ return (getSidekickState() & 0x02) != 0; }
	public static boolean isPlayingTails()		{ return (getSidekickState() & 0x04) != 0; }
}

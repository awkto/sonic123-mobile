// SPDX-License-Identifier: MIT
// sonic123: engine entry points for the Android UI (fast-forward and swap buttons, settings, level map).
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

	/** Picture shape (#23): 0 = wide (A.I.R.'s 400 x 224, landscape), 1 = portrait (320 x 224, never narrower: #26). No zoom out (#22). */
	public static native void setScreenShape(int shape);

	/** Zoom out in levels (Z4): 100 = off, 125 = 1.25x (400 x 280 picture); the scripts still run at 224 lines */
	public static native void setZoom(int percent);
	/** #116 "Allow zoom out in boss fights": 1 = the zoom stays in boss fights, 0 (the app's default) = the view snaps to 1x for the fight and the zoom returns after it */
	public static native void setBossZoom(int allowed);

	/** #30: leave A.I.R.'s "Tap to continue" pause (after our settings panel paused the native thread). */
	public static native void resumeFromFocusLoss();

	/** On-screen Skip button (#24): skips the running end-of-level wait, as a button press does (mode "on press"). */
	public static native void requestSkip();

	/** #66: live emeralds: bits 0-6 Chaos Emeralds, bits 8-14 Super Emeralds. */
	public static native int getEmeralds();

	/** #67: "no flight assist" on or off, live (also with -s123opt=noflightassist at launch); the CPU Tails' fly-in stays. */
	public static native void setNoFlightAssist(boolean on);
	public static native void setFlightCancel(boolean on);

	/** #60: music volume 0..100 (A.I.R.'s Music volume option, saved in settings.json). */
	public static native void setMusicVolume(int percent);

	/** #60: sound effect volume 0..100 (A.I.R.'s Sound volume option, saved; the jump volume scales on top). */
	public static native void setSoundVolume(int percent);

	/** #48: volume of the jump sound only, 0..100 percent of the sound effect volume (saved in settings.json, applies to the next jump). */
	public static native void setJumpVolume(int percent);

	/** Skip end-of-level waiting: 0 = off, 1 = on button press, 2 = automatic. */
	public static native void setSkipWaiting(int mode);

	/**
	 * Current state, for button highlights: bit 0 = fast-forward active, bit 1 = fast-forward toggled on,
	 * bit 2 = in a normal level (the map can open), bit 3 = map open, bit 4 = a skippable wait runs (#24),
	 * bits 8..15 = 0, bits 16..23 = fast-forward speed, bits 24..31 = skip mode.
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

	// Pocket for a second shield (scripts/sonic123/pocket.lemon)

	/** Mode: 0 = off (the game as it is), 1 = kept through the acts of a zone, 2 = kept in the next zones too. Live, not saved by the engine (at launch: -s123pocket=N). */
	public static native void setPocket(int mode);
	public static native int getPocket();

	/** The shield in the pocket: 0 none, 1 blue, 2 bubble, 3 fire, 4 lightning (0 while the mode is off). */
	public static native int pocketHeld();

	/** The pocket button, on the press: swaps the worn and the pocketed shield (ignored while the pocket is empty, a "fail" sound when refused). */
	public static native void usePocket();

	public static boolean isSwapAvailable()	{ return (getSidekickState() & 0x01) != 0; }
	public static boolean isSwapReady()		{ return (getSidekickState() & 0x02) != 0; }
	public static boolean isPlayingTails()		{ return (getSidekickState() & 0x04) != 0; }
}

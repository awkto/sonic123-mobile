// SPDX-License-Identifier: MIT
// sonic123: engine entry points for the Android UI (fast-forward and zoom buttons, settings).
// Implemented in libmain (sonic3air/source/sonic3air/sonic123/Features.cpp). All methods may be called from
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

	/** Picture shape (#23): 0 = wide (A.I.R.'s 400 x 224, landscape), 1 = 4:3 (portrait); zoom keeps the shape. */
	public static native void setScreenShape(int shape);

	/** On-screen Skip button (#24): skips the running end-of-level wait, as a button press does (mode "on press"). */
	public static native void requestSkip();

	/** Skip end-of-level waiting: 0 = off, 1 = on button press, 2 = automatic. */
	public static native void setSkipWaiting(int mode);

	/**
	 * Current state, for button highlights: bit 0 = fast-forward active, bit 1 = fast-forward toggled on,
	 * bit 2 = a skippable wait runs, bits 8..15 = zoom level, bits 16..23 = fast-forward speed, bits 24..31 = skip mode.
	 */
	public static native int getState();

	public static boolean isFastForwarding()	{ return (getState() & 0x01) != 0; }
	public static int getZoomLevel()			{ return (getState() >> 8) & 0xff; }
}

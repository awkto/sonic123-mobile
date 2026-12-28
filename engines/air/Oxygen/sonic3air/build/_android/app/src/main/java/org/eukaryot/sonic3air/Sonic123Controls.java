// SPDX-License-Identifier: MIT
// sonic123: the game layout, on-screen controls and in-game settings of the Android app (#5, #23, #24).
package org.eukaryot.sonic3air;

import android.content.SharedPreferences;
import android.content.Context;
import android.os.Build;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;

import org.libsdl.app.SDLActivity;

import dev.awkto.sonic123.menu.MenuPrefs;
import dev.awkto.sonic123.ui.FullScreen;
import dev.awkto.sonic123.ui.GamePadView;
import dev.awkto.sonic123.ui.SettingsPanel;
import dev.awkto.sonic123.ui.Ui;

/**
 * Portrait: the game in a band at the top (the engine renders the Mega Drive's 320 x 224 then, Features.cpp "screen shape"), the
 * control panel below it. Landscape: the game full screen (A.I.R.'s wide 400 x 224) with the controls as an overlay.
 * The controls are the shared GamePadView (same look as the Sonic 1 / 2 app); they send the keys A.I.R. maps by default
 * (arrows, A, S, Enter) and A.I.R.'s own touch overlay is off (setExternalTouchControls). The gear opens the in-game
 * settings over the paused game: fast-forward speed, skip, orientation, the controls' size, opacity and vibration.
 */
final class Sonic123Controls implements GamePadView.Host
{
	static final String[] SIZE_TITLES = { "Small", "Normal", "Large" };
	static final float[] SIZES = { 0.8f, 1f, 1.2f };
	static final String[] OPACITY_TITLES = { "Faint", "Normal", "Solid" };
	static final float[] OPACITIES = { 0.35f, 0.6f, 0.9f };
	private static final String[] ORIENTATION_TITLES = { "Rotate", "Portrait", "Landscape" };
	private static final String[] SPEED_TITLES = { "2x", "3x", "4x" };
	private static final String[] SKIP_TITLES = { "Off", "On press", "Automatic" };

	private final GameActivity activity;
	private final RelativeLayout layout;
	private final View surface;
	private final GamePadView padPortrait, padLandscape;
	private volatile boolean swapShown;		// #12: the swap button is in the pads' top row

	/** #12: the swap button shows while playing Sonic & Tails in a level (a press when a swap is not possible is ignored) */
	private void showSwap(boolean show)
	{
		if (show == swapShown)
			return;
		swapShown = show;
		final Runnable swap = show ? Sonic123Native::swapCharacter : null;
		activity.runOnUiThread(() -> {
			padPortrait.setSwap(swap);
			padLandscape.setSwap(swap);
		});
	}

	private int pocketShown = -1;	// -1 = no button, else the shield in the pocket

	/** the pocket button: in the levels and bonus stages while the setting is on */
	private void showPocket(int held)
	{
		if (held == pocketShown)
			return;
		pocketShown = held;
		final Runnable use = held >= 0 ? Sonic123Native::usePocket : null;
		activity.runOnUiThread(() -> {
			padPortrait.setPocket(use, held);
			padLandscape.setPocket(use, held);
		});
	}
	private SettingsPanel settings = null;
	private String lastLayout = "";
	private int shape = -1;
	private int heldMask = 0;

	Sonic123Controls(GameActivity activity, RelativeLayout layout, View surface)
	{
		this.activity = activity;
		this.layout = layout;
		this.surface = surface;
		padPortrait = new GamePadView(activity, this, false);
		padPortrait.setVisibility(View.GONE);
		layout.addView(padPortrait, new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.MATCH_PARENT, 0));
		padLandscape = new GamePadView(activity, this, true);
		padLandscape.setVisibility(View.GONE);
		layout.addView(padLandscape, new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.MATCH_PARENT));
		applyStyle();
		padPortrait.setOpenMap(activity::sonic123OpenMap);	// #10: the map opens in a level only (Sonic123MapView.isAvailable)
		padLandscape.setOpenMap(activity::sonic123OpenMap);
		// the app's controls in both orientations: A.I.R.'s overlay stays off and touches on the picture are ignored
		GameActivity.setExternalTouchControls(true);
	}

	private static SharedPreferences prefs(Context c)	{ return Sonic123Settings.prefs(c); }	// #30: reloads what the menu wrote
	private static int pref(Context c, String key, int def, int count)
	{
		int v = prefs(c).getInt(key, def);
		return (v < 0 || v >= count) ? def : v;
	}
	// the same keys in the app's shared settings (MenuPrefs writes both files), so the menu and Sonic 1 / 2 follow
	private static void setPref(Context c, String key, int v)
	{
		for (MenuPrefs.Row[] group : MenuPrefs.ROWS)
			for (MenuPrefs.Row r : group)
				if (r.key.equals(key))
				{
					MenuPrefs.set(c, r, v);
					return;
				}
		prefs(c).edit().putInt(key, v).commit();
	}

	private void applyStyle()
	{
		float size = SIZES[pref(activity, "controlSize", 1, SIZES.length)];
		float opacity = OPACITIES[pref(activity, "controlOpacity", 1, OPACITIES.length)];
		boolean haptics = pref(activity, "haptics", 1, 2) != 0, second = pref(activity, "secondJump", 0, 2) != 0;
		padPortrait.setStyle(size, opacity, haptics, second);
		padLandscape.setStyle(size, opacity, haptics, second);
	}

	/** place the game and the controls for the current shape of the window (layout change listener) */
	void applyLayout()
	{
		final int w = layout.getWidth(), h = layout.getHeight();
		if (w <= 0 || h <= 0)
			return;
		final boolean portrait = (h > w);

		// the edges to keep clear (#29): full screen (as before) the system bars' stable space above / below the portrait band and
		// the cut-out above it, nothing in landscape; full screen off: the shown system bars and the cut-out on every side
		final boolean full = SDLActivity.sonic123IsFullscreenAllowed();
		final WindowInsets insets = layout.getRootWindowInsets();
		final android.graphics.Rect safe = new android.graphics.Rect();
		if (!full)
			safe.set(FullScreen.safe(insets, false));
		else if (portrait && insets != null)
		{
			safe.top = insets.getSystemWindowInsetTop();
			safe.bottom = insets.getSystemWindowInsetBottom();
			if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null)
				safe.top = Math.max(safe.top, insets.getDisplayCutout().getSafeInsetTop());
		}
		final int top = safe.top, bottom = safe.bottom;
		final int iw = Math.max(1, w - safe.left - safe.right);
		final boolean intro = dev.awkto.sonic123.menu.GameMenuHost.introTap;

		final boolean centred = intro || padPortrait.isOff();	// no controls under the picture: it goes in the middle

		final String key = w + "x" + h + ":" + safe.toShortString() + (intro ? ":intro" : "") + (centred ? ":centred" : "");
		if (!key.equals(lastLayout))
		{
			lastLayout = key;
			RelativeLayout.LayoutParams sp, cp, op;
			if (portrait)
			{
				// Game band (#23): the engine renders the Mega Drive's 320 x 224 in levels (never narrower than 320, #26), 400 x 280 with the zoom (Out 1, the same 10:7 shape), 400 x 224 in menus (letterboxed); the band has the 320 x 224 shape
				final int band = Math.min(Math.round(iw * 224f / 320f), (h - top - bottom) * 55 / 100);
				sp = new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.MATCH_PARENT, band);
				sp.topMargin = top;
				if (centred)	// sonic123 (#108): the game's intro before a menu has no controls: the picture in the middle
					sp.topMargin = top + Math.max(0, (h - top - bottom - band) / 2);
				cp = new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.MATCH_PARENT, Math.max(0, h - top - band - bottom));
				cp.topMargin = top + band;
				cp.leftMargin = sp.leftMargin = safe.left;
				cp.rightMargin = sp.rightMargin = safe.right;
				op = new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.MATCH_PARENT);
			}
			else
			{
				sp = new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.MATCH_PARENT);
				sp.setMargins(safe.left, safe.top, safe.right, safe.bottom);
				cp = new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.MATCH_PARENT, 0);
				op = new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.MATCH_PARENT);
				op.setMargins(safe.left, safe.top, safe.right, safe.bottom);
			}
			padPortrait.release();
			padLandscape.release();
			padPortrait.setVisibility(portrait && !intro ? View.VISIBLE : View.GONE);
			padLandscape.setVisibility(portrait || intro ? View.GONE : View.VISIBLE);
			surface.setLayoutParams(sp);
			padPortrait.setLayoutParams(cp);
			padLandscape.setLayoutParams(op);
			padLandscape.bringToFront();
			if (settings != null)
				settings.bringToFront();
		}

		final int wantShape = portrait ? 1 : 0;
		if (shape != wantShape)
		{
			final boolean rotated = shape >= 0;
			shape = wantShape;
			try
			{
				Sonic123Native.setScreenShape(wantShape);
				// a rotation is a focus loss for A.I.R. ("Tap to continue"), and taps on the picture do not reach it with our controls:
				// leave that state once the window has settled
				if (rotated)
					layout.postDelayed(() -> {
						try { Sonic123Native.resumeFromFocusLoss(); } catch (UnsatisfiedLinkError ignored) {}
					}, 700);
			}
			catch (UnsatisfiedLinkError ignored)
			{
			}
		}
	}

	// ---- GamePadView.Host

	private static final int[] KEYS = { KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
		KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_W };	// UP DOWN LEFT RIGHT A B START SUPER (= Y), A.I.R.'s default keys

	@Override
	public void setButtons(int mask)
	{
		final int changed = mask ^ heldMask;
		for (int i = 0; i < KEYS.length; i++)
		{
			final int bit = 1 << i;
			if ((changed & bit) == 0)
				continue;
			if ((mask & bit) != 0)
				SDLActivity.onNativeKeyDown(KEYS[i]);
			else
				SDLActivity.onNativeKeyUp(KEYS[i]);
		}
		heldMask = mask;
	}

	@Override public void setFastForwardHeld(boolean held)	{ Sonic123Native.setFastForwardHeld(held); }
	@Override public void toggleFastForward()				{ Sonic123Native.toggleFastForward(); }
	@Override public void openSettings()					{ open(); }
	@Override public void requestSkip()					{ Sonic123Native.requestSkip(); }
	@Override public boolean onStart()					{ return activity.sonic123Start(); }	// our pause sheet, as Back
	@Override public int zoomLevels()						{ return 2; }	// Normal, Out 1 (1.25x); Out 2 comes later
	@Override public void cycleZoom()
	{
		final int z = MenuPrefs.get(activity, MenuPrefs.ZOOM) >= 1 ? 0 : 1;
		MenuPrefs.set(activity, MenuPrefs.ZOOM, z);
		Sonic123Menu.applyZoom(activity);
	}
	// Y: Super transform in mid-air / cancel. A standalone app hides it for a character that has no Super form
	// (intent extra "s123noSuper", Sonic 3 app), or only shows it once all 7 Chaos Emeralds are in (S&K app flags)
	@Override public boolean hasSuper()
	{
		if (activity.getIntent() != null && activity.getIntent().getBooleanExtra("s123noSuper", false))
			return false;
		if (!dev.awkto.sonic123.menu.GameMenuHost.noSuperButton)
			return true;
		if (!dev.awkto.sonic123.menu.GameMenuHost.superWithEmeralds)
			return false;
		try { return (Sonic123Native.getEmeralds() & 0x7f) == 0x7f; } catch (UnsatisfiedLinkError e) { return false; }	// all 7 Chaos Emeralds: the player can transform
	}

	@Override
	public int state()
	{
		// Sonic123Native.getState: bit 0 active, bit 1 toggled, speed in 16..23 (zoom level << 8 from the shared setting)
		final int s = Sonic123Native.getState();
		showSwap(Sonic123Native.isSwapAvailable());	// #12
		showPocket((s & 0x80) != 0 ? Sonic123Native.pocketHeld() : -1);
		return (s & 3) | ((s & 0x10) != 0 ? GamePadView.STATE_SKIPPABLE : 0) | ((MenuPrefs.get(activity, MenuPrefs.ZOOM) >= 1 ? 1 : 0) << 8) | (((s >> 16) & 15) << 12)	// bit 4: a skippable wait runs
				| ((s & 0x40) != 0 ? GamePadView.STATE_ZOOM_LOCKED : 0);	// bit 6: a boss fight holds the zoom at 1x (#116)
	}

	// ---- in-game settings

	private void open()
	{
		openSettings(null);
	}

	/** onClosed runs after the panel closed (sonic123 #9: back to the menu's pause sheet) */
	void openSettings(Runnable onClosed)
	{
		if (settings != null)
			return;
		padPortrait.release();
		padLandscape.release();
		activity.sonic123PauseGame(true);
		settings = new SettingsPanel(activity, "Sonic 3 & Knuckles (A.I.R.)", this::build, () -> {
			settings = null;
			applyStyle();
			activity.setRequestedOrientation(Sonic123Settings.requestedOrientation(activity));
			activity.sonic123PauseGame(false);
			surface.requestFocus();
			if (onClosed != null)
				onClosed.run();
		});
		layout.addView(settings, new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.MATCH_PARENT));
		settings.bringToFront();
	}

	boolean isSettingsOpen()	{ return settings != null; }

	private void build(SettingsPanel panel, LinearLayout body, Ui ui)
	{
		final int s = Sonic123Native.getState();
		final int speed = (s >> 16) & 0xff, skip = (s >> 24) & 0xff;

		LinearLayout play = ui.section(body, "Gameplay");
		ui.addRow(play, ui.segmentRow("Fast-forward speed", "The >> button: fast while you hold it", SPEED_TITLES,
			Math.max(0, Math.min(2, speed - 2)), i -> Sonic123Native.setFastForwardSpeed(i + 2)));
		ui.addRow(play, ui.segmentRow("Skip level end waits", "Signpost, capsule and score tally; score and bonuses count as usual. On press: the SKIP button or any button",
			SKIP_TITLES, Math.max(0, Math.min(2, skip)), Sonic123Native::setSkipWaiting));
		ui.addRow(play, ui.segmentRow("Sonic when you play Tails", "Sonic & Tails: the swap button gives you Tails; Sonic follows you or stands still (he comes back when left far behind)",
			new String[] { "Follows you", "Stands still" }, (Sonic123Native.getSidekickState() & 0x10) != 0 ? 1 : 0, Sonic123Native::setSidekickMode));	// #12
		ui.addRow(play, ui.segmentRow("Pocket shield", "A second shield keeps the first in your pocket; POCKET swaps them. How long it stays there",
			new String[] { "Off", "Same zone", "All zones" }, MenuPrefs.get(activity, MenuPrefs.S3K_POCKET), i -> {
				MenuPrefs.set(activity, MenuPrefs.S3K_POCKET, i);
				Sonic123Menu.applyPocket(activity);
			}));

		LinearLayout screen = ui.section(body, "Screen");
		ui.addRow(screen, ui.segmentRow("Orientation", "Portrait: 4:3 picture with the controls below. Landscape: full screen",
			ORIENTATION_TITLES, Sonic123Settings.getOrientation(activity), i -> Sonic123Settings.setOrientation(activity, i)));
		ui.addRow(screen, ui.switchRow("Full screen", "Off: the status bar and the navigation buttons stay visible", FullScreen.on(activity), on -> {
			MenuPrefs.set(activity, MenuPrefs.FULLSCREEN, on ? 1 : 0);
			activity.sonic123ApplyFullScreen();	// #29: at once
		}));

		LinearLayout pad = ui.section(body, "Controls");
		ui.addRow(pad, ui.segmentRow("Size", null, SIZE_TITLES, pref(activity, "controlSize", 1, SIZES.length), i -> {
			setPref(activity, "controlSize", i);
			applyStyle();
		}));
		ui.addRow(pad, ui.segmentRow("Opacity in landscape", "The controls over the picture", OPACITY_TITLES,
			pref(activity, "controlOpacity", 1, OPACITIES.length), i -> {
				setPref(activity, "controlOpacity", i);
				applyStyle();
			}));
		ui.addRow(pad, ui.switchRow("Second jump button", "A B button left of JUMP, for playing with two thumbs", pref(activity, "secondJump", 0, 2) != 0, on -> {
			setPref(activity, "secondJump", on ? 1 : 0);
			applyStyle();
		}));
		ui.addRow(pad, ui.switchRow("Vibration", "A short tick when a button is pressed", pref(activity, "haptics", 1, 2) != 0, on -> {
			setPref(activity, "haptics", on ? 1 : 0);
			applyStyle();
		}));

		LinearLayout more = ui.section(body, "More");
		ui.addRow(more, ui.infoRow("Soundtrack, display, game tweaks and the controls of a gamepad are in the game's own Options menu "
			+ "(pause, Options); fast-forward and skip are also under Options > Gameplay > Speed & Sidekick."));
	}

	/** Back closes the settings; true when the key was used */
	boolean onKey(KeyEvent e)
	{
		if (settings == null || e.getKeyCode() != KeyEvent.KEYCODE_BACK)
			return false;
		if (e.getAction() == KeyEvent.ACTION_UP)
			settings.close();
		return true;
	}

	void onPause()
	{
		padPortrait.release();
		padLandscape.release();
	}

	/** #30: back from the background: the orientation and the controls may have been changed in the menu meanwhile */
	void onResume()
	{
		applyStyle();
		activity.setRequestedOrientation(Sonic123Settings.requestedOrientation(activity));
	}
}

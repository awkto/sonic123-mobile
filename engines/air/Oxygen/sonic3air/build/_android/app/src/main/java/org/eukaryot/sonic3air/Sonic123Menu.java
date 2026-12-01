// SPDX-License-Identifier: MIT
// sonic123: Sonic 3 A.I.R. in the Sonic Classics app (#9): the engine side of the app's menu (save slots, pause sheet, end of a
// game) for GameActivity. Native side: sonic3air/source/sonic3air/sonic123/MenuBridge.cpp. The shared host (pause sheet, slot
// records, captures) is dev.awkto.sonic123.menu.GameMenuHost (android/common).
package org.eukaryot.sonic3air;

import android.os.Handler;
import android.os.Looper;
import android.view.SurfaceView;

import dev.awkto.sonic123.menu.GameDef;
import dev.awkto.sonic123.menu.GameMenuHost;
import dev.awkto.sonic123.menu.MenuPrefs;

public final class Sonic123Menu implements GameMenuHost.Engine
{
	/** bit 0 paused (the app shows its sheet), bit 1 game ended, bit 2 in a level, bit 3 Sonic 3 complete */
	public static native int nativeState();
	/** 1 resume, 2 restart the act, 3 pause (Back) */
	public static native void nativeRequest(int request);
	/** 0 zone/act (as on title cards), 1 characters, 2 lives, 3 emeralds, 4 score, 5 game mode */
	public static native int nativeInfo(int what);

	private final GameActivity mActivity;

	private Sonic123Menu(GameActivity activity)
	{
		mActivity = activity;
	}

	/** started from the app's menu: the host for its pause sheet, or null */
	public static GameMenuHost attach(GameActivity activity, SurfaceView surface)
	{
		if (activity.getIntent() == null || activity.getIntent().getStringExtra(GameMenuHost.EXTRA_GAME) == null)
			return null;
		MenuPrefs.toAir(activity);	// the menu's shared settings (written before this process started)
		Sonic123Menu engine = new Sonic123Menu(activity);
		engine.applyMenuSettings();
		return GameMenuHost.attach(activity, surface, engine);
	}

	@Override public int state()					{ return nativeState(); }
	@Override public void pauseNow()				{ nativeRequest(3); }
	@Override public String where()					{ return GameDef.airZoneAct(nativeInfo(0)); }
	@Override public int zoneKey()					{ return nativeInfo(0); }
	@Override public boolean canRestart()			{ return true; }
	@Override public boolean hasMap()				{ return Sonic123MapView.isAvailable(); }

	@Override public void request(int r)			{ nativeRequest(r); }

	@Override public void openMap()
	{
		// the map pauses the game itself and resumes it when it closes: resume, then open it
		nativeRequest(1);
		new Handler(Looper.getMainLooper()).postDelayed(mActivity::sonic123OpenMap, 40);
	}

	@Override public void openSettings(Runnable onClosed)
	{
		mActivity.sonic123OpenSettings(onClosed);
	}

	/** after the in-game settings: they are shared with the menu and the other games */
	@Override public void applySettings()
	{
		try
		{
			int st = Sonic123Native.getState();
			MenuPrefs.fromAir(mActivity, (st >> 16) & 0xff, (st >> 8) & 0xff, (st >> 24) & 0xff,
				(Sonic123Native.getSidekickState() & 0x10) != 0 ? 1 : 0);
		}
		catch (UnsatisfiedLinkError ignored)
		{
		}
	}

	private void applyMenuSettings()
	{
		try
		{
			Sonic123Native.setFastForwardSpeed(MenuPrefs.ffSpeed(mActivity));
			Sonic123Native.setZoomLevel(MenuPrefs.get(mActivity, MenuPrefs.ZOOM));
			Sonic123Native.setSkipWaiting(MenuPrefs.get(mActivity, MenuPrefs.SKIP));
			Sonic123Native.setSidekickMode(MenuPrefs.get(mActivity, MenuPrefs.SIDEKICK));	// #12
		}
		catch (UnsatisfiedLinkError ignored)
		{
		}
		mActivity.setRequestedOrientation(Sonic123Settings.requestedOrientation(mActivity));
	}
}

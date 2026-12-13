// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

import java.io.File;
import java.util.List;

import dev.awkto.sonic123.BuildConfig;
import dev.awkto.sonic123.Launchers;
import dev.awkto.sonic123.cd.CdActivity;
import dev.awkto.sonic123.menu.GameMenuHost;
import dev.awkto.sonic123.menu.IntroStart;
import dev.awkto.sonic123.menu.Scope;
import dev.awkto.sonic123.menu.Slots;
import dev.awkto.timeflash.FrontHost;

/**
 * What the TimeFlash menus (library module tfmenus) need from Sonic Classics: Classics' own Sonic CD folder (so the saves are the
 * ones the Classics CD card shows), the menus' own settings and art folders, and the engine in {@link CdActivity} (process ":cd").
 * Installed from S123App in every process: the menu runs in the main process, the on-screen controls in ":cd".
 */
public final class ClassicsCdHost implements FrontHost {
    /** the menus' own settings file, under files/ */
    public static final String PREFS = "menu.cd";
    /** the save scope of this launcher (menu.Scope): its slots are not the Classics CD card's */
    public static final String SCOPE = "cd";

    /** the launcher's own game folder (files/launchers/cd/cd): its saves, settings and a link to Classics' one Data.rsdk */
    @Override public File gameDir(Context c) { return Slots.cdDir(Scope.wrap(c, SCOPE)); }

    @Override public String prefsName() { return PREFS; }

    /**
     * The launcher's game shows the library's three-page pause (its Options and Sound pages write {@link #PREFS}); the Classics CD
     * card keeps the Classics pause sheet, which is the app's pause for every card. CdActivity decides per run (":cd" process).
     */
    @Override public boolean usesLibraryPause() { return CdActivity.libraryPause; }

    @Override public File artDir(Context c) { return new File(c.getFilesDir(), "menuart/cd"); }

    @Override public Intent startGame(Context c, String start, boolean openMap) {
        killGames(c); // one engine at a time, and a fresh one (the engine keeps static state)
        String[] w = start == null ? new String[0] : start.trim().split("\\s+");
        int slot = -1;
        if (w.length >= 2 && (w[0].equals("continue") || w[0].equals("new") || w[0].equals("level") || w[0].equals("newlevel"))) {
            try {
                slot = Integer.parseInt(w[1]) - 1;
            } catch (NumberFormatException ignored) {
            }
        }
        boolean tails = w.length > 0 && w[w.length - 1].equals("tails");
        if (slot >= 0) Slots.setLast(Scope.wrap(c, SCOPE), "cd", slot);
        c.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit().putString("running", slot >= 0 ? "cd:" + slot : "").commit();
        return new Intent(c, CdActivity.class)
                .putExtra(CdActivity.EXTRA_START, start == null ? "" : start).putExtra(CdActivity.EXTRA_PLAYER, tails ? 1 : 0)
                .putExtra(CdActivity.EXTRA_OPEN_MAP, openMap)
                .putExtra(GameMenuHost.EXTRA_GAME, "cd").putExtra(GameMenuHost.EXTRA_SCOPE, SCOPE).putExtra(GameMenuHost.EXTRA_SLOT, slot)
                .putExtra(GameMenuHost.EXTRA_ARGS, new String[0]).putExtra(GameMenuHost.EXTRA_WHO, tails ? "Tails" : "Sonic")
                .putExtra(GameMenuHost.EXTRA_RETURN, CdMenuActivity.class.getName())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
    }

    /**
     * The game's own Sega logo and title over this launcher's menu (same task, the menu stays under it): NativeStart "intro 2" and the
     * tap argument tell the engine (S123Cd.cpp) and GameMenuHost; the game hands back with EXTRA_INTRO_DONE.
     */
    static Intent introIntent(Context c) {
        c.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit().putString("running", "").commit();
        String[] args = { IntroStart.RSDK_ARG };
        return new Intent(c, CdActivity.class)
                .putExtra(CdActivity.EXTRA_START, IntroStart.CD_START).putExtra(CdActivity.EXTRA_PLAYER, 0).putExtra(CdActivity.EXTRA_OPEN_MAP, false)
                .putExtra(GameMenuHost.EXTRA_GAME, "cd").putExtra(GameMenuHost.EXTRA_SCOPE, SCOPE).putExtra(GameMenuHost.EXTRA_SLOT, -1)
                .putExtra(GameMenuHost.EXTRA_ARGS, args).putExtra(GameMenuHost.EXTRA_WHO, "Sonic")
                .putExtra(GameMenuHost.EXTRA_RETURN, CdMenuActivity.class.getName())
                .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
    }

    @Override public Intent settings(Context c, boolean inGame) {
        return new Intent().setClassName(c, "dev.awkto.timeflash.SettingsActivity").putExtra("inGame", false);
    }

    @Override public CharSequence appLabel(Context c) { return "Sonic CD"; }

    /** the composed shortcut icon (CD logo on its sky and hill) once the menu art is cut, else the app's icon */
    @Override public Drawable appIcon(Context c) {
        try {
            Bitmap b = Launchers.icon(c, Launchers.byId("cd"));
            if (b != null) return new BitmapDrawable(c.getResources(), b);
        } catch (RuntimeException ignored) {
        }
        return c.getApplicationInfo().loadIcon(c.getPackageManager());
    }

    @Override public String versionName() { return BuildConfig.VERSION_NAME; }

    @Override public int versionCode() { return BuildConfig.VERSION_CODE; }

    @Override public int controlMode() {
        try {
            return CdActivity.nativeControlMode();
        } catch (UnsatisfiedLinkError e) {
            return -1; // not the engine's process
        }
    }

    @Override public void setTouchPad(int mask) {
        try {
            CdActivity.nativeSetTouchPad(mask);
        } catch (UnsatisfiedLinkError ignored) {
        }
    }

    /** Classics' own pause sheet (GameMenuHost) handles a running game, so the menus' settings page is only ever opened outside it */
    @Override public boolean gameRunning() { return false; }

    @Override public void requestQuit() { }

    /** what LauncherActivity.killGames does before a start: ends every engine process of the app */
    private static void killGames(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        List<ActivityManager.RunningAppProcessInfo> ps = am == null ? null : am.getRunningAppProcesses();
        if (ps == null) return;
        String p = c.getPackageName();
        boolean killed = false;
        for (ActivityManager.RunningAppProcessInfo i : ps)
            if (i.processName.equals(p + ":rsdk") || i.processName.equals(p + ":air") || i.processName.equals(p + ":cd")
                    || i.processName.equals(p + ":mania")) {
                android.os.Process.killProcess(i.pid);
                killed = true;
            }
        if (killed) {
            try {
                Thread.sleep(300);
            } catch (InterruptedException ignored) {
            }
        }
    }
}

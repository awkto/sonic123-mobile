// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games;

import android.app.ActivityManager;
import android.content.Intent;
import android.os.Bundle;

import dev.awkto.sonic123.Launchers;
import dev.awkto.sonic123.menu.GameMenuHost;
import dev.awkto.sonic123.menu.IntroStart;
import dev.awkto.timeflash.FrontActivity;
import dev.awkto.timeflash.Prefs;

/**
 * The Sonic CD menu inside Sonic Classics: TimeFlash's own menus (library module tfmenus), in their own task ("Sonic CD" in
 * Recents, from {@link ClassicsCdHost}), main process, not exported (a debug build exports it for adb). The subclass exists
 * for the manifest (an activity-alias cannot set a task affinity) and for the game's intro: a fresh start from the app drawer
 * plays the Sega logo and the title with its music (the engine's own "intro 2", see S123Cd.cpp) before the menu, and the
 * menu then opens past its own title (GameMenuHost.EXTRA_INTRO_DONE).
 */
public class CdMenuActivity extends FrontActivity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (b == null && introDue(getIntent())) playIntro();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        if (i.getBooleanExtra(GameMenuHost.EXTRA_INTRO_DONE, false)) screen = "main"; // the game's title was the title
    }

    /** a fresh start from the app drawer (IntroStart.shouldPlay), with the menu's data and pictures in place */
    private boolean introDue(Intent i) {
        boolean drawer = i != null && Intent.ACTION_MAIN.equals(i.getAction()) && i.hasCategory(Intent.CATEGORY_LAUNCHER);
        boolean ready = Prefs.hasData(this) && Launchers.icon(this, Launchers.byId("cd")) != null; // the data, and the art cut from it
        return IntroStart.shouldPlay(drawer, true, Prefs.introOnStart(this), ready, processAlive(":cd"));
    }

    private boolean processAlive(String suffix) {
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        if (am == null || am.getRunningAppProcesses() == null) return false;
        for (ActivityManager.RunningAppProcessInfo p : am.getRunningAppProcesses())
            if (p.processName.equals(getPackageName() + suffix)) return true;
        return false;
    }

    private void playIntro() {
        startActivity(ClassicsCdHost.introIntent(this));
        overridePendingTransition(0, 0);
    }
}

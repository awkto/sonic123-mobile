// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import dev.awkto.sonic123.Launchers;
import dev.awkto.sonic123.mania.ManiaActivity;
import dev.awkto.sonic123.mania.ManiaFiles;
import dev.awkto.sonic123.menu.GameDef;
import dev.awkto.sonic123.menu.GameMenuHost;
import dev.awkto.sonic123.menu.Scope;
import dev.awkto.sonic123.RsdkActivity;

/**
 * The Sonic Mania drawer entry and shortcut: there is no menu of ours for Mania, so this opens the game's own title and menus
 * (the engine started with menus=1, as Classics' Mania card does) and finishes. EXTRA_CLOSE keeps the Classics home out of it; the
 * pause sheet's "Quit to title" comes back here (EXTRA_RETURN), which ends that run and starts the game's title again in its task (#114).
 */
public class ManiaLaunchActivity extends Activity {
    private static final String SCOPE = "mania";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Launchers.imported(this, Launchers.byId("mania"))) {
            GameDef g = GameDef.byId("mania");
            killRunning();
            ManiaFiles.request(Scope.wrap(this, SCOPE), null); // the launcher's own folder: its saves are not the Classics card's
            startActivity(new Intent(this, ManiaActivity.class)
                    .putExtra(RsdkActivity.EXTRA_GAME, g.data)
                    .putExtra(GameMenuHost.EXTRA_GAME, g.id).putExtra(GameMenuHost.EXTRA_SLOT, -1)
                    .putExtra(GameMenuHost.EXTRA_ARGS, new String[] { "menus=1" })
                    .putExtra(GameMenuHost.EXTRA_CLOSE, true).putExtra(GameMenuHost.EXTRA_SCOPE, SCOPE)
                    .putExtra(GameMenuHost.EXTRA_RETURN, ManiaLaunchActivity.class.getName())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        }
        finish();
    }

    /** a game left running by Classics: its process is ended first (the engines keep static state) */
    private void killRunning() {
        android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
        if (am == null || am.getRunningAppProcesses() == null) return;
        boolean killed = false;
        for (android.app.ActivityManager.RunningAppProcessInfo p : am.getRunningAppProcesses()) {
            if (p.processName.equals(getPackageName() + ":mania")) {
                android.os.Process.killProcess(p.pid);
                killed = true;
            }
        }
        if (killed) {
            try { Thread.sleep(300); } catch (InterruptedException ignored) {}
        }
    }
}

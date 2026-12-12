// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

import java.io.File;

import dev.awkto.sonic123.Games;
import dev.awkto.sonic123.LauncherActivity;
import dev.awkto.sonic123.RsdkActivity;
import dev.awkto.sonic123.games.s2.MenuEnv;
import dev.awkto.sonic123.menu.GameMenuHost;

/**
 * What the shared Sonic 2 menu (games/s2) needs from Sonic Classics: Classics' own imported Sonic 2 Data.rsdk, the art cut lazily into
 * files/menuart/s2, and the RSDKv4 activity as the game. The slots are the Sonic 2 card's own (identity: menu slot = engine slot), so
 * the card and the menu always agree. Pause: Classics' native sheet (no skin), Quit returns here through the launch's EXTRA_RETURN.
 */
public final class ClassicsS2Env implements MenuEnv {
    @Override public File data(Context c) { return Games.dataFile(c, "s2"); }

    @Override public File artDir(Context c) { return new File(new File(c.getFilesDir(), "menuart"), "s2"); }

    @Override public ComponentName menu(Context c) { return new ComponentName(c, S2MenuActivity.class); }

    @Override public Intent gameIntent(Context c, int stage, int player) {
        Intent i = new Intent(c, RsdkActivity.class).putExtra(RsdkActivity.EXTRA_GAME, "s2")
                .putExtra(GameMenuHost.EXTRA_SCOPE, "s2"); // its own saves, not the Sonic 2 card's
        if (stage >= 0) i.putExtra(RsdkActivity.EXTRA_STAGE, stage).putExtra(RsdkActivity.EXTRA_PLAYER, player);
        return i;
    }

    @Override public String versionName(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    @Override public void openImport(android.app.Activity a) {
        a.startActivity(new Intent(a, LauncherActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
}

// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games;

import android.content.ComponentName;
import android.content.Context;

import java.io.File;

import dev.awkto.sonic123.DataImporter;
import dev.awkto.sonic123.games.s3.MenuEnv;

/**
 * What the shared Sonic 3 menu (games/s3) needs from Sonic Classics: Classics' own imported ROM, its art cut lazily into
 * files/menuart/s3. Its save slots are the launcher's own (S3MenuActivity wraps its context in menu.Scope "s3"), not the places of the
 * Classics Sonic 3 &amp; Knuckles card. No shortcuts of its own
 * (Classics pins them from Settings) and no soundtrack row (Classics has it in Extras).
 */
public final class ClassicsS3Env implements MenuEnv {
    /** the pause skin id registered in the :air process (S123App) and named by the launch intent */
    public static final String SKIN = "s3";

    private final Context app;

    public ClassicsS3Env(Context c) { app = c.getApplicationContext(); }

    @Override public File rom(Context c) { return DataImporter.romFile(c); }

    @Override public File artDir(Context c) { return new File(new File(c.getFilesDir(), "menuart"), "s3"); }

    @Override public String prefsName() { return "menu.s3"; }

    @Override public ComponentName menu(Context c) { return new ComponentName(c, S3MenuActivity.class); }

    @Override public String appLabel(Context c) { return "Sonic 3"; }

    @Override public String versionName(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    @Override public String skinId() { return SKIN; }

    @Override public boolean sharedSlots() { return true; }

    /** the launcher's slots are its own (files/launchers/s3, see Scope): menu slot = engine slot; only the host's slot count setting is not touched */
    @Override public int slot(int menuSlot) { return menuSlot; }
}

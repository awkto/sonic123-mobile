// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games;

import android.content.ComponentName;
import android.content.Context;

import java.io.File;

import dev.awkto.sonic123.DataImporter;
import dev.awkto.sonic123.games.s3k.MenuEnv;

/**
 * What the shared Sonic 3 &amp; Knuckles menu (games/s3k) needs from Sonic Classics: Classics' own imported ROM, its art cut lazily
 * into files/menuart/s3k (Sonic 3's and Sonic &amp; Knuckles' pictures together). Its save slots are the launcher's own
 * (S3kMenuActivity wraps its context in menu.Scope "s3k"): every slot plays one of the three games. The game's pause is the Sonic 3
 * page (S3 and S3&amp;K games) or the Sonic &amp; Knuckles page (S&amp;K games), both registered in :air by S123App.
 */
public final class ClassicsS3kEnv implements MenuEnv {
    private final Context app;

    public ClassicsS3kEnv(Context c) { app = c.getApplicationContext(); }

    @Override public File rom(Context c) { return DataImporter.romFile(c); }

    @Override public File artDir(Context c) { return new File(new File(c.getFilesDir(), "menuart"), "s3k"); }

    @Override public String prefsName() { return "menu.s3k"; }

    @Override public ComponentName menu(Context c) { return new ComponentName(c, S3kMenuActivity.class); }

    @Override public String appLabel(Context c) { return "Sonic 3 & Knuckles"; }

    @Override public String versionName(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    public static final String SKIN = "s3k";

    /** S3 slots pause on the S3 page, S&K slots on the S&K page, S3&K slots on the "s3k" chooser (S123App) */
    @Override public String skinFor(String mode) { return "sk".equals(mode) ? ClassicsSkEnv.SKIN : "s3k".equals(mode) ? SKIN : ClassicsS3Env.SKIN; }

    /** the Sonic 3 pause page reads files/menuart/s3 and the S&amp;K one files/menuart/sk: cut them if those launchers were never opened */
    @Override public void prepareSkins(Context c) {
        try {
            dev.awkto.sonic123.games.s3.ArtStore.extract(c);
            dev.awkto.sonic123.sk.SkPaths.ensureArt(c);
        } catch (RuntimeException e) {
            android.util.Log.w("s3k", "pause art", e);
        }
    }
}

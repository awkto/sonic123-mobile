// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games;

import android.content.ComponentName;
import android.content.Context;

import java.io.File;

import dev.awkto.sonic123.BuildConfig;
import dev.awkto.sonic123.DataImporter;
import dev.awkto.sonic123.sk.MenuEnv;

/**
 * What the shared Sonic &amp; Knuckles menu (games/sk) needs from Sonic Classics: Classics' own imported ROM, its art cut lazily into
 * files/menuart/sk. Its save slots are the launcher's own (SkMenuActivity wraps its context in menu.Scope "sk"), not the places of the
 * Classics Sonic 3 &amp; Knuckles card.
 */
public final class ClassicsSkEnv implements MenuEnv {
    /** the pause skin id registered in the :air process (S123App) and named by the launch intent */
    public static final String SKIN = "sk";

    @Override public File rom(Context c) { return DataImporter.romFile(c); }

    @Override public File artDir(Context c) { return new File(new File(c.getFilesDir(), "menuart"), "sk"); }

    @Override public String prefsName() { return "menu.sk"; }

    @Override public ComponentName launcher(Context c) { return new ComponentName(c, SkMenuActivity.class); }

    @Override public String appLabel() { return "Sonic & Knuckles"; }

    @Override public String sourceUrl() { return BuildConfig.SOURCE_URL; }

    @Override public String skinId() { return SKIN; }

    @Override public String actionContinue(Context c) { return c.getPackageName() + ".SK.CONTINUE"; }

    @Override public String actionNew(Context c) { return c.getPackageName() + ".SK.NEW"; }

    /** the launcher's slots are its own (files/launchers/sk, see Scope): menu slot = engine slot */
    @Override public SlotAdapter slotAdapter() { return IDENTITY; }
}

// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games;

import android.content.ComponentName;
import android.content.Context;

import java.io.File;

import dev.awkto.sonic123.BuildConfig;
import dev.awkto.sonic123.DataImporter;
import dev.awkto.sonic123.menu.S3kSlots;
import dev.awkto.sonic123.menu.Slots;
import dev.awkto.sonic123.sk.MenuEnv;

/**
 * What the shared Sonic &amp; Knuckles menu (games/sk) needs from Sonic Classics: Classics' own imported ROM, its art cut lazily into
 * files/menuart/sk, and a slot adapter onto the places of the Sonic 3 &amp; Knuckles card (S3kSlots).
 */
public final class ClassicsSkEnv implements MenuEnv {
    public static final String VARIANT = "sk";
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

    @Override public SlotAdapter slotAdapter() { return ADAPTER; }

    /** menu slot k = the k-th place that S&amp;K owns or that is free (S3kSlots.placesFor); the others of the card's places are not shown */
    private static final SlotAdapter ADAPTER = new SlotAdapter() {
        private int[] places(Context c) {
            Slots.migrate(c); // the slot map exists before places are handed out
            return S3kSlots.placesFor(Slots.airDir(c), Slots.metaDir(c), VARIANT);
        }

        @Override public int engineSlot(Context c, int menuSlot) {
            int[] p = places(c);
            return menuSlot >= 0 && menuSlot < p.length ? p[menuSlot] : -1;
        }

        @Override public int menuSlot(Context c, int place) {
            int[] p = places(c);
            for (int i = 0; i < p.length; i++) if (p[i] == place) return i;
            return -1;
        }

        @Override public void claim(Context c, int place) { S3kSlots.setOwner(Slots.metaDir(c), place, VARIANT); }
    };
}

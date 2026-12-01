// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The settings shared by all games (the menu's Settings tab and the pause sheet's Settings), in the app's "settings"
 * preferences (the same keys as dev.awkto.sonic123.Prefs, which RsdkActivity reads). A.I.R. keeps the orientation in its own
 * "sonic123" preferences (Sonic123Settings), so that one is written there too; its gameplay settings are applied to the
 * engine when a game starts (GameActivity, Sonic123Menu).
 */
public final class MenuPrefs {
    public static final class Row {
        public final String key, label;
        public final String[] values;
        public final int def;
        public final boolean inGame;

        Row(String key, String label, int def, boolean inGame, String... values) {
            this.key = key;
            this.label = label;
            this.values = values;
            this.def = def;
            this.inGame = inGame;
        }
    }

    public static final Row HOME = new Row("home", "Home screen", 0, false, "Card list", "Big carousel");
    public static final Row ORIENTATION = new Row("orientation", "Orientation", 0, true, "Rotate with device", "Portrait", "Landscape");
    public static final Row ZOOM = new Row("zoom", "Zoom", 0, true, "Normal", "Out 1", "Out 2");
    public static final Row SIZE = new Row("controlSize", "Button size", 1, true, "Small", "Normal", "Large");
    public static final Row OPACITY = new Row("controlOpacity", "Opacity", 1, true, "Faint", "Normal", "Solid");
    public static final Row FF = new Row("ffSpeed", "Fast-forward speed", 1, true, "2×", "3×", "4×");
    public static final Row SKIP = new Row("skipActEnd", "Skip end of act", 1, true, "Off", "On press", "Automatic");
    public static final Row CLASSIC = new Row("classic", "Original title and menus", 0, false, "Off", "On");

    public static final String[] GROUPS = { "Screen", "Controls", "Gameplay" };
    public static final Row[][] ROWS = { { HOME, ORIENTATION, ZOOM }, { SIZE, OPACITY }, { FF, SKIP, CLASSIC } };

    private MenuPrefs() {}

    @SuppressWarnings("deprecation")
    private static SharedPreferences sp(Context c) {
        // the menu writes, the game processes read: MODE_MULTI_PROCESS reloads on every get
        return c.getSharedPreferences("settings", Context.MODE_MULTI_PROCESS);
    }

    public static int get(Context c, Row r) {
        int v = sp(c).getInt(r.key, r.def);
        return v < 0 || v >= r.values.length ? r.def : v;
    }

    public static void set(Context c, Row r, int v) {
        sp(c).edit().putInt(r.key, v).commit();
        if (r == ORIENTATION) // A.I.R.'s own copy (org.eukaryot.sonic3air.Sonic123Settings)
            c.getSharedPreferences("sonic123", Context.MODE_PRIVATE).edit().putInt("orientation", v).commit();
    }

    public static int ffSpeed(Context c) { return 2 + get(c, FF); }
}

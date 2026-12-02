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
    /** #29: on hides the status and navigation bars (immersive), off keeps them visible (dev.awkto.sonic123.ui.FullScreen).
     *  Off by default (#34); stored only once the player changes it, so installs that never did get the new default. */
    public static final Row FULLSCREEN = new Row("fullscreen", "Full screen", 0, true, "Off", "On");
    public static final Row ZOOM = new Row("zoom", "Zoom (Sonic 1 / 2)", 0, true, "Normal", "Out 1", "Out 2");
    public static final Row SIZE = new Row("controlSize", "Button size", 1, true, "Small", "Normal", "Large");
    public static final Row OPACITY = new Row("controlOpacity", "Opacity (landscape)", 1, true, "Faint", "Normal", "Solid");
    public static final Row HAPTICS = new Row("haptics", "Vibration", 1, true, "Off", "On");
    public static final Row SECOND_JUMP = new Row("secondJump", "Second jump button", 0, true, "Off", "On");
    public static final Row FF = new Row("ffSpeed", "Fast-forward speed", 1, true, "2×", "3×", "4×");
    public static final Row SKIP = new Row("skipActEnd", "Skip end of act", 1, true, "Off", "On press", "Automatic");
    public static final Row SIDEKICK = new Row("sidekickMode", "Sidekick when you switch", 0, true, "AI controlled", "Stands still");
    public static final Row CLASSIC = new Row("classic", "Original title and menus", 0, false, "Off", "On");

    public static final String[] GROUPS = { "Screen", "Controls", "Gameplay" };
    public static final Row[][] ROWS = { { HOME, ORIENTATION, FULLSCREEN, ZOOM }, { SIZE, OPACITY, HAPTICS, SECOND_JUMP }, { FF, SKIP, SIDEKICK, CLASSIC } };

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
        // A.I.R.'s activity keeps the orientation and the controls in its own "sonic123" preferences (Sonic123Settings,
        // Sonic123Controls, the same keys)
        for (String k : AIR_KEYS)
            if (k.equals(r.key)) airPrefs(c).edit().putInt(k, v).commit();
    }

    private static final String[] AIR_KEYS = { "orientation", "controlSize", "controlOpacity", "haptics", "secondJump" };

    @SuppressWarnings("deprecation")
    private static SharedPreferences airPrefs(Context c) {
        return c.getSharedPreferences("sonic123", Context.MODE_MULTI_PROCESS);
    }

    /** before an A.I.R. game: the shared settings into A.I.R.'s preferences */
    public static void toAir(Context c) {
        SharedPreferences.Editor e = airPrefs(c).edit();
        for (String k : AIR_KEYS)
            if (sp(c).contains(k)) e.putInt(k, sp(c).getInt(k, 0));
        e.commit();
    }

    /** after A.I.R.'s in-game settings: back into the shared settings (zoom / speed / skip: the engine's values) */
    public static void fromAir(Context c, int ffSpeed, int zoom, int skip, int sidekick) {
        SharedPreferences.Editor e = sp(c).edit();
        for (String k : AIR_KEYS)
            if (airPrefs(c).contains(k)) e.putInt(k, airPrefs(c).getInt(k, 0));
        if (ffSpeed >= 2 && ffSpeed <= 4) e.putInt(FF.key, ffSpeed - 2);
        if (zoom >= 0 && zoom <= 2) e.putInt(ZOOM.key, zoom);
        if (skip >= 0 && skip <= 2) e.putInt(SKIP.key, skip);
        if (sidekick >= 0 && sidekick <= 1) e.putInt(SIDEKICK.key, sidekick);
        e.commit();
    }

    public static int ffSpeed(Context c) { return 2 + get(c, FF); }
}

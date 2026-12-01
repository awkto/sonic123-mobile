// SPDX-License-Identifier: MIT
package dev.awkto.sonic123;

import android.content.Context;
import android.content.SharedPreferences;

/** App settings (#5, #24): screen orientation, the controls' size, opacity and vibration, gameplay options. Shared by both games. */
public final class Prefs {
    private Prefs() {}

    public static final String[] ORIENTATION_KEYS = { "auto", "portrait", "landscape" };
    public static final String[] ORIENTATION_TITLES = { "Follow device rotation", "Portrait", "Landscape" };
    public static final String[] ORIENTATION_SHORT_TITLES = { "Rotate", "Portrait", "Landscape" };
    public static final String[] SIZE_TITLES = { "Small", "Normal", "Large" };
    public static final float[] SIZES = { 0.8f, 1f, 1.2f };
    public static final String[] OPACITY_TITLES = { "Faint", "Normal", "Solid" };
    public static final float[] OPACITIES = { 0.35f, 0.6f, 0.9f };
    // #6 #7 #8 gameplay options (engine: S123Features.cpp)
    public static final String[] FF_SPEED_TITLES = { "2x", "3x", "4x" };
    public static final int[] FF_SPEEDS = { 2, 3, 4 };
    public static final String[] ZOOM_TITLES = { "Default", "1.25x", "1.5x" };
    public static final String[] SKIP_TITLES = { "Off", "On press (Start / jump)", "Automatic" };
    // #12 sidekick switch (Sonic & Tails): what Sonic does while you control Tails (engine: S123_SetSidekickMode)
    public static final String[] SIDEKICK_TITLES = { "Follows you (AI)", "Stands still" };
    public static final String[] SKIP_SHORT_TITLES = { "Off", "On press", "Automatic" };

    private static SharedPreferences sp(Context c) {
        // MODE_MULTI_PROCESS is deprecated but the launcher writes and the :rsdk process reads; each read here reopens
        return c.getSharedPreferences("settings", Context.MODE_MULTI_PROCESS);
    }

    public static int orientation(Context c) { return clamp(sp(c).getInt("orientation", 0), ORIENTATION_KEYS.length); }
    public static int controlSize(Context c) { return clamp(sp(c).getInt("controlSize", 1), SIZES.length); }
    public static int controlOpacity(Context c) { return clamp(sp(c).getInt("controlOpacity", 1), OPACITIES.length); }

    public static int ffSpeed(Context c) { return clamp(sp(c).getInt("ffSpeed", 1), FF_SPEEDS.length); } // index, default 3x
    public static int zoom(Context c) { return clamp(sp(c).getInt("zoom", 0), ZOOM_TITLES.length); }
    public static boolean haptics(Context c) { return sp(c).getInt("haptics", 1) != 0; }
    public static boolean secondJump(Context c) { return sp(c).getInt("secondJump", 0) != 0; }

    public static int skipActEnd(Context c) { return clamp(sp(c).getInt("skipActEnd", 1), SKIP_TITLES.length); }
    /** key "sidekickMode": 0 follows (AI), 1 stands still */
    public static int sidekickMode(Context c) { return clamp(sp(c).getInt("sidekickMode", 0), SIDEKICK_TITLES.length); }

    public static void set(Context c, String key, int value) { sp(c).edit().putInt(key, value).commit(); }

    private static int clamp(int v, int n) { return v < 0 || v >= n ? 0 : v; }
}

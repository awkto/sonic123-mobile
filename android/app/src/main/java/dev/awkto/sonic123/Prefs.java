// SPDX-License-Identifier: MIT
package dev.awkto.sonic123;

import android.content.Context;
import android.content.SharedPreferences;

/** App settings (#5): screen orientation and the portrait controls' size and opacity. Shared by both games. */
public final class Prefs {
    private Prefs() {}

    public static final String[] ORIENTATION_KEYS = { "auto", "portrait", "landscape" };
    public static final String[] ORIENTATION_TITLES = { "Follow device rotation", "Portrait", "Landscape" };
    public static final String[] SIZE_TITLES = { "Small", "Normal", "Large" };
    public static final float[] SIZES = { 0.8f, 1f, 1.2f };
    public static final String[] OPACITY_TITLES = { "Faint", "Normal", "Solid" };
    public static final float[] OPACITIES = { 0.35f, 0.6f, 0.9f };

    private static SharedPreferences sp(Context c) {
        // MODE_MULTI_PROCESS is deprecated but the launcher writes and the :rsdk process reads; each read here reopens
        return c.getSharedPreferences("settings", Context.MODE_MULTI_PROCESS);
    }

    public static int orientation(Context c) { return clamp(sp(c).getInt("orientation", 0), ORIENTATION_KEYS.length); }
    public static int controlSize(Context c) { return clamp(sp(c).getInt("controlSize", 1), SIZES.length); }
    public static int controlOpacity(Context c) { return clamp(sp(c).getInt("controlOpacity", 1), OPACITIES.length); }

    public static void set(Context c, String key, int value) { sp(c).edit().putInt(key, value).commit(); }

    private static int clamp(int v, int n) { return v < 0 || v >= n ? 0 : v; }
}

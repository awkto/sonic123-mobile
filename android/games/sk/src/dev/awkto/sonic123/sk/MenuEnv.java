// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.sk;

import android.content.ComponentName;
import android.content.Context;

import org.json.JSONObject;

import java.io.File;

/**
 * What differs between the apps that host the Sonic &amp; Knuckles menu (the standalone app now, Sonic Classics later): where the ROM and
 * the art cut from it live, the prefs, the component that "quit" returns to, the label, and the app-only features (shortcuts, the
 * soundtrack download). The host app installs one with {@link SkPaths#install} in Application.onCreate, in every process.
 * The shared code has no R references and no package or action strings of its own.
 */
public interface MenuEnv {
    /** Maps a menu slot to the engine's slot (the save file layout). The identity for the standalone app. */
    interface SlotAdapter {
        int engineSlot(int menuSlot);
    }

    SlotAdapter IDENTITY = s -> s;

    /** the Sonic &amp; Knuckles ROM file (A.I.R. looks for it in the app's external files dir) */
    File rom(Context c);

    /** the folder the menu's pictures are cut into (served to the page as /menu/assets/) */
    File artDir(Context c);

    /** name of the menu's own SharedPreferences file */
    String prefsName();

    /** the activity "quit" and the pause page's exit return to (the menu) */
    ComponentName launcher(Context c);

    SlotAdapter slotAdapter();

    /** the app's name as the menu shows it (licence text) */
    String appLabel();

    /** where the complete source can be had (licence dialog) */
    String sourceUrl();

    /** the intent actions of the shortcuts, derived from the package name */
    default String actionContinue(Context c) { return c.getPackageName() + ".CONTINUE"; }

    default String actionNew(Context c) { return c.getPackageName() + ".NEW"; }

    // ---- optional app features; the defaults mean "not offered"
    default boolean canShortcut(Context c) { return false; }

    default boolean pinShortcut(Context c) { return false; }

    /** refresh the dynamic shortcuts (Continue only when a save exists) */
    default void publishShortcuts(Context c, boolean hasSave) {}

    /** {have, state: "downloading"|"none", pct} of the soundtrack download card */
    default JSONObject soundtrackState(Context c) throws Exception {
        return new JSONObject().put("have", false).put("state", "none").put("pct", 0);
    }

    default void soundtrack(Context c, boolean start) {}
}

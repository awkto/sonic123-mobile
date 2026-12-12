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
    /**
     * Maps the menu's eight slots onto the places of the engine's slot file; -1 = the slot has no place (it shows empty and cannot be
     * started). The identity for the standalone app; Sonic Classics shares the places with its Sonic 3 &amp; Knuckles card.
     */
    interface SlotAdapter {
        int engineSlot(Context c, int menuSlot);

        /** the menu slot that shows a place, -1 = none */
        int menuSlot(Context c, int place);

        /** a new game starts in this place: take it over (Classics: the slot map owner) */
        default void claim(Context c, int place) {}
    }

    SlotAdapter IDENTITY = new SlotAdapter() {
        @Override public int engineSlot(Context c, int s) { return s; }
        @Override public int menuSlot(Context c, int p) { return p; }
    };

    /** the Sonic &amp; Knuckles ROM file (A.I.R. looks for it in the app's external files dir) */
    File rom(Context c);

    /** the folder the menu's pictures are cut into (served to the page as /menu/assets/) */
    File artDir(Context c);

    /** name of the menu's own SharedPreferences file */
    String prefsName();

    /** the activity "quit" and the pause page's exit return to (the menu) */
    ComponentName launcher(Context c);

    SlotAdapter slotAdapter();

    /** the id of the pause skin registered in the game process (GameMenuHost.registerSkin), or null when the host sets the statics */
    default String skinId() { return null; }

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

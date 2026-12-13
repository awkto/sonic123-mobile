// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games.s3k;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;

import org.json.JSONObject;

import java.io.File;

/**
 * What differs per app that hosts the Sonic 3 &amp; Knuckles menu (games/s3k; copied from games/s3) (the standalone Sonic 3 app, later Sonic Classics): where the ROM and the extracted art
 * are, the name of the menu's own preferences, the activity the game returns to, how a menu slot maps to a save slot, the app's name, and the
 * few features an app may or may not offer (home-screen shortcuts, the soundtrack download). The shared code has no resources and no package
 * names of its own: it asks this. The app installs one in Application.onCreate (every process) with {@link #install}.
 */
public interface MenuEnv {
    /** the player's Sonic 3 &amp; Knuckles ROM (it need not exist yet) */
    File rom(Context c);

    /** where the menu's pictures are cached as PNG files (served to the page as assets/&lt;name&gt;.png) */
    File artDir(Context c);

    /** the name of the menu's own SharedPreferences file */
    String prefsName();

    /** the activity that shows the menu: where a game returns to and what a notification opens */
    ComponentName menu(Context c);

    /** the app's name for the user */
    String appLabel(Context c);

    /** the app's version, shown on the page */
    String versionName(Context c);




    /** the pause skin registered in the game process (GameMenuHost.registerSkin) for a game of a mode (s3, sk, s3k): the Sonic 3 or the S&amp;K pause page; null: none */
    default String skinFor(String mode) { return null; }

    /** the pictures the pause pages of skinFor need (each page reads its own menu's art); worker thread, called when the menu opens */
    default void prepareSkins(Context c) {}

    /** an action or extra key of this app: the package name, a dot and the name */
    default String action(Context c, String name) { return c.getPackageName() + "." + name; }

    // ---- optional features of the host app: nothing by default

    /** can a launcher shortcut be pinned (there is art for its icon) */
    default boolean shortcutSupported(Context c) { return false; }

    /** asks the launcher to pin the app's shortcut; false when it cannot */
    default boolean pinShortcut(Activity a) { return false; }

    /** has the player been asked about the shortcut already */
    default boolean shortcutAsked(Context c) { return false; }

    /** refreshes the long-press shortcuts (Continue only when there is a save) */
    default void updateShortcuts(Activity a, boolean hasSave) {}

    /** the soundtrack download as {state, pct} (state 0: none) */
    default JSONObject soundtrack(Context c) throws Exception { return new JSONObject().put("state", 0).put("pct", 0); }

    /** starts (or, with delete, removes) the soundtrack download */
    default void soundtrackAction(Context c, boolean delete) {}

    // ---- the "& Knuckles" add-on (the standalone Sonic 3 app only): nothing by default

    /** does this app have the add-on (a switch in Options between this menu and the Sonic 3 &amp; Knuckles one) */
    default boolean addonSupported(Context c) { return false; }

    /** is the add-on on */
    default boolean addonOn(Context c) { return false; }

    /**
     * Turns the add-on on or off (the page asked). Turning on may take a while (the S&amp;K pictures are cut from the ROM): the page hears
     * about it through {@code event} as JSON, {"busy":"..."}, {"error":"..."} (it stays off) or {"done":true} (this activity is left).
     */
    default void addonSet(Activity a, boolean on, java.util.function.Consumer<String> event) {}

    /** the activity that shows the menu instead of this one (the add-on was switched while a game ran, a shortcut or the game's return named the other one), null: stay */
    default android.content.Intent redirect(Activity a) { return null; }

    // ---- the installed one

    final class Holder {
        static MenuEnv env;

        private Holder() {}
    }

    static void install(MenuEnv e) { Holder.env = e; }

    static MenuEnv get() {
        if (Holder.env == null) throw new IllegalStateException("MenuEnv not installed");
        return Holder.env;
    }
}

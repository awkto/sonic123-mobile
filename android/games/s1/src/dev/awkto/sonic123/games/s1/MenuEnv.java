// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games.s1;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

import java.io.File;

/**
 * What differs per app that hosts the Sonic 1 menu (Sonic Classics now, a standalone app later): where Data.rsdk and the extracted art
 * are, the activity the game returns to, how a game starts (the RSDKv4 activity), and the app's name. The shared code has no resources
 * and no package names of its own: it asks this. The app installs one in Application.onCreate with {@link #install}.
 */
public interface MenuEnv {
    /** the player's Sonic 1 (2013) Data.rsdk (it need not exist yet) */
    File data(Context c);

    /** where the menu's pictures are cached as PNG files (served to the page as assets/&lt;name&gt;.png) */
    File artDir(Context c);

    /** the activity that shows the menu: where a game returns to (GameMenuHost.EXTRA_RETURN) */
    ComponentName menu(Context c);

    /**
     * an intent that starts the RSDKv4 game activity for Sonic 1 (the shared code adds the game, slot and engine arguments); stage >= 0 is a
     * quick start: the game's stage list index and the engine player id (0 Sonic, 1 Tails, 2 Knuckles)
     */
    Intent gameIntent(Context c, int stage, int player);

    /** the app's version, shown on the page */
    String versionName(Context c);

    /** the id of the pause skin registered in the game process for this app's launches (GameMenuHost.registerSkin), null: the native sheet */
    default String skinId() { return null; }

    /** where a player without Sonic 1 data goes to import it (Classics' own screen); no-op when the app has none */
    default void openImport(Activity a) {}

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

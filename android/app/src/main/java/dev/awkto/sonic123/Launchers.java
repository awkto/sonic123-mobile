// SPDX-License-Identifier: MIT
package dev.awkto.sonic123;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

import dev.awkto.sonic123.menu.LauncherPolicy;
import dev.awkto.sonic123.menu.MenuPrefs;

/**
 * The games that have their own app-drawer entry (an exported, disabled-by-default activity-alias in the manifest).
 * sync() turns each alias on when the game's data is imported and the player has not hidden it, and off otherwise.
 * Adding a game: one alias in the manifest, one entry in ALL.
 */
public final class Launchers {
    private Launchers() {}

    public static final class Game {
        public final String id, title, alias, dataName;
        /** the alias class, relative to the app's package */
        Game(String id, String title, String alias, String dataName) {
            this.id = id; this.title = title; this.alias = alias; this.dataName = dataName;
        }

        public String hiddenKey() { return "launcherHidden." + id; }
    }

    public static final Game[] ALL = {
        new Game("sk", "Sonic & Knuckles", ".g.SkLauncher", "the Sonic 3 & Knuckles ROM"),
    };

    public static boolean imported(Context c, Game g) {
        if (g.id.equals("sk")) return DataImporter.romFile(c).isFile();
        return false;
    }

    public static boolean hidden(Context c, Game g) { return MenuPrefs.getInt(c, g.hiddenKey(), 0) == 1; }

    public static void setHidden(Context c, Game g, boolean hide) {
        MenuPrefs.putInt(c, g.hiddenKey(), hide ? 1 : 0);
        sync(c);
    }

    /** enable or disable every alias to match its game; only touches the package manager when a state changes */
    public static void sync(Context c) {
        PackageManager pm = c.getPackageManager();
        for (Game g : ALL) {
            ComponentName cn = new ComponentName(c, Launchers.class.getPackage().getName() + g.alias);
            boolean want = LauncherPolicy.enabled(imported(c, g), hidden(c, g));
            int cur = pm.getComponentEnabledSetting(cn);
            // DEFAULT means the manifest's value, which is disabled for these aliases
            boolean on = cur == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
            if (on == want) continue;
            pm.setComponentEnabledSetting(cn, want ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    : PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
        }
    }
}

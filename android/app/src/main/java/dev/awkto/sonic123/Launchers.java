// SPDX-License-Identifier: MIT
package dev.awkto.sonic123;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dev.awkto.sonic123.menu.Art;
import dev.awkto.sonic123.menu.LauncherIcon;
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
        public final String id, title, alias, dataName, menu, logo;
        /** alias and menu are classes relative to the app's package; logo is the Art name of the logo the shortcut icon is built on */
        Game(String id, String title, String alias, String dataName, String menu, String logo) {
            this.id = id; this.title = title; this.alias = alias; this.dataName = dataName; this.menu = menu; this.logo = logo;
        }

        /** the drawer and shortcut label: short enough for a drawer cell (the manifest aliases carry the same names) */
        public String shortLabel() {
            switch (id) {
                case "sk": return "Sonic & K";
                case "s3k": return "Sonic 3&K";
                default: return title;
            }
        }

        public String shortcutId() { return "game-" + id; }

        public String hiddenKey() { return "launcherHidden." + id; }
    }

    public static final Game[] ALL = {
        new Game("sk", "Sonic & Knuckles", ".g.SkLauncher", "the Sonic 3 & Knuckles ROM", ".games.SkMenuActivity", "air/logo-sk"),
        new Game("s3", "Sonic 3", ".g.S3Launcher", "the Sonic 3 & Knuckles ROM", ".games.S3MenuActivity", "air/logo-s3"),
        new Game("s3k", "Sonic 3 & Knuckles", ".g.S3kLauncher", "the Sonic 3 & Knuckles ROM", ".games.S3kMenuActivity", "air/logo-s3k"),
        new Game("s1", "Sonic 1", ".g.S1Launcher", "the Sonic 1 Data.rsdk", ".games.S1MenuActivity", "s1/logo"),
        new Game("s2", "Sonic 2", ".g.S2Launcher", "the Sonic 2 Data.rsdk", ".games.S2MenuActivity", "s2/logo"),
        new Game("mania", "Sonic Mania", ".g.ManiaLauncher", "the Sonic Mania Data.rsdk", ".games.ManiaLaunchActivity", "mania/logo"),
        // Sonic CD: TimeFlash's menus (tfmenus); the logo is the one Classics' CdArt cuts for its own card (cd/logo)
        new Game("cd", "Sonic CD", ".g.CdLauncher", "Sonic CD's Data.rsdk", ".games.CdMenuActivity", "cd/logo"),
    };

    public static Game byId(String id) {
        for (Game g : ALL) if (g.id.equals(id)) return g;
        return null;
    }

    public static boolean imported(Context c, Game g) {
        if (g.id.equals("sk") || g.id.equals("s3") || g.id.equals("s3k")) return DataImporter.romFile(c).isFile();
        if (g.id.equals("s1") || g.id.equals("s2")) return Games.hasData(c, g.id);
        if (g.id.equals("mania")) return dev.awkto.sonic123.mania.ManiaFiles.hasData(c);
        if (g.id.equals("cd")) return dev.awkto.sonic123.cd.CdFiles.hasData(c);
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
        syncShortcuts(c);
    }

    // ---------------------------------------------------------------- home-screen shortcuts (#94)
    // A pinned shortcut starts the game's menu activity itself (not the alias), so hiding the drawer entry keeps the shortcuts.

    private static Bitmap logo(Context c, Game g) {
        return new Art(c).get(g.logo);
    }

    /** the icon of the game's shortcut and task: its logo on its sky and hill; null while the art is not extracted */
    public static Bitmap icon(Context c, Game g) {
        Bitmap l = logo(c, g);
        LauncherIcon.Style st = LauncherIcon.Style.byId(g.id);
        return l == null || st == null ? null : LauncherIcon.compose(l, st);
    }

    /** the launcher can pin shortcuts and the game's logo has been cut from its data */
    public static boolean canPin(Context c, Game g) {
        ShortcutManager sm = c.getSystemService(ShortcutManager.class);
        return sm != null && sm.isRequestPinShortcutSupported() && logo(c, g) != null && imported(c, g);
    }

    private static ShortcutInfo info(Context c, Game g, Bitmap icon) {
        return new ShortcutInfo.Builder(c, g.shortcutId()).setShortLabel(g.shortLabel()).setLongLabel(g.title)
                .setIcon(Icon.createWithAdaptiveBitmap(icon))
                .setIntent(new Intent(Intent.ACTION_MAIN).setClassName(c, Launchers.class.getPackage().getName() + g.menu)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)).build();
    }

    /** asks the launcher to pin the shortcut (the system shows its dialog); false when it cannot be made */
    public static boolean pin(Context c, Game g) {
        ShortcutManager sm = c.getSystemService(ShortcutManager.class);
        Bitmap ic = icon(c, g);
        if (sm == null || ic == null || !sm.isRequestPinShortcutSupported()) return false;
        return sm.requestPinShortcut(info(c, g, ic), null);
    }

    /** redraws the pinned shortcuts after the art is extracted again; turns them off when the game's data is gone */
    public static void syncShortcuts(Context c) {
        ShortcutManager sm = c.getSystemService(ShortcutManager.class);
        if (sm == null) return;
        try {
            List<String> pinned = new ArrayList<>();
            for (ShortcutInfo si : sm.getPinnedShortcuts()) pinned.add(si.getId());
            for (Game g : ALL) {
                if (!pinned.contains(g.shortcutId())) continue;
                if (!imported(c, g)) {
                    sm.disableShortcuts(Collections.singletonList(g.shortcutId()), "Import the game data again to use this shortcut.");
                    continue;
                }
                Bitmap ic = icon(c, g);
                if (ic != null) sm.updateShortcuts(Collections.singletonList(info(c, g, ic)));
            }
        } catch (RuntimeException ignored) {
        }
    }
}

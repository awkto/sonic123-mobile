// SPDX-License-Identifier: MIT
package dev.awkto.sonic3;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

import org.json.JSONObject;

import java.io.File;
import java.util.function.Consumer;

import dev.awkto.sonic123.games.s3k.MenuEnv;

/**
 * What the shared Sonic 3 &amp; Knuckles menu (games/s3k) needs from this app while the add-on is on: the same ROM, saves, prefs, shortcuts
 * and soundtrack as the Sonic 3 menu ({@link Env}), its own picture folder (Sonic 3's and Sonic &amp; Knuckles' pictures together) and its
 * own preferences for the games it offers (menu.s3k). The saves are the app's one folder: the Sonic 3 slots show as Sonic 3 games.
 */
final class AddonEnv implements MenuEnv {
    private final Env base = new Env();

    @Override public File rom(Context c) { return base.rom(c); }

    @Override public File artDir(Context c) { return new File(c.getFilesDir(), "art-s3k"); }

    @Override public String prefsName() { return "s3k"; }

    @Override public ComponentName menu(Context c) { return Addon.menu(c); }

    @Override public String appLabel(Context c) { return base.appLabel(c); }

    @Override public String versionName(Context c) { return base.versionName(c); }

    /** the S3 game's pause page, the S&amp;K page, or the chooser for S3&amp;K games (registered in :air by {@link App}) */
    @Override public String skinFor(String mode) { return "sk".equals(mode) ? App.SKIN_SK : "s3k".equals(mode) ? App.SKIN_S3K : App.SKIN_S3; }

    /** the pause pages read their own menus' pictures: the Sonic 3 ones (the Sonic 3 menu's) and the Sonic &amp; Knuckles ones */
    @Override public void prepareSkins(Context c) {
        try {
            dev.awkto.sonic123.games.s3.ArtStore.extract(c);
            dev.awkto.sonic123.sk.SkPaths.ensureArt(c);
        } catch (RuntimeException e) {
            android.util.Log.w("sonic3", "pause art", e);
        }
    }

    @Override public boolean shortcutSupported(Context c) { return base.shortcutSupported(c); }

    @Override public boolean pinShortcut(Activity a) { return base.pinShortcut(a); }

    @Override public boolean shortcutAsked(Context c) { return base.shortcutAsked(c); }

    @Override public void updateShortcuts(Activity a, boolean hasSave) { base.updateShortcuts(a, hasSave); }

    @Override public JSONObject soundtrack(Context c) throws Exception { return base.soundtrack(c); }

    @Override public void soundtrackAction(Context c, boolean delete) { base.soundtrackAction(c, delete); }

    @Override public String action(Context c, String name) { return base.action(c, name); }

    @Override public boolean addonSupported(Context c) { return true; }

    @Override public boolean addonOn(Context c) { return Addon.on(c); }

    @Override public void addonSet(Activity a, boolean on, Consumer<String> event) { Addon.set(a, on, event); }

    @Override public Intent redirect(Activity a) { return Addon.redirect(a); }
}

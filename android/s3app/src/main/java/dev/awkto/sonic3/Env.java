// SPDX-License-Identifier: MIT
package dev.awkto.sonic3;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

import org.json.JSONObject;

import java.io.File;
import java.util.function.Consumer;

import dev.awkto.sonic123.games.s3.MenuEnv;

/** The standalone Sonic 3 app's answers for the shared menu: its own folders, activity and prefs, no slot mapping, shortcuts and the soundtrack. */
final class Env implements MenuEnv {
    @Override
    public File rom(Context c) {
        File ext = c.getExternalFilesDir(null);
        return new File(ext != null ? ext : c.getFilesDir(), "Sonic_Knuckles_wSonic3.bin");
    }

    @Override
    public File artDir(Context c) { return new File(c.getFilesDir(), "art-s3"); }

    @Override
    public String prefsName() { return "s3"; }

    @Override
    public ComponentName menu(Context c) { return Addon.menu(c); }

    @Override
    public String appLabel(Context c) { return "Sonic 3"; }

    @Override
    public String versionName(Context c) { return BuildConfig.VERSION_NAME; }

    @Override
    public int slot(int menuSlot) { return menuSlot; }

    @Override
    public boolean shortcutSupported(Context c) { return Shortcuts.supported(c); }

    @Override
    public boolean pinShortcut(Activity a) { return Shortcuts.pin(a); }

    @Override
    public boolean shortcutAsked(Context c) { return c.getSharedPreferences(prefsName(), Context.MODE_PRIVATE).getBoolean("shortcutAsked", false); }

    @Override
    public void updateShortcuts(Activity a, boolean hasSave) { Shortcuts.update(a, hasSave); }

    @Override
    public JSONObject soundtrack(Context c) throws Exception {
        Soundtrack.Status st = Soundtrack.status(c);
        return new JSONObject().put("state", st.state).put("pct", st.percent());
    }

    @Override
    public void soundtrackAction(Context c, boolean delete) {
        if (delete) Soundtrack.delete(c);
        else Soundtrack.start(c);
    }

    @Override
    public boolean addonSupported(Context c) { return true; }

    @Override
    public boolean addonOn(Context c) { return Addon.on(c); }

    @Override
    public void addonSet(Activity a, boolean on, Consumer<String> event) { Addon.set(a, on, event); }

    @Override
    public Intent redirect(Activity a) { return Addon.redirect(a); }
}

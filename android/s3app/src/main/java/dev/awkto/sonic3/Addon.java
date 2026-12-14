// SPDX-License-Identifier: MIT
package dev.awkto.sonic3;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import java.util.function.Consumer;

import dev.awkto.sonic123.menu.IntroStart;
import dev.awkto.sonic123.menu.MenuPrefs;
import dev.awkto.sonic123.menu.S3Addon;
import dev.awkto.sonic123.sk.SkPaths;

/**
 * The "&amp; Knuckles" add-on of the Sonic 3 app (Options > ADD-ON, off by default). Off: the app is the plain Sonic 3 menu
 * ({@link MenuActivity}). On: the Sonic 3 &amp; Knuckles menu ({@link AddonActivity}, games/s3k): a title carousel over Sonic 3, Sonic &amp;
 * Knuckles and Sonic 3 &amp; Knuckles, a game per save slot. It needs nothing the app does not already have: the Sonic 3 &amp; Knuckles
 * ROM that Sonic 3 itself runs on holds all three games, so turning it on only cuts the extra menu pictures from that ROM. When that
 * cannot be done the switch stays off and the page says why. The rules are in {@link S3Addon} (host tested).
 */
final class Addon {
    private static final String KEY = "addon";

    private Addon() {}

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("s3", Context.MODE_PRIVATE); }

    static boolean on(Context c) { return prefs(c).getBoolean(KEY, false); }

    /** the menu activity that is current: where a game returns to and what the launcher opens */
    static ComponentName menu(Context c) {
        return new ComponentName(c, on(c) ? AddonActivity.class : MenuActivity.class);
    }

    /** the other menu's intent when this activity is not the current one (the switch moved while a game ran, an old shortcut), else null */
    static Intent redirect(Activity a) {
        ComponentName want = menu(a);
        if (want.getClassName().equals(a.getClass().getName())) return null;
        Intent i = new Intent(a.getIntent()).setComponent(want);
        // the two menus name their shortcut extra differently
        String s = a.getIntent().getStringExtra(MenuActivity.EXTRA_SHORTCUT), k = a.getIntent().getStringExtra(AddonActivity.EXTRA_SHORTCUT);
        i.removeExtra(MenuActivity.EXTRA_SHORTCUT);
        i.removeExtra(AddonActivity.EXTRA_SHORTCUT);
        String v = s != null ? s : k;
        if (v != null) i.putExtra(want.getClassName().equals(AddonActivity.class.getName()) ? AddonActivity.EXTRA_SHORTCUT : MenuActivity.EXTRA_SHORTCUT, v);
        return i;
    }

    /** what the add-on is missing on this phone, NONE when it can be on (the ROM is there and the extra pictures are made); may take a while */
    static S3Addon.Need prepare(Context c) {
        boolean rom = new AddonEnv().rom(c).isFile();
        boolean art = false, pause = false;
        if (rom) {
            try {
                art = dev.awkto.sonic123.games.s3k.ArtStore.extract(c);
                dev.awkto.sonic123.games.s3.ArtStore.extract(c); // the Sonic 3 pause page's pictures (the menu's own cache already)
                pause = art && SkPaths.ensureArt(c) == null; // the Sonic & Knuckles pause page's pictures
            } catch (RuntimeException e) {
                android.util.Log.w("sonic3", "add-on pictures", e);
            }
        }
        return S3Addon.check(rom, art, pause);
    }

    /** the page's switch; progress and errors go to the page as events (see the pages' __ev) */
    static void set(Activity a, boolean want, Consumer<String> event) {
        final Context app = a.getApplicationContext();
        if (want == on(app)) return;
        if (!want) { // nothing is deleted: the games' saves stay and the Sonic 3 menu shows them locked
            prefs(app).edit().putBoolean(KEY, false).commit();
            handOver(a);
            return;
        }
        event.accept("{\"busy\":\"Making the Sonic and Knuckles pictures\"}");
        new Thread(() -> {
            S3Addon.Need n = prepare(app);
            a.runOnUiThread(() -> {
                if (n != S3Addon.Need.NONE) {
                    event.accept("{\"error\":" + org.json.JSONObject.quote(S3Addon.message(n)) + "}");
                    return;
                }
                // the intro option is one switch to the player: the Sonic 3 value carries over the first time
                String k = IntroStart.prefKey("s3k");
                if (!MenuPrefs.has(app, k) && MenuPrefs.has(app, IntroStart.prefKey("s3"))) MenuPrefs.putInt(app, k, MenuPrefs.getInt(app, IntroStart.prefKey("s3"), 1));
                prefs(app).edit().putBoolean(KEY, true).commit();
                handOver(a);
            });
        }).start();
    }

    /** open the current menu on the Options page and leave this one */
    private static void handOver(Activity a) {
        Intent i = new Intent(Intent.ACTION_MAIN).setComponent(menu(a)).putExtra("go", "options");
        a.startActivity(i);
        a.finish();
        a.overridePendingTransition(0, 0);
    }
}

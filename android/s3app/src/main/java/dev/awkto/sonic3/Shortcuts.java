// SPDX-License-Identifier: MIT
package dev.awkto.sonic3;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Icon;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import dev.awkto.sonic123.games.s3.ArtStore;
import dev.awkto.sonic123.menu.Slots;

/**
 * The home-screen shortcut and the long-press shortcuts. The pinned icon is made at runtime from the Sonic 3 logo that was cut out of the
 * player's own ROM (the banner of the title screen, art-s3/t-banner.png) on the app's own sea-and-sky background; nothing of the game is
 * bundled, and without the ROM art there is no shortcut. The long-press ones (Continue, New game) use the app's own launcher icon.
 */
final class Shortcuts {
    private Shortcuts() {}

    static boolean supported(Context c) {
        ShortcutManager sm = c.getSystemService(ShortcutManager.class);
        return sm != null && sm.isRequestPinShortcutSupported() && new File(ArtStore.dir(c), "t-banner.png").isFile();
    }

    /** asks the launcher to pin the shortcut (the player confirms there) */
    static boolean pin(Context c) {
        ShortcutManager sm = c.getSystemService(ShortcutManager.class);
        File f = new File(ArtStore.dir(c), "t-banner.png");
        if (sm == null || !sm.isRequestPinShortcutSupported() || !f.isFile()) return false;
        Bitmap logo = BitmapFactory.decodeFile(f.getPath());
        if (logo == null) return false;
        ShortcutInfo info = new ShortcutInfo.Builder(c, "sonic3")
                .setShortLabel("Sonic 3").setLongLabel("Sonic 3")
                .setIcon(Icon.createWithAdaptiveBitmap(compose(c, logo)))
                .setIntent(new Intent(Intent.ACTION_MAIN).setClass(c, MenuActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                .build();
        c.getSharedPreferences("s3", Context.MODE_PRIVATE).edit().putBoolean("shortcutAsked", true).apply();
        return sm.requestPinShortcut(info, null);
    }

    /** one adaptive bitmap (108 x 108 dp canvas, the picture inside the middle 66 dp): the app's sky and sea with the logo over it */
    static Bitmap compose(Context c, Bitmap logo) {
        final int S = 432;
        float u = S / 108f;
        Bitmap out = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        Bitmap bg = BitmapFactory.decodeResource(c.getResources(), R.mipmap.ic_launcher_background);
        if (bg != null) cv.drawBitmap(bg, null, new RectF(0, 0, S, S), new Paint(Paint.FILTER_BITMAP_FLAG));
        float lw = 60 * u, lh = lw * logo.getHeight() / logo.getWidth();
        if (lh > 40 * u) {
            lh = 40 * u;
            lw = lh * logo.getWidth() / logo.getHeight();
        }
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG); // the game's pixels, scaled up smoothly
        cv.drawBitmap(logo, null, new RectF(54 * u - lw / 2, 54 * u - lh / 2, 54 * u + lw / 2, 54 * u + lh / 2), p);
        return out;
    }

    /** Continue (only with a save) and New game, as long-press shortcuts */
    static void update(Context c, boolean hasSave) {
        ShortcutManager sm = c.getSystemService(ShortcutManager.class);
        if (sm == null) return;
        List<ShortcutInfo> l = new ArrayList<>();
        Icon ic = Icon.createWithResource(c, R.mipmap.ic_launcher);
        if (hasSave)
            l.add(new ShortcutInfo.Builder(c, "continue").setShortLabel("Continue").setLongLabel("Continue your game").setIcon(ic).setRank(0)
                    .setIntent(new Intent(Intent.ACTION_MAIN).setClass(c, MenuActivity.class).putExtra(MenuActivity.EXTRA_SHORTCUT, "continue")).build());
        l.add(new ShortcutInfo.Builder(c, "newgame").setShortLabel("New game").setLongLabel("Start a new game").setIcon(ic).setRank(1)
                .setIntent(new Intent(Intent.ACTION_MAIN).setClass(c, MenuActivity.class).putExtra(MenuActivity.EXTRA_SHORTCUT, "new")).build());
        try {
            sm.setDynamicShortcuts(l);
        } catch (Exception ignored) {
        }
    }
}

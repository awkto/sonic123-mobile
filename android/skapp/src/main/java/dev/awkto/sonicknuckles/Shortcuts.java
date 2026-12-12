// SPDX-License-Identifier: MIT
package dev.awkto.sonicknuckles;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Icon;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import dev.awkto.sonic123.menu.LauncherIcon;
import dev.awkto.sonic123.sk.SkPaths;

/**
 * The home-screen shortcut: the Sonic &amp; Knuckles logo, cut from the player's own ROM at runtime (art "k-logo"), on the app's red / gold
 * sky and hill, as one adaptive bitmap (the picture inside the middle 66 dp). Plus the long-press shortcuts Continue and New game.
 * Nothing of the game is bundled; without the imported ROM there is no shortcut.
 */
final class Shortcuts {
    private Shortcuts() {}

    static boolean supported(Context c) {
        ShortcutManager sm = c.getSystemService(ShortcutManager.class);
        return sm != null && sm.isRequestPinShortcutSupported() && new File(SkPaths.art(c), "k-logo.png").isFile();
    }

    /** the launcher asks the player; false when it cannot be made */
    static boolean pin(Context c) {
        Bitmap logo = BitmapFactory.decodeFile(new File(SkPaths.art(c), "k-logo.png").getPath());
        ShortcutManager sm = c.getSystemService(ShortcutManager.class);
        if (logo == null || sm == null || !sm.isRequestPinShortcutSupported()) return false;
        ShortcutInfo info = new ShortcutInfo.Builder(c, "sonic-knuckles")
                .setShortLabel("Sonic & Knuckles").setLongLabel("Sonic & Knuckles")
                .setIcon(Icon.createWithAdaptiveBitmap(compose(logo)))
                .setIntent(new Intent(Intent.ACTION_MAIN).setClass(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                .build();
        return sm.requestPinShortcut(info, null);
    }

    /** Continue (only when there is a save) and New game, in the launcher's long-press menu */
    static void publishDynamic(Context c, boolean hasSave) {
        ShortcutManager sm = c.getSystemService(ShortcutManager.class);
        if (sm == null) return;
        List<ShortcutInfo> l = new ArrayList<>();
        Bitmap logo = BitmapFactory.decodeFile(new File(SkPaths.art(c), "k-logo.png").getPath());
        Icon ic = logo != null ? Icon.createWithAdaptiveBitmap(compose(logo)) : Icon.createWithResource(c, R.mipmap.ic_launcher);
        if (hasSave)
            l.add(new ShortcutInfo.Builder(c, "continue").setShortLabel(c.getString(R.string.shortcut_continue)).setLongLabel("Continue your last game").setRank(0).setIcon(ic)
                    .setIntent(new Intent(SkPaths.env().actionContinue(c)).setClass(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)).build());
        l.add(new ShortcutInfo.Builder(c, "new").setShortLabel(c.getString(R.string.shortcut_new)).setLongLabel("Start a new game").setRank(1).setIcon(ic)
                .setIntent(new Intent(SkPaths.env().actionNew(c)).setClass(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)).build());
        try {
            sm.setDynamicShortcuts(l);
        } catch (Exception ignored) {
        }
    }

    static Bitmap compose(Bitmap logo) {
        return LauncherIcon.compose(logo, LauncherIcon.Style.SK);
    }
}

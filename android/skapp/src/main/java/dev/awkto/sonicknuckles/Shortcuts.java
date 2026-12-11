// SPDX-License-Identifier: MIT
package dev.awkto.sonicknuckles;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Icon;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * The home-screen shortcut: the Sonic &amp; Knuckles logo, cut from the player's own ROM at runtime (art "k-logo"), on the app's red / gold
 * sky and hill, as one adaptive bitmap (the picture inside the middle 66 dp). Plus the long-press shortcuts Continue and New game.
 * Nothing of the game is bundled; without the imported ROM there is no shortcut.
 */
final class Shortcuts {
    static final String ACTION_CONTINUE = "dev.awkto.sonicknuckles.CONTINUE", ACTION_NEW = "dev.awkto.sonicknuckles.NEW";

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
                    .setIntent(new Intent(ACTION_CONTINUE).setClass(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)).build());
        l.add(new ShortcutInfo.Builder(c, "new").setShortLabel(c.getString(R.string.shortcut_new)).setLongLabel("Start a new game").setRank(1).setIcon(ic)
                .setIntent(new Intent(ACTION_NEW).setClass(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)).build());
        try {
            sm.setDynamicShortcuts(l);
        } catch (Exception ignored) {
        }
    }

    static Bitmap compose(Bitmap logo) {
        final int S = 432;
        float u = S / 108f;
        Bitmap out = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, 0, S * 0.7f, new int[] { 0xFF6E0A12, 0xFFD23A26, 0xFFFFB347 }, new float[] { 0, 0.55f, 1 }, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, S, S, p);
        p.setShader(null);
        p.setColor(0xE6FFF2B0);
        c.drawCircle(84 * u, 24 * u, 7 * u, p);
        Path hill = new Path();
        hill.moveTo(0, 76 * u);
        hill.quadTo(30 * u, 64 * u, 54 * u, 71 * u);
        hill.quadTo(78 * u, 78 * u, 108 * u, 67 * u);
        Path ground = new Path(hill);
        ground.lineTo(S, S);
        ground.lineTo(0, S);
        ground.close();
        c.save();
        c.clipPath(ground);
        float sq = 6 * u;
        for (int y = 0; y * sq < S; y++)
            for (int x = 0; x * sq < S; x++) {
                p.setColor(((x + y) & 1) == 0 ? 0xFF8E1B14 : 0xFF4A0A0C);
                c.drawRect(x * sq, 56 * u + y * sq, (x + 1) * sq, 56 * u + (y + 1) * sq, p);
            }
        c.restore();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(7 * u);
        p.setColor(0xFFF5C518);
        c.drawPath(hill, p);
        p.setStyle(Paint.Style.FILL);
        float lw = 60 * u, lh = lw * logo.getHeight() / logo.getWidth();
        if (lh > 40 * u) { lh = 40 * u; lw = lh * logo.getWidth() / logo.getHeight(); }
        Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
        bp.setFilterBitmap(false);
        c.drawBitmap(logo, null, new RectF(54 * u - lw / 2, 54 * u - lh / 2, 54 * u + lw / 2, 54 * u + lh / 2), bp);
        return out;
    }
}

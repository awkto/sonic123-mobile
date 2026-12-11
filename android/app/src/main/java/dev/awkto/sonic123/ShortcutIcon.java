// SPDX-License-Identifier: MIT
package dev.awkto.sonic123;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Icon;

import dev.awkto.sonic123.menu.Art;

/**
 * The home-screen shortcut: the Sonic the Hedgehog logo, read at runtime from the player's own imported Sonic 1 data (Art, "s1/logo"),
 * with "CLASSICS" under it in title-card yellow, on the app's sky and hill. Composed here as one adaptive bitmap (108 x 108 dp
 * canvas, the picture inside the middle 66 dp). Nothing of the game is bundled; without Sonic 1 data there is no shortcut.
 */
final class ShortcutIcon {
    private ShortcutIcon() {}

    static boolean supported(Context c) {
        ShortcutManager sm = c.getSystemService(ShortcutManager.class);
        return sm != null && sm.isRequestPinShortcutSupported();
    }

    /** pins the shortcut (the launcher asks the player); false when it cannot be made */
    static boolean pin(Context c, Art art) {
        Bitmap logo = art.get("s1/logo");
        ShortcutManager sm = c.getSystemService(ShortcutManager.class);
        if (logo == null || sm == null || !sm.isRequestPinShortcutSupported()) return false;
        ShortcutInfo info = new ShortcutInfo.Builder(c, "sonic-classics")
                .setShortLabel("Sonic Classics")
                .setLongLabel("Sonic Classics")
                .setIcon(Icon.createWithAdaptiveBitmap(compose(logo)))
                .setIntent(new Intent(Intent.ACTION_MAIN).setClass(c, LauncherActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                .build();
        return sm.requestPinShortcut(info, null);
    }

    static Bitmap compose(Bitmap logo) {
        final int S = 432;
        float u = S / 108f;
        Bitmap out = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        // sky, sun, the checkered hill with its grass edge (the app icon's background)
        p.setShader(new LinearGradient(0, 0, 0, S, 0xFF3A7BFF, 0xFF9FD3FF, Shader.TileMode.CLAMP));
        // the gradient reaches the light blue at 70% of the height
        p.setShader(new LinearGradient(0, 0, 0, S * 0.7f, 0xFF3A7BFF, 0xFF9FD3FF, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, S, S, p);
        p.setShader(null);
        p.setColor(0xE6FFF6C2);
        c.drawCircle(84 * u, 24 * u, 7 * u, p);
        Path hill = new Path();
        hill.moveTo(0, 76 * u);
        hill.quadTo(30 * u, 64 * u, 54 * u, 71 * u);
        hill.quadTo(78 * u, 78 * u, 108 * u, 67 * u);
        Path ground = new Path(hill);
        ground.lineTo(S, S);
        ground.lineTo(0, S);
        ground.close();
        Bitmap tile = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
        tile.setPixel(0, 0, 0xFF7A3A0C);
        tile.setPixel(1, 1, 0xFF7A3A0C);
        tile.setPixel(1, 0, 0xFFC46A1D);
        tile.setPixel(0, 1, 0xFFC46A1D);
        Paint ck = new Paint(Paint.ANTI_ALIAS_FLAG);
        BitmapShader sh = new BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        android.graphics.Matrix m = new android.graphics.Matrix();
        m.setScale(6 * u, 6 * u);
        sh.setLocalMatrix(m);
        ck.setShader(sh);
        ck.setFilterBitmap(false);
        c.drawPath(ground, ck);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(7 * u);
        p.setColor(0xFF3FC63F);
        c.drawPath(hill, p);
        p.setStyle(Paint.Style.FILL);
        // the logo, inside the 66 dp safe zone (a little narrower than it), then CLASSICS under it
        float lw = 58 * u, lh = lw * logo.getHeight() / logo.getWidth();
        if (lh > 30 * u) { lh = 30 * u; lw = lh * logo.getWidth() / logo.getHeight(); }
        float top = 54 * u - (lh + 17 * u) / 2f;
        Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        c.drawBitmap(logo, null, new RectF(54 * u - lw / 2, top, 54 * u + lw / 2, top + lh), bp);
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC));
        t.setTextAlign(Paint.Align.CENTER);
        t.setTextSize(14 * u);
        float tw = t.measureText("CLASSICS");
        if (tw > 56 * u) t.setTextSize(14 * u * 56 * u / tw);
        float ty = top + lh + 15 * u;
        t.setStyle(Paint.Style.STROKE);
        t.setStrokeWidth(3.2f * u);
        t.setColor(0xFF1B2A8A);
        c.drawText("CLASSICS", 54 * u + 0.8f * u, ty + 1.2f * u, t);
        t.setStyle(Paint.Style.FILL);
        t.setColor(0xFFB3121B);
        c.drawText("CLASSICS", 54 * u + 0.8f * u, ty + 1.2f * u, t);
        t.setColor(0xFFFFD21F);
        c.drawText("CLASSICS", 54 * u, ty, t);
        return out;
    }
}

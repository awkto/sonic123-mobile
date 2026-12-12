// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * The icon of a game's home-screen shortcut and task: the game's own logo (cut from the player's data at runtime) on a drawn
 * sky and hill, as one adaptive bitmap (the picture inside the middle 66 dp). Nothing of the game is bundled.
 */
public final class LauncherIcon {
    private LauncherIcon() {}

    /** the colours of one game's sky and hill */
    public static final class Style {
        public final String label;
        public final int[] sky;       // three gradient stops, top to bottom
        public final int sun, checkA, checkB, rim;

        public Style(String label, int[] sky, int sun, int checkA, int checkB, int rim) {
            this.label = label; this.sky = sky; this.sun = sun; this.checkA = checkA; this.checkB = checkB; this.rim = rim;
        }

        /** Sonic &amp; Knuckles: the red and gold sky of the standalone app */
        public static final Style SK = new Style("Sonic & Knuckles", new int[] { 0xFF6E0A12, 0xFFD23A26, 0xFFFFB347 },
                0xE6FFF2B0, 0xFF8E1B14, 0xFF4A0A0C, 0xFFF5C518);

        /** Sonic 3: Angel Island's blue sky and green hill with a gold rim */
        public static final Style S3 = new Style("Sonic 3", new int[] { 0xFF0B2A6B, 0xFF1F7FD6, 0xFF9BE3FF },
                0xE6FFF2B0, 0xFF2F9E3A, 0xFF14552A, 0xFFFFD23A);

        /** Sonic 3 &amp; Knuckles: Sonic 3's blue sky into S&amp;K's dusk, S&amp;K's red checkered hill with Angel Island's green rim */
        public static final Style S3K = new Style("Sonic 3 & Knuckles", new int[] { 0xFF0B2A6B, 0xFF6A2E9A, 0xFFFF8A47 },
                0xE6FFF2B0, 0xFFB3202E, 0xFF5E0F24, 0xFF7BE05A);

        /** Sonic 1: Green Hill's blue sky and checkered brown hill with a gold rim */
        public static final Style S1 = new Style("Sonic 1", new int[] { 0xFF1038B8, 0xFF2878E8, 0xFF90D0F8 },
                0xE6FFF2B0, 0xFFC86820, 0xFF683010, 0xFFFFD23A);

        /** Sonic 2: Emerald Hill's teal sky and orange checkered hill with a green rim */
        public static final Style S2 = new Style("Sonic 2", new int[] { 0xFF0A7C92, 0xFF22B8B0, 0xFFC8F4DC },
                0xE6FFF2B0, 0xFFF08C20, 0xFFA84410, 0xFF18B050);

        /** Sonic Mania: a blue sky into orange, red and blue hill */
        public static final Style MANIA = new Style("Sonic Mania", new int[] { 0xFF1B4FB0, 0xFF3F8FE8, 0xFFFFA24A },
                0xE6FFF2B0, 0xFFE0701C, 0xFF1F3F9E, 0xFF4FB4FF);

        /** Sonic CD: a teal to pink sky, teal checkered hill, pink rim */
        public static final Style CD = new Style("Sonic CD", new int[] { 0xFF1C6E7A, 0xFF5CC8C0, 0xFFFF9EC4 },
                0xE6FFF2B0, 0xFF0F5D63, 0xFF0A3F47, 0xFFFF6FA8);

        /** the style of a skin / game id, or null */
        public static Style byId(String id) {
            return "sk".equals(id) ? SK : "s3".equals(id) ? S3 : "s3k".equals(id) ? S3K : "s1".equals(id) ? S1 : "s2".equals(id) ? S2 : "mania".equals(id) ? MANIA : "cd".equals(id) ? CD : null;
        }
    }

    public static Bitmap compose(Bitmap logo, Style st) {
        final int S = 432;
        float u = S / 108f;
        Bitmap out = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, 0, S * 0.7f, st.sky, new float[] { 0, 0.55f, 1 }, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, S, S, p);
        p.setShader(null);
        p.setColor(st.sun);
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
                p.setColor(((x + y) & 1) == 0 ? st.checkA : st.checkB);
                c.drawRect(x * sq, 56 * u + y * sq, (x + 1) * sq, 56 * u + (y + 1) * sq, p);
            }
        c.restore();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(7 * u);
        p.setColor(st.rim);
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

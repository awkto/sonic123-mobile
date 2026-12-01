// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/**
 * A picture from the player's own game data (Art), drawn cover / contain, pixel-sharp for sprites and screenshots or
 * smooth for the HD art. Without the picture it draws a neutral placeholder: a dashed box with a label (never a redrawn
 * character or logo), or nothing when no label is set.
 */
public class ArtView extends View {
    public static final int COVER = 0, CONTAIN = 1;
    private final MenuUi ui;
    private Bitmap bmp;
    private boolean pixelated;
    private int mode = COVER;
    private float radius, border;
    private int borderColor;
    private String placeholder;
    private float alignX = 0.5f, alignY = 0.5f;
    private final Paint paint = new Paint();
    private final Paint ph = new Paint(Paint.ANTI_ALIAS_FLAG);

    ArtView(MenuUi ui) {
        super(ui.c);
        this.ui = ui;
    }

    public ArtView set(Bitmap b, boolean pixelated) {
        bmp = b;
        this.pixelated = pixelated;
        paint.setFilterBitmap(!pixelated);
        invalidate();
        return this;
    }

    public boolean has() { return bmp != null; }
    public ArtView mode(int m) { mode = m; invalidate(); return this; }
    public ArtView radius(float dp) { radius = ui.dp(dp); invalidate(); return this; }
    public ArtView border(float dp, int color) { border = ui.dp(dp); borderColor = color; invalidate(); return this; }
    public ArtView placeholder(String label) { placeholder = label; invalidate(); return this; }
    /** where a contained picture sits in the box (0 = left / top, 1 = right / bottom) */
    public ArtView align(float x, float y) { alignX = x; alignY = y; invalidate(); return this; }

    /** width this view wants for a given height when it contains its picture (logos, characters) */
    public int widthForHeight(int h) {
        return bmp == null ? h : Math.round(h * bmp.getWidth() / (float) bmp.getHeight());
    }

    @Override
    protected void onDraw(Canvas cv) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        RectF box = new RectF(0, 0, w, h);
        if (bmp == null) {
            if (placeholder == null) return;
            ph.setStyle(Paint.Style.FILL);
            ph.setColor(0x0DFFFFFF);
            cv.drawRoundRect(box, ui.dp(8), ui.dp(8), ph);
            ph.setStyle(Paint.Style.STROKE);
            ph.setStrokeWidth(ui.dp(2));
            ph.setColor(0xFF5A648E);
            ph.setPathEffect(new android.graphics.DashPathEffect(new float[] { ui.dp(6), ui.dp(4) }, 0));
            RectF in = new RectF(box);
            in.inset(ui.dp(1), ui.dp(1));
            cv.drawRoundRect(in, ui.dp(8), ui.dp(8), ph);
            ph.setPathEffect(null);
            ph.setStyle(Paint.Style.FILL);
            ph.setColor(0xFF8A94B8);
            ph.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            ph.setTextAlign(Paint.Align.CENTER);
            ph.setLetterSpacing(0.08f);
            float ts = Math.min(ui.dp(11), h / 4f);
            ph.setTextSize(ts);
            String[] lines = placeholder.split("\n");
            float y = h / 2f - (lines.length - 1) * ts * 0.6f + ts * 0.35f;
            for (String l : lines) {
                cv.drawText(l, w / 2f, y, ph);
                y += ts * 1.2f;
            }
            return;
        }
        int save = cv.save();
        if (radius > 0) {
            Path clip = new Path();
            clip.addRoundRect(box, radius, radius, Path.Direction.CW);
            cv.clipPath(clip);
        }
        float bw = bmp.getWidth(), bh = bmp.getHeight();
        float s = mode == COVER ? Math.max(w / bw, h / bh) : Math.min(w / bw, h / bh);
        float dw = bw * s, dh = bh * s;
        float x = (w - dw) * alignX, y = (h - dh) * alignY;
        cv.drawBitmap(bmp, new Rect(0, 0, (int) bw, (int) bh), new RectF(x, y, x + dw, y + dh), paint);
        cv.restoreToCount(save);
        if (border > 0) {
            ph.setStyle(Paint.Style.STROKE);
            ph.setStrokeWidth(border);
            ph.setColor(borderColor);
            RectF in = new RectF(box);
            in.inset(border / 2, border / 2);
            cv.drawRoundRect(in, Math.max(0, radius - border / 2), Math.max(0, radius - border / 2), ph);
            ph.setStyle(Paint.Style.FILL);
        }
    }
}

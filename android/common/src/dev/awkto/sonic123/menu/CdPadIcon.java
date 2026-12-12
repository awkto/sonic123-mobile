// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * A small drawing of the Sonic CD touch pad of a time travel mode (the d-pad and the face buttons it shows), for the New game tiles:
 * Rings and Modern have BACK / AHEAD and JUMP, Free has PAST / NOW / FUTURE and JUMP, Classic only JUMP. Drawn here, no game art.
 */
public final class CdPadIcon extends View {
    private static final int RING_X = 0xFF4D7BE5, RING_B = 0xFFE5484D, RING_A = 0xFF3DBE6B, RING_Y = 0xFFE5B83A;
    private final String mode;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    public CdPadIcon(Context c, String mode) {
        super(c);
        this.mode = mode;
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), u = Math.min(w / 2f, h);
        float cy = h / 2f, r = u * 0.46f, cx = w * 0.27f;
        // the d-pad: a dark disc, a lighter cross, the arrows
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF1C1F33);
        c.drawCircle(cx, cy, r, p);
        p.setColor(0xFF3A3F5E);
        float a = r * 0.32f, b = r * 0.88f;
        c.drawRoundRect(new RectF(cx - a, cy - b, cx + a, cy + b), a * 0.5f, a * 0.5f, p);
        c.drawRoundRect(new RectF(cx - b, cy - a, cx + b, cy + a), a * 0.5f, a * 0.5f, p);
        p.setColor(0xFFC9CEE8);
        float t = r * 0.16f;
        arrow(c, cx, cy - r * 0.6f, 0, -t);
        arrow(c, cx, cy + r * 0.6f, 0, t);
        arrow(c, cx - r * 0.6f, cy, -t, 0);
        arrow(c, cx + r * 0.6f, cy, t, 0);
        // the face buttons
        float br = u * 0.2f, bx = w * 0.7f;
        switch (mode) {
            case "free":
                button(c, bx, cy - br * 1.6f, br, "Y", "NOW", RING_Y);
                button(c, bx - br * 1.35f, cy - br * 0.1f, br, "X", "PAST", RING_X);
                button(c, bx + br * 1.35f, cy - br * 0.1f, br, "B", "FUTURE", RING_B);
                button(c, bx, cy + br * 1.4f, br, "A", "JUMP", RING_A);
                break;
            case "classic":
                button(c, bx, cy + br * 0.9f, br, "A", "JUMP", RING_A);
                break;
            default:
                button(c, bx - br * 1.35f, cy - br * 0.7f, br, "X", "BACK", RING_X);
                button(c, bx + br * 1.35f, cy - br * 0.7f, br, "B", "AHEAD", RING_B);
                button(c, bx, cy + br * 1.1f, br, "A", "JUMP", RING_A);
        }
    }

    private void arrow(Canvas c, float x, float y, float dx, float dy) {
        float s = Math.abs(dx) + Math.abs(dy);
        android.graphics.Path q = new android.graphics.Path();
        q.moveTo(x + dx * 1.4f, y + dy * 1.4f);
        q.lineTo(x - dx * 0.8f - dy * 1.2f, y - dy * 0.8f - dx * 1.2f);
        q.lineTo(x - dx * 0.8f + dy * 1.2f, y - dy * 0.8f + dx * 1.2f);
        q.close();
        p.setStyle(Paint.Style.FILL);
        c.drawPath(q, p);
    }

    private void button(Canvas c, float x, float y, float r, String letter, String label, int ring) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF22263E);
        c.drawCircle(x, y, r, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.5f, r * 0.1f));
        p.setColor(ring);
        c.drawCircle(x, y, r, p);
        p.setStyle(Paint.Style.FILL);
        p.setTextAlign(Paint.Align.CENTER);
        p.setFakeBoldText(true);
        p.setColor(ring);
        p.setTextSize(r * 0.95f);
        c.drawText(letter, x, y + r * 0.1f, p);
        p.setColor(0xFFB8BED8);
        p.setTextSize(r * 0.34f);
        c.drawText(label, x, y + r * 0.62f, p);
        p.setFakeBoldText(false);
    }
}

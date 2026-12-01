// SPDX-License-Identifier: MIT
package dev.awkto.sonic123;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.SparseIntArray;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/**
 * Portrait on-screen pad (#5), in the dark area below the game: a d-pad on the left, A (jump) and B on the right, pause at
 * the top right. Multitouch, fingers can slide between buttons. Held buttons go to the engine as a bitmask
 * (RsdkActivity.nativeSetTouchPad -> S123Android.cpp, merged into ProcessInput like keyboard keys).
 * Same look as the other apps: round translucent buttons on a dark background.
 */
public class TouchControlsView extends View {
    // must match S123TouchBits in engines/rsdkv4/RSDKv4/S123Android.hpp
    static final int UP = 1, DOWN = 2, LEFT = 4, RIGHT = 8, A = 16, B = 32, START = 64;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final SparseIntArray pointers = new SparseIntArray(); // pointer id -> mask it holds
    private int mask = 0;
    private float size = 1f, opacity = 0.6f;

    // geometry (px), from onSizeChanged
    private float dpadX, dpadY, dpadR;
    private float aX, aY, bX, bY, btnR;
    private float pauseX, pauseY, pauseR;

    public TouchControlsView(Context c) {
        super(c);
        setBackgroundColor(Color.rgb(18, 19, 28));
        ring.setStyle(Paint.Style.STROKE);
        label.setTextAlign(Paint.Align.CENTER);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        setHapticFeedbackEnabled(true);
        reloadPrefs();
    }

    public void reloadPrefs() {
        size = Prefs.SIZES[Prefs.controlSize(getContext())];
        opacity = Prefs.OPACITIES[Prefs.controlOpacity(getContext())];
        layoutControls(getWidth(), getHeight());
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        layoutControls(w, h);
    }

    private void layoutControls(int w, int h) {
        if (w <= 0 || h <= 0) return;
        float unit = Math.min(w / 2f, h * 0.8f);
        dpadR = unit * 0.36f * size;
        btnR = unit * 0.17f * size;
        pauseR = Math.min(w, h) * 0.055f;
        float cy = h * 0.55f;
        dpadX = Math.max(dpadR * 1.15f, w * 0.25f);
        dpadY = cy;
        // A low right, B up and left of it (the usual diagonal of the mobile games)
        aX = w - Math.max(btnR * 1.5f, w * 0.14f);
        aY = cy + btnR * 0.6f;
        bX = aX - btnR * 2.3f;
        bY = cy - btnR * 0.7f;
        pauseX = w - pauseR * 1.8f;
        pauseY = pauseR * 1.8f;
    }

    private int hit(float x, float y) {
        if (dist(x, y, pauseX, pauseY) < pauseR * 1.6f) return START;
        if (dist(x, y, aX, aY) < btnR * 1.25f) return A;
        if (dist(x, y, bX, bY) < btnR * 1.25f) return B;
        float dx = x - dpadX, dy = y - dpadY, d = (float) Math.hypot(dx, dy);
        if (d < dpadR * 1.6f && x < getWidth() * 0.55f) { // generous: a thumb drifts off the pad
            if (d < dpadR * 0.22f) return 0;
            double a = Math.toDegrees(Math.atan2(dy, dx)); // 0 = right, 90 = down
            int m = 0;
            if (a > -67.5 && a < 67.5) m |= RIGHT;
            if (a > 112.5 || a < -112.5) m |= LEFT;
            if (a > 22.5 && a < 157.5) m |= DOWN;
            if (a < -22.5 && a > -157.5) m |= UP;
            return m;
        }
        return 0;
    }

    private static float dist(float x, float y, float cx, float cy) { return (float) Math.hypot(x - cx, y - cy); }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked(), idx = e.getActionIndex();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                pointers.put(e.getPointerId(idx), hit(e.getX(idx), e.getY(idx)));
                break;
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < e.getPointerCount(); i++) {
                    int id = e.getPointerId(i), old = pointers.get(id, -1);
                    if (old == START) continue; // pause does not slide
                    if (old >= 0) pointers.put(id, hit(e.getX(i), e.getY(i)));
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                pointers.delete(e.getPointerId(idx));
                break;
            case MotionEvent.ACTION_CANCEL:
                pointers.clear();
                break;
        }
        int m = 0;
        for (int i = 0; i < pointers.size(); i++) m |= pointers.valueAt(i);
        if (m != mask) {
            if ((m & ~mask) != 0)
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
            mask = m;
            send();
            invalidate();
        }
        return true;
    }

    private void send() {
        try {
            RsdkActivity.nativeSetTouchPad(mask);
        } catch (UnsatisfiedLinkError ignored) {
        }
    }

    /** let go of everything (layout change, pause) */
    public void release() {
        pointers.clear();
        mask = 0;
        send();
        invalidate();
    }

    private int col(int rgb, float a) {
        return Color.argb((int) (255 * Math.min(1f, a * opacity)), Color.red(rgb), Color.green(rgb), Color.blue(rgb));
    }

    private void button(Canvas c, float x, float y, float r, boolean down, String text, int tint) {
        fill.setColor(col(down ? tint : Color.WHITE, down ? 0.9f : 0.35f));
        c.drawCircle(x, y, r, fill);
        ring.setStrokeWidth(r * 0.06f);
        ring.setColor(col(Color.WHITE, 0.9f));
        c.drawCircle(x, y, r, ring);
        label.setTextSize(r * 0.7f);
        label.setColor(col(Color.WHITE, 1.4f));
        c.drawText(text, x, y + r * 0.25f, label);
    }

    @Override
    protected void onDraw(Canvas c) {
        // d-pad: a round base with four arrows; the held directions light up
        fill.setColor(col(Color.WHITE, 0.18f));
        c.drawCircle(dpadX, dpadY, dpadR, fill);
        ring.setStrokeWidth(dpadR * 0.03f);
        ring.setColor(col(Color.WHITE, 0.7f));
        c.drawCircle(dpadX, dpadY, dpadR, ring);
        int[] dirs = { UP, RIGHT, DOWN, LEFT };
        float[][] at = { { 0, -1 }, { 1, 0 }, { 0, 1 }, { -1, 0 } };
        for (int i = 0; i < 4; i++) {
            float x = dpadX + at[i][0] * dpadR * 0.62f, y = dpadY + at[i][1] * dpadR * 0.62f;
            boolean on = (mask & dirs[i]) != 0;
            fill.setColor(col(on ? Color.rgb(80, 160, 255) : Color.WHITE, on ? 1f : 0.5f));
            c.drawCircle(x, y, dpadR * 0.26f, fill);
        }
        button(c, aX, aY, btnR, (mask & A) != 0, "A", Color.rgb(80, 160, 255));
        button(c, bX, bY, btnR * 0.85f, (mask & B) != 0, "B", Color.rgb(80, 160, 255));
        button(c, pauseX, pauseY, pauseR, (mask & START) != 0, "II", Color.rgb(80, 160, 255));
    }
}

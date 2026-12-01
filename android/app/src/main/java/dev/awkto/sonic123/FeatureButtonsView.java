// SPDX-License-Identifier: MIT
package dev.awkto.sonic123;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/**
 * Fast-forward, zoom and map buttons (#6 #7 #10), same look as TouchControlsView (round translucent buttons, white ring).
 * Portrait: in the control area under the game (top left, the pause button is top right). Landscape: small, at the top
 * of the game picture, between the HUD and the engine's pause button.
 *   >>  hold = fast-forward while held, tap = fast-forward on / off (lit while on)
 *   zoom tap = next zoom level (Default -> 1.25x -> 1.5x), shown on the button; used in zones only
 *   map  tap = the level map of the act (MapOverlayView, the game pauses); does nothing outside a zone
 * Everything goes to the engine through RsdkActivity's natives (S123Features.cpp); the button state follows the engine
 * (keys / gamepad change it too), polled a few times a second.
 */
public class FeatureButtonsView extends View {
    private static final long TAP_MS = 250;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrow = new Path();
    private float opacity = 0.6f;
    private float r, ffX, zoomX, mapX, cy;
    private int ffPointer = -1, zoomPointer = -1, mapPointer = -1;
    private Runnable openMap; // #10
    private long ffDownAt;
    private int state; // S123_GetState()
    private int savedZoom = -1;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            try {
                int s = RsdkActivity.nativeGetState();
                if (s != state) {
                    state = s;
                    invalidate();
                }
                int zoom = (s >> 8) & 15;
                if (zoom != savedZoom) { // the in-game choice is the setting for the next start too
                    if (savedZoom >= 0) Prefs.set(getContext(), "zoom", zoom);
                    savedZoom = zoom;
                }
            } catch (UnsatisfiedLinkError ignored) {
            }
            postDelayed(this, 200);
        }
    };

    public FeatureButtonsView(Context c) {
        super(c);
        ring.setStyle(Paint.Style.STROKE);
        label.setTextAlign(Paint.Align.CENTER);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        setHapticFeedbackEnabled(true);
        setContentDescription("Fast-forward, zoom and map buttons");
    }

    /** #10: the map button's action (RsdkActivity.openMap) */
    public void setOpenMap(Runnable r) {
        openMap = r;
    }

    public void setOpacity(float o) {
        opacity = o;
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        post(poll);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(poll);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        r = Math.min(h / 2f * 0.85f, w / 7.2f);
        cy = h / 2f;
        ffX = r * 1.15f;
        zoomX = ffX + r * 2.4f;
        mapX = zoomX + r * 2.4f;
    }

    private int hit(float x, float y) {
        if (Math.hypot(x - ffX, y - cy) < r * 1.3f) return 1;
        if (Math.hypot(x - zoomX, y - cy) < r * 1.3f) return 2;
        if (Math.hypot(x - mapX, y - cy) < r * 1.3f) return 3;
        return 0;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked(), idx = e.getActionIndex(), id = e.getPointerId(idx);
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int b = hit(e.getX(idx), e.getY(idx));
                if (b == 1 && ffPointer < 0) {
                    ffPointer = id;
                    ffDownAt = SystemClock.uptimeMillis();
                    RsdkActivity.nativeSetFastForwardHeld(true);
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
                } else if (b == 2 && zoomPointer < 0) {
                    zoomPointer = id;
                    RsdkActivity.nativeCycleZoom(1);
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
                } else if (b == 3 && mapPointer < 0) {
                    mapPointer = id; // opens on release, so the overlay does not get the rest of this touch
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
                }
                invalidate();
                return b != 0 || ffPointer >= 0 || zoomPointer >= 0 || mapPointer >= 0;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if (id == ffPointer) {
                    ffPointer = -1;
                    RsdkActivity.nativeSetFastForwardHeld(false);
                    if (SystemClock.uptimeMillis() - ffDownAt < TAP_MS) RsdkActivity.nativeSetFastForwardToggle(-1); // a tap toggles
                }
                if (id == zoomPointer) zoomPointer = -1;
                if (id == mapPointer) {
                    mapPointer = -1;
                    if (openMap != null && hit(e.getX(idx), e.getY(idx)) == 3) openMap.run();
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_CANCEL:
                release();
                return true;
            default:
                return true;
        }
    }

    /** let go (layout change, pause) */
    public void release() {
        if (ffPointer >= 0) {
            try {
                RsdkActivity.nativeSetFastForwardHeld(false);
            } catch (UnsatisfiedLinkError ignored) {
            }
        }
        ffPointer = zoomPointer = mapPointer = -1;
        invalidate();
    }

    private int col(int rgb, float a) {
        return Color.argb((int) (255 * Math.min(1f, a * opacity)), Color.red(rgb), Color.green(rgb), Color.blue(rgb));
    }

    private void base(Canvas c, float x, boolean on) {
        fill.setColor(col(on ? Color.rgb(80, 160, 255) : Color.WHITE, on ? 0.9f : 0.35f));
        c.drawCircle(x, cy, r, fill);
        ring.setStrokeWidth(r * 0.08f);
        ring.setColor(col(Color.WHITE, 0.9f));
        c.drawCircle(x, cy, r, ring);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (r <= 0) return;
        boolean ffOn = ffPointer >= 0 || (state & 2) != 0;
        base(c, ffX, ffOn);
        fill.setColor(col(Color.WHITE, 1.4f));
        float s = r * 0.32f;
        for (int k = 0; k < 2; k++) { // ">>"
            float x0 = ffX - s * 1.05f + k * s * 1.05f;
            arrow.reset();
            arrow.moveTo(x0, cy - s);
            arrow.lineTo(x0 + s * 1.05f, cy);
            arrow.lineTo(x0, cy + s);
            arrow.close();
            c.drawPath(arrow, fill);
        }
        int zoom = (state >> 8) & 15;
        base(c, zoomX, zoomPointer >= 0 || zoom > 0);
        // a magnifier with the level
        ring.setStrokeWidth(r * 0.1f);
        ring.setColor(col(Color.WHITE, 1.4f));
        float lr = r * 0.34f, lx = zoomX - r * 0.12f, ly = cy - r * 0.12f;
        c.drawCircle(lx, ly, lr, ring);
        c.drawLine(lx + lr * 0.7f, ly + lr * 0.7f, lx + lr * 1.7f, ly + lr * 1.7f, ring);
        label.setTextSize(r * 0.42f);
        label.setColor(col(Color.WHITE, 1.4f));
        if (zoom > 0) c.drawText(String.valueOf(zoom), lx, ly + r * 0.15f, label);
        // #10: a folded map
        base(c, mapX, mapPointer >= 0);
        float mw = r * 1.05f, mh = r * 0.8f, ml = mapX - mw / 2, mt = cy - mh / 2, dy = mh * 0.12f;
        float[] xs = { ml, ml + mw / 3, ml + 2 * mw / 3, ml + mw };
        arrow.reset();
        arrow.moveTo(xs[0], mt + dy);
        arrow.lineTo(xs[1], mt);
        arrow.lineTo(xs[2], mt + dy);
        arrow.lineTo(xs[3], mt);
        arrow.lineTo(xs[3], mt + mh - dy);
        arrow.lineTo(xs[2], mt + mh);
        arrow.lineTo(xs[1], mt + mh - dy);
        arrow.lineTo(xs[0], mt + mh);
        arrow.close();
        fill.setColor(col(Color.WHITE, 1.4f));
        c.drawPath(arrow, fill);
        ring.setStrokeWidth(Math.max(1.5f, r * 0.06f));
        ring.setColor(col(Color.rgb(60, 70, 110), 1.4f));
        c.drawLine(xs[1], mt, xs[1], mt + mh - dy, ring);
        c.drawLine(xs[2], mt + dy, xs[2], mt + mh, ring);
    }
}

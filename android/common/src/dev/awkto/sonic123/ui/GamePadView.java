// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.SparseArray;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/**
 * On-screen controls shared by both games (#24), in the look of our Sonic CD and Sonic Mania apps:
 * a d-pad in a round base, A (jump) and B as tinted rings, a START pill, and a toolbar row with the settings gear,
 * the level map, zoom out (dots show the level) and fast-forward.
 *
 * Portrait: the panel under the 4:3 game picture (dark background, everything opaque).
 * Landscape: a transparent overlay over the full-screen game, the toolbar at the top centre (clear of the HUD); touches
 * that hit no control fall through to the game.
 *
 * Multitouch, a finger can slide over the d-pad and between A and B. The held game buttons go to the host as a bitmask
 * (UP..START); the toolbar buttons call the host. The fast-forward button: held = fast while held, a short tap toggles it.
 * The host is polled a few times a second for the fast-forward and zoom state (keys and gamepads change them too).
 */
public class GamePadView extends View {
    /** game buttons, the same bits as S123TouchBits in the RSDKv4 engine (S123Android.hpp) */
    public static final int UP = 1, DOWN = 2, LEFT = 4, RIGHT = 8, A = 16, B = 32, START = 64;
    /** host state bits: fast-forward running / toggled on; zoom level in bits 8..11, fast-forward speed in bits 12..15 */
    public static final int STATE_FF_ACTIVE = 1, STATE_FF_TOGGLED = 2;

    // toolbar buttons (never sent as game buttons)
    private static final int GEAR = 1 << 30, MAP = 1 << 29, ZOOM = 1 << 28, FF = 1 << 27;
    private static final int TOOLBAR = GEAR | MAP | ZOOM | FF;
    private static final int CTRL_NONE = 0, CTRL_DPAD = 1, CTRL_FACE = 2;
    private static final long FF_TAP_MS = 250;

    public interface Host {
        void setButtons(int mask);
        void setFastForwardHeld(boolean held);
        void toggleFastForward();
        void cycleZoom();
        /** STATE_* bits | zoom level << 8 | fast-forward speed << 12 */
        int state();
        /** number of zoom levels (the button shows level - 1 dots) */
        int zoomLevels();
        void openSettings();
    }

    private final Host host;
    private final boolean overlay;
    private Runnable openMap;
    private float scale = 1f, overlayOpacity = 0.6f;
    private boolean haptics = true;
    private int state;

    // geometry in px
    private float dpadX, dpadY, dpadR;
    private float aX, aY, bX, bY, btnR;
    private final RectF startRect = new RectF();
    private float tbY, tbR, gearX, mapX, zoomX, ffX;
    private float opacity = 1f;

    private final SparseArray<int[]> pointers = new SparseArray<>(); // pointer id -> {control, mask}
    private int mask;
    private long ffDownAt;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    // palette (as the sister apps' pads)
    private static final int BASE = Color.rgb(62, 64, 84), LIT = Color.rgb(140, 150, 230), EDGE = Color.rgb(205, 205, 225),
            WELL = Color.rgb(36, 38, 52), TINT_A = Color.rgb(90, 190, 110), TINT_B = Color.rgb(225, 95, 95),
            ACCENT = Color.rgb(255, 196, 41);
    public static final int PANEL_BG = Color.rgb(18, 19, 28);

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            int s;
            try {
                s = host.state();
            } catch (UnsatisfiedLinkError e) {
                s = 0;
            }
            if (s != state) {
                state = s;
                invalidate();
            }
            postDelayed(this, 200);
        }
    };

    public GamePadView(Context c, Host host, boolean overlay) {
        super(c);
        this.host = host;
        this.overlay = overlay;
        stroke.setStyle(Paint.Style.STROKE);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        setHapticFeedbackEnabled(true);
        if (!overlay) setBackgroundColor(PANEL_BG);
    }

    public boolean isOverlay() { return overlay; }

    /** control size (0.8 .. 1.2), the landscape overlay's opacity (0..1), haptic ticks */
    public void setStyle(float scale, float overlayOpacity, boolean haptics) {
        this.scale = scale;
        this.overlayOpacity = overlayOpacity;
        this.haptics = haptics;
        if (getWidth() > 0) layoutControls(getWidth(), getHeight());
        invalidate();
    }

    /** the level map button (null: no map button, zoom moves into its place) */
    public void setOpenMap(Runnable r) {
        openMap = r;
        if (getWidth() > 0) layoutControls(getWidth(), getHeight());
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        removeCallbacks(poll);
        post(poll);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(poll);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        layoutControls(w, h);
    }

    private void layoutControls(int w, int h) {
        if (w <= 0 || h <= 0) return;
        float u = Math.min(w, h);
        opacity = overlay ? overlayOpacity : 1f;
        if (!overlay) {
            // portrait panel: toolbar row at the top, d-pad and buttons in the middle of what is left
            tbR = u * 0.05f;
            tbY = Math.max(tbR * 1.9f, Math.min(h * 0.1f, tbR * 2.6f));
            float rest = tbY + tbR * 1.5f;
            float cy = rest + (h - rest) * 0.47f;
            dpadR = u * 0.2f * scale;
            dpadX = Math.max(dpadR * 1.15f, w * 0.25f);
            dpadY = cy;
            btnR = u * 0.088f * scale;
            float cx = Math.min(w - btnR * 2.6f, w * 0.75f);
            aX = cx - btnR * 0.95f;
            aY = cy + btnR * 0.75f;
            bX = cx + btnR * 1.25f;
            bY = cy - btnR * 0.75f;
            gearX = tbR * 1.6f;
            mapX = gearX + tbR * 2.4f;
            zoomX = (openMap != null ? mapX : gearX) + tbR * 2.4f;
            ffX = w - tbR * 1.6f;
            float sw = u * 0.2f / 2, sh = u * 0.06f / 2, sx = (zoomX + tbR + ffX - tbR) / 2;
            startRect.set(sx - sw, tbY - sh, sx + sw, tbY + sh);
        } else {
            // landscape overlay: d-pad bottom left, buttons bottom right, toolbar along the top, START bottom centre
            tbR = u * 0.045f;
            tbY = tbR * 1.9f;
            dpadR = u * 0.2f * scale;
            dpadX = Math.max(dpadR * 1.25f, w * 0.12f);
            dpadY = h - Math.max(dpadR * 1.3f, h * 0.32f);
            btnR = u * 0.085f * scale;
            float cx = w - Math.max(btnR * 3.0f, w * 0.12f), cy = dpadY;
            aX = cx - btnR * 0.95f;
            aY = cy + btnR * 0.75f;
            bX = cx + btnR * 1.25f;
            bY = cy - btnR * 0.75f;
            // the toolbar in a row at the top centre: clear of the games' HUD (top left) and lives / rings (top right)
            float step = tbR * 2.5f;
            int n = openMap != null ? 4 : 3;
            gearX = w / 2f - step * (n - 1) / 2f;
            mapX = gearX + step;
            zoomX = (openMap != null ? mapX : gearX) + step;
            ffX = zoomX + step;
            float sw = u * 0.14f / 2, sh = u * 0.06f / 2;
            startRect.set(w / 2f - sw, h - sh * 3.2f, w / 2f + sw, h - sh * 1.2f);
        }
        stroke.setStrokeWidth(Math.max(2f, u * 0.006f));
    }

    // ---- hit testing
    private int dpadMask(float x, float y) {
        float dx = x - dpadX, dy = y - dpadY;
        float dead = dpadR * 0.22f;
        if (dx * dx + dy * dy < dead * dead) return 0;
        double ang = Math.toDegrees(Math.atan2(-dy, dx)); // 0 = right, 90 = up
        if (ang < 0) ang += 360;
        switch ((int) Math.floor(((ang + 22.5) % 360) / 45)) { // 8-way
            case 0: return RIGHT;
            case 1: return RIGHT | UP;
            case 2: return UP;
            case 3: return UP | LEFT;
            case 4: return LEFT;
            case 5: return LEFT | DOWN;
            case 6: return DOWN;
            default: return DOWN | RIGHT;
        }
    }

    private int faceMask(float x, float y) {
        float da = (float) Math.hypot(x - aX, y - aY), db = (float) Math.hypot(x - bX, y - bY);
        float reach = btnR * 1.45f; // generous: a thumb between the two still hits one
        if (da > reach && db > reach) return 0;
        return da <= db ? A : B;
    }

    private boolean near(float x, float y, float cx, float cy, float r) { return Math.hypot(x - cx, y - cy) < r; }

    private int[] capture(float x, float y) {
        float tr = tbR * 1.6f;
        if (near(x, y, gearX, tbY, tr)) return new int[] { CTRL_NONE, GEAR };
        if (openMap != null && near(x, y, mapX, tbY, tr)) return new int[] { CTRL_NONE, MAP };
        if (near(x, y, zoomX, tbY, tr)) return new int[] { CTRL_NONE, ZOOM };
        if (near(x, y, ffX, tbY, tr)) return new int[] { CTRL_NONE, FF };
        float pad = startRect.height() * 0.5f;
        if (x >= startRect.left - pad && x <= startRect.right + pad && y >= startRect.top - pad && y <= startRect.bottom + pad)
            return new int[] { CTRL_NONE, START };
        if (near(x, y, dpadX, dpadY, dpadR * 1.4f)) return new int[] { CTRL_DPAD, dpadMask(x, y) };
        int f = faceMask(x, y);
        if (f != 0) return new int[] { CTRL_FACE, f };
        if (!overlay) {
            // loose fallback in the portrait panel: the left half steers, the right half jumps
            if (y > tbY + tbR * 1.5f) return x < getWidth() / 2f ? new int[] { CTRL_DPAD, dpadMask(x, y) } : new int[] { CTRL_FACE, A };
        }
        return new int[] { CTRL_NONE, 0 };
    }

    private void update(int[] p, float x, float y) {
        if (p[0] == CTRL_DPAD) p[1] = dpadMask(x, y);
        else if (p[0] == CTRL_FACE) {
            int m = faceMask(x, y);
            if (m != 0) p[1] = m; // slide between A and B, keep the last one when drifting off
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked(), idx = e.getActionIndex();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int[] p = capture(e.getX(idx), e.getY(idx));
                if (overlay && p[1] == 0 && p[0] == CTRL_NONE && pointers.size() == 0 && action == MotionEvent.ACTION_DOWN)
                    return false; // landscape: a touch that hits nothing goes to the game
                pointers.put(e.getPointerId(idx), p);
                if (p[1] == FF) {
                    ffDownAt = SystemClock.uptimeMillis();
                    host.setFastForwardHeld(true);
                }
                break;
            }
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < e.getPointerCount(); i++) {
                    int[] p = pointers.get(e.getPointerId(i));
                    if (p != null) update(p, e.getX(i), e.getY(i));
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                int[] p = pointers.get(e.getPointerId(idx));
                pointers.remove(e.getPointerId(idx));
                if (p != null) {
                    if (p[1] == GEAR) host.openSettings();
                    else if (p[1] == MAP && openMap != null) openMap.run();
                    else if (p[1] == ZOOM) host.cycleZoom();
                    else if (p[1] == FF) {
                        host.setFastForwardHeld(false);
                        if (SystemClock.uptimeMillis() - ffDownAt < FF_TAP_MS) host.toggleFastForward();
                    }
                    if ((p[1] & TOOLBAR) != 0) postDelayed(poll, 60); // show the new state soon
                }
                break;
            }
            case MotionEvent.ACTION_CANCEL:
                if (anyHeld(FF)) host.setFastForwardHeld(false);
                pointers.clear();
                break;
        }
        int newMask = 0;
        for (int i = 0; i < pointers.size(); i++) newMask |= pointers.valueAt(i)[1];
        if (newMask != mask) {
            if (haptics && (newMask & ~mask) != 0)
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
            boolean game = (newMask & ~TOOLBAR) != (mask & ~TOOLBAR);
            mask = newMask;
            if (game) send();
            invalidate();
        }
        return true;
    }

    private boolean anyHeld(int bit) {
        for (int i = 0; i < pointers.size(); i++) if (pointers.valueAt(i)[1] == bit) return true;
        return false;
    }

    private void send() {
        try {
            host.setButtons(mask & ~TOOLBAR);
        } catch (UnsatisfiedLinkError ignored) {
        }
    }

    /** let go of everything (layout change, pause, settings opened) */
    public void release() {
        boolean ff = anyHeld(FF);
        pointers.clear();
        mask = 0;
        try {
            if (ff) host.setFastForwardHeld(false);
        } catch (UnsatisfiedLinkError ignored) {
        }
        send();
        invalidate();
    }

    // ---- drawing
    private int col(int rgb, float a) {
        return Color.argb((int) (255 * Math.min(1f, a * opacity)), Color.red(rgb), Color.green(rgb), Color.blue(rgb));
    }

    @Override
    protected void onDraw(Canvas c) {
        // the toolbar stays findable at a low overlay opacity
        float op = opacity;
        opacity = Math.max(opacity, 0.6f);
        drawGear(c, (mask & GEAR) != 0);
        if (openMap != null) drawMap(c, (mask & MAP) != 0);
        drawZoom(c, (mask & ZOOM) != 0);
        drawFF(c, (mask & FF) != 0);
        opacity = op;

        // d-pad: rounded cross in a round well, each arm lit separately
        float arm = dpadR * 0.36f;
        fill.setColor(col(WELL, 0.9f));
        c.drawCircle(dpadX, dpadY, dpadR * 1.08f, fill);
        int[][] arms = { { UP, 0, -1 }, { DOWN, 0, 1 }, { LEFT, -1, 0 }, { RIGHT, 1, 0 } };
        for (int[] a : arms) {
            boolean on = (mask & a[0]) != 0;
            fill.setColor(col(on ? LIT : BASE, 1f));
            float cx = dpadX + a[1] * dpadR * 0.55f, cy = dpadY + a[2] * dpadR * 0.55f;
            float hw = a[1] != 0 ? dpadR * 0.47f : arm, hh = a[2] != 0 ? dpadR * 0.47f : arm;
            c.drawRoundRect(cx - hw, cy - hh, cx + hw, cy + hh, arm * 0.35f, arm * 0.35f, fill);
            fill.setColor(col(on ? Color.WHITE : EDGE, 0.8f));
            float tx = dpadX + a[1] * dpadR * 0.72f, ty = dpadY + a[2] * dpadR * 0.72f, s = arm * 0.45f;
            path.reset();
            path.moveTo(tx + a[1] * s, ty + a[2] * s);
            path.lineTo(tx - a[1] * s * 0.6f + a[2] * s, ty - a[2] * s * 0.6f + a[1] * s);
            path.lineTo(tx - a[1] * s * 0.6f - a[2] * s, ty - a[2] * s * 0.6f - a[1] * s);
            path.close();
            c.drawPath(path, fill);
        }
        fill.setColor(col(BASE, 1f));
        c.drawRect(dpadX - arm, dpadY - arm, dpadX + arm, dpadY + arm, fill);

        // A and B: tinted rings, letter with the action under it
        drawFace(c, aX, aY, "A", "JUMP", TINT_A, (mask & A) != 0);
        drawFace(c, bX, bY, "B", "JUMP", TINT_B, (mask & B) != 0);

        // START pill
        boolean on = (mask & START) != 0;
        fill.setColor(col(on ? LIT : BASE, 1f));
        float rad = startRect.height() / 2;
        c.drawRoundRect(startRect, rad, rad, fill);
        text.setTextSize(startRect.height() * 0.5f);
        text.setColor(col(EDGE, 1f));
        c.drawText("START", startRect.centerX(), startRect.centerY() - (text.descent() + text.ascent()) / 2, text);
    }

    private void drawFace(Canvas c, float x, float y, String letter, String label, int tint, boolean on) {
        fill.setColor(col(on ? tint : BASE, 1f));
        c.drawCircle(x, y, btnR, fill);
        stroke.setColor(col(tint, 0.95f));
        c.drawCircle(x, y, btnR, stroke);
        text.setColor(col(on ? Color.WHITE : tint, 1f));
        text.setTextSize(btnR * 0.78f);
        c.drawText(letter, x, y - btnR * 0.05f, text);
        text.setTextSize(btnR * 0.3f);
        text.setColor(col(on ? Color.WHITE : EDGE, 0.9f));
        c.drawText(label, x, y + btnR * 0.55f, text);
    }

    private void drawGear(Canvas c, boolean on) {
        fill.setColor(col(on ? LIT : BASE, 1f));
        c.drawCircle(gearX, tbY, tbR, fill);
        fill.setColor(col(EDGE, 0.9f));
        float rOut = tbR * 0.68f, tooth = tbR * 0.16f;
        for (int i = 0; i < 8; i++) {
            double a = Math.PI * 2 * i / 8;
            c.drawCircle(gearX + (float) Math.cos(a) * rOut, tbY + (float) Math.sin(a) * rOut, tooth, fill);
        }
        c.drawCircle(gearX, tbY, rOut * 0.95f, fill);
        fill.setColor(col(on ? LIT : BASE, 1f));
        c.drawCircle(gearX, tbY, tbR * 0.42f * 0.7f, fill);
    }

    /** a folded map: three panels */
    private void drawMap(Canvas c, boolean on) {
        int base = on ? LIT : BASE;
        fill.setColor(col(base, 1f));
        c.drawCircle(mapX, tbY, tbR, fill);
        float w = tbR * 1.15f, h = tbR * 0.9f, l = mapX - w / 2, t = tbY - h / 2;
        float[] xs = { l, l + w / 3, l + 2 * w / 3, l + w };
        float dy = h * 0.12f;
        path.reset();
        path.moveTo(xs[0], t + dy);
        path.lineTo(xs[1], t);
        path.lineTo(xs[2], t + dy);
        path.lineTo(xs[3], t);
        path.lineTo(xs[3], t + h - dy);
        path.lineTo(xs[2], t + h);
        path.lineTo(xs[1], t + h - dy);
        path.lineTo(xs[0], t + h);
        path.close();
        fill.setColor(col(EDGE, 0.92f));
        c.drawPath(path, fill);
        float sw = stroke.getStrokeWidth();
        stroke.setStrokeWidth(Math.max(1.5f, tbR * 0.06f));
        stroke.setColor(col(base, 1f));
        c.drawLine(xs[1], t, xs[1], t + h - dy, stroke);
        c.drawLine(xs[2], t + dy, xs[2], t + h, stroke);
        stroke.setStrokeWidth(sw);
    }

    /** magnifier with a minus (zoom out); the level as dots under it */
    private void drawZoom(Canvas c, boolean on) {
        int level = (state >> 8) & 15, levels = Math.max(1, host.zoomLevels());
        fill.setColor(col(on || level > 0 ? LIT : BASE, 1f));
        c.drawCircle(zoomX, tbY, tbR, fill);
        float lr = tbR * 0.34f, lx = zoomX - tbR * 0.1f, ly = tbY - tbR * 0.1f;
        float sw = stroke.getStrokeWidth();
        stroke.setStrokeWidth(Math.max(2f, tbR * 0.13f));
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setColor(col(on || level > 0 ? Color.WHITE : EDGE, 0.95f));
        c.drawCircle(lx, ly, lr, stroke);
        float d = lr * 0.7071f;
        c.drawLine(lx + d, ly + d, lx + d + tbR * 0.3f, ly + d + tbR * 0.3f, stroke);
        c.drawLine(lx - lr * 0.5f, ly, lx + lr * 0.5f, ly, stroke);
        stroke.setStrokeCap(Paint.Cap.BUTT);
        stroke.setStrokeWidth(sw);
        int dots = levels - 1;
        float dr = tbR * 0.11f, dy = tbY + tbR + dr * 2.2f;
        for (int i = 0; i < dots; i++) {
            float dx = zoomX + (i - (dots - 1) / 2f) * dr * 3f;
            if (i < level) {
                fill.setColor(col(LIT, 1f));
                c.drawCircle(dx, dy, dr, fill);
            } else {
                stroke.setColor(col(EDGE, 0.6f));
                c.drawCircle(dx, dy, dr, stroke);
            }
        }
    }

    /** two triangles; lit while running, with the speed under it; a gold ring while toggled on */
    private void drawFF(Canvas c, boolean on) {
        boolean active = on || (state & STATE_FF_ACTIVE) != 0, toggled = (state & STATE_FF_TOGGLED) != 0;
        fill.setColor(col(active ? LIT : BASE, 1f));
        c.drawCircle(ffX, tbY, tbR, fill);
        if (toggled) {
            stroke.setColor(col(ACCENT, 1f));
            c.drawCircle(ffX, tbY, tbR, stroke);
        }
        fill.setColor(col(active ? Color.WHITE : EDGE, 0.95f));
        float s = tbR * 0.42f;
        for (int i = 0; i < 2; i++) {
            float ox = ffX - s * 0.95f + i * s * 0.95f;
            path.reset();
            path.moveTo(ox, tbY - s);
            path.lineTo(ox + s, tbY);
            path.lineTo(ox, tbY + s);
            path.close();
            c.drawPath(path, fill);
        }
        if (active || toggled) {
            int speed = (state >> 12) & 15;
            text.setTextSize(tbR * 0.62f);
            text.setColor(col(toggled ? ACCENT : LIT, 1f));
            c.drawText((speed > 0 ? speed + "x" : "") + (toggled ? " ON" : ""), ffX, tbY + tbR + text.getTextSize() * 1.05f, text);
        }
    }
}

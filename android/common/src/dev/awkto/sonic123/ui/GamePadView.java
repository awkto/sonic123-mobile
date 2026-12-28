// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.SparseArray;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/**
 * On-screen controls shared by both games (#24), in the look of our Sonic CD and Sonic Mania apps.
 *
 * Game buttons: an 8-way d-pad in a round well (left) and one big JUMP button (right; in S1/S2 every face button jumps,
 * in S3&K too). S3&K adds a smaller SUPER button (A.I.R.'s Y: Super transform in mid-air, or cancel it). An optional
 * second jump button (B) for two-thumb players sits left of JUMP (setting, off by default). Down + jump (spin dash)
 * works by holding the d-pad's lower half with the left thumb and tapping JUMP with the right.
 *
 * Utility row (small, the same in both apps): zoom out (dots show the level; only when the host has
 * zoom levels: S1/S2, not S3&K, #22), a reserved slot for
 * the character swap (#12, shown only when the host provides it), START (pause) and fast-forward. Fast-forward: fast only
 * while held (#34: no long press / double tap that keeps it on).
 *
 * Contextual: a SKIP pill while the end-of-act sequence can be skipped (host state bit).
 *
 * Sonic CD (TimeFlash) adds its time buttons in a row above JUMP, following the slot's time travel mode (host.timeButtons()):
 * Free: PAST / NOW / FUTURE, Rings and Modern: BACK / AHEAD, Classic: none (the time posts travel), the game's menus: BACK. They
 * carry the game's own time post sprites as icons (host.timeIcon()).
 *
 * Portrait: the panel under the 4:3 game picture (dark background, opaque). Landscape: a transparent overlay over the
 * full-screen game, the utility row at the top centre (clear of the HUD); touches that hit no control fall through.
 * Multitouch; a finger can slide over the d-pad and between the face buttons. The held game buttons go to the host as a
 * bitmask; the host is polled a few times a second for the fast-forward, zoom and skip state.
 */
public class GamePadView extends View {
    /** game buttons, the same bits as S123TouchBits in the RSDKv4 engine (S123Android.hpp); SUPER only in S3&K */
    public static final int UP = 1, DOWN = 2, LEFT = 4, RIGHT = 8, A = 16, B = 32, START = 64, SUPER = 128;
    /** Sonic CD's time buttons (TimeFlash's X / Y / B) */
    public static final int PAST = 256, PRESENT = 512, FUTURE = 1024;
    /** host.timeButtons(): none, Free, Rings, Modern, the game's menus */
    public static final int TIME_NONE = 0, TIME_FREE = 1, TIME_RINGS = 2, TIME_MODERN = 3, TIME_MENU = 4;
    /** host state bits: fast-forward running / toggled on, a skippable act end runs; zoom level in bits 8..11, fast-forward
     *  speed in bits 12..15 */
    public static final int STATE_FF_ACTIVE = 1, STATE_FF_TOGGLED = 2, STATE_SKIPPABLE = 4;
    /** host state bit (bit 20): a boss fight holds the zoom at 1x, so the zoom button is hidden (BossZoom) */
    public static final int STATE_ZOOM_LOCKED = 1 << 20;

    // utility buttons (never sent as game buttons)
    private static final int GEAR = 1 << 30, MAP = 1 << 29, ZOOM = 1 << 28, FF = 1 << 27, SWAP = 1 << 26, SKIP = 1 << 25, POCKET = 1 << 24;
    private static final int UTILITY = GEAR | MAP | ZOOM | FF | SWAP | SKIP | POCKET;
    private static final int CTRL_NONE = 0, CTRL_DPAD = 1, CTRL_FACE = 2;

    public interface Host {
        void setButtons(int mask);
        void setFastForwardHeld(boolean held);
        /** flips the engine's fast-forward toggle; only used to turn off a toggle left on (e.g. by a test argument), #34 */
        void toggleFastForward();
        /** next zoom level (only called when zoomLevels() > 1) */
        default void cycleZoom() {}
        /** STATE_* bits | zoom level << 8 | fast-forward speed << 12 */
        int state();
        /** number of zoom levels (the button shows level - 1 dots); 1 or less: no zoom button (S3&K, #22) */
        default int zoomLevels() { return 1; }
        void openSettings();
        /** the Skip pill was tapped */
        void requestSkip();
        /** S3&K: show the SUPER button */
        boolean hasSuper();
        /** Sonic CD: which time buttons to show (TIME_*), polled with state() */
        default int timeButtons() { return TIME_NONE; }
        /** START was pressed: true = the host took it (it opens its own pause sheet) and the engine never sees it */
        default boolean onStart() { return false; }
        /** Sonic CD: the time post sprite for a time button (PAST / FUTURE), or null */
        default android.graphics.Bitmap timeIcon(int button) { return null; }
    }

    private final Host host;

    private int zoomLevels = -1; // host.zoomLevels() as laid out (polled: it can change with the scene); -1 = not read yet
    private boolean hasZoom() {
        if (zoomLevels < 0) zoomLevels = host.zoomLevels();
        return zoomLevels > 1;
    }
    /** the zoom button is shown and works: not while a boss fight holds the zoom at 1x */
    private boolean zoomUsable() { return hasZoom() && (state & STATE_ZOOM_LOCKED) == 0; }
    private final boolean overlay;
    private Runnable openMap, swap, usePocket;
    private int pocketHeld;
    /** the shields of Sonic Mania's pocket: blue, bubble, fire, lightning */
    private static final int[] SHIELDS = { 0, Color.rgb(90, 140, 230), Color.rgb(110, 210, 230), Color.rgb(240, 120, 50), Color.rgb(240, 215, 80) };
    private float scale = 1f, overlayOpacity = 0.6f;
    private boolean haptics = true, secondJump = false, hasSuper;
    private int state;
    private int timeMode = TIME_NONE;
    private final RectF[] timeRect = { new RectF(), new RectF(), new RectF() };
    private final int[] timeBit = new int[3];
    private final String[] timeLabel = new String[3], timeSub = new String[3];
    private int timeCount;
    private final android.graphics.Rect src = new android.graphics.Rect();
    private final RectF dst = new RectF();

    // geometry in px
    private float dpadX, dpadY, dpadR;
    private float jumpX, jumpY, jumpR, bX, bY, bR, superX, superY, superR, pocketX, pocketY, pocketR;
    private final RectF startRect = new RectF(), skipRect = new RectF();
    private float tbY, tbR, gearX, mapX, zoomX, swapX, swapY, swapR, ffX;
    private float opacity = 1f;

    private final SparseArray<int[]> pointers = new SparseArray<>(); // pointer id -> {control, mask}
    private int mask;
    private boolean startEaten; // the host took this START press (its pause sheet), the game gets none of it

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    // palette (as the sister apps' pads)
    private static final int BASE = Color.rgb(62, 64, 84), LIT = Color.rgb(140, 150, 230), EDGE = Color.rgb(205, 205, 225),
            WELL = Color.rgb(36, 38, 52), TINT_A = Color.rgb(90, 190, 110), TINT_B = Color.rgb(225, 95, 95),
            ACCENT = Color.rgb(255, 196, 41), ON_ACCENT = Color.rgb(34, 22, 0);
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
            int tm;
            try {
                tm = host.timeButtons();
            } catch (UnsatisfiedLinkError e) {
                tm = TIME_NONE;
            }
            if (tm != timeMode) {
                timeMode = tm;
                relayout();
            }
            boolean hs;
            try {
                hs = host.hasSuper();
            } catch (UnsatisfiedLinkError e) {
                hs = hasSuper;
            }
            if (hs != hasSuper) {
                hasSuper = hs;
                relayout();
            }
            int zl;
            try {
                zl = host.zoomLevels();
            } catch (UnsatisfiedLinkError e) {
                zl = zoomLevels;
            }
            if (zl != zoomLevels) { // the zoom button comes and goes with the scene (Sonic Mania: acts only)
                zoomLevels = zl;
                relayout();
            }
            if (s != state) {
                state = s;
                invalidate();
            }
            postDelayed(this, 150);
        }
    };

    public GamePadView(Context c, Host host, boolean overlay) {
        super(c);
        this.host = host;
        this.overlay = overlay;
        this.hasSuper = host.hasSuper();
        stroke.setStyle(Paint.Style.STROKE);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        setHapticFeedbackEnabled(true);
        if (!overlay) setBackgroundColor(PANEL_BG);
    }

    public boolean isOverlay() { return overlay; }

    // ---- the "Touch controls" setting (MenuPrefs.TOUCH): off = the pad is gone, whatever visibility the game asks for
    private static final java.util.Set<GamePadView> attached = new java.util.concurrent.CopyOnWriteArraySet<>();
    private int wanted = VISIBLE;
    private boolean off;

    /** the controls are turned off in the settings (the portrait picture takes the middle of the screen then) */
    public boolean isOff() { return off; }

    /** the setting changed in this process, on any thread (the pause pages' bridge) */
    public static void touchChanged() {
        for (GamePadView v : attached) v.post(v::readOff);
    }

    private void readOff() {
        boolean o = dev.awkto.sonic123.menu.MenuPrefs.get(getContext(), dev.awkto.sonic123.menu.MenuPrefs.TOUCH) == 0;
        if (o == off) return;
        off = o;
        if (off) release();
        super.setVisibility(off ? GONE : wanted);
        requestLayout();
    }

    @Override
    public void setVisibility(int v) {
        wanted = v;
        super.setVisibility(off ? GONE : v);
    }

    /** control size (0.8 .. 1.2), the landscape overlay's opacity (0..1), haptic ticks, the optional second jump button */
    public void setStyle(float scale, float overlayOpacity, boolean haptics, boolean secondJump) {
        this.scale = scale;
        this.overlayOpacity = overlayOpacity;
        this.haptics = haptics;
        this.secondJump = secondJump;
        readOff();
        relayout();
    }

    /** the level map button (null: hidden) */
    public void setOpenMap(Runnable r) {
        openMap = r;
        relayout();
    }

    /** the character swap button (#12; null: hidden, e.g. when not playing Sonic & Tails) */
    public void setSwap(Runnable r) {
        swap = r;
        relayout();
    }

    /** the pocket button of Sonic Mania and Sonic 3 & Knuckles (null: hidden, the feature is off). held: the shield in it, 0 = empty: the button stays in its
     *  place, dimmed, so the others never move while playing */
    public void setPocket(Runnable use, int held) {
        boolean moved = (use == null) != (usePocket == null);
        usePocket = use;
        pocketHeld = held > 0 && held < SHIELDS.length ? held : 0;
        if (moved) relayout();
        else invalidate();
    }

    private void relayout() {
        if (getWidth() > 0) layoutControls(getWidth(), getHeight());
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached.add(this);
        readOff();
        removeCallbacks(poll);
        post(poll);
    }

    @Override
    protected void onDetachedFromWindow() {
        attached.remove(this);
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
        float cy;
        if (!overlay) {
            // portrait panel: utility row at the top, d-pad and jump in the middle of what is left
            tbR = u * 0.05f;
            tbY = Math.max(tbR * 1.9f, Math.min(h * 0.1f, tbR * 2.6f));
            float rest = tbY + tbR * 1.5f;
            cy = rest + (h - rest) * 0.5f;
            dpadR = u * 0.2f * scale;
            dpadX = Math.max(dpadR * 1.15f, w * 0.25f);
            jumpR = u * 0.125f * scale;
            jumpX = w - Math.max(jumpR * 1.45f, w * 0.2f);
        } else {
            // landscape overlay: d-pad bottom left, jump bottom right, utility row along the top centre
            tbR = u * 0.045f;
            tbY = tbR * 1.9f;
            dpadR = u * 0.2f * scale;
            dpadX = Math.max(dpadR * 1.25f, w * 0.12f);
            cy = h - Math.max(dpadR * 1.3f, h * 0.32f);
            jumpR = u * 0.12f * scale;
            jumpX = w - Math.max(jumpR * 1.6f, w * 0.1f);
        }
        dpadY = cy;
        jumpY = cy + jumpR * 0.15f;
        // the second jump left of JUMP and a little lower, SUPER and the swap above JUMP, all smaller
        bR = jumpR * 0.72f;
        bX = jumpX - jumpR * 1.85f;
        bY = jumpY + jumpR * 0.45f;
        superR = jumpR * 0.55f;
        superX = jumpX - jumpR * 1.2f;
        superY = jumpY - jumpR * 1.35f;
        if (!secondJump) superX = jumpX - jumpR * 1.05f;
        // the character swap sits at the Y position (above and left of JUMP), as in Sonic Mania; SUPER (S3&K) to its right,
        // above JUMP, with or without a swap button (#124: further left it was too close to the d-pad)
        swapR = superR * 1.1f;
        swapX = superX - jumpR * 0.12f;
        swapY = superY - jumpR * 0.12f;
        superX = swapX + swapR * 2.4f;
        superY = jumpY - jumpR * 1.7f;
        // the pocket: in SUPER's place where there is none (Mania); else (S3&K) in the swap's place, or with a swap too above
        // the two, a triangle; a panel too low for that has it left of the swap
        pocketR = superR;
        pocketX = superX;
        pocketY = superY;
        if (hasSuper) {
            pocketX = swap == null ? swapX : (swapX + superX) / 2f;
            pocketY = swap == null ? swapY : superY - superR * 2.25f;
            if (pocketY - pocketR < tbY + tbR * 1.4f) {
                pocketX = swapX - swapR * 2.25f;
                pocketY = swapY + swapR * 0.5f;
            }
        }
        regroupFaceButtons(w);

        // utility row: gear, map, zoom, START pill, fast-forward (the swap button is by JUMP, at the Y position)
        float step = tbR * 2.45f, sw = u * (overlay ? 0.075f : 0.095f), sh = u * 0.03f;
        float rowW = step * ((hasZoom() ? 1 : 0)) + tbR * 1.4f + sw * 2 + tbR * 1.4f + tbR;
        float x = overlay ? w / 2f - rowW / 2f + tbR : tbR * 1.6f;
        zoomX = x;
        if (hasZoom()) x += step;
        float startCx = overlay ? x - tbR + tbR * 0.4f + sw : (x - tbR + (w - tbR * 1.6f - tbR)) / 2f;
        startRect.set(startCx - sw, tbY - sh, startCx + sw, tbY + sh);
        ffX = overlay ? startRect.right + tbR * 1.4f : w - tbR * 1.6f;
        layoutTime();
        // SKIP pill, centred under the utility row
        float kw = u * 0.13f, kh = u * 0.035f, ky = tbY + tbR * (overlay ? 2.7f : 2.9f);
        skipRect.set(w / 2f - kw, ky - kh, w / 2f + kw, ky + kh);
        stroke.setStrokeWidth(Math.max(2f, u * 0.006f));
    }

    /**
     * The right-hand cluster re-lays out whenever a button is not there (no second jump, no SUPER, no swap): JUMP alone moves to the
     * middle of the right-hand area and grows (1.3x); two or three buttons are re-centred as a group. Sonic CD's time buttons
     * keep their own row above JUMP, so a pad with those is left as it is.
     */
    private void regroupFaceButtons(int w) {
        if (timeMode != TIME_NONE) return;
        float areaL = dpadX + dpadR, areaR = w - jumpR * 0.25f;
        if (overlay) areaL = Math.max(areaL, w / 2f); // landscape: the right-hand area is the right half of the screen
        float cx = (areaL + w) / 2f;
        boolean b = secondJump, sp = hasSuper, sw = swap != null, pk = usePocket != null;
        if (!b && !sp && !sw && !pk) {
            jumpR *= 1.3f;
            jumpX = Math.min(cx, w - jumpR * 1.1f);
            return;
        }
        float lo = jumpX - jumpR, hi = jumpX + jumpR;
        if (b) { lo = Math.min(lo, bX - bR); hi = Math.max(hi, bX + bR); }
        if (sp) { lo = Math.min(lo, superX - superR); hi = Math.max(hi, superX + superR); }
        if (sw) { lo = Math.min(lo, swapX - swapR); hi = Math.max(hi, swapX + swapR); }
        if (pk) { lo = Math.min(lo, pocketX - pocketR); hi = Math.max(hi, pocketX + pocketR); }
        float d = cx - (lo + hi) / 2f;
        if (hi + d > areaR) d = areaR - hi;
        if (lo + d < areaL) d = areaL - lo;
        jumpX += d;
        bX += d;
        superX += d;
        swapX += d;
        pocketX += d;
    }

    /** Sonic CD's time buttons: a row above JUMP, right-aligned with it */
    private void layoutTime() {
        timeCount = 0;
        switch (timeMode) {
            case TIME_FREE:
                setTime(PAST, "PAST", "X");
                setTime(PRESENT, "NOW", "Y");
                setTime(FUTURE, "FUTURE", "B");
                break;
            case TIME_RINGS:
                setTime(PAST, "BACK", "10 rings");
                setTime(FUTURE, "AHEAD", "10 rings");
                break;
            case TIME_MODERN:
                setTime(PAST, "BACK", "arm, run");
                setTime(FUTURE, "AHEAD", "arm, run");
                break;
            case TIME_MENU:
                setTime(FUTURE, "BACK", null);
                break;
            default:
                break;
        }
        if (timeCount == 0) return;
        float bw = jumpR * 1.0f, bh = jumpR * 0.95f, gap = jumpR * 0.14f;
        float right = Math.min(getWidth() - jumpR * 0.25f, jumpX + jumpR * 1.1f);
        float bottom = jumpY - jumpR * 1.35f;
        for (int i = timeCount - 1, k = 0; i >= 0; i--, k++) {
            float r = right - k * (bw + gap);
            timeRect[i].set(r - bw, bottom - bh, r, bottom);
        }
    }

    private void setTime(int bit, String label, String sub) {
        timeBit[timeCount] = bit;
        timeLabel[timeCount] = label;
        timeSub[timeCount] = sub;
        timeCount++;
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

    /** the nearest face button within reach (generous: a thumb between two still hits one) */
    private int faceMask(float x, float y) {
        int best = 0;
        float bestD = Float.MAX_VALUE;
        float d = (float) Math.hypot(x - jumpX, y - jumpY) / jumpR;
        if (d < 1.4f) { best = A; bestD = d; }
        if (secondJump) {
            d = (float) Math.hypot(x - bX, y - bY) / bR;
            if (d < 1.35f && d < bestD) { best = B; bestD = d; }
        }
        if (hasSuper) {
            d = (float) Math.hypot(x - superX, y - superY) / superR;
            if (d < 1.35f && d < bestD) best = SUPER;
        }
        return best;
    }

    private boolean near(float x, float y, float cx, float cy, float r) { return Math.hypot(x - cx, y - cy) < r; }

    private static boolean inRect(RectF r, float x, float y, float pad) {
        return x >= r.left - pad && x <= r.right + pad && y >= r.top - pad && y <= r.bottom + pad;
    }

    private int[] capture(float x, float y) {
        float tr = tbR * 1.25f;
        if (zoomUsable() && near(x, y, zoomX, tbY, tr)) return new int[] { CTRL_NONE, ZOOM };
        if (swap != null && near(x, y, swapX, swapY, swapR * 1.3f)) return new int[] { CTRL_NONE, SWAP };
        if (usePocket != null && near(x, y, pocketX, pocketY, pocketR * 1.25f)) return new int[] { CTRL_NONE, POCKET };
        if (near(x, y, ffX, tbY, tr)) return new int[] { CTRL_NONE, FF };
        if (inRect(startRect, x, y, startRect.height() * 0.4f)) return new int[] { CTRL_NONE, START };
        if ((state & STATE_SKIPPABLE) != 0 && inRect(skipRect, x, y, skipRect.height() * 0.4f)) return new int[] { CTRL_NONE, SKIP };
        for (int i = 0; i < timeCount; i++)
            if (inRect(timeRect[i], x, y, timeRect[i].height() * 0.08f)) return new int[] { CTRL_NONE, timeBit[i] };
        if (near(x, y, dpadX, dpadY, dpadR * 1.4f)) return new int[] { CTRL_DPAD, dpadMask(x, y) };
        int f = faceMask(x, y);
        if (f != 0) return new int[] { CTRL_FACE, f };
        if (!overlay && y > tbY + tbR * 1.5f) {
            // loose fallback in the portrait panel: the left half steers, the right half jumps
            return x < getWidth() / 2f ? new int[] { CTRL_DPAD, dpadMask(x, y) } : new int[] { CTRL_FACE, A };
        }
        return new int[] { CTRL_NONE, 0 };
    }

    private void update(int[] p, float x, float y) {
        if (p[0] == CTRL_DPAD) p[1] = dpadMask(x, y);
        else if (p[0] == CTRL_FACE) {
            int m = faceMask(x, y);
            if (m != 0) p[1] = m; // slide between face buttons, keep the last one when drifting off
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
                if (p[1] == POCKET && usePocket != null && pocketHeld != 0) usePocket.run(); // on the press: it is needed in the middle of a jump
                if (p[1] == FF) {
                    // #34: fast only while held; a toggle left on (nothing on Android sets one now) goes off
                    if ((state & STATE_FF_TOGGLED) != 0) host.toggleFastForward();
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
                    if (p[1] == ZOOM && zoomUsable()) host.cycleZoom();
                    else if (p[1] == SWAP && swap != null) swap.run();
                    else if (p[1] == SKIP) host.requestSkip();
                    else if (p[1] == FF && !anyHeld(FF)) host.setFastForwardHeld(false);
                    if ((p[1] & UTILITY) != 0) postDelayed(poll, 60); // show the new state soon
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
            boolean game = (newMask & ~UTILITY) != (mask & ~UTILITY);
            if ((newMask & START) != 0 && (mask & START) == 0) startEaten = host.onStart();
            else if ((newMask & START) == 0) startEaten = false;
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
            host.setButtons(mask & ~UTILITY & ~(startEaten ? START : 0));
        } catch (UnsatisfiedLinkError ignored) {
        }
    }

    /** let go of everything (layout change, pause, settings opened) */
    public void release() {
        boolean ff = anyHeld(FF);
        pointers.clear();
        mask = 0;
        startEaten = false;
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
        // the utility row stays findable at a low overlay opacity
        float op = opacity;
        opacity = Math.max(opacity, 0.6f);
        if (zoomUsable()) drawZoom(c, (mask & ZOOM) != 0);
        if (swap != null) drawSwap(c, (mask & SWAP) != 0);
        drawStart(c, (mask & START) != 0);
        drawFF(c, (mask & FF) != 0);
        if ((state & STATE_SKIPPABLE) != 0) drawSkip(c, (mask & SKIP) != 0);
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

        // Sonic CD's time buttons
        for (int i = 0; i < timeCount; i++) drawTime(c, i, (mask & timeBit[i]) != 0);

        // face buttons: tinted rings
        drawFace(c, jumpX, jumpY, jumpR, "JUMP", null, TINT_A, (mask & A) != 0);
        if (secondJump) drawFace(c, bX, bY, bR, "B", "JUMP", TINT_B, (mask & B) != 0);
        if (usePocket != null) drawPocket(c, (mask & POCKET) != 0);
        if (hasSuper) drawFace(c, superX, superY, superR, "SUPER", null, ACCENT, (mask & SUPER) != 0);
    }

    private void drawFace(Canvas c, float x, float y, float r, String title, String label, int tint, boolean on) {
        fill.setColor(col(on ? tint : BASE, 1f));
        c.drawCircle(x, y, r, fill);
        stroke.setColor(col(tint, 0.95f));
        c.drawCircle(x, y, r, stroke);
        text.setColor(col(on ? Color.WHITE : tint, 1f));
        if (label == null) {
            text.setTextSize(r * (title.length() > 4 ? 0.36f : 0.42f));
            text.setLetterSpacing(0.06f);
            c.drawText(title, x, y - (text.descent() + text.ascent()) / 2, text);
            text.setLetterSpacing(0f);
        } else {
            text.setTextSize(r * 0.78f);
            c.drawText(title, x, y - r * 0.05f, text);
            text.setTextSize(r * 0.3f);
            text.setColor(col(on ? Color.WHITE : EDGE, 0.9f));
            c.drawText(label, x, y + r * 0.55f, text);
        }
    }

    private static final int TIME_TINT = Color.rgb(200, 156, 255);

    private void drawTime(Canvas c, int i, boolean on) {
        RectF r = timeRect[i];
        float rad = r.height() * 0.28f;
        fill.setColor(col(on ? TIME_TINT : BASE, 1f));
        c.drawRoundRect(r, rad, rad, fill);
        stroke.setColor(col(TIME_TINT, 0.95f));
        c.drawRoundRect(r, rad, rad, stroke);
        android.graphics.Bitmap icon = null;
        try {
            icon = timeBit[i] == PAST || timeBit[i] == FUTURE ? host.timeIcon(timeBit[i]) : null;
        } catch (Exception ignored) {
        }
        float labelY = r.top + r.height() * (icon != null ? 0.66f : 0.5f);
        if (icon != null) { // the time post's sign (the top of the sprite) at a whole multiple, drawn without smoothing
            float ih = r.height() * 0.42f;
            int sh = Math.min(icon.getHeight(), Math.max(1, icon.getWidth() * 11 / 20));
            int k = Math.max(1, (int) (ih / sh));
            float w = icon.getWidth() * k, h = sh * k;
            if (w > r.width() * 0.9f) { w = r.width() * 0.9f; h = sh * w / icon.getWidth(); }
            src.set(0, 0, icon.getWidth(), sh);
            dst.set(r.centerX() - w / 2, r.top + r.height() * 0.06f, r.centerX() + w / 2, r.top + r.height() * 0.06f + h);
            Paint p = new Paint();
            p.setFilterBitmap(false);
            p.setAlpha((int) (255 * Math.min(1f, opacity)));
            c.drawBitmap(icon, src, dst, p);
        }
        text.setColor(col(on ? Color.WHITE : TIME_TINT, 1f));
        text.setTextSize(r.height() * (timeLabel[i].length() > 4 ? 0.2f : 0.23f));
        text.setLetterSpacing(0.04f);
        c.drawText(timeLabel[i], r.centerX(), labelY - (text.descent() + text.ascent()) / 2, text);
        text.setLetterSpacing(0f);
        if (timeSub[i] != null && icon == null) {
            text.setTextSize(r.height() * 0.14f);
            text.setColor(col(EDGE, 0.85f));
            c.drawText(timeSub[i], r.centerX(), r.bottom - r.height() * 0.1f, text);
        } else if (timeSub[i] != null) {
            text.setTextSize(r.height() * 0.13f);
            text.setColor(col(EDGE, 0.8f));
            c.drawText(timeSub[i], r.centerX(), r.bottom - r.height() * 0.07f, text);
        }
    }

    private void drawStart(Canvas c, boolean on) {
        fill.setColor(col(on ? LIT : BASE, 1f));
        float rad = startRect.height() / 2;
        c.drawRoundRect(startRect, rad, rad, fill);
        text.setTextSize(startRect.height() * 0.5f);
        text.setColor(col(EDGE, 1f));
        c.drawText("START", startRect.centerX(), startRect.centerY() - (text.descent() + text.ascent()) / 2, text);
    }

    private void drawSkip(Canvas c, boolean on) {
        fill.setColor(col(on ? Color.rgb(255, 214, 92) : ACCENT, 1f));
        float rad = skipRect.height() / 2;
        c.drawRoundRect(skipRect, rad, rad, fill);
        text.setTextSize(skipRect.height() * 0.5f);
        text.setColor(col(ON_ACCENT, 1f));
        c.drawText("SKIP  ▶▶", skipRect.centerX(), skipRect.centerY() - (text.descent() + text.ascent()) / 2, text);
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

    /** the pocket: a ball in the colour of the shield in it, dimmed while it is empty */
    private void drawPocket(Canvas c, boolean on) {
        float op = opacity;
        int tint = pocketHeld != 0 ? SHIELDS[pocketHeld] : EDGE;
        if (pocketHeld == 0) opacity *= 0.4f;
        fill.setColor(col(on && pocketHeld != 0 ? LIT : BASE, 1f));
        c.drawCircle(pocketX, pocketY, pocketR, fill);
        stroke.setColor(col(tint, 0.95f));
        c.drawCircle(pocketX, pocketY, pocketR, stroke);
        if (pocketHeld != 0) {
            fill.setColor(col(tint, 1f));
            c.drawCircle(pocketX, pocketY - pocketR * 0.2f, pocketR * 0.4f, fill);
            fill.setColor(col(Color.WHITE, 0.75f));
            c.drawCircle(pocketX - pocketR * 0.13f, pocketY - pocketR * 0.34f, pocketR * 0.1f, fill);
        }
        text.setColor(col(tint, 1f));
        text.setTextSize(pocketR * 0.3f);
        text.setLetterSpacing(0.04f);
        c.drawText("POCKET", pocketX, pocketY + pocketR * (pocketHeld != 0 ? 0.62f : 0.1f), text);
        text.setLetterSpacing(0f);
        opacity = op;
    }

    /** two arrows in a circle (character swap) */
    private void drawSwap(Canvas c, boolean on) {
        fill.setColor(col(on ? LIT : BASE, 1f));
        c.drawCircle(swapX, swapY, swapR, fill);
        stroke.setColor(col(EDGE, 0.95f));
        float sw = stroke.getStrokeWidth();
        stroke.setStrokeWidth(Math.max(2f, swapR * 0.07f));
        c.drawCircle(swapX, swapY, swapR, stroke);
        stroke.setStrokeWidth(Math.max(2f, swapR * 0.12f));
        float r = swapR * 0.45f;
        c.drawArc(swapX - r, swapY - r, swapX + r, swapY + r, 200, 140, false, stroke);
        c.drawArc(swapX - r, swapY - r, swapX + r, swapY + r, 20, 140, false, stroke);
        stroke.setStrokeWidth(sw);
        fill.setColor(col(EDGE, 0.95f));
        float s = swapR * 0.2f;
        path.reset(); // arrow heads at the arcs' ends
        path.moveTo(swapX + r + s, swapY - s * 0.2f);
        path.lineTo(swapX + r - s, swapY - s * 0.2f);
        path.lineTo(swapX + r, swapY + s);
        path.close();
        path.moveTo(swapX - r - s, swapY + s * 0.2f);
        path.lineTo(swapX - r + s, swapY + s * 0.2f);
        path.lineTo(swapX - r, swapY - s);
        path.close();
        c.drawPath(path, fill);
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

    /** two triangles; lit while running, with the speed under it (a gold ring and "ON" if a toggle is on) */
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

// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/** A bottom sheet over a dimmed screen (the mockup's .scrim / .sheet): "Who's playing?", the pause sheet, slot actions. */
public final class Sheet {
    public final FrameLayout scrim;
    public final LinearLayout body;
    private final ViewGroup parent;
    private Runnable onDismiss;
    private boolean closed;
    private java.util.function.BooleanSupplier interceptor;

    private final boolean scrimDismiss;

    public boolean dismissOnScrim() { return scrimDismiss; }

    public Sheet(MenuUi ui, ViewGroup parent, boolean dismissOnScrim) {
        this.parent = parent;
        this.scrimDismiss = dismissOnScrim;
        scrim = new FrameLayout(ui.c);
        scrim.setBackgroundColor(0xBC050814);
        scrim.setClickable(true);
        if (dismissOnScrim) scrim.setOnClickListener(v -> dismiss());
        body = ui.column();
        body.setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(22));
        body.setClickable(true);
        float r = ui.dp(24);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(MenuUi.PANEL);
        bg.setCornerRadii(new float[] { r, r, r, r, 0, 0, 0, 0 });
        View grab = new View(ui.c);
        grab.setBackground(ui.roundDp(MenuUi.LINE2, 3));
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(ui.dp(44), ui.dp(5));
        gp.gravity = Gravity.CENTER_HORIZONTAL;
        gp.bottomMargin = ui.dp(12);
        body.addView(grab, gp);
        ScrollView sv = new ScrollView(ui.c);
        sv.setBackground(bg);
        sv.setFillViewport(false);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(body);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        scrim.addView(sv, lp);
        // #29: over a game the sheet is in the decor view, which is edge to edge: keep it clear of shown system bars and the
        // cut-out (in the menu the parent has taken the insets already, so this pads nothing there)
        scrim.setOnApplyWindowInsetsListener((v, in) -> {
            android.graphics.Rect s = dev.awkto.sonic123.ui.FullScreen.safe(in, dev.awkto.sonic123.ui.FullScreen.active(v.getContext()));
            v.setPadding(s.left, s.top, s.right, s.bottom);
            return in;
        });
        // keep the sheet a readable width in landscape / on tablets
        final int maxW = ui.dp(560);
        scrim.addOnLayoutChangeListener((v, l, t, rr, b, ol, ot, or, ob) -> {
            int w = Math.min(rr - l, maxW);
            if (sv.getLayoutParams().width != w) {
                sv.getLayoutParams().width = w;
                sv.requestLayout();
            }
            int maxH = (b - t) * 92 / 100;
            if (sv.getHeight() > maxH) {
                sv.getLayoutParams().height = maxH;
                sv.requestLayout();
            }
        });
    }

    /** asked first when the sheet is dismissed (scrim, Back): true = handled (a page change), the sheet stays */
    public Sheet intercept(java.util.function.BooleanSupplier r) {
        interceptor = r;
        return this;
    }

    /** drop the page (everything under the grab handle) */
    public void clear() {
        while (body.getChildCount() > 1) body.removeViewAt(1);
    }

    /** change the page in place: same sheet, no exit or entry, the new content fades in quickly */
    public void swap(Runnable fill) {
        clear();
        fill.run();
        if (body.getParent() instanceof android.widget.ScrollView) ((android.widget.ScrollView) body.getParent()).scrollTo(0, 0);
        body.setAlpha(0f);
        body.animate().alpha(1f).setDuration(110).start();
    }

    public Sheet onDismiss(Runnable r) {
        onDismiss = r;
        return this;
    }

    /** a sheet that is already open starts a new page: handlers and content dropped, the sheet itself stays */
    public void reset() {
        onDismiss = null;
        interceptor = null;
        clear();
    }

    public Sheet show() {
        if (scrim.getParent() != null) { // already up: the new page fades in, the sheet does not move
            if (body.getParent() instanceof android.widget.ScrollView) ((android.widget.ScrollView) body.getParent()).scrollTo(0, 0);
            body.setAlpha(0f);
            body.animate().alpha(1f).setDuration(110).start();
            return this;
        }
        parent.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        scrim.requestApplyInsets();
        scrim.setAlpha(0f);
        scrim.animate().alpha(1f).setDuration(120).start();
        return this;
    }

    public boolean isOpen() {
        return !closed;
    }

    public void dismiss() {
        if (closed) return;
        if (interceptor != null && interceptor.getAsBoolean()) return;
        close();
        if (onDismiss != null) onDismiss.run();
    }

    /** remove without the dismiss callback */
    public void close() {
        if (closed) return;
        closed = true;
        parent.removeView(scrim);
    }
}

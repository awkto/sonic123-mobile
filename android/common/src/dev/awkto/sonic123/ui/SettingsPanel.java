// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.ui;

import android.content.Context;
import android.os.Build;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * The in-game settings panel (#24), opened by the gear: a full-screen page over the paused game with a header
 * (back, "Settings", the game's name, PAUSED), the settings in cards, and "Back to game" at the bottom.
 * The host fills the body (sections of segmented / switch rows) and pauses / resumes the game around it.
 */
public class SettingsPanel extends FrameLayout {
    public interface Content { void build(SettingsPanel panel, LinearLayout body, Ui ui); }

    private final Runnable onClose;
    private final LinearLayout frame;
    private boolean closed;

    public SettingsPanel(Context c, String gameName, Content content, Runnable onClose) {
        super(c);
        this.onClose = onClose;
        Ui ui = new Ui(c);
        setBackgroundColor(Ui.BG);
        setClickable(true); // the game under it gets no touches
        setFocusable(true);

        frame = ui.column();
        addView(frame, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // header
        LinearLayout head = ui.row();
        head.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(6));
        TextView back = ui.roundButton("←", "Back to game", v -> close());
        head.addView(back, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        LinearLayout titles = ui.column();
        titles.setPadding(ui.dp(16), 0, ui.dp(8), 0);
        titles.addView(ui.text("Settings", 26, Ui.TEXT, true));
        if (gameName != null) titles.addView(ui.text(gameName, 13, Ui.DIM, false));
        head.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(ui.chip("PAUSED"));
        frame.addView(head);

        // body, at a readable width (landscape, tablets)
        ScrollView scroll = new ScrollView(c);
        scroll.setFillViewport(false);
        FrameLayout center = new FrameLayout(c);
        LinearLayout body = ui.column();
        body.setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(20));
        center.addView(body, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));
        final int maxW = ui.dp(600);
        center.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) body.getLayoutParams();
            int want = Math.min(r - l, maxW);
            if (p.width != want) {
                p.width = want;
                body.post(() -> body.setLayoutParams(p));
            }
        });
        scroll.addView(center, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        frame.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // back to game
        TextView play = ui.button("▶  Back to game", Ui.PRIMARY, v -> close());
        FrameLayout bottom = new FrameLayout(c);
        bottom.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(14));
        bottom.addView(play, new FrameLayout.LayoutParams(Math.min(maxW - ui.dp(32), c.getResources().getDisplayMetrics().widthPixels - ui.dp(32)),
                ui.dp(60), Gravity.CENTER_HORIZONTAL));
        frame.addView(bottom, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        content.build(this, body, ui);
    }

    /** keep clear of the camera cut-out and the system bars (the game runs edge to edge) */
    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets in) {
        int l = in.getSystemWindowInsetLeft(), t = in.getSystemWindowInsetTop(), r = in.getSystemWindowInsetRight(), b = in.getSystemWindowInsetBottom();
        if (Build.VERSION.SDK_INT >= 28) {
            DisplayCutout dc = in.getDisplayCutout();
            if (dc != null) {
                l = Math.max(l, dc.getSafeInsetLeft());
                t = Math.max(t, dc.getSafeInsetTop());
                r = Math.max(r, dc.getSafeInsetRight());
                b = Math.max(b, dc.getSafeInsetBottom());
            }
        }
        frame.setPadding(l, t, r, b);
        return in;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        requestApplyInsets();
        requestFocus();
    }

    public boolean isClosed() { return closed; }

    public void close() {
        if (closed) return;
        closed = true;
        if (getParent() instanceof ViewGroup) ((ViewGroup) getParent()).removeView(this);
        if (onClose != null) onClose.run();
    }

    /** a tappable row that does something right away (e.g. "Quit to the game list") */
    public static View actionRow(Ui ui, String title, String hint, View.OnClickListener l) {
        LinearLayout r = ui.column();
        r.setMinimumHeight(ui.dp(56));
        r.setPadding(ui.dp(2), ui.dp(12), 0, ui.dp(12));
        r.addView(ui.text(title, 15, Ui.TEXT, true));
        if (hint != null) r.addView(ui.text(hint, 13, Ui.DIM, false));
        r.setBackground(Ui.ripple(null, Ui.rounded(0xFFFFFFFF, ui.dp(10), 0, 0)));
        r.setClickable(true);
        r.setOnClickListener(l);
        return r;
    }
}

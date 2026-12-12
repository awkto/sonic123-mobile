// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/**
 * The controls of the 1.2 menus (UI redesign): segmented controls, switches, speaker icons for the jump volume, sliders, pills.
 * Everything keeps its size when a row is dimmed (never hidden: no layout shift) and carries a content description.
 */
public final class Widgets {
    private Widgets() {}

    public interface Pick { void pick(int i); }

    public interface Toggle { void set(boolean on); }

    /** a segmented control: one rounded bar, the selected item filled and outlined in gold. enabled null = all. descPrefix goes
     *  before each label in the content description ("Jump sound Hybrid") */
    public static LinearLayout seg(MenuUi ui, String[] labels, int sel, boolean[] enabled, String descPrefix, Pick p) {
        LinearLayout bar = ui.row();
        bar.setBackground(ui.roundDp(MenuUi.PANEL2, 12));
        bar.setPadding(ui.dp(3), ui.dp(3), ui.dp(3), ui.dp(3));
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            boolean on = i == sel, ok = enabled == null || enabled[i];
            TextView t = ui.text(labels[i], 13.5f, on ? MenuUi.GOLD : 0xFFFFFFFF, true);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setMinHeight(ui.dp(40));
            t.setPadding(ui.dp(4), 0, ui.dp(4), 0);
            if (on) {
                GradientDrawable d = ui.roundDp(0xFF1D2650, 10);
                d.setStroke(ui.dp(2), MenuUi.GOLD);
                t.setBackground(d);
            }
            t.setContentDescription((descPrefix != null ? descPrefix + " " : "") + labels[i] + (on ? ", selected" : ""));
            if (ok) MenuUi.pressable(t, v -> p.pick(idx));
            else t.setAlpha(0.4f);
            bar.addView(t, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        }
        return bar;
    }

    /** a switch (track and thumb drawn here, 50 x 30 dp) */
    public static View sw(MenuUi ui, boolean on, boolean enabled, String desc, Toggle t) {
        final boolean[] state = { on };
        View v = new View(ui.c) {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            protected void onDraw(Canvas c) {
                float w = getWidth(), h = getHeight(), r = h / 2f;
                p.setColor(state[0] ? MenuUi.GOLD : MenuUi.LINE2);
                c.drawRoundRect(0, 0, w, h, r, r, p);
                p.setColor(state[0] ? MenuUi.INK : 0xFFDDE3F6);
                c.drawCircle(state[0] ? w - r : r, r, r - h * 0.14f, p);
            }
        };
        v.setMinimumWidth(ui.dp(50));
        v.setMinimumHeight(ui.dp(30));
        v.setContentDescription(desc + ", " + (on ? "on" : "off"));
        if (enabled) MenuUi.pressable(v, x -> {
            state[0] = !state[0];
            v.setContentDescription(desc + ", " + (state[0] ? "on" : "off"));
            v.invalidate();
            t.set(state[0]);
        });
        else v.setAlpha(0.4f);
        return v;
    }

    /** a settings row: label and hint on the left, a control on the right (inline) or below (stacked) */
    public static LinearLayout row(MenuUi ui, String label, String hint, View control, boolean inline, boolean dim) {
        LinearLayout row = inline ? ui.row() : ui.column();
        row.setPadding(0, ui.dp(10), 0, ui.dp(2));
        LinearLayout tx = ui.column();
        tx.addView(ui.text(label, 15, 0xFFFFFFFF, true));
        if (hint != null) tx.addView(ui.text(hint, 12, MenuUi.MUTE, false));
        if (inline) {
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(tx, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
            row.addView(control, new LinearLayout.LayoutParams(ui.dp(50), ui.dp(30)));
        } else {
            row.addView(tx);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP);
            cp.topMargin = ui.dp(6);
            row.addView(control, cp);
        }
        if (dim) row.setAlpha(0.45f);
        return row;
    }

    /** the Jump volume control: speaker icons with 100 / 50 / 20 (more waves = louder) */
    public static LinearLayout speakers(MenuUi ui, String[] values, int sel, String descPrefix, Pick p) {
        LinearLayout bar = ui.row();
        bar.setBackground(ui.roundDp(MenuUi.PANEL2, 12));
        bar.setPadding(ui.dp(3), ui.dp(3), ui.dp(3), ui.dp(3));
        for (int i = 0; i < values.length; i++) {
            final int idx = i;
            boolean on = i == sel;
            LinearLayout cell = ui.row();
            cell.setGravity(Gravity.CENTER);
            cell.setMinimumHeight(ui.dp(44));
            if (on) {
                GradientDrawable d = ui.roundDp(0xFF1D2650, 10);
                d.setStroke(ui.dp(2), MenuUi.GOLD);
                cell.setBackground(d);
            }
            int waves = i == 0 ? 2 : i == 1 ? 1 : 0;
            cell.addView(new Speaker(ui.c, waves, on ? MenuUi.GOLD : 0xFFFFFFFF), new LinearLayout.LayoutParams(ui.dp(22), ui.dp(22)));
            TextView t = ui.text(values[i], 13.5f, on ? MenuUi.GOLD : 0xFFFFFFFF, true);
            t.setPadding(ui.dp(5), 0, 0, 0);
            cell.addView(t);
            cell.setContentDescription(descPrefix + " " + values[i] + (on ? ", selected" : ""));
            MenuUi.pressable(cell, v -> p.pick(idx));
            bar.addView(cell, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        }
        return bar;
    }

    private static final class Speaker extends View {
        private final int waves, color;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Speaker(Context c, int waves, int color) {
            super(c);
            this.waves = waves;
            this.color = color;
        }

        @Override
        protected void onDraw(Canvas c) {
            float u = getWidth() / 24f;
            p.setColor(color);
            p.setStyle(Paint.Style.FILL);
            path.reset();
            path.moveTo(4 * u, 9.5f * u);
            path.lineTo(7.5f * u, 9.5f * u);
            path.lineTo(12 * u, 5.5f * u);
            path.lineTo(12 * u, 18.5f * u);
            path.lineTo(7.5f * u, 14.5f * u);
            path.lineTo(4 * u, 14.5f * u);
            path.close();
            c.drawPath(path, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2f * u);
            p.setStrokeCap(Paint.Cap.ROUND);
            if (waves > 0) c.drawArc(9f * u, 8f * u, 19f * u, 16f * u, -50, 100, false, p);
            if (waves > 1) c.drawArc(7f * u, 4.5f * u, 22f * u, 19.5f * u, -50, 100, false, p);
        }
    }

    /** a small rounded label (the options strip, slot badges) */
    public static TextView pill(MenuUi ui, String s, int color, boolean outline) {
        TextView t = ui.text(s, 11.5f, color, true);
        GradientDrawable d = ui.roundDp(outline ? 0 : MenuMix.fill(color), 10);
        if (outline) d.setStroke(Math.max(1, ui.dp(1)), color);
        t.setBackground(d);
        t.setPadding(ui.dp(8), ui.dp(2), ui.dp(8), ui.dp(2));
        return t;
    }

    private static final class MenuMix {
        static int fill(int color) { return (color & 0x00FFFFFF) | 0x33000000; }
    }

    /** a percent slider with its value; onChange gets the percent (steps of 5) */
    public static View slider(MenuUi ui, String label, int pct, Pick p) {
        LinearLayout box = ui.column();
        box.setPadding(0, ui.dp(8), 0, 0);
        LinearLayout top = ui.row();
        top.addView(ui.text(label, 15, 0xFFFFFFFF, true), new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        TextView val = ui.text(pct + "%", 14, MenuUi.GOLD, true);
        top.addView(val);
        box.addView(top);
        SeekBar bar = new SeekBar(ui.c);
        bar.setMax(100);
        bar.setProgress(pct);
        bar.setContentDescription(label);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar b, int pr, boolean fromUser) {
                int v = Math.round(pr / 5f) * 5;
                val.setText(v + "%");
                if (fromUser) p.pick(v);
            }

            @Override
            public void onStartTrackingTouch(SeekBar b) {}

            @Override
            public void onStopTrackingTouch(SeekBar b) {}
        });
        box.addView(bar, new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP));
        return box;
    }
}

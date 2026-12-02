// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Small UI kit for the in-game settings panel (#24), built in code (no layouts, no androidx), in the look of our
 * Sonic CD and Sonic Mania apps: deep night blue, rounded cards, segmented controls with a gold accent.
 * Every builder returns a detached view; the caller adds it where it belongs.
 */
public final class Ui {
    public static final int BG = Color.rgb(13, 15, 30), SURFACE = Color.rgb(24, 27, 50), SURFACE_HI = Color.rgb(34, 38, 70),
            OUTLINE = Color.rgb(48, 53, 92), ACCENT = Color.rgb(255, 196, 41), ACCENT_DEEP = Color.rgb(255, 140, 26),
            ON_ACCENT = Color.rgb(34, 22, 0), BLUE = Color.rgb(77, 141, 255), TEXT = Color.rgb(240, 241, 250),
            DIM = Color.rgb(150, 155, 190);

    final Context a;

    public Ui(Context a) { this.a = a; }

    public int dp(float v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, a.getResources().getDisplayMetrics()); }

    public static GradientDrawable rounded(int fill, float radiusPx, int strokeW, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radiusPx);
        if (strokeW > 0) g.setStroke(strokeW, stroke);
        return g;
    }

    static Drawable ripple(Drawable content, Drawable mask) {
        return new RippleDrawable(ColorStateList.valueOf(Color.argb(60, 255, 255, 255)), content, mask);
    }

    public LinearLayout.LayoutParams lp(int w, int h, int topMargin) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = topMargin;
        return p;
    }

    public LinearLayout column() {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public LinearLayout row() {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public TextView text(String t, float sp, int color, boolean bold) {
        TextView v = new TextView(a);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    /** small spaced caps label above a group */
    public TextView label(String t) {
        TextView v = text(t.toUpperCase(), 12, DIM, true);
        v.setLetterSpacing(0.12f);
        v.setPadding(dp(4), 0, 0, dp(6));
        return v;
    }

    /** a rounded surface card holding rows separated by thin dividers ({@link #addRow}) */
    public LinearLayout card() {
        LinearLayout c = column();
        c.setBackground(rounded(SURFACE, dp(16), dp(1), OUTLINE));
        c.setPadding(dp(14), dp(4), dp(14), dp(4));
        return c;
    }

    public void addRow(LinearLayout card, View row) {
        if (card.getChildCount() > 0) {
            View d = new View(a);
            d.setBackgroundColor(OUTLINE);
            card.addView(d, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        }
        card.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** "SECTION LABEL" + a card, appended to a column; returns the card */
    public LinearLayout section(LinearLayout parent, String title) {
        parent.addView(label(title), lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, dp(22)));
        LinearLayout c = card();
        parent.addView(c, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return c;
    }

    // ---- segmented control

    public interface OnPick { void on(int index); }

    /** equal-width segments in a pill track; the selected one is filled with the accent */
    public LinearLayout segmented(String[] titles, int selected, OnPick pick) {
        LinearLayout track = row();
        track.setBackground(rounded(BG, dp(12), dp(1), OUTLINE));
        track.setPadding(dp(4), dp(4), dp(4), dp(4));
        final TextView[] segs = new TextView[titles.length];
        for (int i = 0; i < titles.length; i++) {
            TextView s = text(titles[i], 14, TEXT, true);
            s.setGravity(Gravity.CENTER);
            s.setSingleLine(true);
            s.setEllipsize(TextUtils.TruncateAt.END);
            s.setPadding(dp(4), dp(8), dp(4), dp(8));
            s.setContentDescription(titles[i]);
            final int idx = i;
            s.setOnClickListener(v -> {
                styleSegments(segs, idx);
                pick.on(idx);
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) p.leftMargin = dp(4);
            track.addView(s, p);
            segs[i] = s;
        }
        styleSegments(segs, selected);
        return track;
    }

    private void styleSegments(TextView[] segs, int sel) {
        float r = dp(9);
        for (int i = 0; i < segs.length; i++) {
            boolean on = i == sel;
            segs[i].setSelected(on);
            segs[i].setBackground(ripple(on ? rounded(ACCENT, r, 0, 0) : rounded(Color.TRANSPARENT, r, 0, 0), rounded(Color.WHITE, r, 0, 0)));
            segs[i].setTextColor(on ? ON_ACCENT : TEXT);
        }
    }

    /** title (+ optional hint) above a full-width segmented control, as a card row */
    public LinearLayout segmentRow(String title, String hint, String[] titles, int selected, OnPick pick) {
        LinearLayout r = column();
        r.setPadding(0, dp(12), 0, dp(12));
        r.addView(text(title, 15, TEXT, true));
        if (hint != null) r.addView(text(hint, 13, DIM, false), lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, dp(2)));
        r.addView(segmented(titles, selected, pick), lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, dp(10)));
        return r;
    }

    // ---- switch row

    public interface OnToggle { void on(boolean checked); }

    public LinearLayout switchRow(String title, String hint, boolean checked, OnToggle t) {
        LinearLayout r = row();
        r.setMinimumHeight(dp(56));
        r.setPadding(dp(2), dp(10), 0, dp(10));
        LinearLayout texts = column();
        texts.addView(text(title, 15, TEXT, true));
        if (hint != null) texts.addView(text(hint, 13, DIM, false));
        r.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        // the Material switch (track and thumb): the games' activities use an old theme, whose switch is only a tiny ON / OFF text
        Switch s = new Switch(new android.view.ContextThemeWrapper(a, android.R.style.Theme_Material));
        s.setChecked(checked);
        int[][] states = { { android.R.attr.state_checked }, {} };
        s.setThumbTintList(new ColorStateList(states, new int[] { ACCENT, Color.rgb(200, 202, 220) }));
        s.setTrackTintList(new ColorStateList(states, new int[] { Color.argb(140, 255, 196, 41), OUTLINE }));
        s.setOnCheckedChangeListener((b, on) -> t.on(on));
        s.setContentDescription(title);
        r.addView(s);
        r.setOnClickListener(v -> s.toggle());
        return r;
    }

    /** a plain text row (help, notes) inside a card */
    public TextView infoRow(String t) {
        TextView v = text(t, 13, DIM, false);
        v.setPadding(dp(2), dp(12), dp(2), dp(12));
        v.setLineSpacing(dp(2), 1f);
        return v;
    }

    // ---- buttons

    public static final int PRIMARY = 0, SECONDARY = 1;

    public TextView button(String t, int kind, View.OnClickListener l) {
        TextView b = text(t, kind == PRIMARY ? 20 : 15, kind == PRIMARY ? ON_ACCENT : TEXT, true);
        b.setGravity(Gravity.CENTER);
        b.setAllCaps(false);
        if (kind == PRIMARY) b.setLetterSpacing(0.06f);
        float r = dp(kind == PRIMARY ? 18 : 14);
        GradientDrawable bg;
        if (kind == PRIMARY) {
            bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] { Color.rgb(255, 214, 92), ACCENT, ACCENT_DEEP });
            bg.setCornerRadius(r);
        } else {
            bg = rounded(SURFACE_HI, r, dp(1), OUTLINE);
        }
        b.setBackground(ripple(bg, rounded(Color.WHITE, r, 0, 0)));
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnClickListener(l);
        return b;
    }

    /** round button with a text glyph (back arrow) */
    public TextView roundButton(String glyph, String desc, View.OnClickListener l) {
        TextView b = text(glyph, 22, TEXT, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(ripple(rounded(SURFACE, dp(24), dp(1), OUTLINE), rounded(Color.WHITE, dp(24), 0, 0)));
        b.setContentDescription(desc);
        b.setClickable(true);
        b.setOnClickListener(l);
        return b;
    }

    /** small outlined accent chip ("PAUSED") */
    public TextView chip(String t) {
        TextView c = text(t, 13, ACCENT, true);
        c.setLetterSpacing(0.12f);
        c.setPadding(dp(12), dp(4), dp(12), dp(4));
        c.setBackground(rounded(Color.TRANSPARENT, dp(14), dp(1.5f), ACCENT));
        return c;
    }
}

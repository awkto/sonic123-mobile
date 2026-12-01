// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Colours, sizes and small building blocks of the menu (the approved game-styled mockup, #9). */
public final class MenuUi {
    public static final int BG = 0xFF0B1228, PANEL = 0xFF16204A, PANEL2 = 0xFF111A3A, LINE = 0xFF222D5E, LINE2 = 0xFF34407A;
    public static final int MUTE = 0xFFAEB8D6, DIM = 0xFF6F7BA3, GOLD = 0xFFF5C518, GOLD_DARK = 0xFFB38C00, INK = 0xFF141413;
    public static final int TAB_BG = 0xFF0E1633;

    public final Context c;
    public final float density;
    public final Art art;

    public MenuUi(Context c, Art art) {
        this.c = c;
        this.art = art;
        density = c.getResources().getDisplayMetrics().density;
    }

    public int dp(float v) {
        return Math.round(v * density);
    }

    public static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        return g;
    }

    public GradientDrawable roundDp(int color, float radiusDp) {
        return round(color, dp(radiusDp));
    }

    /** a gold button face with the darker "edge" under it (box-shadow 0 3px 0) */
    public Drawable goldFace(float radiusDp) {
        return new EdgeDrawable(GOLD, GOLD_DARK, dp(radiusDp), dp(3));
    }

    public Drawable dashed(int color, float radiusDp) {
        return new DashDrawable(color, dp(radiusDp), dp(2), dp(7));
    }

    /** clip a view (and its children) to rounded corners */
    public void clipRound(View v, float radiusDp) {
        final float r = dp(radiusDp);
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline o) {
                o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
            }
        });
        v.setClipToOutline(true);
    }

    public TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        t.setIncludeFontPadding(false);
        return t;
    }

    public TextView shadowText(String s, float sp, int color, boolean bold) {
        TextView t = text(s, sp, color, bold);
        t.setShadowLayer(dp(2), 0, dp(1), 0xFF000000);
        return t;
    }

    /** small spaced capitals (.kicker) */
    public TextView kicker(String s, int color) {
        TextView t = text(s.toUpperCase(), 12, color, true);
        t.setLetterSpacing(0.14f);
        return t;
    }

    /** text in one of the remaster's menu fonts ("heading", "label", "text"); size in dp of the font's base line */
    public BmText bm(String s, String font, float px) {
        return new BmText(this, s, font, dp(px));
    }

    public ArtView art(String name, boolean pixelated) {
        ArtView v = new ArtView(this);
        v.set(art.get(name), pixelated);
        return v;
    }

    public FrameLayout frame() {
        return new FrameLayout(c);
    }

    public LinearLayout column() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public LinearLayout row() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static FrameLayout.LayoutParams flp(int w, int h, int gravity) {
        return new FrameLayout.LayoutParams(w, h, gravity);
    }

    public static LinearLayout.LayoutParams llp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    public LinearLayout.LayoutParams llpMargins(int w, int h, float l, float t, float r, float b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    public static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    /** press feedback: slightly smaller and dimmer while touched */
    public static void pressable(View v, View.OnClickListener l) {
        v.setClickable(true);
        v.setFocusable(true);
        v.setOnClickListener(l);
        v.setOnTouchListener((view, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) view.animate().scaleX(0.97f).scaleY(0.97f).alpha(0.85f).setDuration(60).start();
            else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL)
                view.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(90).start();
            return false;
        });
    }

    /** the round play icon of the Continue card and the intro tiles */
    public View playIcon(int circle, int triangle) {
        return new View(c) {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            final Path tri = new Path();

            @Override
            protected void onDraw(Canvas cv) {
                float w = getWidth(), h = getHeight(), r = Math.min(w, h) / 2f;
                p.setColor(circle);
                cv.drawCircle(w / 2, h / 2, r, p);
                tri.reset();
                tri.moveTo(w / 2 - r * 0.18f, h / 2 - r * 0.36f);
                tri.lineTo(w / 2 + r * 0.36f, h / 2);
                tri.lineTo(w / 2 - r * 0.18f, h / 2 + r * 0.36f);
                tri.close();
                p.setColor(triangle);
                cv.drawPath(tri, p);
            }
        };
    }

    /** a chevron / back arrow / plus drawn as strokes */
    public View glyph(char kind, int color, float strokeDp) {
        return new View(c) {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            protected void onDraw(Canvas cv) {
                p.setColor(color);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(dp(strokeDp));
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeJoin(Paint.Join.ROUND);
                float w = getWidth(), h = getHeight(), s = Math.min(w, h) / 24f, x0 = (w - 24 * s) / 2, y0 = (h - 24 * s) / 2;
                Path path = new Path();
                switch (kind) {
                    case '<': path.moveTo(x0 + 15 * s, y0 + 6 * s); path.lineTo(x0 + 9 * s, y0 + 12 * s); path.lineTo(x0 + 15 * s, y0 + 18 * s); break;
                    case '>': path.moveTo(x0 + 9 * s, y0 + 6 * s); path.lineTo(x0 + 15 * s, y0 + 12 * s); path.lineTo(x0 + 9 * s, y0 + 18 * s); break;
                    case '+': path.moveTo(x0 + 12 * s, y0 + 5 * s); path.lineTo(x0 + 12 * s, y0 + 19 * s); path.moveTo(x0 + 5 * s, y0 + 12 * s); path.lineTo(x0 + 19 * s, y0 + 12 * s); break;
                    default: break;
                }
                cv.drawPath(path, p);
            }
        };
    }

    /** solid face with a darker bottom edge */
    static final class EdgeDrawable extends Drawable {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final int face, edge;
        final float r, depth;

        EdgeDrawable(int face, int edge, float r, float depth) {
            this.face = face;
            this.edge = edge;
            this.r = r;
            this.depth = depth;
        }

        @Override
        public void draw(Canvas cv) {
            RectF b = new RectF(getBounds());
            p.setColor(edge);
            cv.drawRoundRect(b, r, r, p);
            b.bottom -= depth;
            p.setColor(face);
            cv.drawRoundRect(b, r, r, p);
        }

        @Override public void setAlpha(int a) { p.setAlpha(a); }
        @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** dashed rounded outline (empty save slot, placeholders) */
    static final class DashDrawable extends Drawable {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final float r;

        DashDrawable(int color, float r, float stroke, float dash) {
            this.r = r;
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(stroke);
            p.setPathEffect(new DashPathEffect(new float[] { dash, dash * 0.7f }, 0));
        }

        @Override
        public void draw(Canvas cv) {
            RectF b = new RectF(getBounds());
            float s = p.getStrokeWidth() / 2;
            b.inset(s, s);
            cv.drawRoundRect(b, r, r, p);
        }

        @Override public void setAlpha(int a) { p.setAlpha(a); }
        @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    public static int alpha(int color, float a) {
        return Color.argb(Math.round(a * 255), Color.red(color), Color.green(color), Color.blue(color));
    }
}

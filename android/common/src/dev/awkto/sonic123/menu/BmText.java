// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;

/**
 * A line of text in one of the remasters' menu fonts (BmFont). Without imported data (no font), the same text in a bold
 * system font with a shadow, so the menu still reads well. maxWidth shrinks the text to fit, as the mockup's fit().
 */
public class BmText extends View {
    private final MenuUi ui;
    private String text;
    private final String font;
    private final float px;
    private int maxWidth;
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint sys = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int sysColor = 0xFFFFFFFF;

    BmText(MenuUi ui, String text, String font, float px) {
        super(ui.c);
        this.ui = ui;
        this.text = text;
        this.font = font;
        this.px = px;
        sys.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        sys.setShadowLayer(ui.dp(2), 0, ui.dp(1.5f), 0xC0000000);
        setContentDescription(text);
    }

    public BmText maxWidth(int px) {
        maxWidth = px;
        requestLayout();
        return this;
    }

    /** colour of the fallback text (the bitmap fonts have their own colours) */
    public BmText fallbackColor(int c) {
        sysColor = c;
        invalidate();
        return this;
    }

    public void setText(String s) {
        text = s;
        setContentDescription(s);
        requestLayout();
        invalidate();
    }

    private float size() {
        BmFont f = ui.art.font(font);
        float w = f != null ? f.measure(text, px) : sysWidth(px);
        int avail = maxWidth;
        if (avail > 0 && w > avail) return px * avail / w;
        return px;
    }

    private float sysWidth(float s) {
        sys.setTextSize(s * 1.05f);
        String t = font.equals("text") ? text : text.toUpperCase();
        return sys.measureText(t);
    }

    @Override
    protected void onMeasure(int ws, int hs) {
        BmFont f = ui.art.font(font);
        float s = size();
        int avail = MeasureSpec.getMode(ws) == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE : MeasureSpec.getSize(ws);
        float w = f != null ? f.measure(text, s) : sysWidth(s);
        if (w > avail) s = s * avail / w;
        float wf = f != null ? f.measure(text, s) : sysWidth(s);
        float h = f != null ? f.height(s) : s * 1.25f;
        setMeasuredDimension((int) Math.ceil(Math.min(wf, avail)), (int) Math.ceil(h));
    }

    @Override
    protected void onDraw(Canvas cv) {
        BmFont f = ui.art.font(font);
        float s = size();
        float w = f != null ? f.measure(text, s) : sysWidth(s);
        if (w > getWidth() && w > 0) s = s * getWidth() / w;
        if (f != null) {
            f.draw(cv, text, 0, 0, s, bmp);
        } else {
            sys.setTextSize(s * 1.05f);
            sys.setColor(sysColor);
            String t = font.equals("text") ? text : text.toUpperCase();
            cv.drawText(t, 0, s * 1.02f, sys);
        }
    }
}

// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.rsdk4art;

/** A small ARGB picture (non-premultiplied). Plain Java so the extraction runs on the host in tests. */
public final class Img {
    public final int w, h;
    public final int[] px;

    public Img(int w, int h) {
        this(w, h, new int[Math.max(0, w) * Math.max(0, h)]);
    }

    public Img(int w, int h, int[] px) {
        this.w = w;
        this.h = h;
        this.px = px;
    }

    /** the region x0,y0..x1,y1; anything outside the picture is transparent black (like PIL's crop) */
    public Img crop(int x0, int y0, int x1, int y1) {
        Img o = new Img(x1 - x0, y1 - y0);
        for (int y = 0; y < o.h; y++) {
            int sy = y0 + y;
            if (sy < 0 || sy >= h) continue;
            for (int x = 0; x < o.w; x++) {
                int sx = x0 + x;
                if (sx >= 0 && sx < w) o.px[y * o.w + x] = px[sy * w + sx];
            }
        }
        return o;
    }

    /** x0, y0, x1, y1 of the pixels with alpha, or null */
    public int[] bbox() {
        int x0 = w, y0 = h, x1 = -1, y1 = -1;
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                if ((px[y * w + x] >>> 24) != 0) {
                    if (x < x0) x0 = x;
                    if (y < y0) y0 = y;
                    if (x > x1) x1 = x;
                    if (y > y1) y1 = y;
                }
        return x1 < 0 ? null : new int[] { x0, y0, x1 + 1, y1 + 1 };
    }

    /** src composited over this at (dx, dy) (PIL's alpha_composite) */
    public void over(Img s, int dx, int dy) {
        for (int y = 0; y < s.h; y++) {
            int Y = dy + y;
            if (Y < 0 || Y >= h) continue;
            for (int x = 0; x < s.w; x++) {
                int X = dx + x;
                if (X < 0 || X >= w) continue;
                int sp = s.px[y * s.w + x];
                if ((sp >>> 24) == 0) continue;
                px[Y * w + X] = blend(px[Y * w + X], sp);
            }
        }
    }

    /** one source pixel over one destination pixel */
    public static int blend(int dp, int sp) {
        int sa = sp >>> 24, da = dp >>> 24;
        if (sa == 0) return dp;
        if (sa == 255 || da == 0) return sp;
        int oa = sa * 255 + da * (255 - sa);
        int r = (((sp >> 16) & 255) * sa * 255 + ((dp >> 16) & 255) * da * (255 - sa)) / oa;
        int g = (((sp >> 8) & 255) * sa * 255 + ((dp >> 8) & 255) * da * (255 - sa)) / oa;
        int b = ((sp & 255) * sa * 255 + (dp & 255) * da * (255 - sa)) / oa;
        return ((oa / 255) << 24) | (r << 16) | (g << 8) | b;
    }

    /** replace a region (PIL's paste without a mask) */
    public void paste(Img s, int dx, int dy) {
        for (int y = 0; y < s.h; y++)
            for (int x = 0; x < s.w; x++) {
                int X = dx + x, Y = dy + y;
                if (X >= 0 && Y >= 0 && X < w && Y < h) px[Y * w + X] = s.px[y * s.w + x];
            }
    }

    public Img mirror() {
        Img o = new Img(w, h);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) o.px[y * w + x] = px[y * w + (w - 1 - x)];
        return o;
    }

    public Img flip() {
        Img o = new Img(w, h);
        for (int y = 0; y < h; y++) System.arraycopy(px, (h - 1 - y) * w, o.px, y * w, w);
        return o;
    }

    public Img opaque() {
        Img o = new Img(w, h, px.clone());
        for (int i = 0; i < o.px.length; i++) o.px[i] |= 0xFF000000;
        return o;
    }
}

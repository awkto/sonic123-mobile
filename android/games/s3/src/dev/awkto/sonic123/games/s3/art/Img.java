// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games.s3.art;

/** A small ARGB picture (non-premultiplied): plain Java so the extraction can run on the host in tests. */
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

    public Img copy() { return new Img(w, h, px.clone()); }

    public Img crop(int x0, int y0, int x1, int y1) {
        Img o = new Img(x1 - x0, y1 - y0);
        for (int y = 0; y < o.h; y++)
            for (int x = 0; x < o.w; x++) {
                int sx = x0 + x, sy = y0 + y;
                if (sx >= 0 && sy >= 0 && sx < w && sy < h) o.px[y * o.w + x] = px[sy * w + sx];
            }
        return o;
    }

    /** x0, y0, x1, y1 of the pixels with alpha, or null (PIL's getbbox on RGBA looks at the alpha band) */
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

    public Img trim() {
        int[] b = bbox();
        return b == null ? this : crop(b[0], b[1], b[2], b[3]);
    }

    /** src over this at (dx, dy) (PIL's alpha_composite) */
    public void over(Img s, int dx, int dy) {
        for (int y = 0; y < s.h; y++) {
            int Y = dy + y;
            if (Y < 0 || Y >= h) continue;
            for (int x = 0; x < s.w; x++) {
                int X = dx + x;
                if (X < 0 || X >= w) continue;
                int sp = s.px[y * s.w + x], sa = sp >>> 24;
                if (sa == 0) continue;
                int di = Y * w + X, dp = px[di], da = dp >>> 24;
                if (sa == 255 || da == 0) { px[di] = sp; continue; }
                int oa = sa * 255 + da * (255 - sa);       // *255
                int r = (((sp >> 16) & 255) * sa * 255 + ((dp >> 16) & 255) * da * (255 - sa)) / oa;
                int g = (((sp >> 8) & 255) * sa * 255 + ((dp >> 8) & 255) * da * (255 - sa)) / oa;
                int b = ((sp & 255) * sa * 255 + (dp & 255) * da * (255 - sa)) / oa;
                px[di] = ((oa / 255) << 24) | (r << 16) | (g << 8) | b;
            }
        }
    }

    /** replace a region (PIL's paste without a mask) */
    public void paste(Img s, int dx, int dy) {
        for (int y = 0; y < s.h; y++)
            for (int x = 0; x < s.w; x++) {
                int X = dx + x, Y = dy + y;
                if (X >= 0 && Y >= 0 && X < w && Y < h) px[Y * w + X] = s.px[y * s.w + x];
            }
    }

    /** pixels of exactly this colour (RGB) become transparent */
    public Img key(int rgb) {
        Img o = copy();
        for (int i = 0; i < o.px.length; i++) if ((o.px[i] & 0xFFFFFF) == (rgb & 0xFFFFFF)) o.px[i] = 0;
        return o;
    }

    /** drops the alpha band (convert RGB -> RGBA) */
    public Img opaque() {
        Img o = copy();
        for (int i = 0; i < o.px.length; i++) o.px[i] |= 0xFF000000;
        return o;
    }
}

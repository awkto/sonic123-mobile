// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.rsdk4art;

/** Lanczos-3 resize the way Pillow does it (separable, 22-bit fixed point, RGBA premultiplied), so downscaled art matches the mockups. */
public final class Resample {
    private Resample() {}

    private static double sinc(double x) {
        if (x == 0) return 1;
        x *= Math.PI;
        return Math.sin(x) / x;
    }

    private static double lanczos(double x) {
        return x >= -3 && x < 3 ? sinc(x) * sinc(x / 3) : 0;
    }

    /** returns bounds (xmin, count) pairs and the fixed point coefficients, ksize per output pixel */
    private static void coeffs(int in, int out, int[] bounds, int[] kk, int ksize) {
        double scale = (double) in / out, fs = Math.max(scale, 1), support = 3 * fs, ss = 1 / fs;
        for (int xx = 0; xx < out; xx++) {
            double center = (xx + 0.5) * scale, ww = 0;
            int xmin = (int) (center - support + 0.5);
            if (xmin < 0) xmin = 0;
            int xmax = (int) (center + support + 0.5);
            if (xmax > in) xmax = in;
            xmax -= xmin;
            double[] k = new double[xmax];
            for (int x = 0; x < xmax; x++) {
                k[x] = lanczos((x + xmin - center + 0.5) * ss);
                ww += k[x];
            }
            for (int x = 0; x < xmax; x++) {
                if (ww != 0) k[x] /= ww;
                double v = k[x] * (1 << 22);
                kk[xx * ksize + x] = (int) (v >= 0 ? 0.5 + v : -0.5 + v);
            }
            bounds[xx * 2] = xmin;
            bounds[xx * 2 + 1] = xmax;
        }
    }

    private static int clip(long v) {
        v >>= 22;
        return (int) (v < 0 ? 0 : v > 255 ? 255 : v);
    }

    /** resize to ow x oh; alpha = true for RGBA (premultiplied around the filter), false for RGB (result opaque) */
    public static Img lanczos(Img src, int ow, int oh, boolean alpha) {
        int ch = alpha ? 4 : 3;
        int[] cur = src.px;
        int w = src.w, h = src.h;
        if (alpha) {
            cur = cur.clone();
            for (int i = 0; i < cur.length; i++) {
                int v = cur[i], a = v >>> 24;
                if (a == 255) continue;
                if (a == 0) { cur[i] = 0; continue; }
                cur[i] = a << 24 | mul(v >> 16 & 255, a) << 16 | mul(v >> 8 & 255, a) << 8 | mul(v & 255, a);
            }
        }
        if (ow != w) {
            int ksize = (int) Math.ceil(3 * Math.max((double) w / ow, 1)) * 2 + 1;
            int[] bounds = new int[ow * 2], kk = new int[ow * ksize];
            coeffs(w, ow, bounds, kk, ksize);
            int[] t = new int[ow * h];
            for (int y = 0; y < h; y++)
                for (int x = 0; x < ow; x++) {
                    int xmin = bounds[x * 2], n = bounds[x * 2 + 1];
                    long a = 1L << 21, r = a, g = a, b = a, al = a;
                    for (int k = 0; k < n; k++) {
                        int v = cur[y * w + xmin + k], c = kk[x * ksize + k];
                        r += (long) (v >> 16 & 255) * c;
                        g += (long) (v >> 8 & 255) * c;
                        b += (long) (v & 255) * c;
                        al += (long) (v >>> 24) * c;
                    }
                    t[y * ow + x] = (alpha ? clip(al) : 255) << 24 | clip(r) << 16 | clip(g) << 8 | clip(b);
                }
            cur = t;
            w = ow;
        }
        if (oh != h) {
            int ksize = (int) Math.ceil(3 * Math.max((double) h / oh, 1)) * 2 + 1;
            int[] bounds = new int[oh * 2], kk = new int[oh * ksize];
            coeffs(h, oh, bounds, kk, ksize);
            int[] t = new int[w * oh];
            for (int y = 0; y < oh; y++) {
                int ymin = bounds[y * 2], n = bounds[y * 2 + 1];
                for (int x = 0; x < w; x++) {
                    long a = 1L << 21, r = a, g = a, b = a, al = a;
                    for (int k = 0; k < n; k++) {
                        int v = cur[(ymin + k) * w + x], c = kk[y * ksize + k];
                        r += (long) (v >> 16 & 255) * c;
                        g += (long) (v >> 8 & 255) * c;
                        b += (long) (v & 255) * c;
                        al += (long) (v >>> 24) * c;
                    }
                    t[y * w + x] = (alpha ? clip(al) : 255) << 24 | clip(r) << 16 | clip(g) << 8 | clip(b);
                }
            }
            cur = t;
            h = oh;
        }
        if (alpha) {
            for (int i = 0; i < cur.length; i++) {
                int v = cur[i], a = v >>> 24;
                if (a == 255 || a == 0) continue;
                int r = Math.min(255, 255 * (v >> 16 & 255) / a), g = Math.min(255, 255 * (v >> 8 & 255) / a), b = Math.min(255, 255 * (v & 255) / a);
                cur[i] = a << 24 | r << 16 | g << 8 | b;
            }
        } else if (cur == src.px) cur = cur.clone();
        if (!alpha) for (int i = 0; i < cur.length; i++) cur[i] |= 0xFF000000;
        return new Img(w, h, cur);
    }

    private static int mul(int c, int a) {
        int t = c * a + 128;
        return ((t >> 8) + t) >> 8;
    }
}

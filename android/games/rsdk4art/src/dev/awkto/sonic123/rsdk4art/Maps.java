// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.rsdk4art;

import java.io.IOException;

/** The level map picture of the menus: an act's chunk layout over a background layer, halved with a Lanczos filter. */
final class Maps {
    private Maps() {}

    /**
     * top is the first pixel row kept (a multiple of 128), or -1 to start one chunk row above the first row that has any pixel.
     * The background (twice its size, nearest) is tiled from x = 0 at y = bgY. The result is saved as name.png (the mockups used a
     * JPEG; there is no JPEG encoder in plain Java on the device).
     */
    static void levelMap(Lib l, Stage s, int act, Img bg, int top, boolean autoTop, String name) throws IOException {
        int[] a = s.act(act);
        int xs = a[0], ys = a[1];
        if (autoTop) {
            int first = Integer.MAX_VALUE;
            for (int y = 0; y < ys; y++)
                for (int x = 0; x < xs; x++) {
                    int c = a[2 + y * xs + x];
                    if (c != 0) first = Math.min(first, y * 128 + s.firstRow(c));
                }
            top = Math.max(0, (first / 128) * 128 - 128);
        }
        int w = xs * 128, h = ys * 128 - top, bgY = autoTop ? 0 : 128;
        Img full = new Img(w, h);
        java.util.Arrays.fill(full.px, bg.px[0]);
        int bw = bg.w * 2;
        for (int x0 = 0; x0 < w; x0 += bw)
            for (int y = 0; y < bg.h * 2; y++) {
                int Y = bgY + y;
                if (Y < 0 || Y >= h) continue;
                for (int x = 0; x < bw && x0 + x < w; x++) {
                    int sp = bg.px[(y / 2) * bg.w + x / 2];
                    int di = Y * w + x0 + x;
                    full.px[di] = Img.blend(full.px[di], sp);
                }
            }
        for (int y = 0; y < ys; y++)
            for (int x = 0; x < xs; x++) {
                int c = a[2 + y * xs + x];
                if (c != 0) full.over(s.chunk(c), x * 128, y * 128 - top);
            }
        l.save(Resample.lanczos(full, w / 2, h / 2, false), name, true);
    }
}

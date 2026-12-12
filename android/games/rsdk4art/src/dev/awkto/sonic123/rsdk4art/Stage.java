// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.rsdk4art;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/** One RSDKv4 stage folder (Data/Stages/X): its 16x16 tiles, 128x128 chunks, background layers and act layouts (Scene.cpp). */
final class Stage {
    final Lib lib;
    final String dir;
    private final Img tiles;
    private final byte[] chunkBin;
    private final Map<Integer, Img> chunks = new HashMap<>();

    Stage(Lib lib, String dir) throws IOException {
        this.lib = lib;
        this.dir = dir;
        Gif g = (Gif) lib.sheet(dir + "/16x16Tiles.gif");
        tiles = new Img(16, g.h);
        for (int i = 0; i < 16 * g.h; i++) {
            int v = g.idx[i];
            tiles.px[i] = v == 0 ? 0 : 0xFF000000 | (v < g.pal.length ? g.pal[v] : 0);
        }
        chunkBin = lib.file(dir + "/128x128Tiles.bin");
    }

    /** chunk c: 8 x 8 tiles with their mirror / flip flags */
    Img chunk(int c) {
        Img r = chunks.get(c);
        if (r != null) return r;
        r = new Img(128, 128);
        for (int k = 0; k < 64; k++) {
            int o = (c * 64 + k) * 3;
            if (o + 2 >= chunkBin.length) break;
            int e0 = chunkBin[o] & 0x3F, e1 = chunkBin[o + 1] & 0xFF, d = (e0 >> 2) & 3, t = e1 + ((e0 & 3) << 8);
            Img im = tiles.crop(0, t * 16, 16, t * 16 + 16);
            if ((d & 1) != 0) im = im.mirror();
            if ((d & 2) != 0) im = im.flip();
            r.over(im, (k % 8) * 16, (k / 8) * 16);
        }
        chunks.put(c, r);
        return r;
    }

    /** background layer number n (Backgrounds.bin) rendered from its chunk map */
    Img layer(int n) throws IOException {
        byte[] b = lib.file(dir + "/Backgrounds.bin");
        int p = 0, lc = b[p++] & 0xFF, hc = b[p++] & 0xFF;
        p += 4 * hc;
        int vc = b[p++] & 0xFF;
        p += 4 * vc;
        for (int i = 0; i < lc; i++) {
            int xs = b[p] & 0xFF, ys = b[p + 2] & 0xFF;
            p += 8;
            while (true) { // line scroll table
                int c = b[p++] & 0xFF;
                if (c == 0xFF) {
                    int c2 = b[p++] & 0xFF;
                    if (c2 == 0xFF) break;
                    p++;
                }
            }
            if (i == n) {
                Img img = new Img(xs * 128, ys * 128);
                for (int y = 0; y < ys; y++)
                    for (int x = 0; x < xs; x++) {
                        int c = (b[p] & 0xFF) | (b[p + 1] & 0xFF) << 8;
                        p += 2;
                        if (c != 0) img.over(chunk(c), x * 128, y * 128);
                    }
                return img;
            }
            p += xs * ys * 2;
        }
        throw new IOException("no background layer " + n);
    }

    /** the act's chunk layout: {xs, ys, chunk ids...} */
    int[] act(int act) throws IOException {
        byte[] b = lib.file(dir + "/Act" + act + ".bin");
        int p = 0, n = b[p++] & 0xFF;
        p += n + 5;
        int xs = b[p] & 0xFF;
        p += 2;
        int ys = b[p] & 0xFF;
        p += 2;
        int[] r = new int[2 + xs * ys];
        r[0] = xs;
        r[1] = ys;
        for (int i = 0; i < xs * ys; i++, p += 2) r[2 + i] = (b[p] & 0xFF) | (b[p + 1] & 0xFF) << 8;
        return r;
    }

    /** first pixel row of the chunk with any alpha, or 128 */
    int firstRow(int c) {
        Img im = chunk(c);
        for (int y = 0; y < 128; y++) for (int x = 0; x < 128; x++) if ((im.px[y * 128 + x] >>> 24) != 0) return y;
        return 128;
    }
}

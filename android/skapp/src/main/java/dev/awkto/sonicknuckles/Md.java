// SPDX-License-Identifier: MIT
package dev.awkto.sonicknuckles;

import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;

/**
 * Mega Drive graphics of the player's own Sonic 3 &amp; Knuckles ROM, read only: Nemesis / Kosinski / Kosinski-moduled art, Enigma
 * plane maps, S3K sprite mappings, palettes and the object loaders that the menu pictures are cut with (a port of the mockup's
 * tools/md.py, which in turn follows the app's AirArt.java). Plain Java: no Android classes, so a host test can compare the
 * output with the mockup's pictures. Nothing here is game data; it only reads what the user imported.
 */
final class Md {
    /** an RGBA picture (ARGB ints, row by row) */
    static final class Img {
        final int w, h;
        final int[] px;

        Img(int w, int h) {
            this.w = w;
            this.h = h;
            this.px = new int[Math.max(0, w * h)];
        }

        Img crop(int x0, int y0, int x1, int y1) {
            Img o = new Img(x1 - x0, y1 - y0);
            for (int y = 0; y < o.h; y++)
                for (int x = 0; x < o.w; x++) {
                    int sx = x0 + x, sy = y0 + y;
                    o.px[y * o.w + x] = sx >= 0 && sy >= 0 && sx < w && sy < h ? px[sy * w + sx] : 0;
                }
            return o;
        }

        /** the box of the pixels that are not fully transparent, {x0, y0, x1, y1}, or null when there are none */
        int[] bbox() {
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

        Img trim() {
            int[] b = bbox();
            return b == null ? this : crop(b[0], b[1], b[2], b[3]);
        }

        /** PIL's alpha_composite of src at (ox, oy) */
        void over(Img s, int ox, int oy) {
            for (int y = 0; y < s.h; y++)
                for (int x = 0; x < s.w; x++) {
                    int X = ox + x, Y = oy + y;
                    if (X < 0 || Y < 0 || X >= w || Y >= h) continue;
                    int sp = s.px[y * s.w + x], sa = sp >>> 24;
                    if (sa == 0) continue;
                    int dp = px[Y * w + X], da = dp >>> 24;
                    if (sa == 255 || da == 0) {
                        px[Y * w + X] = sp;
                        continue;
                    }
                    float a = sa / 255f, b = da / 255f, oa = a + b * (1 - a);
                    int r = (int) (((sp >> 16 & 255) * a + (dp >> 16 & 255) * b * (1 - a)) / oa + 0.5f);
                    int g = (int) (((sp >> 8 & 255) * a + (dp >> 8 & 255) * b * (1 - a)) / oa + 0.5f);
                    int bl = (int) (((sp & 255) * a + (dp & 255) * b * (1 - a)) / oa + 0.5f);
                    px[Y * w + X] = (int) (oa * 255 + 0.5f) << 24 | r << 16 | g << 8 | bl;
                }
        }
    }

    final byte[] rom;

    Md(byte[] rom) {
        this.rom = rom;
    }

    int b(int a) { return a >= 0 && a < rom.length ? rom[a] & 255 : 0; }
    int w16(int a) { return b(a) << 8 | b(a + 1); }
    int w32(int a) { return w16(a) << 16 | w16(a + 2); }
    static int s8(int v) { return v > 127 ? v - 256 : v; }
    static int s16(int v) { return v > 32767 ? v - 65536 : v; }

    // ------------------------------------------------------------------ bit reader
    private final class Bits {
        int p;

        Bits(int pos) { p = pos * 8; }

        int get(int n) {
            int v = 0;
            for (int i = 0; i < n; i++) {
                v = v << 1 | (b(p >> 3) >> (7 - (p & 7))) & 1;
                p++;
            }
            return v;
        }
    }

    // ------------------------------------------------------------------ Nemesis
    byte[] nemesis(int pos) {
        int hdr = w16(pos);
        pos += 2;
        boolean xor = (hdr & 0x8000) != 0;
        int ntiles = hdr & 0x7fff;
        Map<Integer, int[]> table = new HashMap<>();
        int bt = b(pos++), nyb = 0;
        while (bt != 0xFF) {
            if ((bt & 0x80) != 0) {
                nyb = bt & 0x0F;
                bt = b(pos++);
                continue;
            }
            int cnt = ((bt >> 4) & 7) + 1, ln = bt & 0x0F, code = b(pos++);
            table.put(ln << 8 | code, new int[] { nyb, cnt });
            bt = b(pos++);
        }
        Bits bs = new Bits(pos);
        int total = ntiles * 64;
        byte[] nybs = new byte[total + 16];
        int n = 0;
        while (n < total) {
            int code = 0, ln = 0;
            while (true) {
                code = code << 1 | bs.get(1);
                ln++;
                if (ln == 6 && code == 0x3F) {
                    int cnt = bs.get(3) + 1, nv = bs.get(4);
                    for (int i = 0; i < cnt && n < nybs.length; i++) nybs[n++] = (byte) nv;
                    break;
                }
                int[] e = table.get(ln << 8 | code);
                if (e != null) {
                    for (int i = 0; i < e[1] && n < nybs.length; i++) nybs[n++] = (byte) e[0];
                    break;
                }
                if (ln > 8) throw new IllegalStateException("bad nemesis code");
            }
        }
        byte[] data = new byte[ntiles * 32];
        int prev = 0;
        for (int r = 0; r < ntiles * 8; r++) {
            int v = 0;
            for (int k = 0; k < 8; k++) v = v << 4 | nybs[r * 8 + k];
            if (xor) {
                v ^= prev;
                prev = v;
            }
            data[r * 4] = (byte) (v >>> 24);
            data[r * 4 + 1] = (byte) (v >>> 16);
            data[r * 4 + 2] = (byte) (v >>> 8);
            data[r * 4 + 3] = (byte) v;
        }
        return data;
    }

    // ------------------------------------------------------------------ Kosinski
    private int kend;

    byte[] kosinski(int pos) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] out = new byte[0x20000];
        int n = 0;
        int[] st = { pos, 0, 0 }; // pos, desc, bits
        st[1] = b(st[0]) | b(st[0] + 1) << 8;
        st[0] += 2;
        st[2] = 16;
        while (true) {
            if (bit(st) != 0) {
                out = grow(out, n + 1);
                out[n++] = (byte) b(st[0]++);
                continue;
            }
            int cnt, off;
            if (bit(st) != 0) {
                int lo = b(st[0]++), hi = b(st[0]++);
                off = ((hi & 0xF8) << 5 | lo) - 0x2000;
                cnt = hi & 7;
                if (cnt == 0) {
                    int c = b(st[0]++);
                    if (c == 0) break;
                    if (c == 1) continue;
                    cnt = c + 1;
                } else cnt += 2;
            } else {
                int hi = bit(st), lo = bit(st);
                cnt = (hi << 1 | lo) + 2;
                off = b(st[0]++) - 0x100;
            }
            out = grow(out, n + cnt);
            for (int i = 0; i < cnt; i++) {
                out[n] = out[n + off];
                n++;
            }
        }
        kend = st[0];
        byte[] r = new byte[n];
        System.arraycopy(out, 0, r, 0, n);
        return r;
    }

    private static byte[] grow(byte[] a, int need) {
        if (need <= a.length) return a;
        byte[] r = new byte[Math.max(need, a.length * 2)];
        System.arraycopy(a, 0, r, 0, a.length);
        return r;
    }

    private int bit(int[] st) {
        int v = st[1] & 1;
        st[1] >>= 1;
        if (--st[2] == 0) {
            st[1] = b(st[0]) | b(st[0] + 1) << 8;
            st[0] += 2;
            st[2] = 16;
        }
        return v;
    }

    byte[] kosm(int pos) {
        int size = w16(pos), p = pos + 2, start = p;
        if (size == 0xa000) size = 0x8000;
        byte[] out = new byte[size];
        int n = 0;
        while (n < size) {
            byte[] d = kosinski(p);
            p = kend;
            System.arraycopy(d, 0, out, n, Math.min(d.length, size - n));
            n += d.length;
            if (n >= size) break;
            p = start + ((p - start + 15) & ~15);
            start = p;
        }
        return out;
    }

    // ------------------------------------------------------------------ Enigma
    int[] enigma(int pos, int base) {
        int nbits = b(pos), mask = b(pos + 1), inc = w16(pos + 2), lit = w16(pos + 4);
        Bits bs = new Bits(pos + 6);
        List<Integer> out = new ArrayList<>();
        while (true) {
            if (bs.get(1) == 0) {
                int m = bs.get(1), cnt = bs.get(4) + 1;
                if (m == 0) for (int i = 0; i < cnt; i++) { out.add(inc); inc = (inc + 1) & 0xffff; }
                else for (int i = 0; i < cnt; i++) out.add(lit);
            } else {
                int m = bs.get(2), cnt = bs.get(4);
                if (m == 3 && cnt == 0xF) break;
                cnt++;
                if (m == 0) {
                    int v = enigmaInline(bs, nbits, mask);
                    for (int i = 0; i < cnt; i++) out.add(v);
                } else if (m == 1) {
                    int v = enigmaInline(bs, nbits, mask);
                    for (int i = 0; i < cnt; i++) { out.add(v); v = (v + 1) & 0xffff; }
                } else if (m == 2) {
                    int v = enigmaInline(bs, nbits, mask);
                    for (int i = 0; i < cnt; i++) { out.add(v); v = (v - 1) & 0xffff; }
                } else for (int i = 0; i < cnt; i++) out.add(enigmaInline(bs, nbits, mask));
            }
        }
        int[] r = new int[out.size()];
        for (int i = 0; i < r.length; i++) r[i] = (out.get(i) + base) & 0xffff;
        return r;
    }

    private int enigmaInline(Bits bs, int nbits, int mask) {
        int v = 0;
        int[] bit = { 4, 3, 2, 1, 0 }, flag = { 0x8000, 0x4000, 0x2000, 0x1000, 0x800 };
        for (int i = 0; i < 5; i++) if ((mask & 1 << bit[i]) != 0 && bs.get(1) != 0) v |= flag[i];
        return v | bs.get(nbits);
    }

    // ------------------------------------------------------------------ palettes
    int color(int wd) {
        return 0xFF000000 | ((wd >> 1) & 7) * 36 << 16 | ((wd >> 5) & 7) * 36 << 8 | ((wd >> 9) & 7) * 36;
    }

    int[][] palette(int addr, int lines) {
        int[][] p = new int[lines][16];
        for (int l = 0; l < lines; l++) for (int i = 0; i < 16; i++) p[l][i] = color(w16(addr + 32 * l + 2 * i));
        return p;
    }

    /** palette descriptor index (copyPaletteDataFromTable, table at 0x0a872c) onto four lines */
    int[][] levelPalette(int... indices) {
        int[][] pal = new int[4][16];
        for (int[] l : pal) java.util.Arrays.fill(l, 0xFF000000);
        for (int idx : indices) {
            int a = 0x0a872c + idx * 8, src = w32(a), dest = w16(a + 4), n = (w16(a + 6) + 1) * 4 / 32, first = (dest - 0xfc00) / 32;
            int[][] lines = palette(src, n);
            for (int k = 0; k < n; k++) if (first + k >= 0 && first + k < 4) pal[first + k] = lines[k];
        }
        return pal;
    }

    // ------------------------------------------------------------------ tiles, planes, sprites
    static int tilePx(byte[] art, int ti, int r, int c) {
        int o = ti * 32 + r * 4 + c / 2;
        if (o < 0 || o >= art.length) return 0;
        return ((art[o] & 255) >> (c % 2 == 0 ? 4 : 0)) & 15;
    }

    Img plane(int[] words, int wt, int ht, byte[] art, int[][] pal, boolean opaque0) {
        Img img = new Img(wt * 8, ht * 8);
        for (int ty = 0; ty < ht; ty++)
            for (int tx = 0; tx < wt; tx++) {
                int w = ty * wt + tx < words.length ? words[ty * wt + tx] : 0;
                int line = (w >> 13) & 3, t = w & 0x7ff;
                boolean vf = (w & 0x1000) != 0, hf = (w & 0x800) != 0;
                for (int r = 0; r < 8; r++)
                    for (int c = 0; c < 8; c++) {
                        int v = tilePx(art, t, r, c);
                        if (v == 0 && !opaque0) continue;
                        int X = tx * 8 + (hf ? 7 - c : c), Y = ty * 8 + (vf ? 7 - r : r);
                        img.px[Y * img.w + X] = pal[line][v];
                    }
            }
        return img;
    }

    /** a mapping frame's pieces {y, size, tile word, x}, in the table's order */
    int[][] pieces(int maps, int frame) {
        int tbl = maps + s16(w16(maps + 2 * frame)), n = w16(tbl);
        int[][] out = new int[n][];
        for (int i = 0; i < n; i++) {
            int a = tbl + 2 + 6 * i;
            out[i] = new int[] { s8(b(a)), b(a + 1), w16(a + 2), s16(w16(a + 4)) };
        }
        return out;
    }

    int[] bounds(int maps, int frame) {
        int[][] pc = pieces(maps, frame);
        int x0 = Integer.MAX_VALUE, y0 = x0, x1 = Integer.MIN_VALUE, y1 = x1;
        for (int[] p : pc) {
            x0 = Math.min(x0, p[3]);
            y0 = Math.min(y0, p[0]);
            x1 = Math.max(x1, p[3] + (((p[1] >> 2) & 3) + 1) * 8);
            y1 = Math.max(y1, p[0] + ((p[1] & 3) + 1) * 8);
        }
        return new int[] { x0, y0, x1, y1 };
    }

    /** a frame with the object's origin at (ox, oy); the first piece in front, colour 0 transparent */
    void draw(Img img, int ox, int oy, byte[] art, int maps, int frame, int[][] pal, int baseline, int tilebase) {
        int[][] pc = pieces(maps, frame);
        for (int k = pc.length - 1; k >= 0; k--) {
            int y = pc[k][0], sz = pc[k][1], t = pc[k][2], x = pc[k][3];
            int w = ((sz >> 2) & 3) + 1, h = (sz & 3) + 1;
            int line = (baseline + ((t >> 13) & 3)) & 3, tile = (t & 0x7FF) + tilebase;
            boolean hf = (t & 0x800) != 0, vf = (t & 0x1000) != 0;
            for (int cx = 0; cx < w; cx++)
                for (int cy = 0; cy < h; cy++) {
                    int ti = tile + cx * h + cy, tx = hf ? w - 1 - cx : cx, ty = vf ? h - 1 - cy : cy;
                    for (int r = 0; r < 8; r++)
                        for (int c = 0; c < 8; c++) {
                            int v = tilePx(art, ti, r, c);
                            if (v == 0) continue;
                            int X = ox + x + tx * 8 + (hf ? 7 - c : c), Y = oy + y + ty * 8 + (vf ? 7 - r : r);
                            if (X >= 0 && Y >= 0 && X < img.w && Y < img.h) img.px[Y * img.w + X] = pal[line][v];
                        }
                }
        }
    }

    Img sprite(byte[] art, int maps, int frame, int[][] pal, int baseline, int tilebase) {
        int[] bd = bounds(maps, frame);
        Img img = new Img(bd[2] - bd[0], bd[3] - bd[1]);
        draw(img, -bd[0], -bd[1], art, maps, frame, pal, baseline, tilebase);
        return img;
    }

    /** the 8 x 8 tile sheet used for the menu font: transparent where the tile is empty (or the sheet's own filler colour) */
    Img tilesRow(byte[] art, int[] palLine, int count) {
        Img img = new Img(count * 8, 8);
        java.util.Arrays.fill(img.px, 0xFF280028);
        for (int i = 0; i < count; i++)
            for (int r = 0; r < 8; r++)
                for (int c = 0; c < 8; c++) {
                    int v = tilePx(art, i, r, c);
                    if (v != 0) img.px[r * img.w + i * 8 + c] = palLine[v];
                }
        return img;
    }

    static byte[] vram(Object... blocks) {
        byte[] v = new byte[0x10000];
        for (int i = 0; i < blocks.length; i += 2) {
            int addr = (Integer) blocks[i];
            byte[] d = (byte[]) blocks[i + 1];
            System.arraycopy(d, 0, v, addr, Math.max(0, Math.min(d.length, 0x10000 - addr)));
        }
        return v;
    }

    /** a sprite drawn the way Object.LoadSpritePatterns loads it: DPLC entries copy uncompressed ROM art to the attribute's tile */
    Img dplcFrame(int artSrc, int dplcTbl, int maps, int frame, int[][] pal, int attr) {
        int tile = attr & 0x7ff;
        byte[] v = new byte[0x10000];
        int t = tile * 32, a = dplcTbl + s16(w16(dplcTbl + 2 * frame)), n = w16(a) + 1;
        for (int i = 0; i < n; i++) {
            int e = w16(a + 2 + 2 * i), s = artSrc + (e & 0x7ff0) * 2, ln = ((e & 0xf) + 1) * 0x20;
            for (int k = 0; k < ln && t + k < v.length; k++) v[t + k] = (byte) b(s + k);
            t += ln;
        }
        return sprite(v, maps, frame, pal, (attr >> 13) & 3, tile);
    }

    /** the player objects' sprites: DPLC entries that name tiles of the character's art (character_graphics.lemon) */
    byte[] charFrame(int base, int tbl, int f) {
        byte[] v = new byte[0x10000];
        int t = 0xd000 / 32 * 32 * 0 + 0xd000;
        int a = tbl + s16(w16(tbl + 2 * f)), n = s16(w16(a));
        for (int i = 0; i < n; i++) {
            int e = w16(a + 2 + 2 * i), s = base + ((e & 0xfff) << 5), ln = (0x10 + ((e & 0xf000) >> 8)) * 2;
            for (int k = 0; k < ln && t + k < v.length; k++) v[t + k] = (byte) b(s + k);
            t += ln;
        }
        return v;
    }
}

// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games.s3.art;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/**
 * Mega Drive graphics of the player's Sonic 3 &amp; Knuckles ROM (read only): Nemesis / Kosinski / Kosinski-moduled art, Enigma plane
 * maps, sprite mappings, DPLCs and palettes, decoded the way the game loads and draws them. Plain Java (host tests). The addresses
 * come from A.I.R.'s scripts; see S3Art.
 */
public final class Gfx {
    public static final int VRAM = 0x10000;
    private final byte[] rom;

    public Gfx(byte[] rom) { this.rom = rom; }

    public int u8(int a) { return a >= 0 && a < rom.length ? rom[a] & 0xFF : 0; }
    public int w16(int a) { return (u8(a) << 8) | u8(a + 1); }
    public int w32(int a) { return (w16(a) << 16) | w16(a + 2); }
    public static int s8(int v) { return v > 127 ? v - 256 : v; }
    public static int s16(int v) { return v > 32767 ? v - 65536 : v; }
    public byte[] raw() { return rom; }

    // ---------------------------------------------------------------- palettes
    public static int color(int wd) { return 0xFF000000 | (((wd >> 1) & 7) * 36 << 16) | (((wd >> 5) & 7) * 36 << 8) | (((wd >> 9) & 7) * 36); }

    /** lines x 16 colours (ARGB) */
    public int[][] palette(int addr, int lines) {
        int[][] p = new int[lines][16];
        for (int l = 0; l < lines; l++) for (int i = 0; i < 16; i++) p[l][i] = color(w16(addr + 32 * l + 2 * i));
        return p;
    }

    /** a 4 line palette from line arrays */
    public static int[][] lines(int[]... l) { return l; }

    /** the descriptor table of copyPaletteDataFromTable (0x0a872c) */
    private int[][] ptab(int index, int[] first) {
        int a = 0x0a872c + index * 8, src = w32(a), dest = w16(a + 4), n = (w16(a + 6) + 1) * 4 / 32;
        first[0] = (dest - 0xfc00) / 32;
        return palette(src, n);
    }

    public int[][] levelPalette(int... indices) {
        int[][] pal = new int[4][16];
        for (int[] l : pal) Arrays.fill(l, 0xFF000000);
        for (int i : indices) {
            int[] first = new int[1];
            int[][] lines = ptab(i, first);
            for (int k = 0; k < lines.length; k++) if (first[0] + k >= 0 && first[0] + k < 4) pal[first[0] + k] = lines[k];
        }
        return pal;
    }

    // ---------------------------------------------------------------- compressed art
    private long bit;

    private int bits(int n) {
        int v = 0;
        for (int i = 0; i < n; i++) {
            v = (v << 1) | ((rom[(int) (bit >> 3)] >> (7 - (int) (bit & 7))) & 1);
            bit++;
        }
        return v;
    }

    /** Nemesis-compressed tiles (4 bits per pixel, 32 bytes per tile) */
    public byte[] nemesis(int pos) {
        int hdr = w16(pos);
        pos += 2;
        boolean xor = (hdr & 0x8000) != 0;
        int tiles = hdr & 0x7FFF;
        int[][] table = new int[9][256];
        for (int[] t : table) Arrays.fill(t, -1);
        int c = u8(pos++), nyb = 0;
        while (c != 0xFF) {
            if ((c & 0x80) != 0) {
                nyb = c & 0x0F;
                c = u8(pos++);
                continue;
            }
            int count = ((c >> 4) & 7) + 1, len = c & 0x0F, code = u8(pos++);
            if (len <= 8) table[len][code] = nyb | (count << 8);
            c = u8(pos++);
        }
        int total = tiles * 64, n = 0;
        byte[] nybs = new byte[total + 8];
        bit = pos * 8L;
        while (n < total) {
            int code = 0, len = 0;
            while (true) {
                code = (code << 1) | bits(1);
                len++;
                if (len == 6 && code == 0x3F) {
                    int count = bits(3) + 1, v = bits(4);
                    for (int k = 0; k < count && n < total; k++) nybs[n++] = (byte) v;
                    break;
                }
                if (len <= 8 && table[len][code] >= 0) {
                    int e = table[len][code];
                    for (int k = 0; k < (e >> 8) && n < total; k++) nybs[n++] = (byte) (e & 0x0F);
                    break;
                }
                if (len > 8) throw new IllegalStateException("Nemesis: bad code at " + Integer.toHexString(pos));
            }
        }
        byte[] out = new byte[tiles * 32];
        int prev = 0;
        for (int r = 0; r < tiles * 8; r++) {
            int v = 0;
            for (int k = 0; k < 8; k++) v = (v << 4) | nybs[r * 8 + k];
            if (xor) {
                v ^= prev;
                prev = v;
            }
            out[r * 4] = (byte) (v >>> 24);
            out[r * 4 + 1] = (byte) (v >>> 16);
            out[r * 4 + 2] = (byte) (v >>> 8);
            out[r * 4 + 3] = (byte) v;
        }
        return out;
    }

    private int kp, desc, kbits;

    private int kbit() {
        int v = desc & 1;
        desc >>>= 1;
        if (--kbits == 0) {
            desc = u8(kp) | (u8(kp + 1) << 8);
            kp += 2;
            kbits = 16;
        }
        return v;
    }

    /** one Kosinski stream at pos appended to out; returns the position after it */
    private int kosinski(int pos, ByteArrayOutputStream out) {
        kp = pos;
        desc = u8(kp) | (u8(kp + 1) << 8);
        kp += 2;
        kbits = 16;
        byte[] buf = new byte[0x20000];
        int n = 0;
        while (true) {
            if (kbit() == 1) {
                buf[n++] = rom[kp++];
                continue;
            }
            int count, off;
            if (kbit() == 1) {
                int lo = u8(kp), hi = u8(kp + 1);
                kp += 2;
                off = (((hi & 0xF8) << 5) | lo) - 0x2000;
                count = hi & 7;
                if (count == 0) {
                    int x = u8(kp++);
                    if (x == 0) break;
                    if (x == 1) continue;
                    count = x + 1;
                } else count += 2;
            } else {
                count = ((kbit() << 1) | kbit()) + 2;
                off = u8(kp++) - 0x100;
            }
            for (int k = 0; k < count; k++, n++) buf[n] = buf[n + off];
        }
        out.write(buf, 0, n);
        return kp;
    }

    public byte[] kos(int pos) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        kosinski(pos, o);
        return o.toByteArray();
    }

    /** Kosinski-moduled art: total size, then modules of 0x1000 bytes, each compressed on its own and padded to 16 bytes */
    public byte[] kosm(int pos) {
        int size = w16(pos);
        if (size == 0xA000) size = 0x8000;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int p = pos + 2, start = p;
        while (out.size() < size) {
            p = kosinski(p, out);
            if (out.size() >= size) break;
            p = start + ((p - start + 15) & ~15);
            start = p;
        }
        byte[] all = out.toByteArray();
        return Arrays.copyOf(all, Math.min(all.length, size));
    }

    public static byte[] cat(byte[]... parts) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (byte[] p : parts) o.write(p, 0, p.length);
        return o.toByteArray();
    }

    /** Enigma-compressed plane map: 16 bit words, each plus base */
    public int[] enigma(int pos, int base) {
        int nbits = u8(pos), mask = u8(pos + 1), inc = w16(pos + 2), lit = w16(pos + 4);
        bit = (pos + 6) * 8L;
        int[] out = new int[4096];
        int n = 0;
        while (true) {
            if (n + 64 > out.length) out = Arrays.copyOf(out, out.length * 2);
            if (bits(1) == 0) {
                int m = bits(1), cnt = bits(4) + 1;
                if (m == 0) for (int i = 0; i < cnt; i++) { out[n++] = inc; inc = (inc + 1) & 0xffff; }
                else for (int i = 0; i < cnt; i++) out[n++] = lit;
            } else {
                int m = bits(2), cnt = bits(4);
                if (m == 3 && cnt == 0xF) break;
                cnt++;
                if (m == 0) {
                    int v = inline(nbits, mask);
                    for (int i = 0; i < cnt; i++) out[n++] = v;
                } else if (m == 1) {
                    int v = inline(nbits, mask);
                    for (int i = 0; i < cnt; i++) { out[n++] = v; v = (v + 1) & 0xffff; }
                } else if (m == 2) {
                    int v = inline(nbits, mask);
                    for (int i = 0; i < cnt; i++) { out[n++] = v; v = (v - 1) & 0xffff; }
                } else for (int i = 0; i < cnt; i++) out[n++] = inline(nbits, mask);
            }
        }
        int[] r = Arrays.copyOf(out, n);
        for (int i = 0; i < n; i++) r[i] = (r[i] + base) & 0xffff;
        return r;
    }

    private int inline(int nbits, int mask) {
        int v = 0;
        int[] flags = { 0x8000, 0x4000, 0x2000, 0x1000, 0x800 }, bitn = { 4, 3, 2, 1, 0 };
        for (int i = 0; i < 5; i++) if ((mask & (1 << bitn[i])) != 0 && bits(1) != 0) v |= flags[i];
        return v | bits(nbits);
    }

    // ---------------------------------------------------------------- tiles, planes, sprites
    public static int tilePx(byte[] art, int ti, int r, int c) {
        int o = ti * 32 + r * 4 + c / 2;
        if (o < 0 || o >= art.length) return 0;
        return ((art[o] & 0xFF) >> (c % 2 == 0 ? 4 : 0)) & 15;
    }

    /** a plane map (wt x ht tiles) as an image; colour 0 is transparent unless opaque0 */
    public static Img plane(int[] words, int wt, int ht, byte[] art, int[][] pal, boolean opaque0) {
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

    /** the frame's pieces (S3K mappings): y, size, tile word, x */
    public int[][] pieces(int maps, int frame) {
        int tbl = maps + s16(w16(maps + 2 * frame)), n = w16(tbl);
        int[][] pc = new int[n][4];
        for (int i = 0; i < n; i++) {
            int a = tbl + 2 + 6 * i;
            pc[i] = new int[] { s8(u8(a)), u8(a + 1), w16(a + 2), s16(w16(a + 4)) };
        }
        return pc;
    }

    /** x0, y0, x1, y1 of a frame around the object's position */
    public int[] bounds(int maps, int frame) {
        int[] r = { Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE };
        for (int[] p : pieces(maps, frame)) {
            int w = ((p[1] >> 2) & 3) + 1, h = (p[1] & 3) + 1;
            r[0] = Math.min(r[0], p[3]);
            r[1] = Math.min(r[1], p[0]);
            r[2] = Math.max(r[2], p[3] + w * 8);
            r[3] = Math.max(r[3], p[0] + h * 8);
        }
        return r;
    }

    /** a frame drawn with the object's position at (ox, oy); the first piece is in front; colour 0 is transparent */
    public void draw(Img img, int ox, int oy, byte[] art, int maps, int frame, int[][] pal, int baseline, int tilebase) {
        int[][] pc = pieces(maps, frame);
        for (int i = pc.length - 1; i >= 0; i--) {
            int y = pc[i][0], size = pc[i][1], t = pc[i][2], x = pc[i][3];
            int w = ((size >> 2) & 3) + 1, h = (size & 3) + 1, line = (baseline + ((t >> 13) & 3)) & 3;
            boolean hf = (t & 0x800) != 0, vf = (t & 0x1000) != 0;
            int tile = (t & 0x7FF) + tilebase;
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

    public Img sprite(byte[] art, int maps, int frame, int[][] pal, int baseline, int tilebase) {
        int[] b = bounds(maps, frame);
        Img img = new Img(b[2] - b[0], b[3] - b[1]);
        draw(img, -b[0], -b[1], art, maps, frame, pal, baseline, tilebase);
        return img;
    }

    /** a tile strip (the menu font): count tiles from start, colour 0 shown as (40, 0, 40) so it can be keyed */
    public static Img tiles(byte[] art, int[] palLine, int cols, int start, int count) {
        int rows = (count + cols - 1) / cols;
        Img img = new Img(cols * 8, rows * 8);
        Arrays.fill(img.px, 0xFF280028);
        for (int i = 0; i < count; i++)
            for (int r = 0; r < 8; r++)
                for (int c = 0; c < 8; c++) {
                    int v = tilePx(art, start + i, r, c);
                    if (v != 0) img.px[((i / cols) * 8 + r) * img.w + (i % cols) * 8 + c] = palLine[v];
                }
        return img;
    }

    /** a VRAM image from (address, data) pairs */
    public static byte[] vram(Object... blocks) {
        byte[] v = new byte[VRAM];
        for (int i = 0; i < blocks.length; i += 2) {
            int addr = (Integer) blocks[i];
            byte[] d = (byte[]) blocks[i + 1];
            System.arraycopy(d, 0, v, addr, Math.min(d.length, VRAM - addr));
        }
        return v;
    }

    /** a sprite drawn the way Object.LoadSpritePatterns loads it: the DPLC entries copy uncompressed ROM art to the attribute's tile */
    public Img dplcFrame(int artSrc, int dplcTbl, int maps, int frame, int[][] pal, int attr) {
        int tile = attr & 0x7ff, t = tile * 32;
        byte[] v = new byte[VRAM];
        int a = dplcTbl + s16(w16(dplcTbl + 2 * frame)), n = w16(a) + 1;
        for (int i = 0; i < n; i++) {
            int e = w16(a + 2 + 2 * i), s = artSrc + (e & 0x7ff0) * 2, ln = ((e & 0xf) + 1) * 0x20;
            System.arraycopy(rom, s, v, t, Math.min(ln, VRAM - t));
            t += ln;
        }
        return sprite(v, maps, frame, pal, (attr >> 13) & 3, tile);
    }

    /** a character frame through its DPLC (character_graphics.lemon): entries (count - 1 in the top nibble) of 32 byte tiles from base */
    public byte[] charFrame(int base, int tbl, int frame, int vt) {
        byte[] v = new byte[VRAM * 2];
        int t = vt, a = tbl + s16(w16(tbl + 2 * frame)), n = s16(w16(a));
        for (int i = 0; i < n; i++) {
            int e = w16(a + 2 + 2 * i), s = base + ((e & 0xfff) << 5), ln = (0x10 + ((e & 0xf000) >> 8)) * 2;
            if (t + ln > v.length) break;
            System.arraycopy(rom, s, v, t, ln);
            t += ln;
        }
        return v;
    }
}

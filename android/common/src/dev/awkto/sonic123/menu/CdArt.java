// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import android.graphics.Bitmap;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Sonic CD's menu art, read at runtime out of the player's own Sonic CD Data.rsdk (2011 release, RSDKv3) and cached in
 * files/art/cd/ like the Sonic 1 / 2 art (Art.java). Nothing ships with the app.
 *
 * The pack format is RSDKv3's (the engine's Reader.cpp): a header size and a table of folders (names xor-ed with their length),
 * then per folder its files (name bit-inverted, size, bytes); every file is encrypted with keys derived from its size. The
 * sprite sheets are GIFs where palette index 0 is transparent (some sheets also use another index for unused space), so this
 * decodes the GIFs itself to keep the indices. The crops are the approved mockup's (mockup 3, option B for the characters).
 */
public final class CdArt {
    private static final String TAG = "sonic123";
    private static final int VERSION = 4; // 2: spin dash icons, the robot generator and the hologram; 3: Palmtree Panic 1 in each time period; 4: the right letters (A Present, B Past)

    private CdArt() {}

    public static boolean extracted(Art art) {
        return new File(art.dir("cd"), ".v" + VERSION).isFile();
    }

    /** reads the art into files/art/cd/; on a worker thread */
    public static void extract(Art art, File dataRsdk) {
        File out = art.dir("cd");
        long t0 = System.currentTimeMillis();
        try (Pack p = new Pack(dataRsdk)) {
            Sheet title = sheet(p, "Title/Title");
            save(out, "logo", crop(title, 1, 122, 220, 74, true, 0, 175));
            Sheet amy = sheet(p, "Menu/SonicAmy");
            save(out, "sonic-amy", crop(amy, 0, 0, 256, 256, true, 0));
            Sheet m1 = sheet(p, "Menu/MenuGfx1_EN");
            save(out, "emblem", crop(m1, 154, 235, 132, 113, true, 0, 31));
            Sheet m2 = sheet(p, "Menu/MenuGfx2_EN");
            save(out, "face-sonic", crop(m2, 1, 325, 36, 31, true, 0, 255, 31));
            save(out, "face-tails", crop(m2, 40, 325, 31, 31, true, 0, 255, 31));
            save(out, "face-lock", crop(m2, 72, 333, 32, 31, true, 0, 255, 31));
            Sheet ta = sheet(p, "TAttack/TimeAttack");
            String[] zones = { "pp", "cc", "tt", "qq", "ww", "ss", "mm" };
            int[][] zxy = { { 0, 0 }, { 256, 0 }, { 384, 0 }, { 0, 144 }, { 128, 144 }, { 256, 144 }, { 384, 144 } };
            for (int k = 0; k < 7; k++) save(out, "ta-" + zones[k], crop(ta, zxy[k][0], zxy[k][1], 128, 144, false));
            int[][] xxy = { { 0, 288 }, { 128, 288 }, { 256, 288 }, { 384, 288 }, { 0, 432 }, { 128, 432 }, { 256, 432 }, { 384, 432 } };
            for (int k = 0; k < 8; k++) save(out, "ta-x" + k, crop(ta, xxy[k][0], xxy[k][1], 128, 144, false));
            Sheet score = sheet(p, "Special/ScoreScreen");
            for (int k = 0; k < 7; k++) save(out, "stone-" + k, crop(score, k * 17, 31, 16, 16, false, 0));
            Sheet disp = sheet(p, "Global/Display");
            save(out, "hud-past", crop(disp, 90, 67, 32, 16, false));
            save(out, "hud-future", crop(disp, 123, 67, 32, 16, false));
            Sheet metal = sheet(p, "Menu/MetalSonic");
            save(out, "post-past", crop(metal, 196, 52, 31, 64, true, 0, 15));
            save(out, "post-future", crop(metal, 196, 117, 32, 64, true, 0, 15));
            // option B: the in-game standing frames ("Stopped", frame 0 of Sonic.ani / Tails.ani), Metal Sonic's from Stardust Speedway
            save(out, "ig-sonic", crop(sheet(p, "Players/Sonic1"), 1, 1, 28, 39, true, 0));
            save(out, "ig-tails", crop(sheet(p, "Players/Tails1"), 1, 1, 24, 32, true, 0));
            save(out, "ig-metal", crop(sheet(p, "R7/Objects3"), 1, 1, 40, 40, true, 0));
            // the Spin dash quick toggle: Sonic.ani "Jumping" frame 0 (the Classic ball) and "Spin Dash" frame 3 (the Modern oval)
            int[] ball = animFrame(p, "Sonic", "Jumping", 0);
            if (ball != null) save(out, "spin-classic", crop(sheet(p, SHEET[0]), ball[0], ball[1], ball[2], ball[3], true, 0));
            int[] oval = animFrame(p, "Sonic", "Spin Dash", 3);
            if (oval != null) save(out, "spin-modern", crop(sheet(p, SHEET[0]), oval[0], oval[1], oval[2], oval[3], true, 0));
            // the Past's robot generator (Transporter.txt: Items3 frames "Transporter Frame 0" and "Transporter Destroyed") and Metal Sonic's hologram
            Sheet items = sheet(p, "Global/Items3");
            save(out, "gen-ok", crop(items, 175, 61, 80, 24, true, 0));
            save(out, "gen-broken", crop(items, 175, 44, 80, 16, true, 0));
            save(out, "holo", crop(items, 175, 136, 40, 40, true, 0));
            // Palmtree Panic act 1 in each period, drawn from the stage data (pp-past / pp-present / pp-good / pp-bad)
            // (period ids as the game's: 0 Present = R11A, 1 Past = R11B, 2 Good Future = R11C, 3 Bad Future = R11D)
            String[] names = { "present", "past", "good", "bad" };
            for (int k = 0; k < 4; k++) {
                String folder = PlayModes.cdFolder(0, 1, k);
                try {
                    save(out, "pp-" + names[k], periodPic(p, folder));
                } catch (Exception e) {
                    Log.w(TAG, "art: cd: " + folder, e);
                }
            }
            new FileOutputStream(new File(out, ".v" + VERSION)).close();
            Log.i(TAG, "art: cd extracted in " + (System.currentTimeMillis() - t0) + " ms");
        } catch (Exception e) {
            Log.w(TAG, "art: extracting cd failed", e);
        }
        art.forget();
    }

    // ---------------------------------------------------------------- a stage picture (RSDKv3 stage files, TimeFlash Scene.cpp / Drawing.cpp)
    /**
     * Act 1 of a stage folder as the game draws it at the start: the background layer (parallax), then the foreground layer, 320x240
     * from the left edge at the player start. Only the stage's own files are read (palette, 16x16 tiles, 128x128 chunks, the act layout
     * and Backgrounds.bin); no sprites.
     */
    private static Bitmap periodPic(Pack p, String folder) throws IOException {
        String base = "Data/Stages/" + folder + "/";
        byte[] master = p.read("Data/Palettes/MasterPalette.act"), cfg = p.read(base + "StageConfig.bin"), chb = p.read(base + "128x128Tiles.bin");
        byte[] gifb = p.read(base + "16x16Tiles.gif"), act = p.read(base + "Act1.bin"), bg = p.read(base + "Backgrounds.bin");
        if (master == null || cfg == null || chb == null || gifb == null || act == null) return null;
        int[] pal = new int[256];
        for (int i = 0; i < 256; i++) pal[i] = (master[i * 3] & 0xFF) << 16 | (master[i * 3 + 1] & 0xFF) << 8 | (master[i * 3 + 2] & 0xFF);
        for (int i = 96; i < 128; i++) { // the stage's own colours
            int q = 1 + (i - 96) * 3;
            pal[i] = (cfg[q] & 0xFF) << 16 | (cfg[q + 1] & 0xFF) << 8 | (cfg[q + 2] & 0xFF);
        }
        Sheet tiles = Gif.decode(gifb);
        for (int i = 128; i < 256; i++) pal[i] = tiles.pal[i]; // the tile sheet's colours
        int transparent = tiles.idx[0] & 0xFF;
        // chunks: 512 of 8 x 8 tiles, 3 bytes each: [0] = plane<<4 | flip<<2 | tile bits 8-9, [1] = tile bits 0-7
        int[] chunkTile = new int[512 * 64], chunkDir = new int[512 * 64];
        for (int i = 0; i < 512 * 64 && i * 3 + 2 < chb.length; i++) {
            int e0 = (chb[i * 3] & 0xFF) & 0x3F;
            chunkDir[i] = (e0 >> 2) & 3;
            chunkTile[i] = (chb[i * 3 + 1] & 0xFF) + ((e0 & 3) << 8);
        }
        // the act: title, 4 layer ids, mid point, size, layout, type names, objects (the first is the player start)
        int q = 0;
        q += 1 + (act[q] & 0xFF);
        int layer0 = act[q] & 0xFF;
        q += 5;
        int xs = act[q] & 0xFF, ys = act[q + 1] & 0xFF;
        q += 2;
        int[] fg = new int[xs * ys];
        for (int i = 0; i < xs * ys; i++) fg[i] = ((act[q + i * 2] & 0xFF) << 8 | (act[q + i * 2 + 1] & 0xFF)) & 0x1FF;
        q += xs * ys * 2;
        int tn = act[q++] & 0xFF;
        for (int i = 0; i < tn; i++) q += 1 + (act[q] & 0xFF);
        int objs = (act[q] & 0xFF) << 8 | (act[q + 1] & 0xFF);
        q += 2;
        int py = objs > 0 ? (act[q + 4] & 0xFF) << 8 | (act[q + 5] & 0xFF) : 0;
        final int W = 320, H = 240;
        int camX = 0, camY = Math.max(0, Math.min(ys * 128 - H, py - 150));
        int[] out = new int[W * H];
        // the background layer: line scroll picks the parallax entry of each row
        if (bg != null && layer0 > 0) {
            int b = 0, layers = bg[b++] & 0xFF, hec = bg[b++] & 0xFF;
            int[] hpf = new int[hec];
            for (int i = 0; i < hec; i++) {
                hpf[i] = (bg[b] & 0xFF) << 8 | (bg[b + 1] & 0xFF);
                b += 4;
            }
            int vec = bg[b++] & 0xFF;
            b += vec * 4;
            for (int l = 1; l <= layers && b + 6 <= bg.length; l++) {
                int bx = bg[b] & 0xFF, by = bg[b + 1] & 0xFF, pf = (bg[b + 3] & 0xFF) << 8 | (bg[b + 4] & 0xFF);
                b += 6;
                byte[] ls = new byte[0x8000];
                int lp = 0;
                while (b < bg.length) {
                    int v = bg[b++] & 0xFF;
                    if (v == 0xFF) {
                        int v1 = bg[b++] & 0xFF;
                        if (v1 == 0xFF) break;
                        int cnt = (bg[b++] & 0xFF) - 1;
                        for (int c = 0; c < cnt && lp < ls.length; c++) ls[lp++] = (byte) v1;
                    } else if (lp < ls.length) ls[lp++] = (byte) v;
                }
                int[] lay = new int[bx * by];
                for (int i = 0; i < bx * by; i++) lay[i] = ((bg[b + i * 2] & 0xFF) << 8 | (bg[b + i * 2 + 1] & 0xFF)) & 0x1FF;
                b += bx * by * 2;
                if (l != layer0) continue;
                int fullH = by << 7, ysc = (camY * pf) >> 8;
                for (int r = 0; r < H; r++) {
                    int ty = (ysc + r) % fullH;
                    int li = ls[ty] & 0xFF;
                    int cx = li < hec ? ((camX * hpf[li]) >> 8) % (bx << 7) : 0;
                    for (int x = 0; x < W; x++) {
                        int v = stagePx(tiles, chunkTile, chunkDir, lay, bx, by, cx + x, ty);
                        if (v != transparent) out[r * W + x] = 0xFF000000 | pal[v];
                    }
                }
            }
        }
        for (int r = 0; r < H; r++)
            for (int x = 0; x < W; x++) {
                int v = stagePx(tiles, chunkTile, chunkDir, fg, xs, ys, camX + x, camY + r);
                if (v != transparent) out[r * W + x] = 0xFF000000 | pal[v];
                else if (out[r * W + x] == 0) out[r * W + x] = 0xFF000000;
            }
        return Bitmap.createBitmap(out, W, H, Bitmap.Config.ARGB_8888);
    }

    /** the palette index at a pixel of a layer of 128 x 128 chunks */
    private static int stagePx(Sheet tiles, int[] chunkTile, int[] chunkDir, int[] lay, int w, int h, int x, int y) {
        int c = lay[((y >> 7) % h) * w + ((x >> 7) % w)];
        int ti = c * 64 + (((y & 0x7F) >> 4) << 3) + ((x & 0x7F) >> 4);
        int tx = x & 15, ty = y & 15, d = chunkDir[ti];
        if ((d & 1) != 0) tx = 15 - tx;
        if ((d & 2) != 0) ty = 15 - ty;
        int o = chunkTile[ti] * 256 + ty * 16 + tx;
        return o < tiles.idx.length ? tiles.idx[o] & 0xFF : 0;
    }

    // ---------------------------------------------------------------- animation files (RSDKv3 .ani, Animation.cpp LoadAnimationFile)
    private static final String[] SHEET = new String[1]; // the sheet the last animFrame read from (a name below Data/Sprites, without .gif)

    /** the sprite rectangle {x, y, w, h} of a frame of a named animation in Data/Animations/<ani>.ani, or null */
    static int[] animFrame(Pack p, String ani, String anim, int frame) throws IOException {
        byte[] b = p.read("Data/Animations/" + ani + ".ani");
        if (b == null) return null;
        int o = 0, sheets = b[o++] & 0xFF;
        String[] names = new String[sheets];
        for (int i = 0; i < sheets; i++) {
            int n = b[o++] & 0xFF;
            names[i] = new String(b, o, n, StandardCharsets.ISO_8859_1).replaceAll("\\.gif$", "");
            o += n;
        }
        int count = b[o++] & 0xFF;
        for (int a = 0; a < count; a++) {
            int n = b[o++] & 0xFF;
            String name = new String(b, o, n, StandardCharsets.ISO_8859_1);
            o += n;
            int frames = b[o] & 0xFF;
            o += 4; // frame count, speed, loop point, rotation style
            for (int f = 0; f < frames; f++, o += 8) {
                if (name.equals(anim) && f == frame) {
                    SHEET[0] = names[Math.min(sheets - 1, b[o] & 0xFF)];
                    return new int[] { b[o + 2] & 0xFF, b[o + 3] & 0xFF, b[o + 4] & 0xFF, b[o + 5] & 0xFF };
                }
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- sheets and crops
    static final class Sheet {
        int w, h;
        byte[] idx;
        int[] pal;
    }

    private static Sheet sheet(Pack p, String name) throws IOException {
        byte[] b = p.read("Data/Sprites/" + name + ".gif");
        if (b == null) {
            Log.w(TAG, "art: cd: no " + name);
            return null;
        }
        return Gif.decode(b);
    }

    /** crop; bg = palette indices that are transparent (none given: opaque); trim to the visible pixels */
    private static Bitmap crop(Sheet s, int x, int y, int w, int h, boolean trim, int... bg) {
        if (s == null) return null;
        w = Math.min(w, s.w - x);
        h = Math.min(h, s.h - y);
        if (w <= 0 || h <= 0) return null;
        int[] px = new int[w * h];
        int x0 = w, y0 = h, x1 = -1, y1 = -1;
        for (int j = 0; j < h; j++)
            for (int i = 0; i < w; i++) {
                int ix = s.idx[(y + j) * s.w + x + i] & 0xFF;
                boolean clear = false;
                for (int b : bg) if (b == ix) clear = true;
                if (clear) continue;
                px[j * w + i] = 0xFF000000 | s.pal[ix];
                if (i < x0) x0 = i;
                if (i > x1) x1 = i;
                if (j < y0) y0 = j;
                if (j > y1) y1 = j;
            }
        Bitmap b = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
        if (!trim || x1 < 0) return b;
        return Bitmap.createBitmap(b, x0, y0, x1 - x0 + 1, y1 - y0 + 1);
    }

    private static void save(File dir, String name, Bitmap b) throws IOException {
        if (b == null) return;
        try (FileOutputStream o = new FileOutputStream(new File(dir, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, o);
        }
    }

    // ---------------------------------------------------------------- GIF (palette indices kept)
    static final class Gif {
        static Sheet decode(byte[] d) throws IOException {
            if (d.length < 13 || d[0] != 'G' || d[1] != 'I' || d[2] != 'F') throw new IOException("not a GIF");
            Sheet s = new Sheet();
            s.w = u16(d, 6);
            s.h = u16(d, 8);
            int flags = d[10] & 0xFF, p = 13;
            int[] global = null;
            if ((flags & 0x80) != 0) {
                int n = 2 << (flags & 7);
                global = palette(d, p, n);
                p += n * 3;
            }
            s.idx = new byte[s.w * s.h];
            while (p < d.length) {
                int b = d[p++] & 0xFF;
                if (b == 0x21) { // extension: skip its sub-blocks
                    p++;
                    while (p < d.length && d[p] != 0) p += (d[p] & 0xFF) + 1;
                    p++;
                } else if (b == 0x2C) {
                    int ix = u16(d, p), iy = u16(d, p + 2), iw = u16(d, p + 4), ih = u16(d, p + 6), f = d[p + 8] & 0xFF;
                    p += 9;
                    int[] pal = global;
                    if ((f & 0x80) != 0) {
                        int n = 2 << (f & 7);
                        pal = palette(d, p, n);
                        p += n * 3;
                    }
                    s.pal = pal != null ? pal : new int[256];
                    if (s.pal.length < 256) {
                        int[] full = new int[256];
                        System.arraycopy(s.pal, 0, full, 0, s.pal.length);
                        s.pal = full;
                    }
                    int min = d[p++] & 0xFF;
                    java.io.ByteArrayOutputStream data = new java.io.ByteArrayOutputStream();
                    while (p < d.length && d[p] != 0) {
                        int n = d[p] & 0xFF;
                        data.write(d, p + 1, Math.min(n, d.length - p - 1));
                        p += n + 1;
                    }
                    p++;
                    byte[] pix = lzw(data.toByteArray(), min, iw * ih);
                    boolean inter = (f & 0x40) != 0;
                    int[] rows = new int[ih];
                    if (inter) {
                        int r = 0;
                        for (int y = 0; y < ih; y += 8) rows[r++] = y;
                        for (int y = 4; y < ih; y += 8) rows[r++] = y;
                        for (int y = 2; y < ih; y += 4) rows[r++] = y;
                        for (int y = 1; y < ih; y += 2) rows[r++] = y;
                    } else for (int y = 0; y < ih; y++) rows[y] = y;
                    for (int r = 0; r < ih; r++) {
                        int ty = iy + rows[r];
                        if (ty < 0 || ty >= s.h) continue;
                        for (int x = 0; x < iw; x++) {
                            int tx = ix + x;
                            if (tx >= 0 && tx < s.w) s.idx[ty * s.w + tx] = pix[r * iw + x];
                        }
                    }
                    return s; // the first image is the sheet
                } else break;
            }
            throw new IOException("GIF without an image");
        }

        private static int[] palette(byte[] d, int p, int n) {
            int[] pal = new int[n];
            for (int i = 0; i < n; i++)
                pal[i] = (d[p + i * 3] & 0xFF) << 16 | (d[p + i * 3 + 1] & 0xFF) << 8 | (d[p + i * 3 + 2] & 0xFF);
            return pal;
        }

        private static int u16(byte[] d, int o) { return (d[o] & 0xFF) | (d[o + 1] & 0xFF) << 8; }

        private static byte[] lzw(byte[] data, int minSize, int count) {
            byte[] out = new byte[count];
            int clear = 1 << minSize, end = clear + 1;
            int[] prefix = new int[4096];
            byte[] suffix = new byte[4096], stack = new byte[4097];
            int size = minSize + 1, mask = (1 << size) - 1, next = clear + 2, old = -1, first = 0;
            int bits = 0, acc = 0, pos = 0, o = 0;
            for (int i = 0; i < clear; i++) suffix[i] = (byte) i;
            while (o < count) {
                while (bits < size) {
                    if (pos >= data.length) return out;
                    acc |= (data[pos++] & 0xFF) << bits;
                    bits += 8;
                }
                int code = acc & mask;
                acc >>>= size;
                bits -= size;
                if (code == clear) {
                    size = minSize + 1;
                    mask = (1 << size) - 1;
                    next = clear + 2;
                    old = -1;
                    continue;
                }
                if (code == end) break;
                if (old == -1) {
                    out[o++] = suffix[code];
                    old = code;
                    first = code;
                    continue;
                }
                int in = code, sp = 0;
                if (code >= next) {
                    stack[sp++] = (byte) first;
                    code = old;
                }
                while (code >= clear) {
                    stack[sp++] = suffix[code];
                    code = prefix[code];
                }
                first = suffix[code] & 0xFF;
                stack[sp++] = (byte) first;
                if (next < 4096) {
                    prefix[next] = old;
                    suffix[next] = (byte) first;
                    next++;
                    if ((next & mask) == 0 && next < 4096) {
                        size++;
                        mask = (1 << size) - 1;
                    }
                }
                old = in;
                while (sp > 0 && o < count) out[o++] = stack[--sp];
            }
            return out;
        }
    }

    // ---------------------------------------------------------------- the RSDKv3 data pack
    static final class Pack implements AutoCloseable {
        private static final byte[] KA = "4RaS9D7KaEbxcp2o5r6t\0".getBytes(StandardCharsets.ISO_8859_1);
        private static final byte[] KB = "3tRaUxLmEaSn\0".getBytes(StandardCharsets.ISO_8859_1);
        private final RandomAccessFile f;
        private final Map<String, long[]> files = new HashMap<>(); // lower-case name -> offset, size

        Pack(File path) throws IOException {
            f = new RandomAccessFile(path, "r");
            long len = f.length();
            byte[] head = new byte[6];
            f.readFully(head);
            long hs = (head[0] & 0xFFL) | (head[1] & 0xFFL) << 8 | (head[2] & 0xFFL) << 16 | (head[3] & 0xFFL) << 24;
            int dc = (head[4] & 0xFF) | (head[5] & 0xFF) << 8;
            if (hs <= 0 || hs > len || dc <= 0 || dc > 4096) throw new IOException("not an RSDKv3 data pack");
            byte[] table = new byte[(int) hs - 6];
            f.readFully(table);
            String[] names = new String[dc];
            long[] offs = new long[dc];
            int p = 0;
            for (int i = 0; i < dc; i++) {
                int n = table[p++] & 0xFF;
                byte[] nb = new byte[n];
                for (int k = 0; k < n; k++) nb[k] = (byte) ((table[p + k] ^ (0xFF - n)) & 0xFF);
                p += n;
                names[i] = new String(nb, StandardCharsets.ISO_8859_1);
                offs[i] = (table[p] & 0xFFL) | (table[p + 1] & 0xFFL) << 8 | (table[p + 2] & 0xFFL) << 16 | (table[p + 3] & 0xFFL) << 24;
                p += 4;
            }
            byte[] hdr = new byte[256 + 4];
            for (int i = 0; i < dc; i++) {
                long q = offs[i] + hs, end = (i + 1 < dc ? offs[i + 1] : len - hs) + hs;
                while (q < end) {
                    f.seek(q);
                    int n = f.read();
                    if (n < 0) break;
                    f.readFully(hdr, 0, n + 4);
                    byte[] nb = new byte[n];
                    for (int k = 0; k < n; k++) nb[k] = (byte) (~hdr[k] & 0xFF);
                    long size = (hdr[n] & 0xFFL) | (hdr[n + 1] & 0xFFL) << 8 | (hdr[n + 2] & 0xFFL) << 16 | (hdr[n + 3] & 0xFFL) << 24;
                    long data = q + 1 + n + 4;
                    files.put((names[i] + new String(nb, StandardCharsets.ISO_8859_1)).toLowerCase(Locale.ROOT), new long[] { data, size });
                    q = data + size;
                }
            }
        }

        byte[] read(String name) throws IOException {
            long[] e = files.get(name.toLowerCase(Locale.ROOT));
            if (e == null) return null;
            byte[] b = new byte[(int) e[1]];
            f.seek(e[0]);
            f.readFully(b);
            return decrypt(b, b.length);
        }

        private static byte[] decrypt(byte[] buf, int size) {
            int no = (size & 0x1FC) >> 2, pb = (no % 9) + 1, pa = (no % pb) + 1;
            boolean sw = false;
            byte[] out = new byte[buf.length];
            for (int k = 0; k < buf.length; k++) {
                int d = (buf[k] & 0xFF) ^ (KB[pb] & 0xFF) ^ no;
                pb++;
                if (sw) d = ((d & 0xF) << 4) | (d >> 4);
                d ^= KA[pa] & 0xFF;
                pa++;
                out[k] = (byte) d;
                if (pa <= 19 || pb <= 11) {
                    if (pa > 19) { pa = 1; sw = !sw; }
                    if (pb > 11) { pb = 1; sw = !sw; }
                } else {
                    no = (no + 1) & 0x7F;
                    if (sw) { sw = false; pa = (no % 12) + 6; pb = (no % 5) + 4; }
                    else { sw = true; pa = (no % 15) + 3; pb = (no % 7) + 1; }
                }
            }
            return out;
        }

        @Override
        public void close() throws IOException { f.close(); }
    }
}

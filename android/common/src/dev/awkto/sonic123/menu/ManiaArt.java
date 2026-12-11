// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import android.graphics.Bitmap;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Sonic Mania's menu art, read at runtime out of the player's own Data.rsdk (RSDKv5) and cached in files/art/mania/ like
 * the other games' art. Nothing ships with the app.
 *
 * The pack (the RSDKv5 decomp's Reader.cpp): "RSDK" 'v' version, a file count, then per file its MD5 name hash, offset and
 * size (top bit: encrypted, with keys from the upper-case name and the size). Sprites are animation files (.bin: sheets,
 * animations, frames with their sheet rectangle and pivot) over GIF sheets where palette index 0 is transparent.
 * The pictures are the approved mockup's (mockup 3): the title logo (put together the way the title screen draws it), the
 * title screen's Sonic, and from the save select the character pictures, life icons and zone pictures.
 */
public final class ManiaArt {
    private static final String TAG = "sonic123";
    private static final int VERSION = 4; // 3: Encore save select art (3: the logo is the title text only was 2)

    private ManiaArt() {}

    /** own marker (not Art's .v1: the slot icons of the other families must keep coming from Sonic 1 / 2) */
    public static boolean extracted(Art art) {
        return new File(art.dir("mania"), ".mania" + VERSION).isFile();
    }

    public static void forget(Art art) {
        new File(art.dir("mania"), ".mania" + VERSION).delete();
    }

    /** reads the art into files/art/mania/; on a worker thread */
    public static void extract(Art art, File dataRsdk) {
        File out = art.dir("mania");
        long t0 = System.currentTimeMillis();
        try (Pack p = new Pack(dataRsdk)) {
            save(out, "logo", logo(p));
            Anim ts = anim(p, "Title/Sonic.bin");
            if (ts != null) save(out, "title-sonic", frame(p, ts, "Sonic", 48));
            Anim ss = anim(p, "UI/SaveSelect.bin");
            if (ss != null) {
                each(p, ss, "Players", out, "player"); // 0 Sonic, 1 Tails, 2 Knuckles, 3 Sonic & Tails, 4 Mighty, 5 Ray
                each(p, ss, "Life Icons", out, "life");
                each(p, ss, "Zone Icons", out, "zone"); // Mania Mode order, GameDef.MANIA_ZONES (+ Egg Reverie)
                // Encore Mode's Green Hill: the same picture with the Encore stage palette (GHZ's ZoneSetup loads EncoreGHZ.act into the
                // first eight palette rows), for the Encore play-mode tile. Plus content only.
                byte[] act = p.read("Data/Palettes/EncoreGHZ.act");
                if (act != null && act.length >= 384) {
                    int[] ov = new int[256];
                    java.util.Arrays.fill(ov, -1);
                    for (int i = 0; i < 128; i++) ov[i] = (act[i * 3] & 0xFF) << 16 | (act[i * 3 + 1] & 0xFF) << 8 | (act[i * 3 + 2] & 0xFF);
                    save(out, "zone-enc-0", frameBitmap(p, ss, ss.frame("Zone Icons", 0), ov));
                }
                each(p, ss, "Emeralds", out, "em");
                // Plus: whatever Encore art the save select has (the zone pictures and characters of Encore Mode), by animation name
                StringBuilder names = new StringBuilder();
                for (Map.Entry<String, int[][]> e : ss.anims.entrySet()) {
                    names.append(e.getKey()).append('(').append(e.getValue().length).append(") ");
                    if (e.getKey().toLowerCase(java.util.Locale.ROOT).contains("encore"))
                        each(p, ss, e.getKey(), out, "enc-" + e.getKey().toLowerCase(java.util.Locale.ROOT).replace(' ', '_'));
                }
                Log.i(TAG, "art: mania SaveSelect animations: " + names);
            }
            new FileOutputStream(new File(out, ".mania" + VERSION)).close();
            Log.i(TAG, "art: mania extracted in " + (System.currentTimeMillis() - t0) + " ms");
        } catch (Exception e) {
            Log.w(TAG, "art: extracting mania failed", e);
        }
        art.forget();
    }

    // ---------------------------------------------------------------- the title logo
    /** TitleLogo: the emblem is drawn twice (mirrored for the right half); the ring bottom, ribbon and MANIA are separate
     *  entities below it (offsets from Title's scene) */
    private static Bitmap logo(Pack p) throws IOException {
        Anim a = anim(p, "Title/Logo.bin");
        if (a == null) return null;
        // P16: the card's logo is just the "SONIC MANIA" lettering: the ribbon with SONIC and the MANIA title, without the emblem,
        // wings and ring the characters appear in (offsets from Title's scene, as the title screen draws them)
        int[][] f = { a.frame("Ribbon Center", 0), a.frame("Game Title", 0) };
        int[] dy = { 46, 84 };
        Bitmap[] im = new Bitmap[2];
        int[] px = new int[2], py = new int[2];
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE;
        for (int k = 0; k < 2; k++) {
            if (f[k] == null) return null;
            im[k] = frameBitmap(p, a, f[k]);
            if (im[k] == null) return null;
            px[k] = f[k][7];
            py[k] = f[k][8] + dy[k];
            x0 = Math.min(x0, px[k]);
            y0 = Math.min(y0, py[k]);
            x1 = Math.max(x1, px[k] + im[k].getWidth());
            y1 = Math.max(y1, py[k] + im[k].getHeight());
        }
        int w = x1 - x0, h = y1 - y0;
        int[] out = new int[w * h];
        for (int k = 0; k < 2; k++) {
            int iw = im[k].getWidth(), ih = im[k].getHeight();
            int[] src = new int[iw * ih];
            im[k].getPixels(src, 0, iw, 0, 0, iw, ih);
            for (int j = 0; j < ih; j++)
                for (int i = 0; i < iw; i++) {
                    int c = src[j * iw + i];
                    if ((c >>> 24) != 0) out[(py[k] - y0 + j) * w + px[k] - x0 + i] = c;
                }
        }
        // trim to the visible pixels
        int bx0 = w, by0 = h, bx1 = -1, by1 = -1;
        for (int j = 0; j < h; j++)
            for (int i = 0; i < w; i++)
                if ((out[j * w + i] >>> 24) != 0) {
                    bx0 = Math.min(bx0, i);
                    by0 = Math.min(by0, j);
                    bx1 = Math.max(bx1, i);
                    by1 = Math.max(by1, j);
                }
        if (bx1 < 0) return null;
        int tw = bx1 - bx0 + 1, th = by1 - by0 + 1;
        int[] t = new int[tw * th];
        for (int j = 0; j < th; j++) System.arraycopy(out, (by0 + j) * w + bx0, t, j * tw, tw);
        // the sheet's pure green marks spots the engine fills in: clear them; the ring's dark inside is see-through too
        for (int i = 0; i < t.length; i++)
            if (t[i] == 0xFF00FF00) t[i] = 0;
        flood(t, tw, th, tw / 2, Math.min(60, th - 1));
        return Bitmap.createBitmap(t, tw, th, Bitmap.Config.ARGB_8888);
    }

    /** clear the area of exactly one colour around (x, y) */
    private static void flood(int[] px, int w, int h, int x, int y) {
        int c = px[y * w + x];
        if (c == 0) return;
        ArrayDeque<Integer> q = new ArrayDeque<>();
        q.add(y * w + x);
        px[y * w + x] = 0;
        while (!q.isEmpty()) {
            int i = q.poll(), cx = i % w, cy = i / w;
            int[] n = { cx > 0 ? i - 1 : -1, cx < w - 1 ? i + 1 : -1, cy > 0 ? i - w : -1, cy < h - 1 ? i + w : -1 };
            for (int k : n)
                if (k >= 0 && px[k] == c) {
                    px[k] = 0;
                    q.add(k);
                }
        }
    }

    private static Bitmap mirror(Bitmap b) {
        if (b == null) return null;
        android.graphics.Matrix m = new android.graphics.Matrix();
        m.preScale(-1, 1);
        return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, false);
    }

    // ---------------------------------------------------------------- animations and frames
    private static final class Anim {
        String[] sheets;
        final Map<String, int[][]> anims = new HashMap<>(); // frame: sheet, duration, unicode, x, y, w, h, pivot x, pivot y

        int[] frame(String name, int i) {
            int[][] f = anims.get(name);
            return f != null && i < f.length ? f[i] : null;
        }
    }

    private static Anim anim(Pack p, String name) throws IOException {
        byte[] b = p.read("Data/Sprites/" + name);
        if (b == null) {
            Log.w(TAG, "art: mania: no " + name);
            return null;
        }
        Anim a = new Anim();
        int[] pos = { 8 };
        int sc = b[pos[0]++] & 0xFF;
        a.sheets = new String[sc];
        for (int k = 0; k < sc; k++) a.sheets[k] = str(b, pos);
        int hc = b[pos[0]++] & 0xFF;
        for (int k = 0; k < hc; k++) str(b, pos);
        int ac = u16(b, pos[0]);
        pos[0] += 2;
        for (int k = 0; k < ac; k++) {
            String nm = str(b, pos);
            int fc = u16(b, pos[0]);
            pos[0] += 6;
            int[][] fr = new int[fc][];
            for (int j = 0; j < fc; j++) {
                int o = pos[0];
                fr[j] = new int[] { b[o] & 0xFF, u16(b, o + 1), u16(b, o + 3), u16(b, o + 5), u16(b, o + 7), u16(b, o + 9),
                    u16(b, o + 11), (short) u16(b, o + 13), (short) u16(b, o + 15) };
                pos[0] += 17 + hc * 8;
            }
            a.anims.put(nm, fr);
        }
        return a;
    }

    private static String str(byte[] b, int[] pos) {
        int l = b[pos[0]++] & 0xFF;
        int n = l;
        while (n > 0 && b[pos[0] + n - 1] == 0) n--;
        String s = new String(b, pos[0], n, StandardCharsets.ISO_8859_1);
        pos[0] += l;
        return s;
    }

    private static int u16(byte[] b, int o) { return (b[o] & 0xFF) | (b[o + 1] & 0xFF) << 8; }

    private static final Map<String, CdArt.Sheet> sheetCache = new HashMap<>();

    private static Bitmap frameBitmap(Pack p, Anim a, int[] f) throws IOException {
        return frameBitmap(p, a, f, null);
    }

    /** pal: replacement colours (RGB, per palette index; -1 keeps the sheet's own) or null */
    private static Bitmap frameBitmap(Pack p, Anim a, int[] f, int[] pal) throws IOException {
        if (f == null || f[5] == 0 || f[6] == 0 || f[0] >= a.sheets.length) return null;
        String sn = a.sheets[f[0]];
        CdArt.Sheet s = sheetCache.get(sn);
        if (s == null) {
            byte[] g = p.read("Data/Sprites/" + sn);
            if (g == null) return null;
            s = CdArt.Gif.decode(g);
            sheetCache.put(sn, s);
        }
        int x = f[3], y = f[4], w = Math.min(f[5], s.w - x), h = Math.min(f[6], s.h - y);
        if (w <= 0 || h <= 0) return null;
        int[] px = new int[w * h];
        for (int j = 0; j < h; j++)
            for (int i = 0; i < w; i++) {
                int ix = s.idx[(y + j) * s.w + x + i] & 0xFF;
                if (ix != 0) px[j * w + i] = 0xFF000000 | (pal != null && pal[ix] >= 0 ? pal[ix] : s.pal[ix]);
            }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
    }

    private static Bitmap frame(Pack p, Anim a, String name, int i) throws IOException {
        return frameBitmap(p, a, a.frame(name, i));
    }

    private static void each(Pack p, Anim a, String name, File out, String prefix) throws IOException {
        int[][] fr = a.anims.get(name);
        if (fr == null) return;
        for (int i = 0; i < fr.length; i++) save(out, prefix + "-" + i, frameBitmap(p, a, fr[i]));
    }

    private static void save(File dir, String name, Bitmap b) throws IOException {
        if (b == null) return;
        try (FileOutputStream o = new FileOutputStream(new File(dir, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, o);
        }
    }

    // ---------------------------------------------------------------- the RSDKv5 pack
    static final class Pack implements AutoCloseable {
        private final RandomAccessFile file;
        private final Map<String, long[]> entries = new HashMap<>(); // name hash (hex) -> offset, size, encrypted

        Pack(File path) throws IOException {
            sheetCache.clear();
            file = new RandomAccessFile(path, "r");
            byte[] head = new byte[8];
            file.readFully(head);
            if (head[0] != 'R' || head[1] != 'S' || head[2] != 'D' || head[3] != 'K' || head[4] != 'v') {
                file.close();
                throw new IOException("not an RSDKv5 data pack");
            }
            int count = (head[6] & 0xFF) | (head[7] & 0xFF) << 8;
            byte[] all = new byte[count * 24];
            file.readFully(all);
            for (int i = 0; i < count; i++) {
                int o = i * 24;
                long off = u32(all, o + 16), size = u32(all, o + 20);
                entries.put(hex(all, o), new long[] { off, size & 0x7FFFFFFFL, (size & 0x80000000L) != 0 ? 1 : 0 });
            }
        }

        byte[] read(String name) throws IOException {
            long[] en = entries.get(hex(key(name.toLowerCase(Locale.ROOT)), 0));
            if (en == null) return null;
            int size = (int) en[1];
            byte[] buf = new byte[size];
            file.seek(en[0]);
            file.readFully(buf);
            return en[2] != 0 ? decrypt(buf, name, size) : buf;
        }

        @Override
        public void close() throws IOException {
            sheetCache.clear();
            file.close();
        }

        private static long u32(byte[] b, int o) {
            return (b[o] & 0xFFL) | (b[o + 1] & 0xFFL) << 8 | (b[o + 2] & 0xFFL) << 16 | (b[o + 3] & 0xFFL) << 24;
        }

        private static String hex(byte[] b, int o) {
            StringBuilder s = new StringBuilder(32);
            for (int i = 0; i < 16; i++) s.append(String.format(Locale.ROOT, "%02x", b[o + i] & 0xFF));
            return s.toString();
        }

        /** MD5 with every 32-bit word byte-swapped */
        private static byte[] key(String s) {
            try {
                byte[] d = MessageDigest.getInstance("MD5").digest(s.getBytes(StandardCharsets.ISO_8859_1));
                byte[] r = new byte[16];
                for (int i = 0; i < 16; i++) r[i] = d[(i & ~3) + 3 - (i & 3)];
                return r;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        /** Reader.cpp (RSDKv5) DecryptBytes */
        private static byte[] decrypt(byte[] buf, String name, int size) {
            byte[] ka = key(name.toUpperCase(Locale.ROOT)), kb = key(Integer.toString(size));
            int no = (size / 4) & 0x7F, pa = 0, pb = 8;
            boolean sw = false;
            byte[] out = new byte[buf.length];
            for (int k = 0; k < buf.length; k++) {
                int d = (buf[k] & 0xFF) ^ no ^ (kb[pb] & 0xFF);
                if (sw) d = ((d << 4) | (d >> 4)) & 0xFF;
                out[k] = (byte) (d ^ (ka[pa] & 0xFF));
                pa++;
                pb++;
                if (pa <= 15) {
                    if (pb > 12) {
                        pb = 0;
                        sw = !sw;
                    }
                } else if (pb <= 8) {
                    pa = 0;
                    sw = !sw;
                } else {
                    no = (no + 2) & 0x7F;
                    if (sw) {
                        sw = false;
                        pa = no % 7;
                        pb = (no % 12) + 2;
                    } else {
                        sw = true;
                        pa = (no % 12) + 3;
                        pb = no % 7;
                    }
                }
            }
            return out;
        }
    }
}

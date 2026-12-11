// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * The menu's pictures of the three A.I.R. games (#33), cached in files/art/air/ like the Sonic 1 / 2 art (Art):
 * <ul>
 * <li>From A.I.R.'s own data package (gamedata.bin, shipped with the engine): its data-select character sprites
 *     (sprites/characters/menu_characters_*.png, "air/char-&lt;who&gt;") and its act-select zone previews
 *     (sprites/zone_preview/zoneNN_actMa.bmp, "air/zone-NN-M"), files taken as they are.</li>
 * <li>From the player's ROM: the games' logos, decoded the way the game loads and draws them (art, sprite mappings, palette):
 *     the banner of the Sonic 3 title screen ("air/logo-s3"), the Sonic &amp; Knuckles title logo ("air/logo-sk") and the
 *     "Sonic the Hedgehog 3 &amp; Knuckles" logo of the combined game's ending ("air/logo-s3k": the "Sonic 3" logo sprite with
 *     the "&amp; Knuckles" sprite the game attaches below it).</li>
 * </ul>
 * Nothing is drawn by hand; without the ROM the cards show no logo.
 */
public final class AirArt {
    private static final String TAG = "sonic123";
    private static final int VERSION = 2; // 2: the data select emeralds
    /** the A.I.R. engine ids of the data select characters (levelselect.characters) */
    public static final String[] CHARS = { "sonic_tails", "sonic", "tails", "knuckles", "knuckles_tails" };

    private AirArt() {}

    public static boolean dataExtracted(Art art) { return new File(art.dir("air"), ".d" + VERSION).isFile(); }
    public static boolean romExtracted(Art art) { return new File(art.dir("air"), ".r" + VERSION).isFile(); }

    /** what is missing: the sprites from the app's A.I.R. data, the logos from the ROM (if there is one); worker thread */
    public static void extract(Context c, Art art, File rom) {
        if (!dataExtracted(art)) extractData(c, art);
        if (rom != null && rom.isFile() && !romExtracted(art)) extractRom(art, rom);
        art.forget();
    }

    /** after a new ROM import */
    public static void forgetRom(Art art) {
        new File(art.dir("air"), ".r" + VERSION).delete();
    }

    // ---------------------------------------------------------------- A.I.R.'s data package
    /** the act-select preview number (zoneNN) of an A.I.R. zone/act; A.I.R.'s act select lists ICZ, LBZ, MHZ before FBZ */
    public static int previewZone(int zoneAct) {
        int z = zoneAct >> 8, a = zoneAct & 0xFF;
        if (z == 0x16 && a == 1) return 11;                         // Hidden Palace
        if (z == 0x16 || z == 0x17) return 10;                      // Lava Reef boss acts
        int[] map = { 1, 2, 3, 4, 8, 5, 6, 7, 9, 10, 12, 13, 14 };  // AIZ HCZ MGZ CNZ FBZ ICZ LBZ MHZ SOZ LRZ SSZ DEZ DDZ
        return z >= 0 && z < map.length ? map[z] : 1;
    }

    /** "air/zone-NN-M" for a zone/act (act 1 when the zone has one only) */
    public static String zoneName(int zoneAct) {
        int n = previewZone(zoneAct), act = (zoneAct & 0xFF) == 1 && n != 11 && n != 12 && n != 14 ? 2 : 1;
        return String.format(java.util.Locale.ROOT, "air/zone-%02d-%d", n, act);
    }

    private static void extractData(Context c, Art art) {
        long t0 = System.currentTimeMillis();
        try (InputStream in = c.getAssets().open("data/gamedata.bin")) {
            byte[] pkg = readAll(in);
            Map<String, int[]> toc = readToc(pkg);
            File out = art.dir("air");
            for (String who : CHARS) {
                int[] e = toc.get("data/sprites/characters/menu_characters_" + who + ".png");
                if (e != null) save(out, "char-" + who, BitmapFactory.decodeByteArray(pkg, e[0], e[1]));
            }
            for (int z = 1; z <= 14; z++)
                for (int a = 1; a <= 2; a++) {
                    int[] e = toc.get(String.format(java.util.Locale.ROOT, "data/sprites/zone_preview/zone%02d_act%da.bmp", z, a));
                    if (e != null) save(out, String.format(java.util.Locale.ROOT, "zone-%02d-%d", z, a), BitmapFactory.decodeByteArray(pkg, e[0], e[1]));
                }
            new FileOutputStream(new File(out, ".d" + VERSION)).close();
            Log.i(TAG, "art: A.I.R. sprites extracted in " + (System.currentTimeMillis() - t0) + " ms");
        } catch (Exception e) {
            Log.w(TAG, "art: A.I.R. data", e);
        }
    }

    /** oxygen's file package (FilePackage.cpp): "OPCK", format version 3, content version, TOC size, entries; then
     *  per entry a u16 UTF-8 path length, the path, u32 position and u32 size (little endian) */
    static Map<String, int[]> readToc(byte[] p) {
        Map<String, int[]> toc = new HashMap<>();
        if (p.length < 20 || p[0] != 'O' || p[1] != 'P' || p[2] != 'C' || p[3] != 'K') return toc;
        int n = le32(p, 16), pos = 20;
        for (int i = 0; i < n && pos + 2 <= p.length; i++) {
            int len = (p[pos] & 0xFF) | ((p[pos + 1] & 0xFF) << 8);
            pos += 2;
            String name = new String(p, pos, len, StandardCharsets.UTF_8);
            pos += len;
            int at = le32(p, pos), size = le32(p, pos + 4);
            pos += 8;
            if (at >= 0 && size > 0 && at + size <= p.length) toc.put(name, new int[] { at, size });
        }
        return toc;
    }

    // ---------------------------------------------------------------- the ROM's title logos
    private static void extractRom(Art art, File romFile) {
        long t0 = System.currentTimeMillis();
        try {
            byte[] rom = readAll(new FileInputStream(romFile));
            if (rom.length < 0x400000) throw new IllegalArgumentException("not the S3&K ROM");
            Rom r = new Rom(rom);
            // Sonic 3 title screen (scripts/menus/titlescreen.lemon fn00482c): banner art (Nemesis) at 0x35026c, mappings 0x3501e0,
            // frame 0, palette line 3 of the title palette at 0x0047ac
            int[][] palS3 = r.palette(0x0047ac, 4);
            Bitmap s3 = r.sprite(r.nemesis(0x35026c), 0x3501e0, 0, palS3, 3);
            // Sonic & Knuckles title screen (titlescreen_sk.lemon fn0058a8): logo art (Kosinski, moduled) at 0x0d3bb4, mappings
            // 0x0cb994, frame 0; palette 0x005588, line 1 replaced from 0x005608 as the title screen does once it is shown
            int[][] palSk = r.palette(0x005588, 4);
            palSk[1] = r.palette(0x005608, 1)[0];
            Bitmap sk = r.sprite(r.kosm(0x0d3bb4), 0x0cb994, 0, palSk, 0);
            File out = art.dir("air");
            save(out, "logo-s3", s3);
            save(out, "logo-sk", sk);
            // Sonic 3 & Knuckles: the logo of the combined game's ending (outro_shared.lemon fn05f20a), the "Sonic 3" logo sprite
            // (attributes 0x060124: mappings 0x060672, tile 0x415 = art KosM 0x16461e, level_ssz_knuckles.lemon) with the two
            // children the game attaches through fn05ffd4: "& Knuckles" (0x06013c: mappings 0x060938 frame 0, tile 0x3ef = art KosM
            // 0x0de362) at the offset in 0x05f544, and the trademark (0x060130: same mappings, frame 2; shown outside Japan) at the
            // offset in 0x05f520 + its subtype 2. Palette line 1 from 0x060ada. Matches A.I.R.'s render of the ending pixel for pixel.
            int[][] palEnd = r.palette(0x060ada, 1);
            int[][] pal4 = { palEnd[0], palEnd[0], palEnd[0], palEnd[0] };
            byte[] logoArt = r.kosm(0x16461e), andArt = r.kosm(0x0de362);
            int ax = (byte) r.u8(0x05f544), ay = (byte) r.u8(0x05f545), tx = (byte) r.u8(0x05f522), ty = (byte) r.u8(0x05f523);
            int[] a = r.bounds(0x060672, 0), b = r.bounds(0x060938, 0), t = r.bounds(0x060938, 2);
            int x0 = Math.min(a[0], Math.min(b[0] + ax, t[0] + tx)), y0 = Math.min(a[1], Math.min(b[1] + ay, t[1] + ty));
            int x1 = Math.max(a[2], Math.max(b[2] + ax, t[2] + tx)), y1 = Math.max(a[3], Math.max(b[3] + ay, t[3] + ty));
            int W = x1 - x0, H = y1 - y0;
            int[] px = new int[W * H];
            r.draw(px, W, ax - x0, ay - y0, andArt, 0x060938, 0, pal4, 0);
            r.draw(px, W, tx - x0, ty - y0, andArt, 0x060938, 2, pal4, 0);
            r.draw(px, W, -x0, -y0, logoArt, 0x060672, 0, pal4, 0); // the logo object is in front of its children
            save(out, "logo-s3k", Bitmap.createBitmap(px, W, H, Bitmap.Config.ARGB_8888));
            // the seven Chaos Emeralds (8x8) and Super Emeralds (16x16) of the data select (dataselect.lemon fn00d70c: mappings 0x00ce0e,
            // frames 0x10-0x16 and 0x1c-0x22; the art is the two Kosinski blocks MenuPart1 0x3a23aa and MenuPart2 0x15a774 one after
            // the other; palette line 2 = second line of the table at 0x00ca78 that the screen copies next to the one at 0x39d262)
            byte[] e1 = r.kos(0x3a23aa), e2 = r.kos(0x15a774), eart = new byte[e1.length + e2.length];
            System.arraycopy(e1, 0, eart, 0, e1.length);
            System.arraycopy(e2, 0, eart, e1.length, e2.length);
            int[][] l0 = r.palette(0x39d262, 1), l1 = r.palette(0x00ca78, 2);
            int[][] palEm = { l0[0], l1[0], l1[1], l0[0] };
            for (int k = 0; k < 7; k++) {
                save(out, "emerald-" + k, r.sprite(eart, 0x00ce0e, 0x10 + k, palEm, 0));
                save(out, "super-" + k, r.sprite(eart, 0x00ce0e, 0x1c + k, palEm, 0));
            }
            new FileOutputStream(new File(out, ".r" + VERSION)).close();
            Log.i(TAG, "art: title logos decoded in " + (System.currentTimeMillis() - t0) + " ms");
        } catch (Exception e) {
            Log.w(TAG, "art: title logos", e);
        }
    }

    /** Mega Drive graphics of the ROM: Nemesis / Kosinski art, S3K sprite mappings, palettes */
    static final class Rom {
        private final byte[] b;

        Rom(byte[] b) { this.b = b; }

        int u8(int a) { return b[a] & 0xFF; }
        int u16(int a) { return (u8(a) << 8) | u8(a + 1); }

        /** lines x 16 colours (ARGB), the Mega Drive's 3 bits per channel */
        int[][] palette(int at, int lines) {
            int[][] p = new int[lines][16];
            for (int l = 0; l < lines; l++)
                for (int i = 0; i < 16; i++) {
                    int w = u16(at + 32 * l + 2 * i);
                    p[l][i] = 0xFF000000 | (((w >> 1) & 7) * 36 << 16) | (((w >> 5) & 7) * 36 << 8) | (((w >> 9) & 7) * 36);
                }
            return p;
        }

        /** Nemesis-compressed tiles (4 bits per pixel, 32 bytes per tile) */
        byte[] nemesis(int pos) {
            int hdr = u16(pos);
            pos += 2;
            boolean xor = (hdr & 0x8000) != 0;
            int tiles = hdr & 0x7FFF;
            // code table: [length][code] -> nybble | count << 8
            int[][] table = new int[9][256];
            for (int[] t : table) java.util.Arrays.fill(t, -1);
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
            long bit = pos * 8L;
            while (n < total) {
                int code = 0, len = 0;
                while (true) {
                    code = (code << 1) | bitAt(bit++);
                    len++;
                    if (len == 6 && code == 0x3F) {
                        int count = (bitAt(bit) << 2 | bitAt(bit + 1) << 1 | bitAt(bit + 2)) + 1;
                        int v = bitAt(bit + 3) << 3 | bitAt(bit + 4) << 2 | bitAt(bit + 5) << 1 | bitAt(bit + 6);
                        bit += 7;
                        for (int k = 0; k < count && n < total; k++) nybs[n++] = (byte) v;
                        break;
                    }
                    if (len <= 8 && table[len][code] >= 0) {
                        int e = table[len][code];
                        for (int k = 0; k < (e >> 8) && n < total; k++) nybs[n++] = (byte) (e & 0x0F);
                        break;
                    }
                    if (len > 8) throw new IllegalStateException("Nemesis: bad code");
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

        private int bitAt(long bit) {
            return (b[(int) (bit >> 3)] >> (7 - (int) (bit & 7))) & 1;
        }

        /** Kosinski-moduled art: total size, then modules of 0x1000 bytes, each compressed on its own and padded to 16 bytes */
        byte[] kosm(int pos) {
            int size = u16(pos);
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
            return java.util.Arrays.copyOf(all, Math.min(all.length, size));
        }

        private int kp, desc, bits;

        private int kbit() {
            int v = desc & 1;
            desc >>>= 1;
            if (--bits == 0) {
                desc = u8(kp) | (u8(kp + 1) << 8);
                kp += 2;
                bits = 16;
            }
            return v;
        }

        /** one Kosinski stream at pos into out; returns the position after it */
        /** one plain Kosinski block */
        byte[] kos(int pos) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            kosinski(pos, o);
            return o.toByteArray();
        }

        private int kosinski(int pos, ByteArrayOutputStream outStream) {
            kp = pos;
            desc = u8(kp) | (u8(kp + 1) << 8);
            kp += 2;
            bits = 16;
            byte[] buf = new byte[0x10000];
            int n = 0;
            while (true) {
                if (kbit() == 1) {
                    buf[n++] = b[kp++];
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
            outStream.write(buf, 0, n);
            return kp;
        }

        /** the frame's pieces (S3K mappings: frame offsets, then per piece y, size, tile word, x) */
        private int[][] pieces(int maps, int frame) {
            int tbl = maps + (short) u16(maps + 2 * frame);
            int n = u16(tbl);
            int[][] pc = new int[n][4];
            for (int i = 0; i < n; i++) {
                int a = tbl + 2 + 6 * i;
                pc[i] = new int[] { (byte) b[a], u8(a + 1), u16(a + 2), (short) u16(a + 4) };
            }
            return pc;
        }

        /** x0, y0, x1, y1 of a frame around the object's position */
        int[] bounds(int maps, int frame) {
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

        /** draws a frame with the object's position at (ox, oy) of px (width W); the piece's palette line is added to baseLine
         *  as the VDP does with the object's sprite attributes; the first piece is in front; colour 0 is transparent */
        void draw(int[] px, int W, int ox, int oy, byte[] art, int maps, int frame, int[][] pal, int baseLine) {
            int[][] pc = pieces(maps, frame);
            int H = px.length / W;
            for (int i = pc.length - 1; i >= 0; i--) {
                int y = pc[i][0], size = pc[i][1], t = pc[i][2], x = pc[i][3];
                int w = ((size >> 2) & 3) + 1, h = (size & 3) + 1, line = (baseLine + ((t >> 13) & 3)) & 3;
                boolean hf = (t & 0x800) != 0, vf = (t & 0x1000) != 0;
                int tile = t & 0x7FF;
                for (int cx = 0; cx < w; cx++)
                    for (int cy = 0; cy < h; cy++) {
                        int ti = tile + cx * h + cy, tx = hf ? w - 1 - cx : cx, ty = vf ? h - 1 - cy : cy;
                        for (int r = 0; r < 8; r++)
                            for (int c = 0; c < 8; c++) {
                                int o = ti * 32 + r * 4 + c / 2;
                                if (o >= art.length) continue;
                                int v = ((art[o] & 0xFF) >> (c % 2 == 0 ? 4 : 0)) & 15;
                                if (v == 0) continue;
                                int X = ox + x + tx * 8 + (hf ? 7 - c : c), Y = oy + y + ty * 8 + (vf ? 7 - r : r);
                                if (X >= 0 && Y >= 0 && X < W && Y < H) px[Y * W + X] = pal[line][v];
                            }
                    }
            }
        }

        /** a frame on its own transparent bitmap, cropped to its pieces */
        Bitmap sprite(byte[] art, int maps, int frame, int[][] pal, int baseLine) {
            int[] r = bounds(maps, frame);
            int W = r[2] - r[0], H = r[3] - r[1];
            int[] px = new int[W * H];
            draw(px, W, -r[0], -r[1], art, maps, frame, pal, baseLine);
            return Bitmap.createBitmap(px, W, H, Bitmap.Config.ARGB_8888);
        }
    }

    // ---------------------------------------------------------------- files
    private static int le32(byte[] p, int at) {
        return (p[at] & 0xFF) | ((p[at + 1] & 0xFF) << 8) | ((p[at + 2] & 0xFF) << 16) | ((p[at + 3] & 0xFF) << 24);
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        try (InputStream s = in) {
            ByteArrayOutputStream o = new ByteArrayOutputStream(1 << 20);
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = s.read(buf)) > 0) o.write(buf, 0, n);
            return o.toByteArray();
        }
    }

    private static void save(File dir, String name, Bitmap b) throws java.io.IOException {
        if (b == null) return;
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}

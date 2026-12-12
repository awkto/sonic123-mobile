// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.sk;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import dev.awkto.sonic123.sk.Md.Img;

/** Cuts the menu's pictures out of the imported ROM and A.I.R.'s own data (SkExtract) into files/skart/, as PNG files. */
final class ArtBuilder {
    private static final String TAG = "sk";

    private ArtBuilder() {}

    /** worker thread; returns null on success or a message */
    static String build(Context c) {
        long t0 = System.currentTimeMillis();
        File dir = SkPaths.art(c), tmp = new File(dir.getParentFile(), dir.getName() + ".tmp");
        try {
            byte[] rom = readAll(new java.io.FileInputStream(SkPaths.rom(c)));
            if (!SkExtract.isRom(rom)) return "That is not the Sonic 3 & Knuckles ROM (Sonic_Knuckles_wSonic3.bin, 4 MB).";
            final byte[] pkg;
            try (InputStream in = c.getAssets().open("data/gamedata.bin")) { pkg = readAll(in); }
            final Map<String, int[]> toc = toc(pkg);
            deleteAll(tmp);
            tmp.mkdirs(); // also the parent
            SkExtract.Air air = new SkExtract.Air() {
                public byte[] file(String path) {
                    int[] e = toc.get("data/" + path);
                    if (e == null) return null;
                    byte[] r = new byte[e[1]];
                    System.arraycopy(pkg, e[0], r, 0, e[1]);
                    return r;
                }
                public Img image(String path) {
                    int[] e = toc.get("data/" + path);
                    if (e == null) return null;
                    Bitmap b = BitmapFactory.decodeByteArray(pkg, e[0], e[1]);
                    if (b == null) return null;
                    Img i = new Img(b.getWidth(), b.getHeight());
                    b.getPixels(i.px, 0, i.w, 0, 0, i.w, i.h);
                    return i;
                }
            };
            int n = new SkExtract(rom, air, new SkExtract.Sink() {
                public void put(String name, Img im) throws IOException {
                    Bitmap b = Bitmap.createBitmap(im.px, im.w, im.h, Bitmap.Config.ARGB_8888);
                    try (FileOutputStream o = new FileOutputStream(new File(tmp, name + ".png"))) {
                        b.compress(Bitmap.CompressFormat.PNG, 100, o);
                    }
                    b.recycle();
                }
                public void text(String name, String text) throws IOException {
                    try (FileOutputStream o = new FileOutputStream(new File(tmp, name))) { o.write(text.getBytes(StandardCharsets.UTF_8)); }
                }
            }).run();
            try (FileOutputStream o = new FileOutputStream(new File(tmp, "stamp"))) { o.write(SkPaths.stamp(c).getBytes(StandardCharsets.UTF_8)); }
            deleteAll(dir);
            dir.getParentFile().mkdirs(); // a host with its art in a subfolder (Classics: menuart/sk)
            if (!tmp.renameTo(dir)) return "Could not store the pictures.";
            Log.i(TAG, "art: " + n + " pictures in " + (System.currentTimeMillis() - t0) + " ms");
            return null;
        } catch (Throwable t) {
            Log.w(TAG, "art", t);
            return "Could not read the pictures from the ROM (" + t.getClass().getSimpleName() + ").";
        }
    }

    /** oxygen's file package (OPCK): u32 count at 16, then per entry u16 path length, path, u32 position, u32 size */
    static Map<String, int[]> toc(byte[] p) {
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

    private static int le32(byte[] p, int a) {
        return (p[a] & 0xFF) | (p[a + 1] & 0xFF) << 8 | (p[a + 2] & 0xFF) << 16 | (p[a + 3] & 0xFF) << 24;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try (InputStream s = in) {
            ByteArrayOutputStream o = new ByteArrayOutputStream(1 << 20);
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = s.read(buf)) > 0) o.write(buf, 0, n);
            return o.toByteArray();
        }
    }

    static void deleteAll(File f) {
        File[] k = f.listFiles();
        if (k != null) for (File x : k) deleteAll(x);
        f.delete();
    }
}

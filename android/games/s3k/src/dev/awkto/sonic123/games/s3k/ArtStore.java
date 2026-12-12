// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games.s3k;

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

import dev.awkto.sonic123.games.s3.art.Img;
import dev.awkto.sonic123.games.s3.art.S3Art;
import dev.awkto.sonic123.sk.SkArt;

/**
 * The menu's pictures: decoded at runtime from the player's Sonic 3 &amp; Knuckles ROM (S3Art) plus a few pictures of A.I.R.'s own data
 * package, cached as PNG files in files/art-s3/ and served to the menu page as assets/&lt;name&gt;.png. Nothing of the game is in the
 * APK. The cache is made again when the ROM changes (its size and time are in the stamp) or the extraction does (VERSION).
 */
public final class ArtStore {
    private static final String TAG = "s3k";
    private static final int VERSION = 1;
    // the S3K menu: Sonic 3's pictures (S3Art, with the S3&K title pieces t-knuckles and logo-s3k) plus Sonic & Knuckles' (SkArt)

    private ArtStore() {}

    public static File dir(Context c) { return MenuEnv.get().artDir(c); }

    public static File rom(Context c) {
        return MenuEnv.get().rom(c);
    }

    private static String stamp(File rom) { return VERSION + ":" + rom.length() + ":" + rom.lastModified(); }

    /** the cache matches the ROM there now */
    public static boolean ready(Context c) {
        File rom = rom(c), ok = new File(dir(c), ".ok");
        if (!rom.isFile() || !ok.isFile()) return false;
        try {
            return stamp(rom).equals(new String(readAll(new FileInputStream(ok)), StandardCharsets.UTF_8));
        } catch (Exception e) {
            return false;
        }
    }

    /** extract everything (worker thread); true when the art is there afterwards */
    public static synchronized boolean extract(Context c) {
        if (ready(c)) return true;
        long t0 = System.currentTimeMillis();
        File rom = rom(c);
        File out = new File(dir(c).getPath() + ".tmp");
        try {
            byte[] bytes = readAll(new FileInputStream(rom));
            if (!S3Art.isRom(bytes)) throw new IllegalArgumentException("not the Sonic 3 & Knuckles ROM");
            deleteTree(out);
            out.mkdirs();
            Air air = new Air(c);
            String js = S3Art.extract(bytes, air, (name, im) -> {
                try (FileOutputStream f = new FileOutputStream(new File(out, name + ".png"))) {
                    bitmap(im).compress(Bitmap.CompressFormat.PNG, 100, f);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            try (FileOutputStream f = new FileOutputStream(new File(out, "sizes.js"))) {
                f.write(js.getBytes(StandardCharsets.UTF_8));
            }
            // the Sonic & Knuckles pictures (its title, zones, logo) from the S&K menu's extractor: only names Sonic 3's did not make;
            // its sizes.js goes to sk-sizes.js and the page adds the names Sonic 3's has not got
            int n = SkArt.extract(bytes, new SkArt.Air() {
                public byte[] file(String path) { return air.file(path); }

                public SkArt.Pic image(String path) {
                    try {
                        Img im = air.image(path);
                        return new SkArt.Pic(im.w, im.h, im.px);
                    } catch (RuntimeException e) {
                        return null;
                    }
                }
            }, new SkArt.Out() {
                public void put(String name, SkArt.Pic p) throws java.io.IOException {
                    File f = new File(out, name + ".png");
                    if (f.exists()) return;
                    try (FileOutputStream o = new FileOutputStream(f)) {
                        bitmap(new Img(p.w, p.h, p.px)).compress(Bitmap.CompressFormat.PNG, 100, o);
                    }
                }

                public void text(String name, String text) throws java.io.IOException {
                    try (FileOutputStream o = new FileOutputStream(new File(out, "sk-" + name))) {
                        o.write(text.getBytes(StandardCharsets.UTF_8));
                    }
                }
            });
            Log.i(TAG, "S&K pictures: " + n);
            try (FileOutputStream f = new FileOutputStream(new File(out, ".ok"))) {
                f.write(stamp(rom).getBytes(StandardCharsets.UTF_8));
            }
            File dst = dir(c);
            deleteTree(dst);
            if (!out.renameTo(dst)) throw new IllegalStateException("could not move the art into place");
            Log.i(TAG, "art extracted in " + (System.currentTimeMillis() - t0) + " ms");
            return true;
        } catch (Throwable e) {
            Log.w(TAG, "art extraction failed", e);
            deleteTree(out);
            return false;
        }
    }

    public static void forget(Context c) { deleteTree(dir(c)); }

    private static Bitmap bitmap(Img im) {
        return Bitmap.createBitmap(im.px, Math.max(1, im.w), Math.max(1, im.h), Bitmap.Config.ARGB_8888);
    }

    /** A.I.R.'s own data package (assets data/gamedata.bin, oxygen's file package): the pictures taken unchanged */
    private static final class Air implements S3Art.AirData {
        private final byte[] pkg;
        private final Map<String, int[]> toc;

        Air(Context c) throws Exception {
            try (InputStream in = c.getAssets().open("data/gamedata.bin")) {
                pkg = readAll(in);
            }
            toc = readToc(pkg);
        }

        @Override
        public Img image(String path) {
            int[] e = toc.get("data/" + path);
            if (e == null) throw new IllegalStateException("A.I.R. data has no " + path);
            Bitmap b = BitmapFactory.decodeByteArray(pkg, e[0], e[1]);
            if (b == null) throw new IllegalStateException("cannot decode " + path);
            int[] px = new int[b.getWidth() * b.getHeight()];
            b.getPixels(px, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
            return new Img(b.getWidth(), b.getHeight(), px);
        }

        byte[] file(String path) {
            int[] e = toc.get("data/" + path);
            if (e == null) return null;
            byte[] r = new byte[e[1]];
            System.arraycopy(pkg, e[0], r, 0, e[1]);
            return r;
        }

        @Override
        public String text(String path) {
            int[] e = toc.get("data/" + path);
            if (e == null) throw new IllegalStateException("A.I.R. data has no " + path);
            return new String(pkg, e[0], e[1], StandardCharsets.UTF_8);
        }
    }

    /** oxygen's file package: "OPCK", format version, content version, TOC size, entries; then per entry a u16 UTF-8 path length, the path, u32 position and u32 size */
    private static Map<String, int[]> readToc(byte[] p) {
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

    private static int le32(byte[] p, int at) {
        return (p[at] & 0xFF) | ((p[at + 1] & 0xFF) << 8) | ((p[at + 2] & 0xFF) << 16) | ((p[at + 3] & 0xFF) << 24);
    }

    static byte[] readAll(InputStream in) throws java.io.IOException {
        try (InputStream s = in) {
            ByteArrayOutputStream o = new ByteArrayOutputStream(1 << 20);
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = s.read(buf)) > 0) o.write(buf, 0, n);
            return o.toByteArray();
        }
    }

    static void deleteTree(File f) {
        File[] l = f.listFiles();
        if (l != null) for (File x : l) deleteTree(x);
        f.delete();
    }
}

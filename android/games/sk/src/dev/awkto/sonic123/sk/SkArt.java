// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.sk;

import java.io.IOException;

/**
 * The Sonic &amp; Knuckles menu pictures (SkExtract) for another menu: the Sonic 3 &amp; Knuckles launcher (games/s3k) takes the
 * Sonic &amp; Knuckles title, zones and logos from here. Plain Java; pictures are ARGB ints row by row.
 */
public final class SkArt {
    /** a picture: width, height, ARGB pixels */
    public static final class Pic {
        public final int w, h;
        public final int[] px;

        public Pic(int w, int h, int[] px) {
            this.w = w;
            this.h = h;
            this.px = px;
        }
    }

    /** A.I.R.'s data package: a file's bytes by its path inside "data/", and its decoded pictures (null when missing) */
    public interface Air {
        byte[] file(String path);
        Pic image(String path);
    }

    public interface Out {
        void put(String name, Pic p) throws IOException;
        void text(String name, String text) throws IOException;
    }

    private SkArt() {}

    public static boolean isRom(byte[] rom) { return SkExtract.isRom(rom); }

    /** every picture of the S&amp;K menu and its sizes.js; returns the number of pictures */
    public static int extract(byte[] rom, Air air, Out out) throws IOException {
        return new SkExtract(rom, new SkExtract.Air() {
            public byte[] file(String path) { return air.file(path); }

            public Md.Img image(String path) {
                Pic p = air.image(path);
                if (p == null) return null;
                Md.Img i = new Md.Img(p.w, p.h);
                System.arraycopy(p.px, 0, i.px, 0, Math.min(p.px.length, i.px.length));
                return i;
            }
        }, new SkExtract.Sink() {
            public void put(String name, Md.Img im) throws IOException { out.put(name, new Pic(im.w, im.h, im.px)); }

            public void text(String name, String text) throws IOException { out.text(name, text); }
        }).run();
    }
}

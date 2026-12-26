// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Sonic Mania's title screen parts for the desktop menus: single frames of its animation files. */
public final class ManiaMenuArt implements AutoCloseable {
    /** a frame: its picture and where its corner is from the object's position */
    public static final class Frame {
        public BufferedImage im;
        public int x, y;
    }

    private final ManiaArt.Pack pack;
    private final Map<String, CdArt.Sheet> sheets = new HashMap<>();

    public ManiaMenuArt(File dataRsdk) throws IOException { pack = new ManiaArt.Pack(dataRsdk); }

    @Override
    public void close() throws IOException { pack.close(); }

    /** frame n of an animation in Data/Sprites/Title/file.bin */
    public Frame frame(String file, String anim, int n) throws IOException {
        byte[] b = pack.read("Data/Sprites/Title/" + file + ".bin");
        if (b == null) throw new IOException("no " + file + ".bin");
        int[] p = { 8 };
        String[] sheet = new String[b[p[0]++] & 0xFF];
        for (int i = 0; i < sheet.length; i++) sheet[i] = str(b, p);
        int boxes = b[p[0]++] & 0xFF;
        for (int i = 0; i < boxes; i++) str(b, p);
        int anims = u16(b, p[0]);
        p[0] += 2;
        for (int a = 0; a < anims; a++) {
            String name = str(b, p);
            int frames = u16(b, p[0]);
            p[0] += 6; // frames, speed, loop, rotation
            for (int f = 0; f < frames; f++, p[0] += 17 + boxes * 8) {
                if (!name.equals(anim) || f != n) continue;
                int o = p[0], w = u16(b, o + 9), h = u16(b, o + 11);
                return cut(sheet[b[o] & 0xFF], u16(b, o + 5), u16(b, o + 7), w, h, (short) u16(b, o + 13), (short) u16(b, o + 15));
            }
        }
        throw new IOException("no frame " + n + " of " + anim + " in " + file + ".bin");
    }

    private Frame cut(String name, int x, int y, int w, int h, int px, int py) throws IOException {
        CdArt.Sheet s = sheets.get(name);
        if (s == null) {
            byte[] g = pack.read("Data/Sprites/" + name);
            if (g == null) throw new IOException("no " + name);
            sheets.put(name, s = CdArt.Gif.decode(g));
        }
        Frame f = new Frame();
        f.im = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        f.x = px;
        f.y = py;
        for (int j = 0; j < h; j++)
            for (int i = 0; i < w; i++) {
                int ix = s.idx[(y + j) * s.w + x + i] & 0xFF;
                if (ix != 0 && s.pal[ix] != 0x00FF00) f.im.setRGB(i, j, 0xFF000000 | s.pal[ix]); // pure green: the engine fills it in
            }
        return f;
    }

    private static int u16(byte[] b, int o) { return (b[o] & 0xFF) | (b[o + 1] & 0xFF) << 8; }

    private static String str(byte[] b, int[] p) {
        int l = b[p[0]++] & 0xFF;
        String s = new String(b, p[0], l, StandardCharsets.ISO_8859_1).replace("\0", "");
        p[0] += l;
        return s;
    }
}

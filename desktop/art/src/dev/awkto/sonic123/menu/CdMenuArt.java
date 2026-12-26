// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import android.graphics.Bitmap;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import javax.imageio.ImageIO;

/**
 * Sonic CD pictures the desktop menus need on top of the Android app's CdArt: the menu backdrop, the small character pictures, the
 * time stones, the three bitmap fonts, a picture of every zone in every period (CdArt's stage drawing) and the parts of the title.
 * Rectangles come from the game's own scripts (SpriteFrame lines). Crop and transparency only.
 */
public final class CdMenuArt implements AutoCloseable {
    private static final String M1 = "Menu/MenuGfx1_EN", M2 = "Menu/MenuGfx2_EN", T = "Title/Title";
    private final CdArt.Pack pack;
    private final File out;
    private final List<String> problems = new ArrayList<>();
    private final StringBuilder fonts = new StringBuilder();
    private String last;
    private CdArt.Sheet lastSheet;

    public CdMenuArt(File dataRsdk, File out) throws IOException {
        pack = new CdArt.Pack(dataRsdk);
        this.out = out;
    }

    @Override
    public void close() throws IOException { pack.close(); }

    /** returns what could not be made */
    public List<String> run() throws IOException {
        save(cut(M1, 0, 0, 320, 224, 0), "m-bg");
        save(trim(cut(M2, 259, 1, 40, 32, 0)), "mini-sonic");
        save(trim(cut(M2, 324, 1, 40, 32, 0)), "mini-tails");
        for (int k = 0; k < 7; k++) save(cut(M2, 404 + 9 * k, 137, 8, 8, 0), "ts-" + k);
        title();
        fonts();
        zones();
        return problems;
    }

    // ---------------------------------------------------------------- the title screen's parts (Title/Background.txt, Logo.txt)
    private void title() throws IOException {
        save(cut(T, 1, 1, 104, 120, 0), "t-sonic");
        save(cut(T, 381, 73, 130, 152, 0), "t-wing");
        save(cut(T, 1, 122, 220, 80, 0), "t-logo");
        save(cut(T, 256, 4, 176, 68, 0, 128), "t-mtn-l"); // index 128: the sky colour baked around the mountains
        save(cut(T, 256, 77, 124, 68, 0, 128), "t-mtn-r");
        save(cut(T, 0, 447, 512, 65), "t-water");
        save(cut("Title/Clouds", 0, 0, 256, 256, 0), "t-clouds");
    }

    // ---------------------------------------------------------------- fonts: one row of glyphs, their places in fonts.js
    private void fonts() throws IOException {
        List<BufferedImage> g = new ArrayList<>();
        StringBuilder c = new StringBuilder();
        String[] rows = { "ABCDEFGHIJKLMN", "OPQRSTUVWXYZ.,", "0123456789" };
        for (int r = 0; r < 3; r++) grid(g, c, M1, rows[r], 154, 366 + 17 * r);
        build("menu", c.toString(), g, 16, 6);
        g.clear();
        c.setLength(0);
        rows = new String[] { "0123ABCDEFGHIJK", "4567LMNOPQRSTUV", "89-.WXYZ" };
        for (int r = 0; r < 3; r++) grid(g, c, "Secrets/SecretMenus", rows[r], 1, 49 + 17 * r);
        build("sb", c.toString(), g, 16, 6);
        // the zone title card letters: two rows of variable width; the second row ends with a second I and C
        List<BufferedImage> a = letters(84), b = letters(108);
        if (a.size() < 16 || b.size() < 10) { problems.add("title card font"); return; }
        g = new ArrayList<>(a.subList(0, 16));
        g.addAll(b.subList(0, 10));
        build("card", "ABCDEFGHIJKLMNOPQRSTUVWXYZ", g, 23, 8);
    }

    private void grid(List<BufferedImage> g, StringBuilder c, String sheet, String chars, int x, int y) throws IOException {
        for (int k = 0; k < chars.length(); k++) {
            BufferedImage i = cut(sheet, x + 9 * k, y, 8, 16, 0);
            int[] b = i == null ? null : box(i);
            if (b == null) continue;
            g.add(i.getSubimage(b[0], 0, b[2] - b[0], 16));
            c.append(chars.charAt(k));
        }
    }

    private List<BufferedImage> letters(int y) throws IOException {
        List<BufferedImage> r = new ArrayList<>();
        BufferedImage i = cut("Global/Display", 41, y, 182, 23, 0, 31);
        if (i == null) return r;
        for (int x = 0, s = -1; x <= i.getWidth(); x++) {
            boolean on = false;
            for (int k = 0; x < i.getWidth() && k < 23; k++) on |= i.getRGB(x, k) >>> 24 != 0;
            if (on && s < 0) s = x;
            if (!on && s >= 0) {
                if (x - s > 2) r.add(i.getSubimage(s, 0, x - s, 23));
                s = -1;
            }
        }
        return r;
    }

    private void build(String name, String chars, List<BufferedImage> glyphs, int h, int space) throws IOException {
        int w = 0, x = 0;
        for (BufferedImage g : glyphs) w += g.getWidth() + 1;
        if (w == 0) { problems.add("font " + name); return; }
        BufferedImage a = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        StringBuilder m = new StringBuilder();
        for (int k = 0; k < glyphs.size(); k++) {
            BufferedImage g = glyphs.get(k);
            for (int j = 0; j < h; j++) for (int i = 0; i < g.getWidth(); i++) a.setRGB(x + i, j, g.getRGB(i, j));
            m.append(k == 0 ? "" : ",").append('"').append(chars.charAt(k)).append("\":[").append(x).append(',').append(g.getWidth()).append(']');
            x += g.getWidth() + 1;
        }
        save(a, "font-" + name);
        fonts.append(fonts.length() == 0 ? "" : ",").append("\"" + name + "\":{\"h\":" + h + ",\"w\":" + w + ",\"adv\":1,\"sp\":" + space + ",\"g\":{" + m + "}}");
    }

    public String fontsJs() { return "window.FONTS = {" + fonts + "};\n"; }

    // ---------------------------------------------------------------- the zones: act 1 at the player's start, in the four periods
    private void zones() throws IOException {
        String[] z = { "pp", "cc", "tt", "qq", "ww", "ss", "mm" }, per = { "present", "past", "good", "bad" };
        Method draw;
        try {
            draw = CdArt.class.getDeclaredMethod("periodPic", CdArt.Pack.class, String.class);
            draw.setAccessible(true);
        } catch (NoSuchMethodException e) {
            throw new IOException("CdArt.periodPic is gone: this tool needs the same change");
        }
        for (int i = 0; i < z.length; i++)
            for (int k = 0; k < 4; k++) {
                String n = "z-" + z[i] + "-" + per[k];
                try {
                    Bitmap b = (Bitmap) draw.invoke(null, pack, PlayModes.cdFolder(i, 1, k));
                    if (b == null) problems.add(n);
                    else save(b.im.getSubimage(0, 60, 200, 150), n);
                } catch (InvocationTargetException | IllegalAccessException | RuntimeException e) {
                    problems.add(n + ": " + (e.getCause() != null ? e.getCause() : e));
                }
            }
    }

    // ---------------------------------------------------------------- sheets
    /** a crop; the palette indexes in clear are transparent */
    private BufferedImage cut(String name, int x, int y, int w, int h, int... clear) throws IOException {
        if (!name.equals(last)) {
            byte[] b = pack.read("Data/Sprites/" + name + ".gif");
            lastSheet = b == null ? null : CdArt.Gif.decode(b);
            last = name;
            if (b == null) problems.add(name + ".gif");
        }
        CdArt.Sheet s = lastSheet;
        if (s == null) return null;
        BufferedImage r = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int j = 0; j < h; j++)
            for (int i = 0; i < w; i++) {
                if (x + i >= s.w || y + j >= s.h) continue;
                int ix = s.idx[(y + j) * s.w + x + i] & 0xFF;
                boolean c = false;
                for (int k : clear) c |= k == ix;
                if (!c) r.setRGB(i, j, 0xFF000000 | s.pal[ix]);
            }
        return r;
    }

    private static int[] box(BufferedImage i) {
        int x0 = i.getWidth(), y0 = i.getHeight(), x1 = 0, y1 = 0;
        for (int y = 0; y < i.getHeight(); y++)
            for (int x = 0; x < i.getWidth(); x++)
                if (i.getRGB(x, y) >>> 24 != 0) { x0 = Math.min(x0, x); y0 = Math.min(y0, y); x1 = Math.max(x1, x + 1); y1 = Math.max(y1, y + 1); }
        return x1 == 0 ? null : new int[] { x0, y0, x1, y1 };
    }

    private static BufferedImage trim(BufferedImage i) {
        int[] b = i == null ? null : box(i);
        return b == null ? i : i.getSubimage(b[0], b[1], b[2] - b[0], b[3] - b[1]);
    }

    private void save(BufferedImage i, String name) throws IOException {
        if (i != null) ImageIO.write(i, "png", new File(out, name + ".png"));
    }
}

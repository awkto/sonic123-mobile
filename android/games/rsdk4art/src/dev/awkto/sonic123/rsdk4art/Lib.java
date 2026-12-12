// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.rsdk4art;

import dev.awkto.sonic123.menu.RsdkPack;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Shared helpers of the S1 / S2 steps: sheets read from the pack, crops, saves, bitmap fonts, stage chunks and layers, animations. */
final class Lib {
    final RsdkPack pack;
    final File out;
    final Rsdk4Art.Progress progress;
    final Map<String, int[]> sizes = new TreeMap<>();
    final Map<String, String> fonts = new LinkedHashMap<>();
    final Map<String, String> anims = new LinkedHashMap<>();
    final List<String> missing = new ArrayList<>();
    private final Map<String, Object> sheets = new HashMap<>();
    private final Map<String, Stage> stages = new HashMap<>();

    Lib(RsdkPack pack, File out, Rsdk4Art.Progress progress) {
        this.pack = pack;
        this.out = out;
        this.progress = progress;
    }

    // ---- sheets: a GIF (palette indexes) or an RGBA picture
    byte[] file(String name) throws IOException {
        byte[] b = pack.read(name);
        if (b == null) throw new IOException("missing in the pack: " + name);
        return b;
    }

    /** Gif or Img */
    Object sheet(String name) throws IOException {
        Object s = sheets.get(name);
        if (s == null) {
            if (sheets.size() >= 4) sheets.clear();
            byte[] b = file(name);
            s = name.toLowerCase().endsWith(".gif") ? Gif.decode(b) : Png.decode(b);
            sheets.put(name, s);
        }
        return s;
    }

    Stage stage(String dir) throws IOException {
        Stage s = stages.get(dir);
        if (s == null) {
            if (stages.size() >= 2) stages.clear();
            s = new Stage(this, dir);
            stages.put(dir, s);
        }
        return s;
    }

    /** crop of a sheet as RGBA. A GIF's clear index and its white palette entries become transparent unless opaque; trim drops the clear margin. */
    Img cut(String sheet, int x, int y, int w, int h, boolean trim, boolean opaque) throws IOException {
        Object s = sheet(sheet);
        Img r;
        if (s instanceof Gif) {
            Gif g = (Gif) s;
            boolean[] clear = new boolean[256];
            clear[0] = true;
            for (int i = 0; i < g.pal.length && i < 256; i++) if (g.pal[i] == 0xFFFFFF) clear[i] = true;
            r = new Img(w, h);
            for (int yy = 0; yy < h; yy++)
                for (int xx = 0; xx < w; xx++) {
                    int sx = x + xx, sy = y + yy, i = sx >= 0 && sy >= 0 && sx < g.w && sy < g.h ? g.idx[sy * g.w + sx] : 0;
                    r.px[yy * w + xx] = !opaque && clear[i & 255] ? 0 : 0xFF000000 | (i < g.pal.length ? g.pal[i] : 0);
                }
        } else {
            r = ((Img) s).crop(x, y, x + w, y + h);
            if (opaque) r = r.opaque();
        }
        if (trim && !opaque) {
            int[] b = r.bbox();
            if (b != null) r = r.crop(b[0], b[1], b[2], b[3]);
        }
        return r;
    }

    Img cut(String sheet, int[] b, boolean trim) throws IOException {
        return cut(sheet, b[0], b[1], b[2], b[3], trim, false);
    }

    void save(Img im, String name, boolean rgb) throws IOException {
        File f = new File(out, name + ".png");
        try (FileOutputStream o = new FileOutputStream(f)) {
            o.write(Png.encode(im, rgb));
        }
        sizes.put(name, new int[] { im.w, im.h });
        if (progress != null) progress.picture(name, sizes.size());
    }

    void crop(String sheet, String name, int x, int y, int w, int h, boolean trim, boolean opaque, boolean rgb) throws IOException {
        save(cut(sheet, x, y, w, h, trim, opaque), name, rgb);
    }

    /** trimmed crop */
    void crop(String sheet, String name, int x, int y, int w, int h) throws IOException {
        crop(sheet, name, x, y, w, h, true, false, false);
    }

    /** untrimmed crop */
    void crop0(String sheet, String name, int x, int y, int w, int h) throws IOException {
        crop(sheet, name, x, y, w, h, false, false, false);
    }

    /** untrimmed opaque RGB picture */
    void pic(String sheet, String name, int x, int y, int w, int h) throws IOException {
        crop(sheet, name, x, y, w, h, false, true, true);
    }

    /** HD textures: crop, then one smooth downscale to width tw */
    void scaled(String sheet, String name, int x, int y, int w, int h, int tw, boolean trim) throws IOException {
        Img im = cut(sheet, x, y, w, h, trim, false);
        int th = (int) Math.rint((double) im.h * tw / im.w);
        save(Resample.lanczos(im, tw, th, true), name, false);
    }

    void scaled(String sheet, String name, int x, int y, int w, int h, int tw) throws IOException {
        scaled(sheet, name, x, y, w, h, tw, true);
    }

    // ---- bitmap fonts
    static List<Img> segment(Img img, int minw) {
        List<Img> r = new ArrayList<>();
        int s = -1;
        for (int x = 0; x <= img.w; x++) {
            boolean on = false;
            for (int y = 0; x < img.w && y < img.h && !on; y++) on = (img.px[y * img.w + x] >>> 24) != 0;
            if (on && s < 0) s = x;
            if (!on && s >= 0) {
                if (x - s >= minw) r.add(img.crop(s, 0, x, img.h));
                s = -1;
            }
        }
        return r;
    }

    /** one font atlas (font-name.png) plus its glyph map; fonts.js entry. adv is the per-glyph advance for the 2013 label font, or null. */
    void build(String name, String chars, List<Img> glyphs, int h, int adv, int space, Map<Character, Integer> advances) throws IOException {
        int n = Math.min(chars.length(), glyphs.size()), W = n;
        for (int i = 0; i < n; i++) W += glyphs.get(i).w;
        Img atlas = new Img(W, h);
        StringBuilder g = new StringBuilder("{");
        int x = 0;
        for (int i = 0; i < n; i++) {
            Img im = glyphs.get(i);
            atlas.over(im, x, 0);
            if (i > 0) g.append(',');
            g.append(Json.str(String.valueOf(chars.charAt(i)))).append(":[").append(x).append(',').append(im.w).append(']');
            x += im.w + 1;
        }
        g.append('}');
        save(atlas, "font-" + name, false);
        StringBuilder f = new StringBuilder("{\"h\":" + h + ",\"w\":" + W + ",\"adv\":" + adv + ",\"sp\":" + (space != 0 ? space : Math.max(3, h / 3)) + ",\"g\":" + g);
        if (advances != null) {
            f.append(",\"a\":{");
            boolean first = true;
            for (Map.Entry<Character, Integer> e : advances.entrySet()) {
                if (!first) f.append(',');
                first = false;
                f.append(Json.str(String.valueOf(e.getKey()))).append(':').append(e.getValue());
            }
            f.append('}');
        }
        fonts.put(name, f.append('}').toString());
    }

    /** the Genesis 8x8 menu font (LevelSelect/Text.gif): ASCII in 8 x 8 cells, 16 per row */
    void grid8(String sheet, String name, int y0) throws IOException {
        StringBuilder chars = new StringBuilder();
        List<Img> g = new ArrayList<>();
        for (int c = 33; c < 96; c++) {
            Img cell = cut(sheet, (c % 16) * 8, y0 + (c / 16) * 8, 8, 8, false, false);
            if (cell.bbox() != null) {
                chars.append((char) c);
                g.add(cell);
            }
        }
        build(name, chars.toString(), g, 8, 0, 8, null);
    }

    /** the 2013 menus' BMFont (Menu/Label_EN.fnt + .png), downscaled once */
    void bmfont(String fnt, String png, String name, double scale) throws IOException {
        Img src = (Img) sheet(png);
        int lineHeight = 0;
        Map<Integer, int[]> chars = new TreeMap<>();
        for (String l : new String(file(fnt), java.nio.charset.StandardCharsets.ISO_8859_1).split("\r?\n")) {
            Map<String, Integer> kv = new HashMap<>();
            for (String tok : l.trim().split("\\s+")) {
                int e = tok.indexOf('=');
                if (e > 0) try { kv.put(tok.substring(0, e), Integer.parseInt(tok.substring(e + 1))); } catch (NumberFormatException ignore) {}
            }
            if (l.startsWith("common") && kv.containsKey("lineHeight")) lineHeight = kv.get("lineHeight");
            if (l.startsWith("char ") && kv.containsKey("id"))
                chars.put(kv.get("id"), new int[] { kv.get("x"), kv.get("y"), kv.get("width"), kv.get("height"), kv.get("xoffset"), kv.get("yoffset"), kv.get("xadvance") });
        }
        int lh = lineHeight, sh = Math.max(1, (int) Math.rint(lh * scale));
        StringBuilder cs = new StringBuilder();
        List<Img> sg = new ArrayList<>();
        Map<Character, Integer> adv = new LinkedHashMap<>();
        for (Map.Entry<Integer, int[]> e : chars.entrySet()) {
            char ch = (char) (int) e.getKey();
            boolean ok = ch < 128 ? (ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9') || "!?&.,:-+/'()%".indexOf(ch) >= 0 : Character.isUpperCase(ch) || "²³¹".indexOf(ch) >= 0;
            if (!ok) continue;
            int[] c = e.getValue();
            Img cell = new Img(Math.max(c[2] + Math.max(c[4], 0), 1), lh);
            cell.over(src.crop(c[0], c[1], c[0] + c[2], c[1] + c[3]), Math.max(c[4], 0), Math.max(c[5], 0));
            cs.append(ch);
            sg.add(Resample.lanczos(cell, Math.max(1, (int) Math.rint(cell.w * scale)), sh, true));
            adv.put(ch, (int) Math.rint(c[6] * scale));
        }
        int[] sp = chars.get(32);
        build(name, cs.toString(), sg, sh, 0, sp != null ? (int) Math.rint(sp[6] * scale) : 8, adv);
    }

    // ---- animations (.ani) -> a strip of frames
    /** frames of one animation: {sheet, x, y, w, h, px, py} */
    int[][] aniFrames(String ani, String anim, String[] sheetOut) throws IOException {
        byte[] b = file("Data/Animations/" + ani + ".ani");
        int o = 0, n = b[o++] & 0xFF;
        String[] names = new String[n];
        for (int i = 0; i < n; i++) {
            int l = b[o++] & 0xFF;
            names[i] = new String(b, o, l, java.nio.charset.StandardCharsets.ISO_8859_1);
            o += l;
        }
        int cnt = b[o++] & 0xFF;
        for (int a = 0; a < cnt; a++) {
            int l = b[o++] & 0xFF;
            String nm = new String(b, o, l, java.nio.charset.StandardCharsets.ISO_8859_1);
            o += l;
            int fr = b[o] & 0xFF;
            o += 4;
            int[][] fs = new int[fr][];
            for (int f = 0; f < fr; f++) {
                fs[f] = new int[] { b[o] & 0xFF, b[o + 2] & 0xFF, b[o + 3] & 0xFF, b[o + 4] & 0xFF, b[o + 5] & 0xFF, b[o + 6], b[o + 7] };
                o += 8;
            }
            if (nm.equals(anim)) {
                sheetOut[0] = String.join("\n", names);
                return fs;
            }
        }
        throw new IOException("no animation " + anim + " in " + ani);
    }

    /** the strip a-name.png of an animation's frames (optionally a subset); returns [cell width, cell height, frames] */
    int[] strip(String ani, String anim, String out, int[] frames) throws IOException {
        String[] names = new String[1];
        int[][] fs = aniFrames(ani, anim, names);
        String[] sheets = names[0].split("\n");
        if (frames != null) {
            int[][] sub = new int[frames.length][];
            for (int i = 0; i < frames.length; i++) sub[i] = fs[frames[i]];
            fs = sub;
        }
        int l = Integer.MAX_VALUE, t = Integer.MAX_VALUE, r = Integer.MIN_VALUE, bt = Integer.MIN_VALUE, pad = 2;
        for (int[] f : fs) {
            l = Math.min(l, f[5]);
            t = Math.min(t, f[6]);
            r = Math.max(r, f[5] + f[3]);
            bt = Math.max(bt, f[6] + f[4]);
        }
        int cw = r - l + pad * 2, ch = bt - t + pad * 2;
        Img img = new Img(cw * fs.length, ch);
        for (int k = 0; k < fs.length; k++) {
            int[] f = fs[k];
            img.over(cut("Data/Sprites/" + sheets[f[0]], f[1], f[2], f[3], f[4], false, false), k * cw + f[5] - l + pad, f[6] - t + pad);
        }
        save(img, "a-" + out, false);
        return new int[] { cw, ch, fs.length };
    }

    void anim(String key, int[] v) {
        anims.put(key, "[" + v[0] + ", " + v[1] + ", " + v[2] + "]");
    }

    /** sizes.js, fonts.js and anims.js, the files the mockup pages load next to the pictures */
    void finish() throws IOException {
        StringBuilder s = new StringBuilder("window.SIZES = {");
        List<String> names = new ArrayList<>(sizes.keySet());
        names.sort((a, b) -> (a + ".png").compareTo(b + ".png"));
        boolean first = true;
        for (String n : names) {
            int[] v = sizes.get(n);
            if (!first) s.append(',');
            first = false;
            s.append(Json.str(n)).append(":[").append(v[0]).append(',').append(v[1]).append(']');
        }
        write("sizes.js", "// generated by Rsdk4Art\n" + s + "};\n");
        StringBuilder f = new StringBuilder("window.FONTS = {");
        first = true;
        for (Map.Entry<String, String> e : fonts.entrySet()) {
            if (!first) f.append(',');
            first = false;
            f.append(Json.str(e.getKey())).append(':').append(e.getValue());
        }
        write("fonts.js", "// generated by Rsdk4Art: glyph maps of the bitmap font atlases (font-*.png)\n" + f + "};\n");
        if (!anims.isEmpty()) {
            StringBuilder a = new StringBuilder("window.ANIMS = {");
            first = true;
            for (Map.Entry<String, String> e : anims.entrySet()) {
                if (!first) a.append(", ");
                first = false;
                a.append(Json.str(e.getKey())).append(": ").append(e.getValue());
            }
            write("anims.js", a + "};\n");
        }
    }

    private void write(String name, String text) throws IOException {
        try (FileOutputStream o = new FileOutputStream(new File(out, name))) {
            o.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    static final class Json {
        static String str(String s) {
            StringBuilder b = new StringBuilder("\"");
            for (char c : s.toCharArray()) {
                if (c == '"' || c == '\\') b.append('\\').append(c);
                else if (c >= 128) b.append(String.format("\\u%04x", (int) c));
                else b.append(c);
            }
            return b.append('"').toString();
        }
    }
}

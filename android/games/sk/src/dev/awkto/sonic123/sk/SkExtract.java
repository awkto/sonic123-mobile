// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.sk;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import dev.awkto.sonic123.sk.Md.Img;

/**
 * Every picture of the Sonic &amp; Knuckles menu, decoded from the player's own Sonic 3 &amp; Knuckles ROM the way the game loads
 * and draws it (addresses from A.I.R.'s scripts), or taken unchanged from A.I.R.'s own game data package (its menu sprites and
 * fonts). A port of the approved mockup's tools/extract.py + fonts2.py for the Sonic &amp; Knuckles page. Only crops, no recolouring.
 * Plain Java (a host test compares it with the mockup's pictures); the app gives it a Sink that writes PNG files, and a Sprites
 * source that decodes A.I.R.'s images. Nothing it makes is stored in the repository.
 */
final class SkExtract {
    interface Sink {
        void put(String name, Img img) throws IOException;
        void text(String name, String text) throws IOException;
    }

    /** A.I.R.'s data package: a file's bytes by path inside "data/", and a decoder for its PNG / BMP pictures (RGBA, opaque for BMP) */
    interface Air {
        byte[] file(String path);
        Img image(String path);
    }

    private final Md m;
    private final Air air;
    private final Sink out;
    private final Map<String, int[]> sizes = new LinkedHashMap<>();
    private final Map<String, int[]> orig = new LinkedHashMap<>();
    private final Map<String, Img> made = new HashMap<>();

    SkExtract(byte[] rom, Air air, Sink out) {
        this.m = new Md(rom);
        this.air = air;
        this.out = out;
    }

    /** the ROM is Sonic 3 &amp; Knuckles (4 MB, "SONIC THE HEDGEHOG 3" / "SONIC & KNUCKLES" header)? */
    static boolean isRom(byte[] r) {
        if (r.length != 4 * 1024 * 1024) return false;
        java.nio.charset.Charset c = java.nio.charset.StandardCharsets.ISO_8859_1;
        return new String(r, 0x100, 4, c).equals("SEGA") && new String(r, 0x120, 16, c).equals("SONIC & KNUCKLES")
                && new String(r, 0x200100, 4, c).equals("SEGA") && new String(r, 0x200136, 10, c).equals("HEDGEHOG 3");
    }

    private Img save(String name, Img im) throws IOException {
        if (im == null) return null;
        out.put(name, im);
        sizes.put(name, new int[] { im.w, im.h });
        made.put(name, im);
        return im;
    }

    private Img saveTrim(String name, Img im) throws IOException {
        return save(name, im.trim());
    }

    private Img sp(String name, byte[] v, int maps, int f, int[][] pal, int line, int tile) throws IOException {
        int[] b = m.bounds(maps, f);
        orig.put(name, new int[] { b[0], b[1] });
        return save(name, m.sprite(v, maps, f, pal, line, tile));
    }

    private Img air(String path) {
        return air.image(path);
    }

    private static Img opaque(Img s) {
        if (s == null) return null;
        Img o = new Img(s.w, s.h);
        for (int i = 0; i < o.px.length; i++) o.px[i] = s.px[i] | 0xFF000000;
        return o;
    }

    private int[][] lines(int[][] a, int n, int[] extra) {
        int[][] r = new int[4][];
        for (int i = 0; i < n; i++) r[i] = a[i];
        r[3] = extra;
        return r;
    }

    /** the whole page's pictures; returns the number saved */
    int run() throws IOException {
        // ------------------------------------------------------------ data select (dataselect.lemon DataSelect.setup)
        byte[] e1 = m.kosinski(0x3a23aa), e2 = m.kosinski(0x15a774);
        byte[] e12 = new byte[e1.length + e2.length];
        System.arraycopy(e1, 0, e12, 0, e1.length);
        System.arraycopy(e2, 0, e12, e1.length, e2.length);
        byte[] DSV = Md.vram(0x20, m.kosinski(0x39d4a4), 0x53e0, e12, 0xac40, m.nemesis(0x0ca5e0));
        int[] l0 = m.palette(0x39d262, 1)[0];
        int[][] l12 = m.palette(0x00ca78, 2);
        int[][] DSPAL = { l0, l12[0], l12[1], m.palette(0x00cb18, 1)[0] };
        // zone pictures: RAM 0xffff0000 + n * 0x8c0, shown through frame 0x17 from tile 0x5ba, line 3 = 0x00cb18 + n * 32
        byte[] ram = new byte[0x10000];
        byte[] zp = m.kosinski(0x20c7e0);
        System.arraycopy(zp, 0, ram, 0, Math.min(zp.length, ram.length));
        System.arraycopy(ram, 0x2bc0, ram, 0x2300, 0x1180);
        byte[] b2a = m.kosinski(0x15cd62), b2b = m.kosinski(0x15edb2);
        System.arraycopy(b2a, 0, ram, 0x3480, b2a.length);
        System.arraycopy(b2b, 0, ram, 0x3480 + b2a.length, b2b.length);
        String[] ZP = { "aiz", "hcz", "mgz", "cnz", "icz", "lbz", "mhz", "fbz", "soz", "lrz", "hpz", "ssz", "dez", "ddz" };
        for (int k = 0; k < ZP.length; k++) {
            byte[] v = DSV.clone();
            System.arraycopy(ram, k * 0x8c0, v, 0xb740, 0x8c0);
            save("zp-" + ZP[k], m.sprite(v, 0x00ce0e, 0x17, lines(DSPAL, 3, m.palette(0x00cb18 + k * 32, 1)[0]), 0, 0x29f));
        }
        // "game complete" pictures: Sonic (frames 0x18 / 0x19), Knuckles (art at 0xa380, frame 0x23)
        save("zp-clear0", m.sprite(DSV, 0x00ce0e, 0x18, lines(DSPAL, 3, m.palette(0x00cab8, 1)[0]), 0, 0x29f));
        save("zp-clear1", m.sprite(DSV, 0x00ce0e, 0x19, lines(DSPAL, 3, m.palette(0x00cab8 + 32, 1)[0]), 0, 0x29f));
        int[] kk = { 0x0e, 0x0f };
        for (int i = 0; i < 2; i++) {
            byte[] v = DSV.clone();
            System.arraycopy(ram, kk[i] * 0x8c0, v, 0xa380, 0x8c0);
            save("zp-cleark" + i, m.sprite(v, 0x00ce0e, 0x23, lines(DSPAL, 3, m.palette(0x00cb18 + kk[i] * 32, 1)[0]), 0, 0x29f));
        }
        int[] dsF = { 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, 0x0c, 0x0d, 0x0e, 0x0f };
        String[] dsN = { "ds-title", "ds-st", "ds-sonic", "ds-tails", "ds-knuckles", "ds-del", "ds-yesno", "ds-robotnik0", "ds-robotnik1", "ds-arrows" };
        for (int i = 0; i < dsF.length; i++) sp(dsN[i], DSV, 0x00ce0e, dsF[i], DSPAL, 0, 0x29f);
        save("arr-up", made.get("ds-arrows").crop(0, 0, 16, 16));
        for (int k = 0; k < 7; k++) sp("em-" + k, DSV, 0x00ce0e, 0x10 + k, DSPAL, 0, 0x29f);
        // the TVs: plane B rects (table 0x00cd58) from the Enigma map 0x3a2020
        int[] src = m.enigma(0x3a2020, 0x829f);
        int[] B = new int[128 * 32];
        int a = 0x00cd58, n = m.w16(a);
        a += 2;
        for (int i = 0; i <= n; i++) {
            int off = (m.w32(a) & 0xffff) / 2, addr = (m.w16(a + 4) - 0xc000) / 2, wd = m.w16(a + 6) + 1, ht = m.w16(a + 8) + 1;
            a += 10;
            for (int yy = 0; yy < ht; yy++)
                for (int xx = 0; xx < wd; xx++)
                    if (off + yy * wd + xx < src.length && addr + yy * 128 + xx < B.length) B[addr + yy * 128 + xx] = src[off + yy * wd + xx];
        }
        Img PB = m.plane(B, 128, 32, DSV, DSPAL, false);
        save("tv", PB.crop(96, 8, 96 + 104, 8 + 188));
        save("tv-nosave", PB.crop(8, 8, 8 + 96, 8 + 104));
        // TV static: 4 raw 10 x 7 maps, one strip
        Img st = new Img(80 * 4, 56);
        for (int k = 0; k < 4; k++) {
            int mp = (0x200000 + m.w32(0x3a216a + 4 * k)) & 0xffffff;
            int[] words = new int[70];
            for (int i = 0; i < 70; i++) words[i] = m.w16(mp + 2 * i);
            st.over(m.plane(words, 10, 7, DSV, DSPAL, true), 80 * k, 0);
        }
        save("tv-static", st);
        // the empty slot's screen: the game draws the 10 x 7 map at 0x3a20de ("NEW") instead of the static (dataselect.lemon fn00c890)
        int[] nw = new int[70];
        for (int i = 0; i < 70; i++) nw[i] = m.w16(0x3a20de + 2 * i);
        save("tv-new", m.plane(nw, 10, 7, DSV, DSPAL, true));
        // the menu font (Nemesis 0x0ca5e0): 0-9, x, (c), :, ., A-Z as 8 x 8 cells; lines 0 and 1 of the data select palette
        byte[] fa = m.nemesis(0x0ca5e0);
        String chars = "0123456789*@:.ABCDEFGHIJKLMNOPQRSTUVWXYZ";
        for (int li = 0; li < 2; li++) {
            Img t = m.tilesRow(fa, DSPAL[li], chars.length());
            for (int i = 0; i < t.px.length; i++) if (t.px[i] == 0xFF280028) t.px[i] = 0;
            save("font-ds" + li, t);
        }

        // ------------------------------------------------------------ title card (titlecard.lemon TitleCard.Init, mappings 0x02ee10)
        String[] TCZ = { "aiz", "hcz", "mgz", "cnz", "fbz", "icz", "lbz", "mhz", "soz", "lrz", "ssz", "dez", "ddz" };
        int bar = 0x15c2e0; // Sonic & Knuckles' bar
        int[][] tp = m.levelPalette(3);
        for (int zi = 0; zi < TCZ.length; zi++) {
            byte[] v = Md.vram(0xa000, m.kosm(0x0d6f28), 0xa200, m.kosm(bar), 0xa7a0, m.kosm(0x0d6d84), 0xa9a0, m.kosm(m.w32(0x02da16 + zi * 4)));
            save("tc-" + TCZ[zi], m.sprite(v, 0x02ee10, 4 + zi, tp, 0, 0));
        }
        byte[] v1 = Md.vram(0xa000, m.kosm(0x0d6f28), 0xa200, m.kosm(bar), 0xa7a0, m.kosm(0x0d6d84));
        byte[] v2 = Md.vram(0xa000, m.kosm(0x0d6f28), 0xa200, m.kosm(bar), 0xa7a0, m.kosm(0x0d6e46));
        Img tcb = save("tc-bar", m.sprite(v1, 0x02ee10, 1, tp, 0, 0));
        save("tc-badge", tcb.crop(0, tcb.h - 40, tcb.w, tcb.h));
        save("tc-act1", m.sprite(v1, 0x02ee10, 2, tp, 0, 0));
        save("tc-act2", m.sprite(v2, 0x02ee10, 2, tp, 0, 0));
        save("tc-zone", m.sprite(v1, 0x02ee10, 3, tp, 0, 0));

        // ------------------------------------------------------------ signposts (signpost.lemon: DPLC 0x083b42, mappings 0x083b9e, tile 0x4ac)
        String[] sg = { "sign-sonic", "sign-tails", "sign-knuckles", "sign-robotnik" };
        int[] sgp = { 3, 3, 5, 3 };
        for (int f = 0; f < 4; f++) save(sg[f], m.dplcFrame(0x0dcc76, 0x083b6c, 0x083b9e, f, m.levelPalette(sgp[f]), 0x04ac));

        // ------------------------------------------------------------ characters: the run strips (frames side by side on one pivot)
        strip("a-sonic-run", 0x100000, 0x148182, 0x146620, new int[] { 0x21, 0x22, 0x23, 0x24 }, m.levelPalette(3));
        strip("a-knuckles-run", 0x1200e0, 0x14bd0a, 0x14a8d6, new int[] { 0x21, 0x22, 0x23, 0x24 }, m.levelPalette(5));

        // ------------------------------------------------------------ Blue Spheres (bluespheres.lemon)
        byte[] bv = Md.vram(0, m.nemesis(0x0b07b8), 0xd000, m.nemesis(0x0ad904), 0xb4e0, m.nemesis(0x0adf60), 0xb360, m.nemesis(0x0aeed0),
                0xabe0, m.nemesis(0x0ad472), 0xdf00, m.nemesis(0x0ad5f4), 0xf020, m.nemesis(0x0ad650), 0xb120, m.nemesis(0x0ad7bc), 0xf400, m.nemesis(0x0ad430));
        int[][] bpal = m.palette(0x00896e, 4);
        Img bb = m.sprite(bv, 0x008e30, 0, bpal, 2, 0x589);
        int half = bb.w / 2;
        saveTrim("bs-sphere", bb.crop(0, 0, half, bb.h));
        saveTrim("bs-ringbox", bb.crop(half, 0, bb.w, bb.h));
        save("bs-getblue", m.sprite(bv, 0x008f5e, 0, bpal, 1, 0x55f));
        save("bs-spheres", m.sprite(bv, 0x008f5e, 1, bpal, 1, 0x55f));
        save("bs-perfect", m.sprite(bv, 0x008f5e, 2, bpal, 1, 0x55f));

        // ------------------------------------------------------------ A.I.R.'s own pictures, unchanged
        String[][] airPics = { { "sprites/hud/pause_screen_upper.png", null }, { "sprites/menu/pause/pause_screen_upper.png", "air-paused" },
            { "images/menu/options_topbar_bg.png", "air-topbar" }, { "images/menu/levelselect_bg.png", "air-lsbg" },
            { "images/secrets/bluesphere.png", "air-sec-bluesphere" }, { "images/secrets/levelselect.png", "air-sec-levelselect" },
            { "images/secrets/gamespeed.png", "air-sec-gamespeed" }, { "images/secrets/dropdash.png", "air-sec-dropdash" },
            { "images/secrets/knuckles_tails.png", "air-sec-kt" }, { "images/secrets/debugmode.png", "air-sec-debug" },
            { "sprites/bluespheres/sklogo.png", "air-sklogo" }, { "font/sonic3_fontB.png", "font-b" }, { "font/sonic3_fontC.png", "font-c" },
            { "images/menu/dataselect_dark_bg.png", "air-ds-bg" }, { "sprites/hud/titlecard_redbar.png", "air-redbar" } };
        for (String[] p : airPics) if (p[1] != null) save(p[1], air(p[0]));
        for (int z = 1; z <= 14; z++)
            for (int act = 1; act <= 2; act++) {
                Img pv = air(String.format(java.util.Locale.ROOT, "sprites/zone_preview/zone%02d_act%da.bmp", z, act));
                if (pv == null) continue;
                String[] PRE = { "aiz", "hcz", "mgz", "cnz", "icz", "lbz", "mhz", "fbz", "soz", "lrz", "hpz", "ssz", "dez", "ddz" };
                save("pv-" + PRE[z - 1] + act, opaque(pv));
            }
        save("air-sk-bg", opaque(air("sprites/titlescreen/title_sk_background.bmp")));
        save("air-sk-fg", opaque(air("sprites/titlescreen/title_sk_foreground_extension.bmp")));
        // monitors as the game draws them: the A.I.R. monitor box with an icon over its screen (black = empty)
        Img mb = air("sprites/objects/monitors.bmp");
        if (mb != null) {
            for (int i = 0; i < mb.px.length; i++) if ((mb.px[i] & 0xFFFFFF) == 0) mb.px[i] = 0;
            Img box = mb.crop(2, 0, 30, 32);
            String[] mn = { "ring", "shoes", "stars", "super", "lightning", "fire", "bubble", "shield", "sonic", "tails", "knuckles", "robotnik" };
            int[][] mx = { { 64, 0 }, { 80, 0 }, { 96, 0 }, { 112, 0 }, { 64, 16 }, { 80, 16 }, { 96, 16 }, { 112, 16 }, { 64, 32 }, { 80, 32 }, { 96, 32 }, { 80, 48 } };
            for (int i = 0; i < mn.length; i++) {
                Img c = box.crop(0, 0, box.w, box.h);
                Img ic = mb.crop(mx[i][0], mx[i][1] + 1, mx[i][0] + 16, mx[i][1] + 15);
                for (int y = 0; y < ic.h; y++) for (int x = 0; x < ic.w; x++) c.px[(4 + y) * c.w + 6 + x] = ic.px[y * ic.w + x];
                save("mon-" + mn[i], c);
            }
        }
        Img hl = air("sprites/hud/hud_life_sprites.png");
        if (hl != null) {
            String[] ln = { "sonic", "tails", "knuckles" };
            for (int k = 0; k < 3; k++) save("life-" + ln[k], hl.crop(0, 16 + 16 * k, 16, 32 + 16 * k));
        }

        // ------------------------------------------------------------ the Sonic & Knuckles title screen (titlescreen_sk.lemon)
        byte[] buf = cat(m.kosinski(0x0cca20), m.kosinski(0x0cc6a0), m.kosinski(0x0d2504));
        byte[] r = m.kosinski(0x0d4ba6);
        byte[] rm = new byte[0x10000];
        System.arraycopy(r, 0, rm, 0x4800, r.length);
        byte[] kv = Md.vram(0, sub(buf, 0, 0x1c40), 0x9380, sub(buf, 0x1c40, 0x2c80), 0xd000, m.kosinski(0x0d33e4), 0xf400, m.kosinski(0x0d3a64),
                0x1c40, m.kosm(0x0cd910), 0x8c40, m.kosm(0x0d0e12), 0x9dc0, m.kosm(0x0d3bb4), 0x8c40, m.kosm(0x0d5cc6),
                0x1c60, sub(rm, 0x4800, 0x60), 0x1cc0, sub(rm, 0x4e40, 0x520), 0x21e0, sub(rm, 0x5880, 0x5e0), 0x27c0, sub(rm, 0x6a20, 0x280));
        int[][] kp = m.palette(0x005588, 4);
        kp[1] = m.palette(0x005608, 1)[0];
        save("k-chars", m.plane(m.enigma(0x0cc1c4, 0x80e2), 40, 28, kv, kp, false));
        sp("k-logo", kv, 0x0cb994, 0, kp, 0, 0x4ee);
        String[] ks = { "k-sel-sonic", "k-sel-sonic-dim", "k-sel-knuckles", "k-sel-knuckles-dim" };
        for (int f = 0; f < 4; f++) sp(ks[f], kv, 0x005ed8, f, kp, 0, 0x462);
        for (int f = 4; f < 9; f++) sp("k-mini" + f, kv, 0x005ed8, f, kp, 0, 0x462);
        sp("k-tm", kv, 0x005f62, 0, kp, 0, 0x462);
        sp("k-sega", kv, 0x005f6c, 0, kp, 0, 0x462);
        sp("k-deathegg", kv, 0x0cb924, 0, kp, 2, 0x680);

        // ------------------------------------------------------------ fonts: A.I.R.'s glyph tables, the title card letters, the yellow menu font
        Map<String, Object> fonts = new LinkedHashMap<>();
        Map<String, Object> ds = new LinkedHashMap<>();
        ds.put("chars", chars);
        ds.put("w", 8);
        ds.put("h", 8);
        fonts.put("ds", ds);
        for (String f : new String[] { "b", "c" }) {
            byte[] js = air.file("font/sonic3_font" + f.toUpperCase() + ".json");
            Img im = made.get("font-" + f);
            if (js == null || im == null) continue;
            Map<String, Object> fm = new LinkedHashMap<>(), g = new TreeMap<>();
            java.util.regex.Matcher mt = java.util.regex.Pattern.compile("\"(.)\":\\s*\"(\\d+) (\\d+) (\\d+) (\\d+)\"")
                    .matcher(new String(js, java.nio.charset.StandardCharsets.UTF_8));
            while (mt.find()) g.put(mt.group(1), new int[] { Integer.parseInt(mt.group(2)), Integer.parseInt(mt.group(4)) });
            fm.put("g", g);
            fm.put("h", im.h);
            fm.put("w", im.w);
            fonts.put(f, fm);
        }
        // the title card letters: cut piece by piece from every zone name and "ZONE" (fonts2.py)
        String[] names = { "ANGELISLAND", "HYDROCITY", "MARBLEGARDEN", "CARNIVALNIGHT", "FLYINGBATTERY", "ICECAP", "LAUNCHBASE", "MUSHROOMHILL",
            "SANDOPOLIS", "LAVAREEF", "SKYSANCTUARY", "DEATHEGG" };
        Map<Character, Img> glyph = new TreeMap<>();
        int[] order = { 0, 2, 4, 5, 8, 9, 11, 1, 3, 6, 7, 10 };
        for (int zi : order) {
            byte[] v = Md.vram(0xa000, m.kosm(0x0d6f28), 0xa200, m.kosm(0x15c3a2), 0xa7a0, m.kosm(0x0d6d84), 0xa9a0, m.kosm(m.w32(0x02da16 + zi * 4)));
            cut(glyph, v, 4 + zi, names[zi]);
            if (zi == 0) cut(glyph, v, 3, "ZONE");
        }
        StringBuilder cs = new StringBuilder();
        int W = 0;
        for (Map.Entry<Character, Img> e : glyph.entrySet()) {
            cs.append(e.getKey());
            W += e.getValue().w;
        }
        W += glyph.size();
        Img atlas = new Img(W, 24);
        Map<String, Object> tg = new TreeMap<>();
        int x = 0;
        for (Map.Entry<Character, Img> e : glyph.entrySet()) {
            atlas.over(e.getValue(), x, 0);
            tg.put(String.valueOf(e.getKey()), new int[] { x, e.getValue().w });
            x += e.getValue().w + 1;
        }
        save("font-tc", atlas);
        Map<String, Object> tcm = new LinkedHashMap<>();
        tcm.put("g", tg);
        tcm.put("h", 24);
        tcm.put("w", W);
        fonts.put("tc", tcm);
        Img b = made.get("font-b");
        if (b != null) {
            Img by = new Img(b.w, b.h);
            for (int i = 0; i < by.px.length; i++) by.px[i] = b.px[i] >>> 24 != 0 && (b.px[i] & 0xFFFFFF) == 0xFFFFFF ? 0xFFFCFC00 : b.px[i];
            save("font-by", by);
            fonts.put("by", fonts.get("b"));
        }
        sizes.put("shoe", new int[] { 1, 1 });
        // the Data Select character pictures trimmed to their pixels (the start page, the No Save box)
        for (String nm : new String[] { "st", "sonic", "tails", "knuckles" }) save("dc-" + nm, made.get("ds-" + nm).trim());

        StringBuilder js = new StringBuilder("window.SIZES=").append(json(sizes)).append(";\nwindow.FONTS=").append(json(fonts)).append(";\nwindow.ORIG=")
                .append(json(orig)).append(";\n");
        out.text("sizes.js", js.toString());
        return sizes.size();
    }

    private void strip(String name, int base, int tbl, int maps, int[] frames, int[][] pal) throws IOException {
        int x0 = Integer.MAX_VALUE, y0 = x0, x1 = Integer.MIN_VALUE, y1 = x1;
        for (int f : frames) {
            int[] b = m.bounds(maps, f);
            x0 = Math.min(x0, b[0]);
            y0 = Math.min(y0, b[1]);
            x1 = Math.max(x1, b[2]);
            y1 = Math.max(y1, b[3]);
        }
        int W = x1 - x0, H = y1 - y0;
        Img img = new Img(W * frames.length, H);
        for (int k = 0; k < frames.length; k++) {
            Img cell = new Img(W, H);
            m.draw(cell, -x0, -y0, m.charFrame(base, tbl, frames[k]), maps, frames[k], pal, 0, 0xd000 / 32);
            img.over(cell, k * W, 0);
        }
        save(name, img);
        sizes.put(name, new int[] { W, H, frames.length });
    }

    private void cut(Map<Character, Img> glyph, byte[] v, int frame, String word) {
        int[][] pc = m.pieces(0x02ee10, frame);
        List<int[]> sorted = new ArrayList<>(java.util.Arrays.asList(pc));
        sorted.sort((p, q) -> Integer.compare(p[3], q[3]));
        int[] bd = m.bounds(0x02ee10, frame);
        Img img = new Img(bd[2] - bd[0], bd[3] - bd[1]);
        m.draw(img, -bd[0], -bd[1], v, 0x02ee10, frame, m.levelPalette(3), 0, 0);
        int li = 0;
        Map<Character, Img> got = new TreeMap<>();
        for (int[] p : sorted) {
            int w = ((p[1] >> 2) & 3) + 1;
            if (li >= word.length()) break;
            char c = word.charAt(li);
            Img known = glyph.get(c);
            boolean has = known != null;
            if ((has && known.w / 8 == w) || (!has && w == 2) || ("MOW".indexOf(c) >= 0 && !has && w == 3) || ("IL".indexOf(c) >= 0 && w == 1)) {
                got.put(c, img.crop(p[3] - bd[0], 0, p[3] - bd[0] + w * 8, img.h));
                li++;
            } else li += 2; // two letters drawn as one piece
        }
        if (li == word.length()) for (Map.Entry<Character, Img> e : got.entrySet()) glyph.putIfAbsent(e.getKey(), e.getValue());
    }

    private static byte[] cat(byte[]... a) {
        int n = 0;
        for (byte[] x : a) n += x.length;
        byte[] r = new byte[n];
        n = 0;
        for (byte[] x : a) {
            System.arraycopy(x, 0, r, n, x.length);
            n += x.length;
        }
        return r;
    }

    private static byte[] sub(byte[] a, int off, int len) {
        byte[] r = new byte[len];
        System.arraycopy(a, off, r, 0, Math.max(0, Math.min(len, a.length - off)));
        return r;
    }

    // ------------------------------------------------------------------ tiny JSON writer (ints, strings, int arrays, maps)
    @SuppressWarnings("unchecked")
    private static String json(Object o) {
        StringBuilder s = new StringBuilder();
        json(o, s);
        return s.toString();
    }

    @SuppressWarnings("unchecked")
    private static void json(Object o, StringBuilder s) {
        if (o instanceof Map) {
            s.append('{');
            boolean first = true;
            for (Map.Entry<String, Object> e : ((Map<String, Object>) o).entrySet()) {
                if (!first) s.append(',');
                first = false;
                json(e.getKey(), s);
                s.append(':');
                json(e.getValue(), s);
            }
            s.append('}');
        } else if (o instanceof int[]) {
            s.append('[');
            int[] a = (int[]) o;
            for (int i = 0; i < a.length; i++) s.append(i > 0 ? "," : "").append(a[i]);
            s.append(']');
        } else if (o instanceof String) {
            s.append('"');
            for (char c : ((String) o).toCharArray()) {
                if (c == '"' || c == '\\') s.append('\\');
                s.append(c);
            }
            s.append('"');
        } else s.append(o);
    }
}

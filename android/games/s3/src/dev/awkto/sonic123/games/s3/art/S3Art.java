// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games.s3.art;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Every picture of the Sonic 3 menu, decoded at runtime from the player's own Sonic 3 &amp; Knuckles ROM (read only) the way the game loads
 * and draws it (addresses from A.I.R.'s scripts), or taken unchanged from A.I.R.'s own gamedata. Only crops and compositing, no recolouring.
 * A port of the design mock's tools/extract.py and tools/fonts2.py. Plain Java (host tests); nothing of the game is in the repository.
 */
public final class S3Art {
    /** A.I.R.'s gamedata (its data package): images and text by the path under data/, e.g. "sprites/hud/hud_life_sprites.png" */
    public interface AirData {
        Img image(String path);
        String text(String path);
    }

    public interface Sink {
        void put(String name, Img im);
    }

    private final Gfx g;
    private final AirData air;
    private final Sink sink;
    private final Map<String, int[]> sizes = new LinkedHashMap<>();
    private final Map<String, int[]> orig = new LinkedHashMap<>();
    private final Map<String, String> fonts = new LinkedHashMap<>();
    private final Map<String, Img> keep = new LinkedHashMap<>();

    private S3Art(Gfx g, AirData air, Sink sink) {
        this.g = g;
        this.air = air;
        this.sink = sink;
    }

    /** the ROM is the Sonic 3 &amp; Knuckles one (4 MiB, "SONIC THE HEDGEHOG 3" and "& KNUCKLES" in the header) */
    public static boolean isRom(byte[] rom) {
        if (rom == null || rom.length != 0x400000) return false;
        String head = new String(rom, 0x120, 0x30, java.nio.charset.StandardCharsets.ISO_8859_1);
        return head.contains("SONIC") && head.contains("KNUCKLES");
    }

    /** runs the whole extraction; returns sizes.js (the page's SIZES, FONTS, ORIG) */
    public static String extract(byte[] rom, AirData air, Sink sink) {
        S3Art a = new S3Art(new Gfx(rom), air, sink);
        a.dataSelect();
        a.titleCards();
        a.signposts();
        a.characters();
        a.blueSpheres();
        a.airPictures();
        a.title();
        a.fonts();
        return a.js();
    }

    // ---------------------------------------------------------------- helpers
    private Img save(Img im, String name) {
        sink.put(name, im);
        sizes.put(name, new int[] { im.w, im.h });
        keep.put(name, im);
        return im;
    }

    private Img sp(String name, byte[] v, int maps, int f, int[][] pal, int line, int tile) {
        int[] b = g.bounds(maps, f);
        orig.put(name, new int[] { b[0], b[1] });
        return save(g.sprite(v, maps, f, pal, line, tile), name);
    }

    private static int[][] first(int[][] a, int n, int[]... more) {
        int[][] r = new int[a.length >= n ? n + more.length : n + more.length][];
        for (int i = 0; i < n; i++) r[i] = a[i];
        for (int i = 0; i < more.length; i++) r[n + i] = more[i];
        return r;
    }

    private Img air(String path) { return air.image(path); }

    private Img airKey(String path) { return air(path).key(0xFF00FF); }

    // ---------------------------------------------------------------- data select (dataselect.lemon DataSelect.setup)
    private byte[] dsv;
    private int[][] dspal;

    private void dataSelect() {
        byte[] e1 = g.kos(0x3a23aa), e2 = g.kos(0x15a774);
        dsv = Gfx.vram(0x20, g.kos(0x39d4a4), 0x53e0, Gfx.cat(e1, e2), 0xac40, g.nemesis(0x0ca5e0));
        int[] l0 = g.palette(0x39d262, 1)[0];
        int[][] l12 = g.palette(0x00ca78, 2);
        dspal = new int[][] { l0, l12[0], l12[1], g.palette(0x00cb18, 1)[0] };
        // zone pictures: RAM 0xffff0000 + n * 0x8c0, shown through frame 0x17 from tile 0x5ba with line 3 = 0x00cb18 + n * 32
        byte[] ram = new byte[0x20000];
        byte[] zp = g.kos(0x20c7e0);
        System.arraycopy(zp, 0, ram, 0, zp.length);
        System.arraycopy(ram, 0x2bc0, ram, 0x2300, 0x1180);
        byte[] b2 = Gfx.cat(g.kos(0x15cd62), g.kos(0x15edb2));
        System.arraycopy(b2, 0, ram, 0x3480, b2.length);
        String[] zones = { "aiz", "hcz", "mgz", "cnz", "icz", "lbz" }; // the six zones Sonic 3 has
        for (int k = 0; k < zones.length; k++) {
            byte[] v = dsv.clone();
            System.arraycopy(ram, k * 0x8c0, v, 0xb740, 0x8c0);
            save(g.sprite(v, 0x00ce0e, 0x17, first(dspal, 3, g.palette(0x00cb18 + k * 32, 1)[0]), 0, 0x29f), "zp-" + zones[k]);
        }
        // "game complete" picture of Sonic (frame 0x19, line 3 = 0x00cab8 + 32; frame 0x18 is the first one)
        for (int k = 0; k < 2; k++)
            save(g.sprite(dsv, 0x00ce0e, 0x18 + k, first(dspal, 3, g.palette(0x00cab8 + k * 32, 1)[0]), 0, 0x29f), "zp-clear" + k);
        int[] fr = { 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, 0x0c, 0x0d, 0x0e, 0x0f };
        String[] nm = { "ds-title", "ds-st", "ds-sonic", "ds-tails", "ds-knuckles", "ds-del", "ds-yesno", "ds-robotnik0", "ds-robotnik1", "ds-arrows" };
        for (int i = 0; i < fr.length; i++) sp(nm[i], dsv, 0x00ce0e, fr[i], dspal, 0, 0x29f);
        save(keep.get("ds-arrows").crop(0, 0, 16, 16), "arr-up");
        for (int k = 0; k < 7; k++) {
            sp("em-" + k, dsv, 0x00ce0e, 0x10 + k, dspal, 0, 0x29f);
            sp("sem-" + k, dsv, 0x00ce0e, 0x1c + k, dspal, 0, 0x29f);
        }
        // the TVs: plane B rects (table 0x00cd58) from the Enigma map 0x3a2020
        int[] src = g.enigma(0x3a2020, 0x829f), B = new int[128 * 32];
        int a = 0x00cd58, n = g.w16(a);
        a += 2;
        for (int i = 0; i <= n; i++) {
            int off = (g.w32(a) & 0xffff) / 2, addr = (g.w16(a + 4) - 0xc000) / 2, wd = g.w16(a + 6) + 1, ht = g.w16(a + 8) + 1;
            a += 10;
            for (int yy = 0; yy < ht; yy++)
                for (int xx = 0; xx < wd; xx++)
                    if (off + yy * wd + xx < src.length && addr + yy * 128 + xx >= 0 && addr + yy * 128 + xx < B.length)
                        B[addr + yy * 128 + xx] = src[off + yy * wd + xx];
        }
        Img pb = Gfx.plane(B, 128, 32, dsv, dspal, false);
        save(pb.crop(96, 8, 96 + 104, 8 + 188), "tv");
        save(pb.crop(8, 8, 8 + 96, 8 + 104), "tv-nosave");
        // TV static: 4 raw 10 x 7 maps (table 0x3a216a, + 0x200000), one strip
        Img st = new Img(80 * 4, 56);
        for (int k = 0; k < 4; k++) {
            int m = (0x200000 + g.w32(0x3a216a + 4 * k)) & 0xffffff;
            int[] w = new int[70];
            for (int i = 0; i < 70; i++) w[i] = g.w16(m + 2 * i);
            st.over(Gfx.plane(w, 10, 7, dsv, dspal, true), 80 * k, 0);
        }
        save(st, "tv-static");
        // the empty slot's screen: the game draws the 10 x 7 map at 0x3a20de ("NEW") instead of the static (dataselect.lemon fn00c890)
        int[] nw = new int[70];
        for (int i = 0; i < 70; i++) nw[i] = g.w16(0x3a20de + 2 * i);
        save(Gfx.plane(nw, 10, 7, dsv, dspal, true), "tv-new");
        // the menu font (Nemesis 0x0ca5e0): 0-9, x, (c), :, ., A-Z as 8 x 8 cells; lines 0 and 1 of the data select palette
        byte[] fa = g.nemesis(0x0ca5e0);
        String chars = "0123456789*@:.ABCDEFGHIJKLMNOPQRSTUVWXYZ";
        for (int li = 0; li < 2; li++) {
            Img t = Gfx.tiles(fa, dspal[li], chars.length(), 0, chars.length());
            for (int i = 0; i < t.px.length; i++) if (t.px[i] == 0xFF280028) t.px[i] = 0;
            save(t, "font-ds" + li);
        }
        fonts.put("ds", "{\"chars\":" + jstr(chars) + ",\"w\":8,\"h\":8}");
        for (String d : new String[] { "st", "sonic", "tails", "knuckles" }) { // trimmed to their pixels, so the page can centre them exactly
            Img im = keep.get("ds-" + d).trim();
            save(im, "dc-" + d);
        }
    }

    // ---------------------------------------------------------------- title card (titlecard.lemon TitleCard.Init, mappings 0x02ee10)
    private final Map<Integer, byte[]> tcVram = new TreeMap<>();

    private void titleCards() {
        String[] z = { "aiz", "hcz", "mgz", "cnz", "fbz", "icz", "lbz", "mhz", "soz", "lrz", "ssz", "dez", "ddz" };
        int bar = 0x15c3a2;
        for (int zi = 0; zi < z.length; zi++) {
            byte[] v = Gfx.vram(0xa000, g.kosm(0x0d6f28), 0xa200, g.kosm(bar), 0xa7a0, g.kosm(0x0d6d84), 0xa9a0, g.kosm(g.w32(0x02da16 + zi * 4)));
            tcVram.put(zi, v);
            save(g.sprite(v, 0x02ee10, 4 + zi, g.levelPalette(3), 0, 0), "tc-" + z[zi]);
        }
        byte[] v1 = Gfx.vram(0xa000, g.kosm(0x0d6f28), 0xa200, g.kosm(bar), 0xa7a0, g.kosm(0x0d6d84));
        byte[] v2 = Gfx.vram(0xa000, g.kosm(0x0d6f28), 0xa200, g.kosm(bar), 0xa7a0, g.kosm(0x0d6e46));
        Img tcb = save(g.sprite(v1, 0x02ee10, 1, g.levelPalette(3), 0, 0), "tc-bar");
        save(tcb.crop(0, tcb.h - 40, tcb.w, tcb.h), "tc-badge");
        save(g.sprite(v1, 0x02ee10, 2, g.levelPalette(3), 0, 0), "tc-act1");
        save(g.sprite(v2, 0x02ee10, 2, g.levelPalette(3), 0, 0), "tc-act2");
        save(g.sprite(v1, 0x02ee10, 3, g.levelPalette(3), 0, 0), "tc-zone");
    }

    private void signposts() {
        String[] nm = { "sign-sonic", "sign-tails", "sign-knuckles", "sign-robotnik" };
        int[] pal = { 3, 3, 5, 3 };
        for (int f = 0; f < 4; f++) save(g.dplcFrame(0x0dcc76, 0x083b6c, 0x083b9e, f, g.levelPalette(pal[f]), 0x04ac), nm[f]);
    }

    /** character frames on one pivot, side by side (character_graphics.lemon DPLCs, frame ids from the animation scripts) */
    private void strip(String name, int base, int tbl, int maps, int[] frames, int[][] pal) {
        int vt = 0xd000;
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE;
        for (int f : frames) {
            int[] b = g.bounds(maps, f);
            x0 = Math.min(x0, b[0]);
            y0 = Math.min(y0, b[1]);
            x1 = Math.max(x1, b[2]);
            y1 = Math.max(y1, b[3]);
        }
        int W = x1 - x0, H = y1 - y0;
        Img img = new Img(W * frames.length, H);
        for (int k = 0; k < frames.length; k++) {
            Img cell = new Img(W, H);
            g.draw(cell, -x0, -y0, g.charFrame(base, tbl, frames[k], vt), maps, frames[k], pal, 0, vt / 32);
            img.over(cell, k * W, 0);
        }
        sink.put(name, img);
        sizes.put(name, new int[] { W, H, frames.length });
    }

    private void characters() {
        strip("a-sonic-run", 0x100000, 0x148182, 0x146620, new int[] { 0x21, 0x22, 0x23, 0x24 }, g.levelPalette(3));
    }

    private void blueSpheres() {
        byte[] bv = Gfx.vram(0, g.nemesis(0x0b07b8), 0xd000, g.nemesis(0x0ad904), 0xb4e0, g.nemesis(0x0adf60), 0xb360, g.nemesis(0x0aeed0),
                0xabe0, g.nemesis(0x0ad472), 0xdf00, g.nemesis(0x0ad5f4), 0xf020, g.nemesis(0x0ad650), 0xb120, g.nemesis(0x0ad7bc), 0xf400, g.nemesis(0x0ad430));
        int[][] bpal = g.palette(0x00896e, 4);
        Img bb = g.sprite(bv, 0x008e30, 0, bpal, 2, 0x589);
        int half = bb.w / 2;
        save(bb.crop(0, 0, half, bb.h).trim(), "bs-sphere");
        save(bb.crop(half, 0, bb.w, bb.h).trim(), "bs-ringbox");
        String[] nm = { "bs-getblue", "bs-spheres", "bs-perfect" };
        for (int f = 0; f < 3; f++) save(g.sprite(bv, 0x008f5e, f, bpal, 1, 0x55f), nm[f]);
    }

    // ---------------------------------------------------------------- A.I.R. gamedata pictures (unchanged, cropped)
    private void airPictures() {
        Img mon = airKey("sprites/objects/monitors.bmp");
        save(mon, "air-monitors");
        save(airKey("sprites/objects/rings.bmp"), "air-rings");
        save(air("sprites/hud/hud_life_sprites.png"), "air-hud-life");
        save(air("sprites/hud/hud_text_sprites.png"), "air-hud-text");
        save(air("sprites/menu/pause/pause_screen_upper.png"), "air-paused");
        save(air("images/menu/options_topbar_bg.png"), "air-topbar");
        save(air("images/menu/levelselect_bg.png"), "air-lsbg");
        String[][] sec = { { "bluesphere", "bluesphere" }, { "competitionmode", "competition" }, { "levelselect", "levelselect" }, { "gamespeed", "gamespeed" },
            { "dropdash", "dropdash" }, { "superpeelout", "peelout" }, { "debugmode", "debug" } };
        for (String[] s : sec) save(air("images/secrets/" + s[0] + ".png"), "air-sec-" + s[1]);
        save(air("images/menu/tails_yawning.png"), "air-tails-yawn");
        save(air("font/sonic3_fontB.png"), "font-b");
        save(air("font/sonic3_fontC.png"), "font-c");
        for (String who : new String[] { "sonic", "tails", "sonic_tails" }) save(air("sprites/characters/menu_characters_" + who + ".png"), "air-ch-" + who);
        for (String who : new String[] { "sonic", "tails" }) {
            Img im = air("sprites/characters/charselect_" + who + ".bmp");
            save(im.key(im.px[0]), "air-cs-" + who);
        }
        // A.I.R. zone previews (act select): 480 x 80 panoramas, zoneNN_actMa
        String[] z = { "aiz", "hcz", "mgz", "cnz", "icz", "lbz" };
        int[] nn = { 1, 2, 3, 4, 5, 6 };
        for (int i = 0; i < z.length; i++)
            for (int act = 1; act <= 2; act++) {
                Img im = air(String.format(java.util.Locale.ROOT, "sprites/zone_preview/zone%02d_act%da.bmp", nn[i], act));
                if (im != null) save(im.opaque(), "pv-" + z[i] + act);
            }
        // monitors as the game draws them: the A.I.R. monitor box with an icon over its screen (monitors.bmp, black = empty)
        Img mb = air("sprites/objects/monitors.bmp");
        mb = mb.key(0x000000);
        Img box = mb.crop(2, 0, 30, 32);
        String[] mn = { "ring", "shoes", "stars", "super", "lightning", "fire", "bubble", "shield", "sonic", "tails", "knuckles", "robotnik" };
        int[][] at = { { 64, 0 }, { 80, 0 }, { 96, 0 }, { 112, 0 }, { 64, 16 }, { 80, 16 }, { 96, 16 }, { 112, 16 }, { 64, 32 }, { 80, 32 }, { 96, 32 }, { 80, 48 } };
        for (int i = 0; i < mn.length; i++) {
            Img m = box.copy();
            m.paste(mb.crop(at[i][0], at[i][1] + 1, at[i][0] + 16, at[i][1] + 15), 6, 4);
            save(m, "mon-" + mn[i]);
        }
        Img hl = air("sprites/hud/hud_life_sprites.png");
        String[] ln = { "sonic", "tails", "knuckles" };
        for (int k = 0; k < 3; k++) save(hl.crop(0, 16 + 16 * k, 16, 32 + 16 * k), "life-" + ln[k]);
        // fonts: the A.I.R. glyph tables
        for (String f : new String[] { "B", "C" }) {
            String t = air.text("font/sonic3_font" + f + ".json");
            StringBuilder gl = new StringBuilder("{");
            Matcher m = Pattern.compile("\"(.)\":\\s*\"(\\d+) (\\d+) (\\d+) (\\d+)\"").matcher(t);
            boolean firstG = true;
            Map<String, String> seen = new LinkedHashMap<>();
            while (m.find()) seen.put(m.group(1), "[" + m.group(2) + "," + m.group(4) + "]");
            for (Map.Entry<String, String> e : seen.entrySet()) {
                gl.append(firstG ? "" : ",").append(jstr(e.getKey())).append(':').append(e.getValue());
                firstG = false;
            }
            gl.append('}');
            Img im = keep.get("font-" + f.toLowerCase());
            fonts.put(f.toLowerCase(), "{\"g\":" + gl + ",\"h\":" + im.h + ",\"w\":" + im.w + "}");
        }
    }

    // ---------------------------------------------------------------- title screen (titlescreen.lemon fn003e32)
    private void title() {
        byte[] tv = Gfx.vram(0, g.kos(0x359fc6), 0xa000, g.nemesis(0x35026c), 0xd000, g.nemesis(0x004d2a), 0x8000, g.nemesis(0x2c49cc), 0x9800, g.nemesis(0x0d6498));
        int[][] tp = g.palette(0x0047ac, 4);
        save(Gfx.plane(g.enigma(0x350018, 0x8000), 40, 28, tv, tp, false), "t-emblem");
        save(air("sprites/titlescreen/title_background.bmp").opaque(), "air-title-bg");
        sp("t-banner", tv, 0x3501e0, 0, tp, 3, 0x500);
        sp("t-tm", tv, 0x3501e0, 1, tp, 3, 0x500);
        // the Sonic 3 & Knuckles title (#109): Sonic 3's plus one object, the "& Knuckles" logo (fn00496a: mapping 0x0049ae frame 0,
        // art 0x0d6498 at VRAM 0x9800, attributes 0xe4c0), drawn at the banner's x and the banner's y + 0x5c; logo-s3k = both as one picture
        Img kn = sp("t-knuckles", tv, 0x0049ae, 0, tp, 3, 0x4c0), bn = keep.get("t-banner");
        int[] bb = g.bounds(0x3501e0, 0), kb = g.bounds(0x0049ae, 0);
        int ky = kb[1] + 0x5c, x0 = Math.min(bb[0], kb[0]), y0 = Math.min(bb[1], ky);
        Img both = new Img(Math.max(bb[0] + bn.w, kb[0] + kn.w) - x0, Math.max(bb[1] + bn.h, ky + kn.h) - y0);
        both.over(bn, bb[0] - x0, bb[1] - y0);
        both.over(kn, kb[0] - x0, ky - y0);
        save(both, "logo-s3k");
        for (int f = 0; f < 4; f++) sp("t-hand" + f, tv, 0x004f8c, f, tp, 1, 0x400);
        for (int f = 0; f < 6; f++) sp("t-tornado" + f, tv, 0x004fe8, f, tp, 3, 0x400);
        String[] nm = { "t-menu0", "t-menu1", "t-sound", "t-sega" };
        for (int f = 0; f < 4; f++) sp(nm[f], tv, 0x004c9c, f, tp, 2, 0x680);
        save(air("images/menu/dataselect_bg.png"), "air-ds-bg");
        save(air("sprites/titlescreen/title_screen.png").crop(0, 0, 152, 18), "air-aired");
        Img rb = save(air("sprites/hud/titlecard_redbar.png"), "air-redbar");
        save(rb.crop(0, rb.h - 44, rb.w, rb.h), "air-badge");
    }

    // ---------------------------------------------------------------- fonts (the design mock's fonts2.py)
    /** the title card letters (cut piece by piece from every zone name and "ZONE"), A.I.R.'s menu font in the HUD yellow, the title menu's shoe */
    private void fonts() {
        String[] names = { "ANGELISLAND", "HYDROCITY", "MARBLEGARDEN", "CARNIVALNIGHT", "FLYINGBATTERY", "ICECAP", "LAUNCHBASE", "MUSHROOMHILL",
            "SANDOPOLIS", "LAVAREEF", "SKYSANCTUARY", "DEATHEGG" };
        Map<Character, Img> glyph = new TreeMap<>();
        int[] order = { 0, 2, 4, 5, 8, 9, 11, 1, 3, 6, 7, 10 };
        for (int zi : order) {
            byte[] v = tcVram.get(zi);
            cut(glyph, v, 4 + zi, names[zi]);
            if (zi == 0) cut(glyph, v, 3, "ZONE");
        }
        StringBuilder chars = new StringBuilder();
        int W = 0;
        for (Map.Entry<Character, Img> e : glyph.entrySet()) {
            chars.append(e.getKey());
            W += e.getValue().w + 1;
        }
        int H = 24;
        Img atlas = new Img(W, H);
        StringBuilder m = new StringBuilder("{");
        int x = 0;
        boolean firstG = true;
        for (Map.Entry<Character, Img> e : glyph.entrySet()) {
            atlas.over(e.getValue(), x, 0);
            m.append(firstG ? "" : ",").append(jstr(String.valueOf(e.getKey()))).append(":[").append(x).append(',').append(e.getValue().w).append(']');
            firstG = false;
            x += e.getValue().w + 1;
        }
        m.append('}');
        sink.put("font-tc", atlas);
        fonts.put("tc", "{\"g\":" + m + ",\"h\":24,\"w\":" + W + "}");
        Img b = keep.get("font-b").copy();
        for (int i = 0; i < b.px.length; i++) if ((b.px[i] >>> 24) != 0 && (b.px[i] & 0xFFFFFF) == 0xFFFFFF) b.px[i] = 0xFFFCFC00;
        sink.put("font-by", b);
        Img t = keep.get("t-menu0");
        Img sh = t.crop(0, 0, 18, t.h);
        sh = sh.crop(sh.bbox()[0], sh.bbox()[1], sh.bbox()[2], sh.bbox()[3]);
        save(sh, "shoe");
    }

    private void cut(Map<Character, Img> glyph, byte[] v, int frame, String word) {
        int[][] pc = g.pieces(0x02ee10, frame);
        Integer[] idx = new Integer[pc.length];
        for (int i = 0; i < idx.length; i++) idx[i] = i;
        Arrays.sort(idx, (p, q) -> Integer.compare(pc[p][3], pc[q][3])); // stable, by x
        int[] b = g.bounds(0x02ee10, frame);
        Img img = new Img(b[2] - b[0], b[3] - b[1]);
        g.draw(img, -b[0], -b[1], v, 0x02ee10, frame, g.levelPalette(3), 0, 0);
        int li = 0;
        Map<Character, Img> got = new LinkedHashMap<>();
        for (int k : idx) {
            int[] p = pc[k];
            int w = ((p[1] >> 2) & 3) + 1;
            if (li >= word.length()) return;
            char c = word.charAt(li);
            boolean known = glyph.containsKey(c);
            boolean ok = (known && glyph.get(c).w / 8 == w) || (!known && w == 2) || ("MOW".indexOf(c) >= 0 && !known && w == 3) || ("IL".indexOf(c) >= 0 && w == 1);
            if (ok) {
                got.put(c, img.crop(p[3] - b[0], 0, p[3] - b[0] + w * 8, img.h));
                li++;
            } else li += 2;
        }
        if (li == word.length()) for (Map.Entry<Character, Img> e : got.entrySet()) glyph.putIfAbsent(e.getKey(), e.getValue());
    }

    // ---------------------------------------------------------------- sizes.js
    private static String jstr(String s) {
        StringBuilder o = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') o.append('\\');
            o.append(c);
        }
        return o.append('"').toString();
    }

    private static String ints(Map<String, int[]> m) {
        StringBuilder o = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, int[]> e : m.entrySet()) {
            o.append(first ? "" : ",").append(jstr(e.getKey())).append(":[");
            for (int i = 0; i < e.getValue().length; i++) o.append(i > 0 ? "," : "").append(e.getValue()[i]);
            o.append(']');
            first = false;
        }
        return o.append('}').toString();
    }

    private String js() {
        StringBuilder f = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, String> e : fonts.entrySet()) {
            f.append(first ? "" : ",").append(jstr(e.getKey())).append(':').append(e.getValue());
            first = false;
        }
        f.append('}');
        sizes.put("font-tc", new int[] { Integer.parseInt(fonts.get("tc").replaceAll(".*\"w\":(\\d+)\\}", "$1")), 24 });
        sizes.put("font-by", sizes.get("font-b"));
        return "window.SIZES=" + ints(sizes) + ";\nwindow.FONTS=" + f + ";\nwindow.ORIG=" + ints(orig) + ";\nwindow.FONTS.by=window.FONTS.b;\n";
    }
}

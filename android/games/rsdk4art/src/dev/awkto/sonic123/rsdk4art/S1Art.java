// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.rsdk4art;

import java.util.ArrayList;
import java.util.List;

import static dev.awkto.sonic123.rsdk4art.Rsdk4Art.step;

/**
 * The Sonic 1 (2013) picture set. Crop rectangles come from the title / menu scripts' SpriteFrame lines, the decomp's native menu
 * objects (NativeObjects/*.cpp) and the .ani files.
 */
final class S1Art {
    private S1Art() {}

    static final String SP = "Data/Sprites/", MN = "Data/Game/Menu/";

    static void run(Lib l, List<String> pr) {
        String T = SP + "Title/Title.gif", G = SP + "Global/Display.gif";
        Img[] bg = new Img[1];
        step(pr, "title", () -> {
            int[][] sonic = { { 1, 1, 65, 88 }, { 67, 1, 74, 88 }, { 142, 1, 74, 88 }, { 217, 1, 79, 88 }, { 297, 1, 72, 88 }, { 370, 1, 81, 88 }, { 1, 90, 81, 88 }, { 83, 90, 81, 88 } };
            for (int k = 0; k < sonic.length; k++) l.crop0(T, "t-sonic" + k, sonic[k][0], sonic[k][1], sonic[k][2], sonic[k][3]);
            l.crop0(T, "t-top", 255, 90, 256, 74);
            l.crop0(T, "t-bottom", 255, 167, 256, 74);
            Img p = l.cut(T, 0, 262, 130, 40, false, false);
            List<int[]> runs = new ArrayList<>();
            int s0 = -1;
            for (int y = 0; y <= p.h; y++) {
                boolean on = false;
                for (int x = 0; y < p.h && x < p.w && !on; x++) on = (p.px[y * p.w + x] >>> 24) != 0;
                if (on && s0 < 0) s0 = y;
                if (!on && s0 >= 0) { runs.add(new int[] { s0, y }); s0 = -1; }
            }
            String[] names = { "junk", "press", "pressbtn", "pressb", "touch" };
            for (int i = 0; i < names.length && i < runs.size(); i++) {
                if (names[i].equals("junk")) continue;
                Img im = p.crop(0, runs.get(i)[0], p.w, runs.get(i)[1]);
                int[] b = im.bbox();
                l.save(b == null ? im : im.crop(b[0], b[1], b[2], b[3]), "t-" + names[i], false);
            }
            l.crop(T, "t-copy", 168, 210, 90, 17);
        });
        step(pr, "title background", () -> {
            Img b = l.stage("Data/Stages/Title").layer(0);
            bg[0] = b;
            l.save(b.crop(0, 0, 1024, 256), "t-bg", true);
            int[][] bands = { { 0, 64 }, { 64, 152 }, { 152, 256 }, { 208, 256 } };
            String[] n = { "clouds", "mtn", "sea", "sea2" };
            for (int i = 0; i < n.length; i++) l.save(b.crop(0, bands[i][0], 1024, bands[i][1]), "t-" + n[i], true);
        });
        step(pr, "player art", () -> {
            String PS = MN + "PlayerSelect.png", SY = MN + "Symbols.png";
            l.scaled(PS, "art-sonic", 0, 0, 256, 256, 160);
            l.scaled(PS, "art-tails", 256, 0, 256, 256, 160);
            l.scaled(PS, "art-knuckles", 0, 256, 256, 256, 160);
            l.crop(SY, "px-sonic", 0, 168, 56, 88);
            l.crop(SY, "px-tails", 56, 168, 72, 88);
            l.crop(SY, "px-knuckles", 128, 168, 64, 88);
            l.scaled(SY, "lock", 192, 64, 64, 64, 32);
            l.scaled(SY, "gem-off", 128, 0, 64, 64, 24);
        });
        step(pr, "buttons", () -> {
            String AR = MN + "ArrowButtons.png", VD = MN + "VirtualDPad.png";
            l.scaled(AR, "chev", 0, 0, 128, 128, 40);
            l.scaled(AR, "chev-y", 0, 128, 128, 128, 40);
            l.scaled(AR, "back", 128, 0, 128, 128, 44);
            l.scaled(AR, "back-r", 128, 128, 128, 128, 44);
            l.scaled(VD, "pause-icon", 92, 256, 66, 66, 40);
            l.scaled(VD, "pause-bars", 158, 256, 68, 68, 40);
            l.scaled(VD, "pad-ring", 0, 0, 256, 256, 96);
            l.scaled(VD, "pad-a", 0, 320, 192, 192, 64);
            l.scaled(MN + "Intro.png", "ff", 704, 544, 64, 64, 32);
        });
        step(pr, "box art", () -> {
            l.scaled("Data/Game/Models/Package_US.png", "box-us", 600, 8, 384, 636, 96, false);
            l.scaled("Data/Game/Models/Package_JP.png", "box-jp", 512, 0, 512, 680, 96, false);
            l.scaled("Data/Game/Models/Package_EU.png", "box-eu", 512, 0, 512, 680, 96, false);
        });
        step(pr, "zone and act pictures", () -> {
            String[] z = { "title", "ghz", "mz", "syz", "lz", "slz", "sbz", "ss", null, null, null, "fz" };
            for (int k = 0; k < z.length; k++) if (z[k] != null) l.pic(MN + "Intro.png", "zp-" + z[k], (k % 3) * 320, (k / 3) * 240, 320, 240);
            String[][] acts = { { "ghz1", "ghz2", "ghz3", "mz1", "mz2", "mz3" }, { "syz1", "syz2", "syz3", "lz1", "lz2", "lz3" }, { "slz1", "slz2", "slz3", "sbz1", "sbz2", "sbz3" }, { "ss1", "ss2", "ss3", "ss4", "ss5", "ss6" } };
            for (int s = 0; s < acts.length; s++)
                for (int k = 0; k < 6; k++) l.pic(MN + "TimeAttack" + (s + 1) + ".png", "act-" + acts[s][k], (k % 3) * 320, (k / 3) * 240, 320, 240);
        });
        step(pr, "help graphics", () -> {
            String HG = MN + "HelpGraphics.png";
            for (int k = 0; k < 6; k++) l.scaled(HG, "emerald-" + k, 16 + 72 * k, 448, 48, 48, 24);
            String[] mon = { "eggman", "ring", "shield", "shoes", "stars", "life" };
            for (int k = 0; k < mon.length; k++) {
                if (k == 0) l.scaled(HG, "mon-eggman", 4, 4, 144, 100, 60);
                else l.scaled(HG, "mon-" + mon[k], 155 + 104 * (k - 1), 10, 90, 90, 40);
            }
            String[] ss = { "goal", "r", "up", "down" };
            for (int k = 0; k < ss.length; k++) l.scaled(HG, "ss-" + ss[k], 4 + 76 * k, 360, 72, 72, 28);
            l.scaled(HG, "sign-sonic", 312, 300, 144, 144, 64);
        });
        step(pr, "hud", () -> {
            String[] who = { "sonic", "tails", "knuckles" };
            for (int k = 0; k < 3; k++) l.crop(G, "life-" + who[k], 42 + 16 * k, 106, 18, 18, false, true, false);
            l.crop(G, "tc-zone", 98, 24, 62, 16);
            l.crop(G, "tc-oval", 40, 0, 56, 56);
            int[][] a = { { 98, 138 }, { 138, 182 }, { 182, 227 } };
            for (int k = 0; k < 3; k++) l.crop(G, "tc-act" + (k + 1), a[k][0], 0, a[k][1] - a[k][0], 25);
            l.crop(G, "hud-score", 0, 0, 40, 14);
            l.crop(G, "hud-time", 0, 16, 40, 14);
            l.crop(G, "hud-rings", 0, 32, 40, 14);
        });
        step(pr, "level select", () -> {
            String LI = SP + "LevelSelect/Icons.gif";
            l.crop(LI, "ls-emblem", 0, 0, 64, 48);
            l.crop0(LI, "ls-raw", 0, 0, 256, 256);
        });
        step(pr, "green hill chunks", () -> {
            Stage s = l.stage("Data/Stages/Zone01");
            Img band = new Img(512, 128), deco = new Img(512, 128);
            int[] bc = { 6, 7, 6, 7 }, dc = { 4, 8, 9, 5 };
            for (int k = 0; k < 4; k++) {
                band.over(s.chunk(bc[k]), k * 128, 0);
                deco.over(s.chunk(dc[k]), k * 128, 0);
            }
            l.save(band, "ghz-band", false);
            l.save(s.chunk(25), "ghz-check", true);
            l.save(deco, "ghz-deco", false);
        });
        step(pr, "player animations", () -> {
            Object[][] a = { { "sonic-wait", "Sonic", "Waiting", null }, { "sonic-run", "Sonic", "Running", new int[] { 0, 1, 2, 3 } }, { "sonic-walk", "Sonic", "Walking", null },
                { "sonic-spindash", "Sonic", "Spin Dash", null }, { "sonic-ball", "Sonic", "Jumping", null }, { "sonic-look", "Sonic", "Looking Down", null },
                { "tails-run", "Tails", "Running", new int[] { 0, 1, 2, 3 } }, { "tails-fly", "Tails", "Flying", null },
                { "knuckles-run", "Knuckles", "Running", new int[] { 0, 1, 2, 3 } }, { "knuckles-glide", "Knuckles", "Gliding", null } };
            for (Object[] e : a) l.anim((String) e[0], l.strip((String) e[1], (String) e[2], (String) e[0], (int[]) e[3]));
        });
        step(pr, "fonts", () -> {
            List<Img> r1 = Lib.segment(l.cut(G, 40, 72, 216, 17, false, false), 2), r2 = Lib.segment(l.cut(G, 36, 90, 220, 17, false, false), 2);
            List<Img> all = new ArrayList<>();
            String c1 = "ABCDEFGHIJKLMN", c2 = "OPQRSTUVWXYZ";
            for (int i = 0; i < c1.length() && i < r1.size(); i++) all.add(r1.get(i));
            StringBuilder chars = new StringBuilder(c1.substring(0, Math.min(c1.length(), r1.size())));
            for (int i = 0; i < c2.length() && i < r2.size(); i++) all.add(r2.get(i));
            chars.append(c2, 0, Math.min(c2.length(), r2.size()));
            l.build("card", chars.toString(), all, 17, 1, 8, null);
            String TX = SP + "LevelSelect/Text.gif";
            l.grid8(TX, "w8", 0);
            l.grid8(TX, "y8", 128);
            l.bmfont(MN + "Label_EN.fnt", MN + "Label_EN.png", "label", 0.25);
        });
        step(pr, "level map", () -> {
            Stage s = l.stage("Data/Stages/Zone01");
            Maps.levelMap(l, s, 1, bg[0] != null ? bg[0] : l.stage("Data/Stages/Title").layer(0), 384, false, "map-ghz1");
        });
    }
}

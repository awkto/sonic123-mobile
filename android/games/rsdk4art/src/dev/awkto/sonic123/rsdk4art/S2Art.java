// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.rsdk4art;

import java.util.ArrayList;
import java.util.List;

import static dev.awkto.sonic123.rsdk4art.Rsdk4Art.step;

/**
 * The Sonic 2 (2013) picture set. Crop rectangles come from the title scripts' SpriteFrame lines (Title/STLogo.txt, Start.txt,
 * TinkleStars.txt), the decomp's native menu objects and the .ani files; LevelSelect/Icons.gif is the 2P / level select sheet.
 */
final class S2Art {
    private S2Art() {}

    static final String SP = "Data/Sprites/", MN = "Data/Game/Menu/";

    static void run(Lib l, List<String> pr) {
        String T = SP + "Title/Title.gif", G = SP + "Global/Display.gif", LI = SP + "LevelSelect/Icons.gif";
        step(pr, "title", () -> {
            l.crop0(T, "t-top", 255, 67, 256, 82);
            l.crop0(T, "t-bottom", 255, 150, 256, 87);
            l.crop0(T, "t-tails", 328, 1, 87, 65);
            l.crop0(T, "t-thand", 417, 1, 16, 19);
            l.crop0(T, "t-sonic", 74, 151, 71, 74);
            l.crop0(T, "t-shand", 149, 138, 30, 43);
            int[][] st = { { 417, 59, 7, 7 }, { 425, 51, 15, 15 }, { 441, 43, 23, 23 } };
            for (int k = 0; k < 3; k++) l.crop0(T, "t-star" + k, st[k][0], st[k][1], st[k][2], st[k][3]);
            l.crop(T, "t-press", 1, 369, 90, 9);
            l.crop(T, "t-touch", 1, 389, 114, 9);
            l.crop(T, "t-copy", 1, 420, 88, 17);
            l.save(l.stage("Data/Stages/Title").layer(1), "t-bg", true);
        });
        step(pr, "menu textures", () -> {
            String PS = MN + "PlayerSelect.png", AR = MN + "ArrowButtons.png", IN = MN + "Intro.png";
            l.scaled(PS, "art-sonic", 0, 0, 256, 256, 160);
            l.scaled(PS, "art-tails", 256, 0, 256, 256, 160);
            l.scaled(PS, "art-knuckles", 0, 256, 256, 256, 160);
            l.scaled(AR, "chev", 0, 0, 128, 128, 40);
            l.scaled(AR, "chev-y", 0, 128, 128, 128, 40);
            l.scaled(AR, "back", 128, 0, 128, 128, 44);
            l.scaled(AR, "back-r", 128, 128, 128, 128, 44);
            l.scaled(MN + "VirtualDPad.png", "pause-bars", 158, 256, 68, 68, 40);
            l.scaled(IN, "ff", 704, 544, 64, 64, 32);
            l.pic(IN, "zp-title", 0, 0, 320, 240);
            l.pic(IN, "zp-locked", 640, 720, 320, 240);
        });
        step(pr, "box art", () -> {
            l.scaled("Data/Game/Models/Package_US.png", "box-us", 600, 8, 384, 636, 96, false);
            l.scaled("Data/Game/Models/Package_JP.png", "box-jp", 512, 0, 512, 680, 96, false);
            l.scaled("Data/Game/Models/Package_EU.png", "box-eu", 512, 0, 512, 680, 96, false);
        });
        step(pr, "act pictures", () -> {
            String[][] acts = { { "ehz1", "ehz2", "cpz1", "cpz2", "arz1", "arz2" }, { "cnz1", "cnz2", "htz1", "htz2", "mcz1", "mcz2" }, { "ooz1", "ooz2", "mpz1", "mpz2", "mpz3", "scz1" }, { "wfz1", "dez1" } };
            for (int s = 0; s < acts.length; s++)
                for (int k = 0; k < acts[s].length; k++) l.pic(MN + "TimeAttack" + (s + 1) + ".png", "act-" + acts[s][k], (k % 3) * 320, (k / 3) * 240, 320, 240);
        });
        step(pr, "help graphics", () -> {
            String HG = MN + "HelpGraphics.png";
            String[] mon = { "eggman", "ring", "shield", "shoes", "stars", "life" };
            for (int k = 0; k < mon.length; k++) {
                if (k == 0) l.scaled(HG, "mon-eggman", 4, 4, 144, 100, 60);
                else l.scaled(HG, "mon-" + mon[k], 155 + 104 * (k - 1), 10, 90, 90, 40);
            }
            l.scaled(HG, "sign-sonic", 312, 300, 144, 144, 64);
            l.pic(HG, "ss-pic", 316, 104, 160, 192);
        });
        step(pr, "emeralds", () -> {
            for (int k = 0; k < 7; k++) l.crop(SP + "Special/Objects.gif", "emerald-" + k, 1 + 21 * k, 240, 20, 20);
        });
        step(pr, "hud and title card", () -> {
            List<Img> lr = Lib.segment(l.cut(G, 82, 17, 58, 18, false, false), 2);
            String[] who = { "sonic", "tails", "knuckles" };
            for (int i = 0; i < who.length && i < lr.size(); i++) l.save(lr.get(i), "life-" + who[i], false);
            l.crop(G, "tc-zone", 82, 0, 64, 17);
            l.crop0(G, "tc-stripe", 248, 0, 8, 256);
            List<Img> r = Lib.segment(l.cut(G, 40, 0, 42, 31, false, false), 2);
            for (int k = 0; k < 2 && k < r.size(); k++) {
                int[] b = r.get(k).bbox();
                l.save(b == null ? r.get(k) : r.get(k).crop(b[0], b[1], b[2], b[3]), "tc-" + (k + 1), false);
            }
            l.crop(G, "tc-3", 40, 31, 26, 33);
        });
        step(pr, "level select sheet", () -> {
            Object[][] ic = { { "ehz", 1, 84 }, { "cpz", 34, 84 }, { "arz", 67, 84 }, { "cnz", 100, 84 }, { "htz", 133, 84 }, { "mcz", 166, 84 }, { "hpz", 199, 84 },
                { "ooz", 180, 1 }, { "mpz", 213, 1 }, { "scz", 180, 26 }, { "wfz", 213, 26 }, { "dez", 180, 51 }, { "ss", 213, 51 } };
            for (Object[] e : ic) l.pic(LI, "ic-" + e[0], (Integer) e[1], (Integer) e[2], 32, 24);
            l.crop(LI, "ls-emblem", 0, 0, 64, 48);
            l.crop0(LI, "box-y", 0, 150, 226, 50);
            l.crop0(LI, "box-r", 0, 199, 226, 50);
            Object[][] bt = { { "ok", 1, 320 }, { "ok-r", 42, 320 }, { "ret", 1, 341 }, { "ret-r", 42, 341 }, { "on", 1, 411 }, { "on-r", 42, 411 }, { "off", 1, 432 }, { "off-r", 42, 432 } };
            for (Object[] e : bt) l.crop(LI, "b-" + e[0], (Integer) e[1], (Integer) e[2], 41, 21);
            l.crop(LI, "h-playersel", 0, 248, 97, 30);
            l.crop(LI, "h-match", 82, 318, 82, 32);
            l.crop0(LI, "raw-icons", 0, 0, 256, 512);
        });
        step(pr, "menu backdrop", () -> {
            String t = "Data/Stages/LSelect/16x16Tiles.gif";
            Img unit = new Img(96, 32);
            int[] tiles = { 1, 2, 3, 4, 5, 6, 13, 14, 15, 16, 17, 18 };
            for (int j = 0; j < tiles.length; j++) unit.paste(l.cut(t, 0, tiles[j] * 16, 16, 16, false, true), (j % 6) * 16, (j / 6) * 16);
            l.save(unit, "sm-tile", true);
        });
        step(pr, "player animations", () -> {
            int[] four = { 0, 1, 2, 3 };
            Object[][] a = { { "sonic-wait", "Sonic", "Waiting", null }, { "sonic-run", "Sonic", "Running", four }, { "sonic-spindash", "Sonic", "Spin Dash", null },
                { "sonic-ball", "Sonic", "Jumping", null }, { "tails-run", "Tails", "Running", four }, { "tails-fly", "Tails", "Flying", null },
                { "tails-lift", "Tails", "Fly Lift Up", null }, { "knuckles-run", "Knuckles", "Running", four }, { "tails-walk", "Tails", "Walking", null },
                { "sonic-walk", "Sonic", "Walking", null }, { "knuckles-glide", "Knuckles", "Gliding", null } };
            for (Object[] e : a) l.anim((String) e[0], l.strip((String) e[1], (String) e[2], (String) e[0], (int[]) e[3]));
        });
        step(pr, "fonts", () -> {
            String[] chars = { "ABCDEFGHIJKL", "MNOPQRSTUVW", "XYZ" };
            int[][] box = { { 36, 79, 200, 16 }, { 42, 95, 204, 17 }, { 42, 112, 50, 16 } };
            List<Img> g = new ArrayList<>();
            StringBuilder cs = new StringBuilder();
            int h = 0;
            for (int i = 0; i < 3; i++) {
                List<Img> rr = Lib.segment(l.cut(G, box[i][0], box[i][1], box[i][2], box[i][3], false, false), 2);
                for (int k = 0; k < chars[i].length() && k < rr.size(); k++) {
                    g.add(rr.get(k));
                    cs.append(chars[i].charAt(k));
                    h = Math.max(h, rr.get(k).h);
                }
            }
            l.build("card", cs.toString(), g, h, 0, 8, null);
            String TX = SP + "LevelSelect/Text.gif";
            l.grid8(TX, "w8", 0);
            l.grid8(TX, "y8", 128);
            l.bmfont(MN + "Label_EN.fnt", MN + "Label_EN.png", "label", 0.25);
        });
        step(pr, "level map", () -> Maps.levelMap(l, l.stage("Data/Stages/Zone01"), 1, l.stage("Data/Stages/Zone01").layer(0), 0, true, "map-ehz1"));
    }
}

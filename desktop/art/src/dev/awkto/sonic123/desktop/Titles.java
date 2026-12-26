// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.desktop;

import dev.awkto.sonic123.menu.ManiaMenuArt;

import java.io.File;
import java.io.IOException;

/** The full-window title pictures (title.png, 860 x 240), put together from the parts the extractors cut, where the games draw them. */
final class Titles {
    private static final int W = 860, H = 240;

    private Titles() {}

    static void s1(File d) throws IOException {
        Pics p = new Pics(d, W, H, 0);
        p.row("t-bg", 73, 0);
        p.put("t-top", 302, 42);
        p.put("t-sonic7", 394, 36);
        p.put("t-bottom", 302, 112);
        p.save("title");
    }

    static void s2(File d) throws IOException {
        Pics p = new Pics(d, W, H, 0);
        p.row("t-bg", 268, 0);
        p.put("t-top", 302, 42);
        p.put("t-tails", 347, 52);
        p.put("t-sonic", 430, 41);
        p.put("t-bottom", 302, 112);
        p.save("title");
    }

    static void cd(File d) throws IOException {
        Pics p = new Pics(d, W, H, 0x000060);
        p.row("t-clouds", 14, -106);
        for (int x : new int[] { 20, 270, 640 }) p.put("t-mtn-l", x, 101);
        for (int x : new int[] { 160, 496, 790 }) p.put("t-mtn-r", x, 100);
        p.row("t-water", 270, 175);
        p.row("t-water", 270, 168);
        p.put("t-wing", 300, 40);
        p.put(p.load("t-wing"), 430, 40, true);
        p.put("t-sonic", 381, 22);
        p.put("t-logo", 320, 135);
        p.save("title");
    }

    static void s3k(File d) throws IOException {
        Pics p = new Pics(d, W, H, 0x2424FC);
        p.row("air-title-bg", 190, 16);
        p.put("t-emblem", 270, -4);
        p.put("t-hand0", 447, 59);
        p.put("logo-s3k", 302, 106);
        p.save("title");
    }

    /** the title screen's logo and Sonic over a plain sky and sea: the game draws its clouds and the turning island in perspective */
    static void mania(File data, File d) throws IOException {
        Pics p = new Pics(d, W, H, 0);
        for (int y = 0; y < H; y++) {
            int sea = 148, c = y < sea ? mix(0x0070F0, 0x60D0F8, y * y / (double) (sea * sea)) : mix(0x0058E0, 0x0030B0, (y - sea) / (double) (H - sea));
            for (int x = 0; x < W; x++) p.im.setRGB(x, y, c);
        }
        int cx = W / 2, y = 97;
        try (ManiaMenuArt m = new ManiaMenuArt(data)) {
            both(p, m.frame("Logo", "Logo Wings", 0), cx, y);
            ManiaMenuArt.Frame sonic = m.frame("Sonic", "Sonic", 48), ribbon = m.frame("Logo", "Ribbon Wave", 0);
            one(p, m.frame("Logo", "Ring Bottom", 0), cx, y + 58);
            one(p, sonic, cx, y);
            one(p, m.frame("Sonic", "Finger Wave", 0), cx, y);
            both(p, ribbon, cx, y + 46);
            one(p, m.frame("Logo", "Ribbon Center", 0), cx, y + 46);
            one(p, m.frame("Logo", "Game Title", 0), cx, y + 84);
        }
        p.save("title");
    }

    private static void one(Pics p, ManiaMenuArt.Frame f, int x, int y) { p.put(f.im, x + f.x, y + f.y, false); }

    /** the frame and its mirror image, as the title draws the halves of its emblem and ribbon */
    private static void both(Pics p, ManiaMenuArt.Frame f, int x, int y) {
        p.put(f.im, x - f.x - f.im.getWidth(), y + f.y, true);
        one(p, f, x, y);
    }

    private static int mix(int a, int b, double t) {
        int c = 0xFF;
        for (int s = 16; s >= 0; s -= 8) c = c << 8 | (int) Math.round((a >> s & 0xFF) * (1 - t) + (b >> s & 0xFF) * t);
        return c;
    }
}

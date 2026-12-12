// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.rsdk4art;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import javax.imageio.ImageIO;

/**
 * Host test of the S1 / S2 menu art extractor. Always runs the codec checks (PNG round trip, resize). With game data it also
 * extracts and, when a reference folder is given, compares every picture with the file of the same name there:
 *   RSDK4ART_S1_DATA, RSDK4ART_S2_DATA  path of the game's Data.rsdk (a game is skipped when its variable is unset)
 *   RSDK4ART_S1_REF,  RSDK4ART_S2_REF   folder of reference PNGs (optional)
 *   RSDK4ART_MAX_DIFF                    allowed share of differing pixels per picture (default 0.02)
 * The data and the pictures never leave the machine and nothing here is committed.
 */
public final class Rsdk4ArtHostTest {
    static int failed;

    static void check(boolean ok, String what) {
        if (!ok) {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] a) throws Exception {
        codecs();
        for (Rsdk4Art.Game g : Rsdk4Art.Game.values()) game(g);
        System.out.println(failed == 0 ? "rsdk4art: 0 failed" : "rsdk4art: " + failed + " failed");
        System.exit(failed == 0 ? 0 : 1);
    }

    static void codecs() throws Exception {
        Random r = new Random(7);
        Img im = new Img(37, 23);
        for (int i = 0; i < im.px.length; i++) im.px[i] = r.nextInt(4) == 0 ? 0 : 0xFF000000 | r.nextInt(0x1000000);
        for (boolean rgb : new boolean[] { false, true }) {
            Img back = Png.decode(Png.encode(im, rgb));
            boolean same = back.w == im.w && back.h == im.h;
            for (int i = 0; same && i < im.px.length; i++) same = rgb ? (back.px[i] & 0xFFFFFF) == (im.px[i] & 0xFFFFFF) : back.px[i] == im.px[i] || ((back.px[i] >>> 24) == 0 && (im.px[i] >>> 24) == 0);
            check(same, "png round trip rgb=" + rgb);
            BufferedImage b = ImageIO.read(new java.io.ByteArrayInputStream(Png.encode(im, rgb)));
            check(b != null && b.getWidth() == 37 && b.getHeight() == 23, "png readable by ImageIO rgb=" + rgb);
        }
        Img flat = new Img(40, 40);
        java.util.Arrays.fill(flat.px, 0xFF336699);
        Img small = Resample.lanczos(flat, 10, 10, true);
        boolean ok = small.w == 10 && small.h == 10;
        for (int p : small.px) ok &= p == 0xFF336699;
        check(ok, "resize keeps a flat colour");
        check(Resample.lanczos(im, 37, 23, false).px.length == im.px.length, "resize to the same size");
    }

    static void game(Rsdk4Art.Game g) throws Exception {
        String tag = g.name(), data = System.getenv("RSDK4ART_" + tag + "_DATA"), ref = System.getenv("RSDK4ART_" + tag + "_REF");
        if (data == null || !new File(data).isFile()) {
            System.out.println(tag + ": no game data (set RSDK4ART_" + tag + "_DATA), skipped");
            return;
        }
        double allowed = System.getenv("RSDK4ART_MAX_DIFF") != null ? Double.parseDouble(System.getenv("RSDK4ART_MAX_DIFF")) : 0.02;
        File out = Files.createTempDirectory("rsdk4art-" + tag).toFile();
        try {
            long t0 = System.currentTimeMillis();
            List<String> problems = Rsdk4Art.extract(new File(data), out, g, null);
            System.out.println(tag + ": extracted in " + (System.currentTimeMillis() - t0) + " ms");
            for (String p : problems) System.out.println(tag + " problem: " + p);
            check(problems.isEmpty(), tag + " extracts without problems");
            File[] pics = out.listFiles((d, n) -> n.endsWith(".png"));
            check(pics != null && pics.length > 50, tag + " writes pictures");
            check(new File(out, "sizes.js").isFile() && new File(out, "fonts.js").isFile(), tag + " writes sizes.js and fonts.js");
            if (ref == null || !new File(ref).isDirectory()) return;
            int exact = 0, approx = 0, bad = 0, none = 0;
            List<String> missing = new ArrayList<>();
            File[] refs = new File(ref).listFiles((d, n) -> n.endsWith(".png") || n.endsWith(".jpg"));
            java.util.Arrays.sort(refs);
            for (File rf : refs) {
                String name = rf.getName().substring(0, rf.getName().length() - 4);
                File mine = new File(out, name + ".png");
                if (!mine.isFile()) { none++; missing.add(name); continue; }
                BufferedImage x = ImageIO.read(mine), y = ImageIO.read(rf);
                if (x.getWidth() != y.getWidth() || x.getHeight() != y.getHeight()) {
                    bad++;
                    System.out.println(tag + " SIZE " + name + " " + x.getWidth() + "x" + x.getHeight() + " vs " + y.getWidth() + "x" + y.getHeight());
                    continue;
                }
                long diff = 0, sum = 0;
                int maxd = 0;
                for (int j = 0; j < x.getHeight(); j++)
                    for (int i = 0; i < x.getWidth(); i++) {
                        int p = x.getRGB(i, j), q = y.getRGB(i, j);
                        if (p == q || ((p >>> 24) == 0 && (q >>> 24) == 0)) continue;
                        diff++;
                        for (int s = 0; s < 24; s += 8) {
                            int d = Math.abs(((p >>> s) & 255) - ((q >>> s) & 255));
                            maxd = Math.max(maxd, d);
                            sum += d;
                        }
                    }
                double ratio = (double) diff / (x.getWidth() * x.getHeight());
                boolean jpg = rf.getName().endsWith(".jpg");
                if (diff == 0) exact++;
                else if (jpg ? sum / (3.0 * x.getWidth() * x.getHeight()) <= 10 : ratio <= allowed) {
                    approx++; // a JPEG reference differs by its compression noise: judged by the mean channel difference
                    System.out.printf("%s approx %s: %.3f%% pixels differ (max channel diff %d, mean %.2f)%s%n", tag, name, ratio * 100, maxd, sum / (3.0 * x.getWidth() * x.getHeight()), jpg ? " [reference is JPEG]" : "");
                } else {
                    bad++;
                    System.out.printf("%s DIFF %s: %.3f%% pixels differ (max channel diff %d, mean %.2f)%n", tag, name, ratio * 100, maxd, sum / (3.0 * x.getWidth() * x.getHeight()));
                }
            }
            for (String m : missing) System.out.println(tag + " missing: " + m);
            for (String k : new String[] { "anims.js", "fonts.js", "sizes.js" }) {
                File rf = new File(ref, k), mine = new File(out, k);
                if (!rf.isFile()) continue;
                if (!mine.isFile()) { System.out.println(tag + " missing: " + k); none++; continue; }
                String p = norm(mine), q = norm(rf);
                if (p.equals(q)) System.out.println(tag + " " + k + " equal");
                else { System.out.println(tag + " " + k + " differs"); bad++; }
            }
            System.out.println(tag + ": " + exact + " exact, " + approx + " approximate, " + bad + " different, " + none + " missing of " + refs.length + " references");
            check(bad == 0 && none == 0, tag + " matches the reference");
        } finally {
            File[] fs = out.listFiles();
            if (fs != null) for (File f : fs) f.delete();
            out.delete();
        }
    }

    /** a generated js file without its comment line and whitespace */
    static String norm(File f) throws Exception {
        String s = new String(Files.readAllBytes(f.toPath()), "UTF-8");
        return s.replaceAll("(?m)^//.*$", "").replaceAll("\\s+", "");
    }
}

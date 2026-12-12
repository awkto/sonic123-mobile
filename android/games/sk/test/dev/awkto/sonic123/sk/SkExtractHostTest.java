// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.sk;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

import dev.awkto.sonic123.sk.Md.Img;

/**
 * Host test of the art extractor: java ... SkExtractHostTest ROM AIR_DIR OUT_DIR [REFERENCE_DIR]. AIR_DIR holds A.I.R.'s data
 * (font/, images/, sprites/ as in its gamedata package). Writes every picture as a PNG into OUT_DIR; with a reference folder it
 * compares each against the file of the same name there (same size, same pixels where not transparent). The ROM never leaves the
 * machine and nothing here is committed.
 */
public final class SkExtractHostTest {
    public static void main(String[] a) throws Exception {
        byte[] rom = Files.readAllBytes(new File(a[0]).toPath());
        File air = new File(a[1]), out = new File(a[2]), ref = a.length > 3 ? new File(a[3]) : null;
        out.mkdirs();
        if (!SkExtract.isRom(rom)) throw new IllegalStateException("not the ROM");
        final List<String> diffs = new ArrayList<>();
        SkExtract.Air src = new SkExtract.Air() {
            public byte[] file(String p) {
                try { return Files.readAllBytes(new File(air, p).toPath()); } catch (Exception e) { return null; }
            }
            public Img image(String p) {
                try {
                    BufferedImage b = ImageIO.read(new File(air, p));
                    Img i = new Img(b.getWidth(), b.getHeight());
                    for (int y = 0; y < i.h; y++) for (int x = 0; x < i.w; x++) i.px[y * i.w + x] = b.getRGB(x, y);
                    if (!b.getColorModel().hasAlpha()) for (int k = 0; k < i.px.length; k++) i.px[k] |= 0xFF000000;
                    return i;
                } catch (Exception e) { return null; }
            }
        };
        long t0 = System.currentTimeMillis();
        int[] count = { 0 };
        SkExtract ex = new SkExtract(rom, src, new SkExtract.Sink() {
            public void put(String name, Img im) throws java.io.IOException {
                BufferedImage b = new BufferedImage(im.w, im.h, BufferedImage.TYPE_INT_ARGB);
                b.setRGB(0, 0, im.w, im.h, im.px, 0, im.w);
                ImageIO.write(b, "png", new File(out, name + ".png"));
                count[0]++;
                if (ref != null) {
                    File rf = new File(ref, name + ".png");
                    if (!rf.isFile()) { diffs.add(name + ": no reference"); return; }
                    BufferedImage r = ImageIO.read(rf);
                    if (r.getWidth() != im.w || r.getHeight() != im.h) { diffs.add(name + ": size " + im.w + "x" + im.h + " vs " + r.getWidth() + "x" + r.getHeight()); return; }
                    int bad = 0;
                    for (int y = 0; y < im.h; y++) for (int x = 0; x < im.w; x++) {
                        int p = im.px[y * im.w + x], q = r.getRGB(x, y);
                        boolean pt = (p >>> 24) == 0, qt = (q >>> 24) == 0;
                        if (pt != qt || (!pt && (p & 0xFFFFFF) != (q & 0xFFFFFF))) bad++;
                    }
                    if (bad > 0) diffs.add(name + ": " + bad + " pixels differ of " + im.w * im.h);
                }
            }
            public void text(String name, String text) throws java.io.IOException {
                Files.write(new File(out, name).toPath(), text.getBytes("UTF-8"));
            }
        });
        int n = ex.run();
        File tn = new File(out, "tv-new.png");
        if (!tn.isFile()) diffs.add("tv-new (empty slot screen) missing");
        else {
            BufferedImage tb = ImageIO.read(tn);
            int dark = 0, lit = 0;
            for (int y = 0; y < tb.getHeight(); y++) for (int x = 0; x < tb.getWidth(); x++) {
                int p = tb.getRGB(x, y); if ((p >>> 24) == 0) continue;
                if ((p & 0xFF) < 100) dark++; else lit++;
            }
            if (tb.getWidth() != 80 || tb.getHeight() != 56 || dark < 50 || lit < 50) diffs.add("tv-new is blank: " + dark + "/" + lit);
        }
        System.out.println(n + " pictures in " + (System.currentTimeMillis() - t0) + " ms");
        for (String d : diffs) System.out.println("DIFF " + d);
        System.out.println(diffs.isEmpty() ? "OK" : diffs.size() + " differences");
    }
}

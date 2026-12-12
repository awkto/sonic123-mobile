// SPDX-License-Identifier: MIT
import dev.awkto.sonic123.games.s3.art.*;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.*;

/** host test: extract the menu art from a ROM with the A.I.R. data dumped in a folder; optionally compare with reference PNGs.
 *  java ExtractTest <rom> <air-data dir> <out dir> [reference dir] */
public class ExtractTest {
    static Img read(File f) throws Exception {
        BufferedImage b = ImageIO.read(f);
        if (b == null) throw new Exception("cannot read " + f);
        Img im = new Img(b.getWidth(), b.getHeight());
        for (int y = 0; y < b.getHeight(); y++) for (int x = 0; x < b.getWidth(); x++) im.px[y * im.w + x] = b.getRGB(x, y);
        return im;
    }

    public static void main(String[] a) throws Exception {
        byte[] rom = Files.readAllBytes(new File(a[0]).toPath());
        if (!S3Art.isRom(rom)) throw new Exception("not the ROM");
        File airDir = new File(a[1]), out = new File(a[2]);
        out.mkdirs();
        S3Art.AirData air = new S3Art.AirData() {
            public Img image(String p) {
                try { return read(new File(airDir, p)); } catch (Exception e) { throw new RuntimeException(e); }
            }
            public String text(String p) {
                try { return new String(Files.readAllBytes(new File(airDir, p).toPath()), "UTF-8"); } catch (Exception e) { throw new RuntimeException(e); }
            }
        };
        Set<String> names = new TreeSet<>();
        long t0 = System.currentTimeMillis();
        String js = S3Art.extract(rom, air, (name, im) -> {
            names.add(name);
            BufferedImage b = new BufferedImage(Math.max(1, im.w), Math.max(1, im.h), BufferedImage.TYPE_INT_ARGB);
            b.setRGB(0, 0, im.w, im.h, im.px, 0, im.w);
            try { ImageIO.write(b, "png", new File(out, name + ".png")); } catch (Exception e) { throw new RuntimeException(e); }
        });
        if (!names.contains("tv-new")) throw new Exception("tv-new (empty slot screen) missing");
        Img tvn = read(new File(out, "tv-new.png"));
        int dark = 0, lit = 0;
        for (int p : tvn.px) { if ((p >>> 24) == 0) continue; if ((p & 0xFF) < 100) dark++; else lit++; }
        if (tvn.w != 80 || tvn.h != 56 || dark < 50 || lit < 50) throw new Exception("tv-new is blank: " + dark + "/" + lit);
        Files.write(new File(out, "sizes.js").toPath(), js.getBytes("UTF-8"));
        System.out.println(names.size() + " pictures in " + (System.currentTimeMillis() - t0) + " ms");
        if (a.length > 3) {
            int bad = 0, same = 0;
            for (String n : names) {
                File r = new File(a[3], n + ".png");
                if (!r.isFile()) { System.out.println("no reference: " + n); continue; }
                Img x = read(new File(out, n + ".png")), y = read(r);
                if (x.w != y.w || x.h != y.h) { System.out.println("SIZE " + n + " " + x.w + "x" + x.h + " vs " + y.w + "x" + y.h); bad++; continue; }
                int diff = 0;
                for (int i = 0; i < x.px.length; i++) {
                    int p = x.px[i], q = y.px[i];
                    boolean tp = (p >>> 24) == 0, tq = (q >>> 24) == 0;
                    if (tp && tq) continue;
                    if (p != q) diff++;
                }
                if (diff > 0) { System.out.println("DIFF " + n + " " + diff + " px"); bad++; } else same++;
            }
            System.out.println("identical " + same + ", different " + bad);
        }
    }
}

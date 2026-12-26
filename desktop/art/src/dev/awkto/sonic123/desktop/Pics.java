// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.desktop;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;

import javax.imageio.ImageIO;

/** A picture under construction plus the pictures already in the output folder it is put together from. */
final class Pics {
    final BufferedImage im;
    final File dir;

    Pics(File dir, int w, int h, int background) {
        this.dir = dir;
        im = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) im.setRGB(x, y, 0xFF000000 | background);
    }

    BufferedImage load(String name) throws IOException { return ImageIO.read(new File(dir, name + ".png")); }

    /** draws b with its corner at x, y; mirror = left and right swapped */
    void put(BufferedImage b, int x, int y, boolean mirror) {
        int w = b.getWidth();
        for (int j = Math.max(0, -y); j < b.getHeight() && y + j < im.getHeight(); j++)
            for (int i = Math.max(0, -x); i < w && x + i < im.getWidth(); i++) {
                int c = b.getRGB(mirror ? w - 1 - i : i, j);
                if (c >>> 24 != 0) im.setRGB(x + i, y + j, c | 0xFF000000);
            }
    }

    void put(String name, int x, int y) throws IOException { put(load(name), x, y, false); }

    /** repeated to the left and right */
    void row(String name, int x, int y) throws IOException {
        BufferedImage b = load(name);
        for (int k = Math.floorMod(x, b.getWidth()) - b.getWidth(); k < im.getWidth(); k += b.getWidth()) put(b, k, y, false);
    }

    void save(String name) throws IOException { ImageIO.write(im, "png", new File(dir, name + ".png")); }
}

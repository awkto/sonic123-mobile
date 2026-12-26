// SPDX-License-Identifier: MIT
package android.graphics;

import java.awt.image.BufferedImage;
import java.io.OutputStream;

/** Stand-in for Android's Bitmap over a BufferedImage: what the menu art extractors (CdArt, ManiaArt) use of it. */
public final class Bitmap {
    public enum Config { ARGB_8888 }

    public enum CompressFormat { PNG }

    public final BufferedImage im;

    public Bitmap(BufferedImage im) { this.im = im; }

    public static Bitmap createBitmap(int[] px, int offset, int stride, int w, int h, Config c) {
        BufferedImage i = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        i.setRGB(0, 0, w, h, px, offset, stride);
        return new Bitmap(i);
    }

    public static Bitmap createBitmap(int[] px, int w, int h, Config c) { return createBitmap(px, 0, w, w, h, c); }

    public static Bitmap createBitmap(Bitmap b, int x, int y, int w, int h) {
        return createBitmap(b.im.getRGB(x, y, w, h, null, 0, w), w, h, Config.ARGB_8888);
    }

    /** scale factors of 1 and -1 only */
    public static Bitmap createBitmap(Bitmap b, int x, int y, int w, int h, Matrix m, boolean filter) {
        int[] s = b.im.getRGB(x, y, w, h, null, 0, w), d = new int[w * h];
        for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) d[j * w + i] = s[(m.sy < 0 ? h - 1 - j : j) * w + (m.sx < 0 ? w - 1 - i : i)];
        return createBitmap(d, w, h, Config.ARGB_8888);
    }

    public int getWidth() { return im.getWidth(); }
    public int getHeight() { return im.getHeight(); }
    public void getPixels(int[] px, int offset, int stride, int x, int y, int w, int h) { im.getRGB(x, y, w, h, px, offset, stride); }

    public boolean compress(CompressFormat f, int quality, OutputStream o) throws java.io.IOException {
        return javax.imageio.ImageIO.write(im, "png", o);
    }
}

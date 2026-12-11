// SPDX-License-Identifier: MIT
// Build-time launcher icon of the personal build (PERSONAL_DATA=1, package dev.awkto.sonic123.cd): the Sonic the Hedgehog logo cut
// from the player's own Sonic 1 Data.rsdk (Data/Game/Menu/SonicLogo.png) with "CLASSICS" under it in title-card yellow, on the sky and
// hill of the public icon. Writes adaptive layers (background, foreground, monochrome) for every density into <out>/mipmap-*/.
// Never run for the public build and never committed: the logo is game art. usage: MakeIcon <Sonic 1 Data.rsdk> <res dir>
import dev.awkto.sonic123.menu.RsdkPack;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import javax.imageio.ImageIO;

public class MakeIcon {
    static final int S = 432;
    static final float U = S / 108f;

    public static void main(String[] a) throws Exception {
        System.setProperty("java.awt.headless", "true");
        BufferedImage logo;
        try (RsdkPack p = new RsdkPack(new File(a[0]))) {
            byte[] b = p.read("Data/Game/Menu/SonicLogo.png");
            if (b == null) throw new IllegalStateException("no SonicLogo.png in " + a[0]);
            logo = trim(ImageIO.read(new ByteArrayInputStream(b)));
        }
        BufferedImage bg = canvas(), fg = canvas(), mono = canvas();
        drawBackground(bg);
        drawLogo(fg, logo, false);
        drawLogo(mono, logo, true);
        int[][] dens = { { 108 }, { 162 }, { 216 }, { 324 }, { 432 } };
        String[] names = { "mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi" };
        for (int i = 0; i < 5; i++) {
            File d = new File(a[1], "mipmap-" + names[i]);
            d.mkdirs();
            int n = dens[i][0];
            ImageIO.write(scale(bg, n), "png", new File(d, "ic_launcher_cd_background.png"));
            ImageIO.write(scale(fg, n), "png", new File(d, "ic_launcher_cd_foreground.png"));
            ImageIO.write(scale(mono, n), "png", new File(d, "ic_launcher_cd_monochrome.png"));
        }
        System.out.println("icon written to " + a[1]);
    }

    static BufferedImage canvas() { return new BufferedImage(S, S, BufferedImage.TYPE_INT_ARGB); }

    static BufferedImage scale(BufferedImage s, int n) {
        BufferedImage o = new BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = o.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(s.getScaledInstance(n, n, Image.SCALE_AREA_AVERAGING), 0, 0, null);
        g.dispose();
        return o;
    }

    static BufferedImage trim(BufferedImage b) {
        int x0 = b.getWidth(), y0 = b.getHeight(), x1 = -1, y1 = -1;
        for (int y = 0; y < b.getHeight(); y++)
            for (int x = 0; x < b.getWidth(); x++)
                if ((b.getRGB(x, y) >>> 24) > 8) { x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y); }
        return b.getSubimage(x0, y0, x1 - x0 + 1, y1 - y0 + 1);
    }

    static Graphics2D g2(BufferedImage i) {
        Graphics2D g = i.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        return g;
    }

    static void drawBackground(BufferedImage im) {
        Graphics2D g = g2(im);
        g.setPaint(new LinearGradientPaint(0, 0, 0, S * 0.7f, new float[] { 0, 1 }, new Color[] { new Color(0x3A7BFF), new Color(0x9FD3FF) }));
        g.fillRect(0, 0, S, S);
        g.setColor(new Color(0xFF, 0xF6, 0xC2, 0xE6));
        g.fill(new Ellipse2D.Float(77 * U, 17 * U, 14 * U, 14 * U));
        Path2D hill = new Path2D.Float();
        hill.moveTo(0, 76 * U);
        hill.quadTo(30 * U, 64 * U, 54 * U, 71 * U);
        hill.quadTo(78 * U, 78 * U, 108 * U, 67 * U);
        Path2D ground = new Path2D.Float(hill);
        ground.lineTo(S, S);
        ground.lineTo(0, S);
        ground.closePath();
        int t = Math.round(6 * U);
        BufferedImage tile = new BufferedImage(2 * t, 2 * t, BufferedImage.TYPE_INT_RGB);
        Graphics2D tg = tile.createGraphics();
        tg.setColor(new Color(0xC46A1D));
        tg.fillRect(0, 0, 2 * t, 2 * t);
        tg.setColor(new Color(0x7A3A0C));
        tg.fillRect(0, 0, t, t);
        tg.fillRect(t, t, t, t);
        tg.dispose();
        g.setPaint(new TexturePaint(tile, new Rectangle(0, 0, 2 * t, 2 * t)));
        g.fill(ground);
        g.setPaint(new Color(0x3FC63F));
        g.setStroke(new BasicStroke(7 * U));
        g.draw(hill);
        g.dispose();
    }

    static void drawLogo(BufferedImage im, BufferedImage logo, boolean mono) {
        Graphics2D g = g2(im);
        float lw = 58 * U, lh = lw * logo.getHeight() / logo.getWidth();
        if (lh > 30 * U) { lh = 30 * U; lw = lh * logo.getWidth() / logo.getHeight(); }
        float top = 54 * U - (lh + 17 * U) / 2f;
        BufferedImage l = logo;
        if (mono) { // the silhouette: every visible pixel black
            l = new BufferedImage(logo.getWidth(), logo.getHeight(), BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < l.getHeight(); y++) for (int x = 0; x < l.getWidth(); x++) l.setRGB(x, y, (logo.getRGB(x, y) & 0xFF000000) != 0 ? (logo.getRGB(x, y) & 0xFF000000) : 0);
        }
        g.drawImage(l, Math.round(54 * U - lw / 2), Math.round(top), Math.round(lw), Math.round(lh), null);
        Font f = new Font(Font.SANS_SERIF, Font.BOLD | Font.ITALIC, Math.round(14 * U));
        FontMetrics fm = g.getFontMetrics(f);
        if (fm.stringWidth("CLASSICS") > 56 * U) f = f.deriveFont(f.getSize2D() * 56 * U / fm.stringWidth("CLASSICS"));
        g.setFont(f);
        fm = g.getFontMetrics();
        float tx = 54 * U - fm.stringWidth("CLASSICS") / 2f, ty = top + lh + 15 * U;
        java.awt.font.GlyphVector gv = f.createGlyphVector(g.getFontRenderContext(), "CLASSICS");
        Shape outline = gv.getOutline(tx, ty);
        if (mono) {
            g.setColor(Color.BLACK);
            g.fill(outline);
        } else {
            g.setColor(new Color(0xB3121B));
            g.translate(0.8 * U, 1.2 * U);
            g.setStroke(new BasicStroke(3.2f * U, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(new Color(0x1B2A8A));
            g.draw(outline);
            g.setColor(new Color(0xB3121B));
            g.fill(outline);
            g.translate(-0.8 * U, -1.2 * U);
            g.setColor(new Color(0xFFD21F));
            g.fill(outline);
        }
        g.dispose();
    }
}

// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.rsdk4art;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/** A tiny PNG reader (non-interlaced, 8-bit grey / RGB / palette / RGBA, enough for the engine's textures) and writer (RGB or RGBA). */
public final class Png {
    private Png() {}

    public static Img decode(byte[] b) throws IOException {
        if (b.length < 33 || (b[1] & 0xFF) != 'P' || b[2] != 'N' || b[3] != 'G') throw new IOException("not a PNG");
        int p = 8, w = 0, h = 0, depth = 0, type = 0, interlace = 0;
        byte[] plte = null, trns = null;
        ByteArrayOutputStream idat = new ByteArrayOutputStream();
        while (p + 8 <= b.length) {
            int n = be32(b, p);
            String t = new String(b, p + 4, 4, java.nio.charset.StandardCharsets.ISO_8859_1);
            int d = p + 8;
            if (t.equals("IHDR")) {
                w = be32(b, d);
                h = be32(b, d + 4);
                depth = b[d + 8] & 0xFF;
                type = b[d + 9] & 0xFF;
                interlace = b[d + 12] & 0xFF;
            } else if (t.equals("PLTE")) plte = java.util.Arrays.copyOfRange(b, d, d + n);
            else if (t.equals("tRNS")) trns = java.util.Arrays.copyOfRange(b, d, d + n);
            else if (t.equals("IDAT")) idat.write(b, d, n);
            else if (t.equals("IEND")) break;
            p = d + n + 4;
        }
        if (depth != 8 || interlace != 0) throw new IOException("unsupported PNG (depth " + depth + ", interlace " + interlace + ")");
        int ch = type == 2 ? 3 : type == 6 ? 4 : type == 0 || type == 3 ? 1 : type == 4 ? 2 : 0;
        if (ch == 0) throw new IOException("unsupported PNG colour type " + type);
        byte[] raw = new byte[(w * ch + 1) * h];
        Inflater inf = new Inflater();
        inf.setInput(idat.toByteArray());
        try {
            int o = 0;
            while (o < raw.length) {
                int n = inf.inflate(raw, o, raw.length - o);
                if (n == 0 && (inf.finished() || inf.needsInput())) break;
                o += n;
            }
        } catch (java.util.zip.DataFormatException e) {
            throw new IOException(e);
        } finally {
            inf.end();
        }
        int stride = w * ch;
        byte[] cur = new byte[stride], prev = new byte[stride];
        Img im = new Img(w, h);
        for (int y = 0; y < h; y++) {
            int f = raw[y * (stride + 1)] & 0xFF, base = y * (stride + 1) + 1;
            for (int i = 0; i < stride; i++) {
                int x = raw[base + i] & 0xFF, a = i >= ch ? cur[i - ch] & 0xFF : 0, up = prev[i] & 0xFF, c = i >= ch ? prev[i - ch] & 0xFF : 0, v;
                switch (f) {
                    case 1: v = x + a; break;
                    case 2: v = x + up; break;
                    case 3: v = x + ((a + up) >> 1); break;
                    case 4: {
                        int pp = a + up - c, pa = Math.abs(pp - a), pb = Math.abs(pp - up), pc = Math.abs(pp - c);
                        v = x + (pa <= pb && pa <= pc ? a : pb <= pc ? up : c);
                        break;
                    }
                    default: v = x;
                }
                cur[i] = (byte) v;
            }
            for (int x = 0; x < w; x++) {
                int o = x * ch, r, g, bl, a = 255;
                switch (type) {
                    case 0: r = g = bl = cur[o] & 0xFF; break;
                    case 2: r = cur[o] & 0xFF; g = cur[o + 1] & 0xFF; bl = cur[o + 2] & 0xFF; break;
                    case 3: {
                        int i = cur[o] & 0xFF;
                        r = plte != null && i * 3 + 2 < plte.length ? plte[i * 3] & 0xFF : 0;
                        g = plte != null && i * 3 + 2 < plte.length ? plte[i * 3 + 1] & 0xFF : 0;
                        bl = plte != null && i * 3 + 2 < plte.length ? plte[i * 3 + 2] & 0xFF : 0;
                        if (trns != null && i < trns.length) a = trns[i] & 0xFF;
                        break;
                    }
                    case 4: r = g = bl = cur[o] & 0xFF; a = cur[o + 1] & 0xFF; break;
                    default: r = cur[o] & 0xFF; g = cur[o + 1] & 0xFF; bl = cur[o + 2] & 0xFF; a = cur[o + 3] & 0xFF;
                }
                im.px[y * w + x] = a << 24 | r << 16 | g << 8 | bl;
            }
            byte[] t = prev; prev = cur; cur = t;
        }
        return im;
    }

    /** PNG bytes of the picture: RGB when rgb is set (alpha dropped), else RGBA */
    public static byte[] encode(Img im, boolean rgb) {
        int ch = rgb ? 3 : 4, stride = im.w * ch;
        byte[] raw = new byte[(stride + 1) * im.h];
        byte[][] cand = new byte[5][stride];
        byte[] prev = new byte[stride], line = new byte[stride];
        for (int y = 0; y < im.h; y++) {
            for (int x = 0; x < im.w; x++) {
                int v = im.px[y * im.w + x], o = x * ch;
                line[o] = (byte) (v >> 16);
                line[o + 1] = (byte) (v >> 8);
                line[o + 2] = (byte) v;
                if (!rgb) line[o + 3] = (byte) (v >>> 24);
            }
            int best = 0;
            long bestScore = Long.MAX_VALUE;
            for (int f = 0; f < 5; f++) {
                long score = 0;
                for (int i = 0; i < stride; i++) {
                    int x = line[i] & 0xFF, a = i >= ch ? line[i - ch] & 0xFF : 0, up = prev[i] & 0xFF, c = i >= ch ? prev[i - ch] & 0xFF : 0, pred;
                    switch (f) {
                        case 1: pred = a; break;
                        case 2: pred = up; break;
                        case 3: pred = (a + up) >> 1; break;
                        case 4: {
                            int pp = a + up - c, pa = Math.abs(pp - a), pb = Math.abs(pp - up), pc = Math.abs(pp - c);
                            pred = pa <= pb && pa <= pc ? a : pb <= pc ? up : c;
                            break;
                        }
                        default: pred = 0;
                    }
                    byte d = (byte) (x - pred);
                    cand[f][i] = d;
                    score += Math.abs((int) d);
                }
                if (score < bestScore) { bestScore = score; best = f; }
            }
            raw[y * (stride + 1)] = (byte) best;
            System.arraycopy(cand[best], 0, raw, y * (stride + 1) + 1, stride);
            byte[] t = prev; prev = line; line = t;
        }
        Deflater df = new Deflater(9);
        df.setInput(raw);
        df.finish();
        ByteArrayOutputStream z = new ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        while (!df.finished()) z.write(buf, 0, df.deflate(buf));
        df.end();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[] { (byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10 }, 0, 8);
        byte[] ihdr = new byte[13];
        put32(ihdr, 0, im.w);
        put32(ihdr, 4, im.h);
        ihdr[8] = 8;
        ihdr[9] = (byte) (rgb ? 2 : 6);
        chunk(out, "IHDR", ihdr);
        chunk(out, "IDAT", z.toByteArray());
        chunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    private static void chunk(ByteArrayOutputStream o, String t, byte[] d) {
        byte[] n = new byte[4], tb = t.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        put32(n, 0, d.length);
        o.write(n, 0, 4);
        o.write(tb, 0, 4);
        o.write(d, 0, d.length);
        CRC32 c = new CRC32();
        c.update(tb);
        c.update(d);
        put32(n, 0, (int) c.getValue());
        o.write(n, 0, 4);
    }

    private static int be32(byte[] b, int o) {
        return (b[o] & 0xFF) << 24 | (b[o + 1] & 0xFF) << 16 | (b[o + 2] & 0xFF) << 8 | (b[o + 3] & 0xFF);
    }

    private static void put32(byte[] b, int o, int v) {
        b[o] = (byte) (v >> 24);
        b[o + 1] = (byte) (v >> 16);
        b[o + 2] = (byte) (v >> 8);
        b[o + 3] = (byte) v;
    }
}

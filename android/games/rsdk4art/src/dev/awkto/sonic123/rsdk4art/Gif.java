// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.rsdk4art;

import java.io.IOException;

/** The first frame of a GIF as palette indexes (RSDK's sprite sheets and tile sheets are 256-colour GIFs where index 0 is clear). */
public final class Gif {
    public final int w, h;
    public final int[] idx;
    public final int[] pal; // 0xRRGGBB per palette entry

    private Gif(int w, int h, int[] idx, int[] pal) {
        this.w = w;
        this.h = h;
        this.idx = idx;
        this.pal = pal;
    }

    public static Gif decode(byte[] b) throws IOException {
        if (b.length < 13 || b[0] != 'G' || b[1] != 'I' || b[2] != 'F') throw new IOException("not a GIF");
        int p = 6;
        int flags = b[p + 4] & 0xFF;
        p += 7;
        int[] gct = null;
        if ((flags & 0x80) != 0) {
            gct = table(b, p, 2 << (flags & 7));
            p += 3 * (2 << (flags & 7));
        }
        while (p < b.length) {
            int t = b[p++] & 0xFF;
            if (t == 0x21) {
                p++;
                while (p < b.length && b[p] != 0) p += (b[p] & 0xFF) + 1;
                p++;
            } else if (t == 0x2C) {
                int w = u16(b, p + 4), h = u16(b, p + 6), f = b[p + 8] & 0xFF;
                p += 9;
                int[] pal = gct;
                if ((f & 0x80) != 0) {
                    pal = table(b, p, 2 << (f & 7));
                    p += 3 * (2 << (f & 7));
                }
                int min = b[p++] & 0xFF;
                java.io.ByteArrayOutputStream data = new java.io.ByteArrayOutputStream();
                while (p < b.length && b[p] != 0) {
                    int n = b[p] & 0xFF;
                    data.write(b, p + 1, n);
                    p += n + 1;
                }
                int[] idx = lzw(data.toByteArray(), min, w * h);
                if ((f & 0x40) != 0) idx = deinterlace(idx, w, h);
                return new Gif(w, h, idx, pal == null ? new int[0] : pal);
            } else break;
        }
        throw new IOException("GIF without an image");
    }

    private static int u16(byte[] b, int o) {
        return (b[o] & 0xFF) | (b[o + 1] & 0xFF) << 8;
    }

    private static int[] table(byte[] b, int p, int n) {
        int[] t = new int[n];
        for (int i = 0; i < n; i++) t[i] = (b[p + i * 3] & 0xFF) << 16 | (b[p + i * 3 + 1] & 0xFF) << 8 | (b[p + i * 3 + 2] & 0xFF);
        return t;
    }

    private static int[] deinterlace(int[] in, int w, int h) {
        int[] out = new int[in.length];
        int[][] pass = { { 0, 8 }, { 4, 8 }, { 2, 4 }, { 1, 2 } };
        int r = 0;
        for (int[] ps : pass) for (int y = ps[0]; y < h; y += ps[1], r++) System.arraycopy(in, r * w, out, y * w, w);
        return out;
    }

    private static int[] lzw(byte[] d, int min, int n) {
        int[] out = new int[n];
        int clear = 1 << min, end = clear + 1, size = min + 1, next = end + 1, prev = -1, o = 0;
        int[] prefix = new int[4096], suffix = new int[4096], len = new int[4096];
        for (int i = 0; i < clear; i++) { suffix[i] = i; len[i] = 1; prefix[i] = -1; }
        int bits = 0, acc = 0, p = 0;
        while (o < n) {
            while (bits < size) {
                if (p >= d.length) return out;
                acc |= (d[p++] & 0xFF) << bits;
                bits += 8;
            }
            int code = acc & ((1 << size) - 1);
            acc >>>= size;
            bits -= size;
            if (code == clear) { size = min + 1; next = end + 1; prev = -1; continue; }
            if (code == end) break;
            int cur = code;
            if (prev < 0) {
                out[o++] = suffix[code];
                prev = code;
                continue;
            }
            int first;
            if (code >= next) { // KwKwK
                int q = prev;
                while (prefix[q] >= 0) q = prefix[q];
                first = suffix[q];
                cur = prev;
                emit(out, o, prefix, suffix, len, cur, n);
                o += len[cur];
                if (o < n) out[o++] = first;
            } else {
                emit(out, o, prefix, suffix, len, cur, n);
                o += len[cur];
                int q = cur;
                while (prefix[q] >= 0) q = prefix[q];
                first = suffix[q];
            }
            if (next < 4096) {
                prefix[next] = prev;
                suffix[next] = first;
                len[next] = len[prev] + 1;
                next++;
                if (next == (1 << size) && size < 12) size++;
            }
            prev = code;
        }
        return out;
    }

    private static void emit(int[] out, int o, int[] prefix, int[] suffix, int[] len, int code, int n) {
        int l = len[code];
        for (int q = code, i = l - 1; i >= 0 && q >= 0; i--, q = prefix[q]) if (o + i < n) out[o + i] = suffix[q];
    }
}

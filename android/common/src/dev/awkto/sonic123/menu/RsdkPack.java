// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Reads files out of an RSDKv4 data pack (Data.rsdk, "RSDKvB": the Sonic 1 / Sonic 2 2013 remasters) by name, the way the
 * engine does (engines/rsdkv4/RSDKv4/Reader.cpp): a table of MD5 name hashes, offsets and sizes, files optionally encrypted
 * with keys derived from their size. Used by the menu to show art from the player's own game data (Art.java).
 */
public final class RsdkPack implements AutoCloseable {
    private final RandomAccessFile file;
    private final Map<String, long[]> entries = new HashMap<>(); // name hash (hex) -> offset, size, encrypted

    public RsdkPack(File path) throws IOException {
        file = new RandomAccessFile(path, "r");
        byte[] head = new byte[8];
        file.readFully(head);
        if (!new String(head, 0, 6, StandardCharsets.US_ASCII).equals("RSDKvB")) {
            file.close();
            throw new IOException("not an RSDKv4 data pack");
        }
        int count = (head[6] & 0xFF) | (head[7] & 0xFF) << 8;
        byte[] e = new byte[24];
        for (int i = 0; i < count; i++) {
            file.readFully(e);
            long off = u32(e, 16), size = u32(e, 20);
            entries.put(hex(e, 0, 16), new long[] { off, size & 0x7FFFFFFFL, (size & 0x80000000L) != 0 ? 1 : 0 });
        }
    }

    public boolean has(String name) {
        return entries.containsKey(nameHash(name));
    }

    /** the file's bytes, or null if the pack has no file of that name */
    public byte[] read(String name) throws IOException {
        long[] en = entries.get(nameHash(name));
        if (en == null) return null;
        int size = (int) en[1];
        byte[] buf = new byte[size];
        file.seek(en[0]);
        file.readFully(buf);
        return en[2] != 0 ? decrypt(buf, size) : buf;
    }

    @Override
    public void close() throws IOException {
        file.close();
    }

    private static long u32(byte[] b, int o) {
        return (b[o] & 0xFFL) | (b[o + 1] & 0xFFL) << 8 | (b[o + 2] & 0xFFL) << 16 | (b[o + 3] & 0xFFL) << 24;
    }

    private static String hex(byte[] b, int o, int n) {
        StringBuilder s = new StringBuilder(n * 2);
        for (int i = 0; i < n; i++) s.append(String.format(Locale.ROOT, "%02x", b[o + i] & 0xFF));
        return s.toString();
    }

    /** MD5 with every 32-bit word byte-swapped (the engine's word order) */
    private static byte[] md5Swapped(String s) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(s.getBytes(StandardCharsets.US_ASCII));
            byte[] r = new byte[16];
            for (int i = 0; i < 16; i++) r[i] = d[(i & ~3) + 3 - (i & 3)];
            return r;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static String nameHash(String name) {
        return hex(md5Swapped(name.toLowerCase(Locale.ROOT)), 0, 16);
    }

    private static long mulHi(long a, long b) {
        return ((a & 0xFFFFFFFFL) * (b & 0xFFFFFFFFL)) >>> 32;
    }

    /** Reader.cpp DecryptBytes */
    static byte[] decrypt(byte[] buf, int size) {
        byte[] a = md5Swapped(Integer.toString(size)), b = md5Swapped(Integer.toString((size >> 1) + 1));
        int no = (size & 0x1FC) >> 2, pa = 0, pb = 8;
        boolean sw = false;
        byte[] out = new byte[buf.length];
        for (int k = 0; k < buf.length; k++) {
            int d = (b[pb] & 0xFF) ^ no ^ (buf[k] & 0xFF);
            if (sw) d = ((d << 4) | (d >> 4)) & 0xFF;
            out[k] = (byte) (d ^ (a[pa] & 0xFF));
            pa++;
            pb++;
            if (pa <= 0x0F) {
                if (pb > 0x0C) {
                    pb = 0;
                    sw = !sw;
                }
            } else if (pb <= 0x08) {
                pa = 0;
                sw = !sw;
            } else {
                no = (no + 2) & 0x7F;
                long k1 = mulHi(0xAAAAAAABL, no), k2 = mulHi(0x24924925L, no);
                long t1 = k2 + (no - k2) / 2, t2 = k1 / 8 * 3;
                if (sw) {
                    sw = false;
                    pa = (int) (no - t1 / 4 * 7);
                    pb = (int) (no - t2 * 4 + 2);
                } else {
                    sw = true;
                    pb = (int) (no - t1 / 4 * 7);
                    pa = (int) (no - t2 * 4 + 3);
                }
            }
        }
        return out;
    }
}

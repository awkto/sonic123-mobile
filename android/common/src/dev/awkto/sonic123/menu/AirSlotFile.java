// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import java.io.File;
import java.io.RandomAccessFile;

/**
 * A.I.R.'s data select slots of one cartridge (sonic123/slots-&lt;game&gt;.bin): 8 records of 10 bytes (the first byte's top bit =
 * empty), then a score block of 0x20 bytes a slot at 0x50. Plain Java (host tests); Slots and S3kSlots use it.
 */
public final class AirSlotFile {
    public static final int RECORD = 10, HEAD = 0x50, SCORE = 0x20, PLACES = 8, SIZE = HEAD + PLACES * SCORE;

    private AirSlotFile() {}

    public static File file(File airDir, String variant) { return new File(airDir, "slots-" + variant + ".bin"); }

    public static boolean used(File f, int i) {
        if (i < 0 || i >= PLACES || !f.isFile() || f.length() < HEAD) return false;
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            r.seek(i * RECORD);
            return (r.readUnsignedByte() & 0x80) == 0;
        } catch (Exception e) {
            return false;
        }
    }

    /** the record (10 bytes) followed by the score block (0x20, zeros when the file has none), or null */
    public static byte[] read(File f, int i) {
        if (!used(f, i)) return null;
        byte[] d = new byte[RECORD + SCORE];
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            r.seek(i * RECORD);
            r.readFully(d, 0, RECORD);
            if (r.length() >= HEAD + (i + 1) * SCORE) {
                r.seek(HEAD + i * SCORE);
                r.readFully(d, RECORD, SCORE);
            }
        } catch (Exception e) {
            return null;
        }
        return d;
    }

    /** write a record read() returned into place i (the file is made when missing, every other record empty) */
    public static void write(File f, int i, byte[] d) throws Exception {
        ensure(f);
        try (RandomAccessFile r = new RandomAccessFile(f, "rw")) {
            r.seek(i * RECORD);
            r.write(d, 0, RECORD);
            r.seek(HEAD + i * SCORE);
            r.write(d, RECORD, SCORE);
        }
    }

    public static void clear(File f, int i) {
        if (!f.isFile() || f.length() < HEAD) return;
        try (RandomAccessFile r = new RandomAccessFile(f, "rw")) {
            byte[] z = new byte[RECORD];
            z[0] = (byte) 0x80;
            r.seek(i * RECORD);
            r.write(z);
            if (r.length() >= HEAD + (i + 1) * SCORE) {
                r.seek(HEAD + i * SCORE);
                r.write(new byte[SCORE]);
            }
        } catch (Exception ignored) {
        }
    }

    private static void ensure(File f) throws Exception {
        if (f.isFile() && f.length() >= SIZE) return;
        byte[] b = new byte[SIZE];
        if (f.isFile()) try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            r.readFully(b, 0, (int) Math.min(r.length(), SIZE));
        } else
            for (int i = 0; i < PLACES; i++) b[i * RECORD] = (byte) 0x80;
        f.getParentFile().mkdirs();
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) {
            o.write(b);
        }
    }
}

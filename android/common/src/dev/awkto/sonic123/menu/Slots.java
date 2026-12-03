// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import android.content.Context;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * The menu's 4 save slots per game, mapped onto each engine's own save system:
 *  - Sonic 1 / 2: the game's own 4 save files in SData.bin (files/<game>/SData.bin, SaveGame.files[0..3] of
 *    engines/rsdkv4/RSDKv4/Userdata.hpp: character, lives, score, score bonus, stage, emeralds, special stage), written by
 *    the game's scripts as you play, exactly as with its own save select.
 *  - Sonic 3 & Knuckles / Sonic 3 / Sonic & Knuckles: A.I.R.'s data select slots (10 bytes each, as A.I.R. keeps them), one
 *    file per game in A.I.R.'s app data (sonic123/slots-<game>.bin, MenuBridge.cpp / scripts/sonic123/menu.lemon).
 *  - Sonic CD: TimeFlash's 8 slots in the game's SData.bin plus TimeFlashSaves.ini (files/cd/, CdSlots): zone and act, time period,
 *    time travel mode, time stones, Good Futures, finished once.
 * Next to them, the menu keeps its own small record per slot (files/meta/<game>-<slot>.json: time played, last played,
 * act, character) and a thumbnail (art/thumb/<game>-<slot>.png), written by the game process (GameMenuHost).
 */
public final class Slots {
    public static final int COUNT = 4;

    public static final class Slot {
        public int index;
        public boolean empty = true, complete;
        public int character;          // engine id
        public int lives, score, emeralds, superEmeralds;
        public int zoneKey = -1;       // RSDK stage list index, A.I.R. zone/act
        public String zone = "";
        public long playedMs, lastPlayed;
        public String act;             // the act last seen in the game (meta), else null
        // Sonic CD (CdSlots)
        public int period = -1;        // 0 Present, 1 Past, 2 Good Future, 3 Bad Future
        public String mode;            // rings / free / modern / classic, null = not set yet (a save of the 2011 menus)
        public int stoneBits, goodCount, cdZone = -1, cdAct;
        public boolean special;
    }

    private Slots() {}

    public static File rsdkSave(Context c, String game) {
        return new File(new File(c.getFilesDir(), game), "SData.bin");
    }

    public static File airSlots(Context c, String game) {
        File ext = c.getExternalFilesDir(null);
        return new File(new File(ext != null ? ext : c.getFilesDir(), "sonic123"), "slots-" + game + ".bin");
    }

    /** Sonic CD's game folder (the engine's base path: Data.rsdk, settings.ini, SData.bin, mods) */
    public static File cdDir(Context c) {
        File d = new File(c.getFilesDir(), "cd");
        d.mkdirs();
        return d;
    }

    public static Slot[] read(Context c, GameDef g) {
        int count = g.slotCount();
        Slot[] s = new Slot[count];
        for (int i = 0; i < count; i++) {
            s[i] = new Slot();
            s[i].index = i;
        }
        try {
            if (g.isCd()) readCd(c, s);
            else if (g.isAir()) readAir(c, g, s);
            else readRsdk(c, g, s);
        } catch (Exception ignored) {
        }
        for (Slot sl : s) {
            JSONObject m = meta(c, g.id, sl.index);
            if (m == null) continue;
            sl.playedMs = m.optLong("played");
            sl.lastPlayed = m.optLong("last");
            sl.act = m.optString("act", null);
        }
        return s;
    }

    private static int le32(byte[] b, int o) {
        return (b[o] & 0xFF) | (b[o + 1] & 0xFF) << 8 | (b[o + 2] & 0xFF) << 16 | (b[o + 3] & 0xFF) << 24;
    }

    private static void readRsdk(Context c, GameDef g, Slot[] s) throws Exception {
        File f = rsdkSave(c, g.id);
        if (!f.isFile()) return;
        byte[] b = Files.readAllBytes(f.toPath());
        if (b.length < 32 * 4) return;
        String[] acts = g.id.equals("s1") ? GameDef.S1_ACTS : GameDef.S2_ACTS;
        for (int i = 0; i < COUNT; i++) {
            int o = i * 32;
            int stage = le32(b, o + 16);
            if (stage <= 0) continue;
            Slot sl = s[i];
            sl.empty = false;
            sl.character = le32(b, o);
            sl.lives = le32(b, o + 4);
            sl.score = le32(b, o + 8);
            sl.emeralds = Integer.bitCount(le32(b, o + 20) & 0x7F);
            if (stage >= 0x80) {
                sl.zoneKey = Math.max(0, stage - 0x81);
                sl.zone = "Special Stage";
            } else if (stage - 1 < (g.id.equals("s1") ? 19 : acts.length)) {
                sl.zoneKey = stage - 1;
                sl.zone = acts[stage - 1];
            } else {
                sl.complete = true;
                sl.zoneKey = 0;
                sl.zone = "Complete";
            }
        }
    }

    private static void readCd(Context c, Slot[] s) {
        CdSlots cs = CdSlots.read(cdDir(c));
        for (int i = 0; i < s.length; i++) {
            CdSlots.Slot v = cs.slot(i + 1);
            if (!v.used) continue;
            Slot sl = s[i];
            sl.empty = false;
            sl.complete = v.completed;
            sl.character = v.player;
            sl.lives = v.lives;
            sl.score = v.score;
            sl.emeralds = v.stones;
            sl.stoneBits = v.stoneBits;
            sl.goodCount = v.goodCount;
            sl.mode = v.mode;
            sl.period = v.zone < 0 ? -1 : (v.act == 3 && v.period < 2 ? 2 : v.period);
            sl.cdZone = v.zone;
            sl.cdAct = v.act;
            sl.special = v.special;
            sl.zoneKey = Math.max(0, v.zone);
            sl.zone = v.title();
        }
    }

    private static void readAir(Context c, GameDef g, Slot[] s) throws Exception {
        File f = airSlots(c, g.id);
        if (!f.isFile()) return;
        byte[] b = Files.readAllBytes(f.toPath());
        if (b.length < 0x50) return;
        for (int i = 0; i < COUNT; i++) {
            int o = i * 10;
            int status = b[o] & 0xFF;
            if ((status & 0x80) != 0) continue;
            Slot sl = s[i];
            sl.empty = false;
            sl.complete = (status & 0x03) != 0;
            sl.character = (b[o + 2] & 0xF0) >> 4;
            int index = b[o + 3] & 0xFF;
            sl.zoneKey = index < GameDef.AIR_INDEX_ZONEACT.length ? GameDef.AIR_INDEX_ZONEACT[index] : 0;
            sl.zone = sl.complete ? "Clear!" : GameDef.airIndexName(index);
            int em = (b[o + 6] & 0xFF) << 8 | (b[o + 7] & 0xFF);
            for (int k = 0; k < 7; k++) {
                int st = (em >> (14 - 2 * k)) & 3;
                if (st != 0) sl.emeralds++;
                if (st == 3) sl.superEmeralds++;
            }
            sl.lives = b[o + 8] & 0xFF;
            int e = 0x50 + i * 0x20;
            if (b.length >= e + 4)
                sl.score = (b[e] & 0xFF) << 24 | (b[e + 1] & 0xFF) << 16 | (b[e + 2] & 0xFF) << 8 | (b[e + 3] & 0xFF);
        }
    }

    // ---------------------------------------------------------------- delete / copy (only while no game runs)
    public static void delete(Context c, GameDef g, int slot) {
        try {
            if (g.isCd()) {
                CdSlots.read(cdDir(c)).delete(slot + 1);
            } else if (g.isAir()) {
                File f = airSlots(c, g.id);
                if (f.isFile()) try (RandomAccessFile r = new RandomAccessFile(f, "rw")) {
                    byte[] z = new byte[10];
                    z[0] = (byte) 0x80;
                    r.seek(slot * 10);
                    r.write(z);
                    if (r.length() >= 0x50 + (slot + 1) * 0x20) {
                        r.seek(0x50 + slot * 0x20);
                        r.write(new byte[0x20]);
                    }
                }
            } else {
                File f = rsdkSave(c, g.id);
                if (f.isFile()) try (RandomAccessFile r = new RandomAccessFile(f, "rw")) {
                    r.seek(slot * 32);
                    r.write(new byte[32]);
                }
            }
        } catch (Exception ignored) {
        }
        new File(metaDir(c), g.id + "-" + slot + ".json").delete();
        new File(new File(c.getFilesDir(), "art/thumb"), g.id + "-" + slot + ".png").delete();
    }

    public static void copy(Context c, GameDef g, int from, int to) {
        try {
            if (g.isCd()) {
                CdSlots.read(cdDir(c)).copy(from + 1, to + 1);
            } else if (g.isAir()) {
                File f = airSlots(c, g.id);
                if (f.isFile()) try (RandomAccessFile r = new RandomAccessFile(f, "rw")) {
                    byte[] d = new byte[10];
                    r.seek(from * 10);
                    r.readFully(d);
                    r.seek(to * 10);
                    r.write(d);
                    if (r.length() >= 0x50 + COUNT * 0x20) {
                        byte[] e = new byte[0x20];
                        r.seek(0x50 + from * 0x20);
                        r.readFully(e);
                        r.seek(0x50 + to * 0x20);
                        r.write(e);
                    }
                }
            } else {
                File f = rsdkSave(c, g.id);
                if (f.isFile()) try (RandomAccessFile r = new RandomAccessFile(f, "rw")) {
                    byte[] d = new byte[32];
                    r.seek(from * 32);
                    r.readFully(d);
                    r.seek(to * 32);
                    r.write(d);
                }
            }
            File m = new File(metaDir(c), g.id + "-" + from + ".json");
            if (m.isFile()) Files.copy(m.toPath(), new File(metaDir(c), g.id + "-" + to + ".json").toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            File t = new File(new File(c.getFilesDir(), "art/thumb"), g.id + "-" + from + ".png");
            if (t.isFile()) Files.copy(t.toPath(), new File(t.getParentFile(), g.id + "-" + to + ".png").toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception ignored) {
        }
    }

    // ---------------------------------------------------------------- the menu's own record per slot
    static File metaDir(Context c) {
        File d = new File(c.getFilesDir(), "meta");
        d.mkdirs();
        return d;
    }

    public static JSONObject meta(Context c, String game, int slot) {
        File f = new File(metaDir(c), game + "-" + slot + ".json");
        if (!f.isFile()) return null;
        try {
            return new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
    }

    public static void writeMeta(Context c, String game, int slot, JSONObject m) {
        File f = new File(metaDir(c), game + "-" + slot + ".json"), tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(m.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return;
        }
        tmp.renameTo(f);
    }

    /** the slot played last (for Continue): {game, slot} or null; slot -1 = no save */
    public static String[] last(Context c) {
        File f = new File(metaDir(c), "last.txt");
        try {
            String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim();
            String[] p = s.split(":");
            return p.length == 2 ? p : null;
        } catch (Exception e) {
            return null;
        }
    }

    public static void setLast(Context c, String game, int slot) {
        try (FileOutputStream out = new FileOutputStream(new File(metaDir(c), "last.txt"))) {
            out.write((game + ":" + slot).getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    public static String played(long ms) {
        long m = ms / 60000;
        return String.format(java.util.Locale.ROOT, "%d:%02d played", m / 60, m % 60);
    }
}

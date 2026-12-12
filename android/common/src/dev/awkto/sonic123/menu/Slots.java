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
 * The menu's save slots per game (4, or 8 with Settings > Save slots per game; slots 5-8 keep their saves while hidden),
 * mapped onto each engine's own save system:
 *  - Sonic 1 / 2: the game's own 4 save files in SData.bin (files/<game>/SData.bin, SaveGame.files[0..3] of
 *    engines/rsdkv4/RSDKv4/Userdata.hpp: character, lives, score, score bonus, stage, emeralds, special stage), written by
 *    the game's scripts as you play, exactly as with its own save select. Slots 5-8 are four more such records in
 *    files/<game>/SData-5-8.bin: to play one, the menu swaps them into SData.bin for that run (swapBank) and back afterwards
 *    (restoreBanks), so the engine always plays one of its own 4 files.
 *  - Sonic Mania: the game's own Mania Mode save file (files/mania/SaveData.bin, slots 0-7 of 0x400 bytes: SaveRAM of
 *    engines/sonicmania SaveGame.h); slots 1-4 are its first 4.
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
        public boolean noBoss;         // Sonic CD: the slot's no-boss rule
        public String mode;            // rings / free / modern / classic, null = not set yet (a save of the 2011 menus)
        public int stoneBits, goodCount, cdZone = -1, cdAct;
        public boolean special;
        // Sonic 3 & Knuckles card: the cartridge (GameDef id: s3k, s3, sk) this place plays; an "earlier save" has no place
        public String variant;
        public boolean earlier;
        public boolean encoreSave;
        public int emMask;             // A.I.R.: bit k = Chaos Emerald k, bit 8 + k = Super Emerald k     // Sonic Mania: this slot is an Encore Mode save (record 10 + slot)
    }

    private Slots() {}

    public static File rsdkSave(Context c, String game) {
        return new File(new File(Scope.files(c), game), "SData.bin");
    }

    public static File airSlots(Context c, String game) {
        return new File(airDir(c), "slots-" + game + ".bin");
    }

    /** Sonic 1 / 2: the save records of slots 5-8 (4 x 32 bytes, as in SData.bin), and the mark of a swapped run */
    public static File rsdkExtra(Context c, String game) {
        return new File(new File(Scope.files(c), game), "SData-5-8.bin");
    }

    private static File rsdkSwapMark(Context c, String game) {
        return new File(new File(Scope.files(c), game), "SData-swapped");
    }

    /** Sonic 1 / 2, before a run of slot 5-8: their records into SData.bin (and 1-4 out), so the engine plays them as 1-4 */
    public static void swapBank(Context c, String game) {
        if (rsdkSwapMark(c, game).isFile()) return;
        swapRecords(c, game);
        try {
            rsdkSwapMark(c, game).createNewFile();
        } catch (Exception ignored) {
        }
    }

    /** Sonic 1 / 2: after a swapped run (no game running), slots 1-4 back into SData.bin; called before the menu reads slots */
    public static void restoreBanks(Context c) {
        for (String game : new String[] { "s1", "s2" }) {
            if (!rsdkSwapMark(c, game).isFile()) continue;
            swapRecords(c, game);
            rsdkSwapMark(c, game).delete();
        }
    }

    private static void swapRecords(Context c, String game) {
        File f = rsdkSave(c, game), x = rsdkExtra(c, game);
        try {
            byte[] a = new byte[128], b = new byte[128];
            if (f.isFile()) try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
                r.readFully(a, 0, (int) Math.min(128, r.length()));
            }
            if (x.isFile()) try (RandomAccessFile r = new RandomAccessFile(x, "r")) {
                r.readFully(b, 0, (int) Math.min(128, r.length()));
            }
            if (!f.isFile()) { // a fresh game without SData.bin yet: the engine makes it; only 5-8 need a place
                Files.write(x.toPath(), a);
                return;
            }
            try (RandomAccessFile r = new RandomAccessFile(f, "rw")) {
                r.seek(0);
                r.write(b);
            }
            Files.write(x.toPath(), a);
        } catch (Exception e) {
            android.util.Log.w("sonic123", "slots 5-8 swap", e);
        }
    }

    /** Sonic 1 / 2: one 32-byte save record of slot 0-7 (null if none) */
    private static byte[] rsdkRecord(Context c, String game, int slot) {
        File f = slot < 4 ? rsdkSave(c, game) : rsdkExtra(c, game);
        int o = (slot & 3) * 32;
        if (!f.isFile() || f.length() < o + 32) return null;
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            byte[] d = new byte[32];
            r.seek(o);
            r.readFully(d);
            return d;
        } catch (Exception e) {
            return null;
        }
    }

    private static void writeRsdkRecord(Context c, String game, int slot, byte[] d) throws Exception {
        File f = slot < 4 ? rsdkSave(c, game) : rsdkExtra(c, game);
        if (!f.isFile()) {
            if (slot < 4) return; // the engine makes SData.bin; nothing to clear before it does
            Files.write(f.toPath(), new byte[128]);
        }
        try (RandomAccessFile r = new RandomAccessFile(f, "rw")) {
            r.seek((slot & 3) * 32);
            r.write(d);
        }
    }

    /** Sonic Mania: one slot's 0x400 bytes of the save file (null if none) */
    /** the Encore save bank (0-7) an app slot plays in, -1 when the slot is not an Encore slot */
    public static int encoreBank(Context c, int slot) {
        if (slot < 0) return -1;
        SlotConfig sc = SlotConfig.read("mania", slot, metaDir(c));
        return "encore".equals(sc.mode) ? sc.encoreBank() : -1;
    }

    /** a bank an Encore game in this slot can use: its own when it already has a save there, else the first bank without a save; -1 = all 3 in use */
    public static int freeEncoreBank(Context c, int slot) {
        int own = encoreBank(c, slot);
        if (own >= 0 && maniaUsed(c, 10 + own)) return own;
        for (int b = 0; b < 8; b++) if (!maniaUsed(c, 10 + b)) return b;
        return -1;
    }

    /** a slot leaves Encore (a new Mania Mode game in it): its Encore save goes, the bank is free again */
    public static void clearEncoreBank(Context c, int slot) {
        int b = encoreBank(c, slot);
        if (b >= 0 && maniaUsed(c, 10 + b)) {
            try {
                writeManiaRecord(c, 10 + b, new byte[0x400]);
            } catch (Exception ignored) {
            }
        }
    }

    /** Encore claims a bank for a slot: the other slots that still point at it (a game they never saved) let go of it */
    public static int claimEncoreBank(Context c, int slot) {
        int b = freeEncoreBank(c, slot);
        if (b < 0) return -1;
        for (int i = 0; i < 8; i++) {
            if (i == slot) continue;
            SlotConfig o = SlotConfig.read("mania", i, metaDir(c));
            if ("encore".equals(o.mode) && o.encoreBank() == b && !maniaUsed(c, 10 + b)) {
                o.mode = "mania";
                o.bank = -1;
                o.write(metaDir(c));
            }
        }
        return b;
    }

    private static boolean maniaUsed(Context c, int rec) {
        byte[] b = maniaRecord(c, rec);
        if (b == null) return false;
        int st = le32(b, 0x58);
        return st == 1 || st == 2;
    }

    /** record 0-12: SaveData.bin (Mania Mode 0-7, Encore banks 0-2 = 10-12); 13-17 = Encore banks 3-7: record (n - 13) of SaveDataEncore.bin */
    private static File maniaFile(Context c, int rec) {
        return new File(new File(c.getFilesDir(), "mania"), rec >= 13 ? "SaveDataEncore.bin" : "SaveData.bin");
    }

    private static byte[] maniaRecord(Context c, int slot) {
        File f = maniaFile(c, slot);
        if (slot >= 13) slot -= 13;
        if (!f.isFile() || f.length() < (slot + 1) * 0x400L) return null; // a missing or short sidecar: those banks are empty
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            byte[] d = new byte[0x400];
            r.seek(slot * 0x400L);
            r.readFully(d);
            return d;
        } catch (Exception e) {
            return null;
        }
    }

    private static void writeManiaRecord(Context c, int slot, byte[] d) throws Exception {
        File f = maniaFile(c, slot);
        if (slot >= 13) slot -= 13;
        if (!f.isFile() || f.length() < (slot + 1) * 0x400L) return;
        try (RandomAccessFile r = new RandomAccessFile(f, "rw")) {
            r.seek(slot * 0x400L);
            r.write(d);
        }
    }

    /** Sonic CD's game folder (the engine's base path: Data.rsdk, settings.ini, SData.bin, mods) */
    public static File cdDir(Context c) { return engineDir(c, "cd"); }

    /**
     * An RSDK engine's base folder (files/&lt;game&gt;/, or a launcher's own files/launchers/&lt;scope&gt;/&lt;game&gt;/): saves and
     * settings live there. A launcher's folder gets a link to the one imported Data.rsdk (not a copy), which the engines look for there.
     */
    public static File engineDir(Context c, String game) {
        File d = new File(Scope.files(c), game);
        d.mkdirs();
        if (Scope.of(c) != null) ScopePaths.link(new File(new File(c.getFilesDir(), game), "Data.rsdk"), new File(d, "Data.rsdk"));
        return d;
    }

    public static File airDir(Context c) {
        return new File(Scope.ext(c), "sonic123");
    }

    public static File thumbDir(Context c) {
        return new File(Scope.files(c), "art/thumb");
    }

    /** Sonic 3 & Knuckles card: build the slot map on the first start after the update (nothing is deleted) and show 8 places when
     *  a save needs one beyond the fourth. Only at that migration: afterwards the player's choice of 4 stays (the saves in places
     *  5-8 are kept, just not listed) */
    public static S3kSlots.Result migrate(Context c) {
        S3kSlots.Result r = S3kSlots.ensure(airDir(c), metaDir(c), thumbDir(c));
        if (r.migrated && r.needs8 && MenuPrefs.get(c, MenuPrefs.SLOTS) != 1) MenuPrefs.set(c, MenuPrefs.SLOTS, 1);
        return r;
    }

    /** the saves of the Sonic 3 & Knuckles card that have no place in the list (more than 8 old saves) */
    public static java.util.List<Slot> earlierSaves(Context c, GameDef g) {
        java.util.ArrayList<Slot> out = new java.util.ArrayList<>();
        if (!g.hasVariants()) return out;
        for (S3kSlots.Earlier e : S3kSlots.earlier(airDir(c), metaDir(c))) {
            Slot sl = new Slot();
            sl.index = e.index;
            sl.variant = e.variant;
            sl.earlier = true;
            readAirOne(c, e.variant, sl);
            JSONObject m = meta(c, e.variant, e.index);
            if (m != null) {
                sl.playedMs = m.optLong("played");
                sl.lastPlayed = m.optLong("last");
                sl.act = m.optString("act", null);
            }
            out.add(sl);
        }
        return out;
    }

    /** the GameDef that plays a slot: the cartridge of a Sonic 3 & Knuckles place, else the game itself */
    public static GameDef gameOf(GameDef g, Slot s) {
        return g.hasVariants() && s.variant != null ? GameDef.byId(s.variant) : g;
    }

    /** the slot's setup record (SlotConfig); Sonic CD's mode comes from TimeFlash's sidecar */
    public static SlotConfig config(Context c, GameDef g, int slot) {
        SlotConfig sc = SlotConfig.read(g.card(), slot, metaDir(c), g.isAir() && slot >= 0 ? g.id : null);
        if (g.isCd() && slot >= 0) {
            try {
                CdSlots.Slot cs = CdSlots.read(cdDir(c)).slot(slot + 1);
                if (cs.mode != null) sc.mode = cs.mode;
                if (cs.used) sc.set(PlayModes.NO_BOSS, cs.noBoss ? "1" : "0"); // TimeFlash's sidecar is the truth for the rule
            } catch (Exception ignored) {
            }
        }
        if (g.isCd()) { // Sonic CD rules the slot has no value for yet start from the app's settings (the soundtrack, the jump sound)
            if (!sc.isSet(PlayModes.SOUNDTRACK)) sc.set(PlayModes.SOUNDTRACK, MenuPrefs.get(c, MenuPrefs.CD_SOUNDTRACK) == 1 ? "us" : "jp");
            if (!sc.isSet(PlayModes.SPIN_STYLE)) sc.set(PlayModes.SPIN_STYLE, MenuPrefs.get(c, MenuPrefs.CD_SPINDASH) == 1 ? "classic" : "modern");
            if (!sc.isSet(PlayModes.JUMP_SOUND)) sc.set(PlayModes.JUMP_SOUND, MenuPrefs.CD_JUMP_IDS[MenuPrefs.get(c, MenuPrefs.CD_JUMP)]);
        }
        return sc;
    }

    /** Sonic CD: a slot's no-boss rule goes to TimeFlash's sidecar (the engine reads it at the continue) */
    public static void setCdNoBoss(Context c, int slot, boolean on) {
        CdSlots cs = CdSlots.read(cdDir(c));
        CdSlots.Slot v = cs.slot(slot + 1);
        if (v.used) cs.setRules(slot + 1, on, v.noFlightAssist);
    }

    public static Slot[] read(Context c, GameDef g) {
        if (g.hasVariants()) migrate(c);
        int count = g.slotCount(c);
        Slot[] s = new Slot[count];
        for (int i = 0; i < count; i++) {
            s[i] = new Slot();
            s[i].index = i;
        }
        try {
            if (g.isCd()) readCd(c, s);
            else if (g.isMania()) readMania(c, s);
            else if (g.hasVariants()) readS3k(c, s);
            else if (g.isAir()) readAir(c, g, s);
            else readRsdk(c, g, s);
        } catch (Exception ignored) {
        }
        for (Slot sl : s) {
            String id = g.hasVariants() ? sl.variant : g.id;
            JSONObject m = id != null ? meta(c, id, sl.index) : null;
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
        String[] acts = g.id.equals("s1") ? GameDef.S1_ACTS : GameDef.S2_ACTS;
        for (int i = 0; i < s.length; i++) {
            byte[] b = rsdkRecord(c, g.id, i);
            if (b == null) continue;
            int o = 0;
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
            sl.noBoss = v.noBoss;
            sl.period = v.zone < 0 ? -1 : (v.act == 3 && v.period < 2 ? 2 : v.period);
            sl.cdZone = v.zone;
            sl.cdAct = v.act;
            sl.special = v.special;
            sl.zoneKey = Math.max(0, v.zone);
            sl.zone = v.title();
        }
    }

    /** Sonic Mania's Mania Mode slots (SaveRAM: saveState 0x58, characterID 0x5C, zoneID 0x60, lives 0x64, score 0x68,
     *  collectedEmeralds 0x70 as bits) */
    private static void readMania(Context c, Slot[] s) {
        for (int i = 0; i < s.length; i++) {
            // Encore Mode keeps its 3 saves after the Mania Mode ones (records 10-12): a slot the menu started in Encore reads its own
            int bank = encoreBank(c, i);
            boolean encore = bank >= 0 && maniaUsed(c, 10 + bank);
            byte[] b = maniaRecord(c, encore ? 10 + bank : i);
            if (b == null) continue;
            int state = le32(b, 0x58);
            if (state != 1 && state != 2) continue;
            s[i].encoreSave = encore;
            Slot sl = s[i];
            sl.empty = false;
            sl.complete = state == 2;
            sl.character = le32(b, 0x5C);
            int zone = le32(b, 0x60);
            sl.lives = le32(b, 0x64);
            sl.score = le32(b, 0x68);
            sl.emeralds = Integer.bitCount(le32(b, 0x70) & 0x7F);
            sl.zoneKey = Math.max(0, Math.min(GameDef.MANIA_ZONES.length - 1, zone));
            sl.zone = sl.complete ? "Clear!" : zone >= 0 && zone < GameDef.MANIA_ZONES.length ? GameDef.MANIA_ZONES[zone] + " Zone" : "Mania Mode";
        }
    }

    private static void readAir(Context c, GameDef g, Slot[] s) throws Exception {
        for (Slot sl : s) readAirOne(c, g.id, sl);
    }

    /** the slot map's places: each plays the cartridge that owns it */
    private static void readS3k(Context c, Slot[] s) {
        for (Slot sl : s) {
            String v = S3kSlots.owner(metaDir(c), sl.index);
            if (v == null) continue;
            readAirOne(c, v, sl);
            if (!sl.empty) sl.variant = v;
        }
    }

    /** one record of a cartridge's slot file (sl.index) into sl; stays empty when there is none */
    private static void readAirOne(Context c, String variant, Slot sl) {
        try {
            File f = airSlots(c, variant);
            if (!f.isFile()) return;
            byte[] b = Files.readAllBytes(f.toPath());
            int i = sl.index;
            if (b.length < 0x50 || i < 0 || i >= 8) return;
            int o = i * 10;
            int status = b[o] & 0xFF;
            if ((status & 0x80) != 0) return;
            sl.variant = variant;
            sl.empty = false;
            sl.complete = (status & 0x03) != 0;
            sl.character = (b[o + 2] & 0xF0) >> 4;
            int index = b[o + 3] & 0xFF;
            sl.zoneKey = index < GameDef.AIR_INDEX_ZONEACT.length ? GameDef.AIR_INDEX_ZONEACT[index] : 0;
            sl.zone = sl.complete ? "Clear!" : GameDef.airIndexName(index);
            int em = (b[o + 6] & 0xFF) << 8 | (b[o + 7] & 0xFF);
            for (int k = 0; k < 7; k++) {
                int st = (em >> (14 - 2 * k)) & 3;
                if (st != 0) { sl.emeralds++; sl.emMask |= 1 << k; }
                if (st == 3) { sl.superEmeralds++; sl.emMask |= 1 << (8 + k); }
            }
            sl.lives = b[o + 8] & 0xFF;
            int e = 0x50 + i * 0x20;
            if (b.length >= e + 4)
                sl.score = (b[e] & 0xFF) << 24 | (b[e + 1] & 0xFF) << 16 | (b[e + 2] & 0xFF) << 8 | (b[e + 3] & 0xFF);
        } catch (Exception ignored) {
        }
    }

    // ---------------------------------------------------------------- delete / copy (only while no game runs)
    public static void delete(Context c, GameDef g, int slot) {
        try {
            if (g.isCd()) {
                CdSlots.read(cdDir(c)).delete(slot + 1);
            } else if (g.isMania()) {
                int bank = encoreBank(c, slot);
                if (bank >= 0 && maniaUsed(c, 10 + bank)) writeManiaRecord(c, 10 + bank, new byte[0x400]); // frees the bank
                else writeManiaRecord(c, slot, new byte[0x400]);
            } else if (g.isAir()) {
                AirSlotFile.clear(airSlots(c, g.id), slot);
                S3kSlots.clearOwnerIf(metaDir(c), slot, g.id);
            } else {
                writeRsdkRecord(c, g.id, slot, new byte[32]);
            }
        } catch (Exception ignored) {
        }
        new File(metaDir(c), g.id + "-" + slot + ".json").delete();
        new File(thumbDir(c), g.id + "-" + slot + ".png").delete();
    }

    public static void copy(Context c, GameDef g, int from, int to) {
        try {
            if (g.isCd()) {
                CdSlots.read(cdDir(c)).copy(from + 1, to + 1);
            } else if (g.isMania()) {
                byte[] d = maniaRecord(c, from);
                if (d != null) writeManiaRecord(c, to, d);
            } else if (g.isAir()) {
                File f = airSlots(c, g.id);
                byte[] d = AirSlotFile.read(f, from);
                if (d != null && S3kSlots.canPlace(airDir(c), metaDir(c), g.id, -1, to)) {
                    String old = S3kSlots.owner(metaDir(c), to);
                    if (old != null && !old.equals(g.id)) // the save in that place is replaced: a cartridge of its own
                        S3kSlots.clearPlace(airDir(c), metaDir(c), thumbDir(c), old, to);
                    AirSlotFile.write(f, to, d);
                    S3kSlots.setOwner(metaDir(c), to, g.id);
                }
            } else {
                byte[] d = rsdkRecord(c, g.id, from);
                if (d != null) writeRsdkRecord(c, g.id, to, d);
            }
            File m = new File(metaDir(c), g.id + "-" + from + ".json");
            if (m.isFile()) Files.copy(m.toPath(), new File(metaDir(c), g.id + "-" + to + ".json").toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            File t = new File(thumbDir(c), g.id + "-" + from + ".png");
            if (t.isFile()) Files.copy(t.toPath(), new File(t.getParentFile(), g.id + "-" + to + ".png").toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception ignored) {
        }
    }

    // ---------------------------------------------------------------- the menu's own record per slot
    public static File metaDir(Context c) {
        File d = new File(Scope.files(c), "meta");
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

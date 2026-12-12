// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.mania;

import android.content.Context;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import dev.awkto.sonic123.menu.MenuPrefs;
import dev.awkto.sonic123.menu.Slots;

/**
 * Sonic Mania's folder in the app (files/mania/): the player's Data.rsdk, the engine's Settings.ini, the game's own save files
 * (SaveData.bin and the rest the engine writes there). ManiaActivity hands the engine this folder for every file it opens.
 */
public final class ManiaFiles {
    private ManiaFiles() {}

    /** files/mania/, or the launcher's own files/launchers/mania/mania/ (its saves and settings, a link to the one Data.rsdk) in a scoped context */
    public static File dir(Context c) {
        return Slots.engineDir(c, "mania");
    }

    public static File dataFile(Context c) {
        return new File(dir(c), "Data.rsdk");
    }

    public static boolean hasData(Context c) {
        File f = dataFile(c);
        return f.isFile() && f.length() > 1024 * 1024;
    }

    /**
     * Settings.ini before the engine reads it: the zoom (lines shown) and Plus content (plusContent): on only when the player
     * turned it on for a Data.rsdk with Plus content (asked at the import, off by default). The engine is built with
     * RETRO_DISABLE_PLUS=ON, which in RSDKv5 only makes "off" the default of that switch (the decompilation licence's rule for
     * shared builds): Plus is not compiled out, the switch turns it on.
     */
    public static void prepare(Context c) {
        int zoom = Math.max(0, Math.min(2, MenuPrefs.get(c, MenuPrefs.ZOOM)));
        setIni(c, "Video", "pixHeight", String.valueOf(MenuPrefs.MANIA_ZOOM_LINES[zoom]));
        setIni(c, "Game", "plusContent", plusOn(c) ? "y" : "n");
        // music / SFX volume of all games (P11; the start value, TODO: live JNI setters): 100% is Mania's own default levels
        if (MenuPrefs.volumeSet(c, MenuPrefs.MUSIC_VOLUME))
            setIni(c, "Audio", "streamVolume", String.format(java.util.Locale.ROOT, "%.3f", 0.8 * MenuPrefs.volume(c, MenuPrefs.MUSIC_VOLUME) / 100));
        if (MenuPrefs.volumeSet(c, MenuPrefs.SFX_VOLUME))
            setIni(c, "Audio", "sfxVolume", String.format(java.util.Locale.ROOT, "%.3f", MenuPrefs.volume(c, MenuPrefs.SFX_VOLUME) / 100.0));
    }

    /** Plus content in the game: the player's choice, and only for a Data.rsdk that has it */
    public static boolean plusOn(Context c) {
        return MenuPrefs.getInt(c, MenuPrefs.MANIA_PLUS_KEY, 0) == 1 && hasData(c) && isPlusPack(dataFile(c));
    }

    /**
     * Does this RSDKv5 Data.rsdk carry Sonic Mania Plus content? Told by its contents: Plus packs have Mighty's sprites
     * (Data/Sprites/Players/Mighty.bin). The pack's file table lists each file by the MD5 of its lower-case path, stored as
     * four 32-bit words with their bytes swapped (RSDKv5 Reader.cpp): header "RSDKv5", u16 file count, then 24 bytes a file.
     */
    public static boolean isPlusPack(File f) {
        try (java.io.DataInputStream in = new java.io.DataInputStream(new java.io.BufferedInputStream(new java.io.FileInputStream(f)))) {
            byte[] magic = new byte[6];
            in.readFully(magic);
            if (!new String(magic, StandardCharsets.US_ASCII).equals("RSDKv5")) return false;
            int count = in.readUnsignedByte() | in.readUnsignedByte() << 8;
            byte[] md5 = java.security.MessageDigest.getInstance("MD5").digest("data/sprites/players/mighty.bin".getBytes(StandardCharsets.US_ASCII));
            byte[] want = new byte[16];
            for (int i = 0; i < 16; i++) want[i] = md5[(i & ~3) + 3 - (i & 3)];
            byte[] e = new byte[24];
            for (int i = 0; i < count; i++) {
                in.readFully(e);
                boolean same = true;
                for (int k = 0; k < 16 && same; k++) same = e[k] == want[k];
                if (same) return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    /** the game's own save file (Mania Mode slots 0-7: 0x400 bytes each; Encore's after them) */
    public static File saveFile(Context c) {
        return new File(dir(c), "SaveData.bin");
    }

    /**
     * Ask the game to start a Mania Mode slot at once (Mania Mobile's direct start: DirectStart.bin
     * in the game folder, used once): slot 0-7 or -1 = no save, a new game with a character (0 Sonic & Tails, 1 Sonic,
     * 2 Tails, 3 Knuckles, 4 Mighty, 5 Ray), a finished slot's zone (-1 = its own). null = no request (the title and menus).
     */
    /** DirectStart.bin version 2 (Mania Mobile wave2-mania; README): reserved[0] = mode 0 Mania / 1 Encore (+ the Encore bank 0-7
     *  in bits 8-15), reserved[1] = the setup word. Off until the pinned engine reads it: an older engine ignores a v2 file. */
    public static final boolean DIRECTSTART_V2 = true;

    /** req: slot, new game, character, zone, mode, setup word (EngineStart.Launch.mania) */
    public static void requestFull(Context c, int[] req) {
        if (!DIRECTSTART_V2 || req == null || req.length < 6 || (req[4] == 0 && req[5] == 0)) {
            request(c, req == null ? null : java.util.Arrays.copyOf(req, 4));
            return;
        }
        File f = new File(dir(c), "DirectStart.bin");
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(32).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        int mode = req[4] & 0xFF | (req[4] == 1 ? Math.max(0, req[0]) << 8 : 0);
        b.putInt(0x54525344).putInt(2).putInt(req[0]).putInt(req[1]).putInt(req[2]).putInt(req[3]).putInt(mode).putInt(req[5]);
        try {
            Files.write(f.toPath(), b.array());
        } catch (Exception e) {
            android.util.Log.w("sonic123", "mania: DirectStart.bin v2", e);
        }
    }

    /** this slot's jump volume (percent of the sound effect volume) for the next run: Settings.ini [Audio] jumpVolume */
    public static void setJumpVolume(Context c, int pct) {
        setIni(c, "Audio", "jumpVolume", String.valueOf(pct));
    }

    public static void request(Context c, int[] req) {
        File f = new File(dir(c), "DirectStart.bin");
        if (req == null) {
            f.delete();
            return;
        }
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(32).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.putInt(0x54525344).putInt(1).putInt(req[0]).putInt(req[1]).putInt(req[2]).putInt(req[3]).putInt(0).putInt(0);
        try {
            Files.write(f.toPath(), b.array());
        } catch (Exception e) {
            android.util.Log.w("sonic123", "mania: DirectStart.bin", e);
        }
    }

    /** one key in Settings.ini: replaced where it is, else added to its section (made if missing) */
    static void setIni(Context c, String section, String key, String value) {
        File ini = new File(dir(c), "Settings.ini");
        String line = key + "=" + value;
        try {
            String s = ini.isFile() ? new String(Files.readAllBytes(ini.toPath()), StandardCharsets.UTF_8) : "";
            if (s.matches("(?s).*(^|\n)" + key + "=[^\n]*.*"))
                s = s.replaceAll("(^|\n)" + key + "=[^\n]*", "$1" + line);
            else if (s.contains("[" + section + "]"))
                s = s.replaceFirst("\\[" + section + "\\][^\n]*\n?", "[" + section + "]\n" + line + "\n");
            else
                s = s + (s.isEmpty() || s.endsWith("\n") ? "" : "\n") + "[" + section + "]\n" + line + "\n";
            Files.write(ini.toPath(), s.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            android.util.Log.w("sonic123", "mania: Settings.ini", e);
        }
    }
}

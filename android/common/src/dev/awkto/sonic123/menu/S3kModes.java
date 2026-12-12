// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * The Sonic 3 &amp; Knuckles launcher's games (games/s3k): every save slot plays one of the three A.I.R. cartridges, its "mode"
 * (s3 = Sonic 3 alone, sk = Sonic &amp; Knuckles alone, s3k = Sonic 3 &amp; Knuckles). The mode of a slot is the owner of its place in
 * the launcher's own slot map (S3kSlots, files/launchers/s3k/meta/s3k-slots.json); the record is in that cartridge's slot file.
 * The menu's options pick which games it offers and which title it shows. Plain Java (host tests).
 */
public final class S3kModes {
    /** the order of the title carousel, the GAME row and the Options switches */
    public static final String[] IDS = { "s3", "sk", "s3k" };
    /** the title setting: a carousel over the enabled games, or one id of IDS */
    public static final String TITLE_ALL = "all";

    private S3kModes() {}

    public static int index(String mode) {
        for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(mode)) return i;
        return -1;
    }

    /** the stored switches (s3, sk, s3k) made valid: at least one game stays on (none: Sonic 3 &amp; Knuckles) */
    public static boolean[] normalise(boolean[] on) {
        boolean[] r = new boolean[3];
        boolean any = false;
        for (int i = 0; i < 3; i++) any |= r[i] = on != null && i < on.length && on[i];
        if (!any) r[2] = true;
        return r;
    }

    /** the enabled games, in IDS order */
    public static List<String> enabled(boolean[] on) {
        boolean[] n = normalise(on);
        List<String> l = new ArrayList<>();
        for (int i = 0; i < 3; i++) if (n[i]) l.add(IDS[i]);
        return l;
    }

    public static boolean isOn(boolean[] on, String mode) {
        int i = index(mode);
        return i >= 0 && normalise(on)[i];
    }

    /** can the switch of a game be turned off: not the last one that is on */
    public static boolean canTurnOff(boolean[] on, String mode) {
        return !isOn(on, mode) || enabled(on).size() > 1;
    }

    /** the title screens the menu shows: all enabled games ("all"), or the fixed one; a fixed game that is off falls back to the first enabled */
    public static List<String> titles(boolean[] on, String titlePref) {
        List<String> en = enabled(on);
        if (titlePref == null || TITLE_ALL.equals(titlePref) || index(titlePref) < 0) return en;
        List<String> one = new ArrayList<>();
        one.add(en.contains(titlePref) ? titlePref : en.get(0));
        return one;
    }

    /** arrows and dots on the title: only when it swipes between more than one */
    public static boolean carousel(boolean[] on, String titlePref) { return titles(on, titlePref).size() > 1; }

    /** the games a new slot can play */
    public static List<String> newGameModes(boolean[] on) { return enabled(on); }

    /** the GAME row of a new game: hidden when there is only one game to pick */
    public static boolean gameRow(boolean[] on) { return enabled(on).size() > 1; }

    /** the game preselected for a new slot: the title shown (when it is on), else the first enabled */
    public static String preselect(boolean[] on, String shownTitle) {
        List<String> en = enabled(on);
        return en.contains(shownTitle) ? shownTitle : en.get(0);
    }

    // ---------------------------------------------------------------- the engine
    /** A.I.R.'s cartridge for a mode (the -s123game= value and the slot file): the mode itself, anything else is Sonic 3 &amp; Knuckles */
    public static String engineGame(String mode) { return index(mode) >= 0 ? mode : "s3k"; }

    /** A.I.R.'s data select zone a new game starts in: Sonic &amp; Knuckles from Mushroom Hill (6), the others the game's first (-1) */
    public static int startZone(String mode) { return "sk".equals(mode) ? 6 : -1; }

    /** Tails can play in the mode (not in Sonic &amp; Knuckles alone) */
    public static boolean tails(String mode) { return !"sk".equals(mode); }

    /** Knuckles can play in the mode (not in Sonic 3 alone) */
    public static boolean knuckles(String mode) { return !"s3".equals(mode); }

    /** the page's character (st, sonic, tails, knuckles) the mode really plays: one the mode has no room for becomes Sonic. The choice itself is kept, so going back to a mode that has him brings him back. */
    public static String effectiveLead(String mode, String lead) {
        if (("st".equals(lead) || "tails".equals(lead)) && !tails(mode)) return "sonic";
        if ("knuckles".equals(lead) && !knuckles(mode)) return "sonic";
        return lead == null ? "sonic" : lead;
    }

    /** A.I.R.'s character value (0 Sonic &amp; Tails, 1 Sonic, 2 Tails, 3 Knuckles) of the page's choice in a mode */
    public static int engineChar(String mode, String lead) {
        switch (effectiveLead(mode, lead)) {
            case "st": return 0;
            case "tails": return 2;
            case "knuckles": return 3;
            default: return 1;
        }
    }

    /** the page's character id of A.I.R.'s value (Knuckles &amp; Tails shows as Knuckles) */
    public static String pageChar(int engine) {
        switch (engine) {
            case 0: return "st";
            case 2: return "tails";
            case 3:
            case 4: return "knuckles";
            default: return "sonic";
        }
    }

    // ---------------------------------------------------------------- the slots
    /** the mode a slot plays (null: empty) */
    public static String slotMode(File metaDir, int slot) { return S3kSlots.owner(metaDir, slot); }

    /** a new game of a mode in a slot: a save of another game there is cleared (its record, meta, thumbnail), the place now plays this mode */
    public static void claim(File airDir, File metaDir, File thumbDir, int slot, String mode) {
        for (String v : S3kSlots.VARIANTS) if (!v.equals(mode)) {
            if (AirSlotFile.used(AirSlotFile.file(airDir, v), slot)) S3kSlots.clearPlace(airDir, metaDir, thumbDir, v, slot);
        }
        S3kSlots.clearPlace(airDir, metaDir, thumbDir, mode, slot);
        S3kSlots.setOwner(metaDir, slot, mode);
    }

    /** a deleted slot: the record of its game and the slot's mode */
    public static void delete(File airDir, File metaDir, File thumbDir, int slot) {
        String m = S3kSlots.owner(metaDir, slot);
        if (m != null) S3kSlots.clearPlace(airDir, metaDir, thumbDir, m, slot);
        S3kSlots.clearOwner(metaDir, slot);
    }

    /** the engine arguments of a new game (see EngineStart.newGame): the slot's own cartridge, character and start zone */
    public static EngineStart.Launch newGame(SlotConfig sc, int slot, String mode, String lead) {
        sc.mode = engineGame(mode);
        sc.character = engineChar(mode, lead);
        return EngineStart.newGame(sc, slot, startZone(mode), null);
    }
}

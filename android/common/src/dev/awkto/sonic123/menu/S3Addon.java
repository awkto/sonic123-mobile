// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import java.io.File;

/**
 * The "&amp; Knuckles" add-on of the standalone Sonic 3 app: a switch in its Settings (off by default) that swaps the plain Sonic 3 menu
 * for the Sonic 3 &amp; Knuckles one (games/s3k: a title carousel over Sonic 3, Sonic &amp; Knuckles and Sonic 3 &amp; Knuckles, a game per
 * save slot). Both menus use the app's one save folder: A.I.R. keeps a slot file per cartridge (s3, sk, s3k) and the slot map
 * ({@link S3kSlots}) says which cartridge plays each place. This class holds the plain-Java rules (host tested):
 * <ul>
 * <li>what turning it on needs ({@link #check}) and what to tell the player when it is missing;</li>
 * <li>a save made before there was a map is a Sonic 3 save ({@link #adoptS3});</li>
 * <li>with the add-on off, the Sonic 3 menu shows a place that holds an S&amp;K or S3&amp;K save as locked: it cannot be played, replaced
 * or deleted from there ({@link #lockedMode}). Nothing is ever deleted by switching.</li>
 * </ul>
 */
public final class S3Addon {
    /** what the add-on needs that may be missing */
    public enum Need { NONE, ROM, ART, PAUSE_ART }

    private S3Addon() {}

    /**
     * What is missing before the add-on can be on. It needs the Sonic 3 &amp; Knuckles ROM the app already holds (the one file has Sonic 3,
     * Sonic &amp; Knuckles and the lock-on) and the menu pictures cut from it: the S3K menu's, and the Sonic &amp; Knuckles pause page's.
     */
    public static Need check(boolean romFile, boolean menuArtOk, boolean pauseArtOk) {
        if (!romFile) return Need.ROM;
        if (!menuArtOk) return Need.ART;
        if (!pauseArtOk) return Need.PAUSE_ART;
        return Need.NONE;
    }

    /** the message of a missing need (a dialog on the page), null when nothing is missing */
    public static String message(Need n) {
        switch (n) {
            case ROM:
                return "The add-on needs your Sonic 3 & Knuckles ROM (Sonic_Knuckles_wSonic3.bin, 4 MB). Import it first.";
            case ART:
            case PAUSE_ART:
                return "The Sonic & Knuckles pictures could not be made from your ROM. It has to be the combined Sonic 3 & Knuckles ROM "
                        + "(Sonic_Knuckles_wSonic3.bin, 4 MB), the one Sonic 3 already uses. Import it again and retry.";
            default:
                return null;
        }
    }

    /** the add-on's own cartridges: the saves of these are locked while it is off */
    public static boolean isAddonMode(String mode) { return "sk".equals(mode) || "s3k".equals(mode); }

    /**
     * The cartridge ("sk" or "s3k") whose save plays place i, null when the place is free or holds a Sonic 3 save. A place that the slot map
     * gives to an add-on cartridge but whose record is empty is free (nothing to protect).
     */
    public static String lockedMode(File airDir, File metaDir, int place) {
        String o = S3kSlots.owner(metaDir, place);
        if (!isAddonMode(o)) return null;
        return AirSlotFile.used(AirSlotFile.file(airDir, o), place) ? o : null;
    }

    /**
     * Saves made by the plain Sonic 3 menu before the slot map knew them: a place with a Sonic 3 record and no owner belongs to Sonic 3, so
     * the S3K menu shows it as an S3 slot. Places that have an owner are left alone. Returns how many places were claimed.
     */
    public static int adoptS3(File airDir, File metaDir) {
        File f = AirSlotFile.file(airDir, "s3");
        int n = 0;
        for (int i = 0; i < AirSlotFile.PLACES; i++) {
            if (S3kSlots.owner(metaDir, i) != null || !AirSlotFile.used(f, i)) continue;
            S3kSlots.setOwner(metaDir, i, "s3");
            n++;
        }
        return n;
    }
}

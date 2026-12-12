// SPDX-License-Identifier: MIT
package dev.awkto.sonicknuckles;

import android.content.Context;

import java.io.File;

/** where things live: the ROM (A.I.R. looks for it in the app's external files dir) and the pictures cut from it */
final class SkPaths {
    static final int ART_VERSION = 1;
    static final String GAME = "sk";

    private SkPaths() {}

    static File rom(Context c) {
        File ext = c.getExternalFilesDir(null);
        return new File(ext != null ? ext : c.getFilesDir(), "Sonic_Knuckles_wSonic3.bin");
    }

    static File art(Context c) { return new File(c.getFilesDir(), "skart"); }

    /** the pictures match this ROM file and this version of the extractor */
    static String stamp(Context c) {
        File r = rom(c);
        return "v" + ART_VERSION + " " + r.length() + " " + r.lastModified();
    }

    static boolean artReady(Context c) {
        File s = new File(art(c), "stamp");
        try {
            return rom(c).isFile() && s.isFile() && new String(java.nio.file.Files.readAllBytes(s.toPath())).equals(stamp(c));
        } catch (Exception e) {
            return false;
        }
    }
}

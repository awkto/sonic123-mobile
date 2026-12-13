// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.sk;

import android.content.Context;

import java.io.File;

/** where things live: the ROM (A.I.R. looks for it in the app's external files dir) and the pictures cut from it */
public final class SkPaths {
    /** the host app's environment, installed by its Application in every process */
    private static MenuEnv env;

    static final int ART_VERSION = 2; // 2: tv-new (the original NEW slot screen)
    static final String GAME = "sk";

    private SkPaths() {}

    public static void install(MenuEnv e) { env = e; }

    public static MenuEnv env() { return env; }

    public static File rom(Context c) { return env.rom(c); }

    public static File art(Context c) { return env.artDir(c); }

    /** the pictures match this ROM file and this version of the extractor */
    public static String stamp(Context c) {
        File r = rom(c);
        return "v" + ART_VERSION + " " + r.length() + " " + r.lastModified();
    }

    /** cut the S&amp;K menu pictures when they are not there yet (worker thread): another menu that uses the S&amp;K pause page (games/s3k) calls this; null = ready, else a message */
    public static synchronized String ensureArt(Context c) { return artReady(c) ? null : ArtBuilder.build(c); }

    public static boolean artReady(Context c) {
        File s = new File(art(c), "stamp");
        try {
            return rom(c).isFile() && s.isFile() && new String(java.nio.file.Files.readAllBytes(s.toPath())).equals(stamp(c));
        } catch (Exception e) {
            return false;
        }
    }
}

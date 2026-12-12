// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games.s1;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import dev.awkto.sonic123.rsdk4art.Rsdk4Art;

/**
 * The menu's pictures: cut at runtime from the player's own Sonic 1 Data.rsdk by Rsdk4Art and cached as PNG files (plus sizes.js, fonts.js
 * and anims.js) in the env's art folder, served to the page as assets/&lt;name&gt;. Nothing of the game is in the APK. The cache is made again
 * when Data.rsdk changes (its size and time are in the stamp) or the extraction does (VERSION).
 */
public final class ArtStore {
    private static final String TAG = "sonic1";
    private static final int VERSION = 1;
    /** about how many pictures the extraction writes (for the progress bar) */
    public static final int TOTAL = 121;
    private static volatile int done;

    private ArtStore() {}

    public static File dir(Context c) { return MenuEnv.get().artDir(c); }

    public static File data(Context c) { return MenuEnv.get().data(c); }

    public static int progress() { return done; }

    private static String stamp(File f) { return VERSION + ":" + f.length() + ":" + f.lastModified(); }

    /** the cache matches the Data.rsdk there now */
    public static boolean ready(Context c) {
        File f = data(c), ok = new File(dir(c), ".ok");
        if (!f.isFile() || !ok.isFile()) return false;
        try {
            return stamp(f).equals(new String(Files.readAllBytes(ok.toPath()), StandardCharsets.UTF_8));
        } catch (IOException e) {
            return false;
        }
    }

    /** extract everything (worker thread, needs a few hundred MB for the level map: the app asks for the large heap); true when the art is there afterwards */
    public static synchronized boolean extract(Context c) {
        if (ready(c)) return true;
        long t0 = System.currentTimeMillis();
        File src = data(c);
        File out = new File(dir(c).getPath() + ".tmp");
        done = 0;
        try {
            deleteTree(out);
            out.mkdirs();
            List<String> problems = Rsdk4Art.extract(src, out, Rsdk4Art.Game.S1, (name, n) -> done = n);
            if (!problems.isEmpty()) Log.w(TAG, "art: " + problems);
            if (!new File(out, "sizes.js").isFile()) throw new IOException("no sizes.js");
            try (FileOutputStream f = new FileOutputStream(new File(out, ".ok"))) {
                f.write(stamp(src).getBytes(StandardCharsets.UTF_8));
            }
            File dst = dir(c);
            deleteTree(dst);
            dst.getParentFile().mkdirs();
            if (!out.renameTo(dst)) throw new IOException("could not move the art into place");
            Log.i(TAG, "art extracted in " + (System.currentTimeMillis() - t0) + " ms");
            return true;
        } catch (Throwable e) { // an OutOfMemoryError on a small heap too: the menu then shows its message and the game itself still works
            Log.w(TAG, "art extraction failed", e);
            deleteTree(out);
            return false;
        }
    }

    public static void forget(Context c) { deleteTree(dir(c)); }

    static void deleteTree(File f) {
        File[] l = f.listFiles();
        if (l != null) for (File x : l) deleteTree(x);
        f.delete();
    }
}

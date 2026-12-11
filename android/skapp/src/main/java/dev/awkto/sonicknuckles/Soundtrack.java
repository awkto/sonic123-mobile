// SPDX-License-Identifier: MIT
package dev.awkto.sonicknuckles;

import android.content.Context;
import android.content.Intent;

import java.io.File;

/**
 * Sonic 3 A.I.R.'s remastered soundtrack (#37), downloaded from the app's Extras tab (a card with its state; the Games tab
 * shows the progress on the A.I.R. cards while a download runs). The APK leaves it out (since 1.0.0-beta6).
 *
 * It goes where A.I.R.'s own download (Options > Audio) puts it and where A.I.R. loads it at its next start: the app's external
 * files dir + data/audioremaster.bin (one file, no copy). SoundtrackService downloads it (fastest of upstream and the build's
 * mirrors, resumable, verified) into a ".part" file next to it and renames it once verified, so a game started meanwhile never
 * sees half a package. The engine switches to the remastered soundtrack by itself once the package is there, unless the
 * player picked the original one in A.I.R.'s options (ConfigurationImpl::mSonic123SoundtrackAuto).
 */
public final class Soundtrack {
    /** A.I.R.'s own source (RemasteredMusicDownload) */
    static final String URL = "https://sonic3air.org/download/audioremaster.bin";
    static final String SIZE_TEXT = "132 MB";

    public static final int NONE = 0, RUNNING = 1, DONE = 2, FAILED = 3;

    /** state and progress (bytes) */
    public static final class Status {
        public int state;
        public long bytes, total = SoundtrackService.SIZE;

        public int percent() {
            return total > 0 ? (int) Math.min(100, bytes * 100 / total) : 0;
        }
    }

    private Soundtrack() {}

    /** data/audioremaster.bin in the external files dir: what A.I.R. loads ("data/audioremaster.bin" under its app data path) */
    public static File file(Context c) {
        return new File(c.getExternalFilesDir(null), "data/audioremaster.bin");
    }

    public static boolean present(Context c) {
        return file(c).isFile();
    }

    /** start the download (nothing if one runs or the soundtrack is there) */
    public static void start(Context c) {
        forgetLegacy(c);
        if (SoundtrackService.running || present(c)) return;
        SoundtrackService.start(c);
    }

    /** stop a running download and delete the soundtrack (the game plays its original music from its next start) */
    public static void delete(Context c) {
        forgetLegacy(c);
        if (SoundtrackService.running) {
            SoundtrackService.cancel = true;
            c.stopService(new Intent(c, SoundtrackService.class));
        }
        SoundtrackService.result = 0;
        new File(c.getExternalFilesDir(null), "data/audioremaster.bin.part").delete();
        file(c).delete();
    }

    /** 1.0.0-beta7 used Android's download manager (prefs "soundtrack", key "id"): stop such a job, it is never moved in place now */
    private static void forgetLegacy(Context c) {
        android.content.SharedPreferences p = c.getSharedPreferences("soundtrack", Context.MODE_PRIVATE);
        long id = p.getLong("id", -1);
        if (id < 0) return;
        try {
            ((android.app.DownloadManager) c.getSystemService(Context.DOWNLOAD_SERVICE)).remove(id);
        } catch (Exception ignored) {
        }
        p.edit().remove("id").commit();
    }

    public static Status status(Context c) {
        Status s = new Status();
        if (SoundtrackService.running) {
            s.state = RUNNING;
            s.bytes = SoundtrackService.bytes;
        } else if (file(c).isFile()) {
            s.state = DONE;
            s.bytes = s.total = file(c).length();
        } else {
            s.state = SoundtrackService.result == 2 ? FAILED : NONE;
        }
        return s;
    }
}

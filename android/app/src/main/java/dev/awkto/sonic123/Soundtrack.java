// SPDX-License-Identifier: MIT
package dev.awkto.sonic123;

import android.app.DownloadManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;

import java.io.File;

/**
 * Sonic 3 A.I.R.'s remastered soundtrack (#37), downloaded from the app's Settings or the prompt before the first S3&K start.
 * The APK leaves it out (since 1.0.0-beta6). It goes where A.I.R.'s own download (Options > Audio) puts it, the same way:
 * Android's download manager, upstream's URL, the app's external files dir + data/audioremaster.bin, where A.I.R. loads it
 * at its next start (one file, no copy). The download runs into a ".part" file next to it and is renamed once complete, so
 * a game started meanwhile never sees half a package. The engine switches to the remastered soundtrack by itself once the
 * package is there, unless the player picked the original one in A.I.R.'s options (ConfigurationImpl::mSonic123SoundtrackAuto).
 */
public final class Soundtrack {
    /** the URL A.I.R.'s RemasteredMusicDownload uses */
    static final String URL = "https://sonic3air.org/download/audioremaster.bin";
    static final String SIZE_TEXT = "132 MB";

    public static final int NONE = 0, RUNNING = 1, DONE = 2, FAILED = 3;

    /** state and progress (bytes) */
    public static final class Status {
        public int state;
        public long bytes, total;

        public int percent() {
            return total > 0 ? (int) Math.min(100, bytes * 100 / total) : 0;
        }
    }

    private Soundtrack() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("soundtrack", Context.MODE_PRIVATE);
    }

    /** data/audioremaster.bin in the external files dir: what A.I.R. loads ("data/audioremaster.bin" under its app data path) */
    public static File file(Context c) {
        return new File(c.getExternalFilesDir(null), "data/audioremaster.bin");
    }

    private static File part(Context c) {
        return new File(c.getExternalFilesDir(null), "data/audioremaster.bin.part");
    }

    private static DownloadManager dm(Context c) {
        return (DownloadManager) c.getSystemService(Context.DOWNLOAD_SERVICE);
    }

    public static boolean present(Context c) {
        status(c); // a finished download is moved in place first
        return file(c).isFile();
    }

    /** start the download (nothing if one runs or the soundtrack is there) */
    public static void start(Context c) {
        Status s = status(c);
        if (s.state == RUNNING || s.state == DONE) return;
        File p = part(c);
        p.getParentFile().mkdirs();
        p.delete();
        // as A.I.R.'s GameActivity.startFileDownload
        DownloadManager.Request r = new DownloadManager.Request(Uri.parse(URL));
        r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE);
        r.setAllowedOverMetered(true);
        r.setTitle("Sonic 3 & Knuckles remastered soundtrack");
        r.setDestinationUri(Uri.fromFile(p));
        long id = dm(c).enqueue(r);
        prefs(c).edit().putLong("id", id).putBoolean("failed", false).commit();
    }

    /** stop a running download and delete the soundtrack (the game plays its original music from its next start) */
    public static void delete(Context c) {
        long id = prefs(c).getLong("id", -1);
        if (id >= 0) dm(c).remove(id);
        prefs(c).edit().remove("id").putBoolean("failed", false).commit();
        part(c).delete();
        file(c).delete();
    }

    /** the state now; a download that has finished is moved in place here */
    public static synchronized Status status(Context c) {
        Status s = new Status();
        long id = prefs(c).getLong("id", -1);
        if (id >= 0) {
            int st = -1;
            try (Cursor cu = dm(c).query(new DownloadManager.Query().setFilterById(id))) {
                if (cu != null && cu.moveToFirst()) {
                    st = cu.getInt(cu.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                    s.bytes = cu.getLong(cu.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                    s.total = cu.getLong(cu.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                }
            } catch (Exception ignored) {
            }
            if (st == DownloadManager.STATUS_SUCCESSFUL) {
                File f = file(c);
                f.delete();
                boolean ok = part(c).renameTo(f);
                prefs(c).edit().remove("id").putBoolean("failed", !ok).commit();
            } else if (st == DownloadManager.STATUS_FAILED || st == -1) {
                dm(c).remove(id);
                part(c).delete();
                prefs(c).edit().remove("id").putBoolean("failed", st == DownloadManager.STATUS_FAILED).commit();
            } else {
                s.state = RUNNING;
                return s;
            }
        }
        File f = file(c);
        if (f.isFile()) {
            s.state = DONE;
            s.bytes = s.total = f.length();
        } else {
            s.state = prefs(c).getBoolean("failed", false) ? FAILED : NONE;
        }
        return s;
    }

    /** the one-time question before the first S3&K / Sonic 3 / S&K start without the soundtrack */
    public static boolean shouldAsk(Context c) {
        if (prefs(c).getBoolean("asked", false)) return false;
        return status(c).state != RUNNING && !file(c).isFile();
    }

    public static void setAsked(Context c) {
        prefs(c).edit().putBoolean("asked", true).commit();
    }

    /** "Downloaded (132 MB)" etc. for the Settings row */
    public static String label(Status s) {
        switch (s.state) {
            case RUNNING: return "Downloading " + s.percent() + "%";
            case DONE: return "Downloaded (" + (s.bytes + 500000) / 1000000 + " MB)";
            case FAILED: return "Download failed";
            default: return "Not downloaded";
        }
    }
}

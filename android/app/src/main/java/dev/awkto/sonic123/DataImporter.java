// SPDX-License-Identifier: MIT
package dev.awkto.sonic123;

import android.app.Activity;
import android.content.res.AssetFileDescriptor;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Copies a user-picked Data.rsdk or the S3&K ROM (Storage Access Framework) into the app. A shared build never carries game
 * data; a personal build (tools/build-apk.sh PERSONAL_DATA=1, BuildConfig.PERSONAL_DATA) has the player's own five files in its
 * assets (bundled/) and installs them from there on its first start (installBundled), so no import is needed.
 */
public final class DataImporter {
    public interface Listener {
        void onProgress(int percent);
        void onDone(String error); // null on success
    }

    private DataImporter() {}

    /** the Sonic 3 & Knuckles ROM for A.I.R.: where A.I.R. keeps its copy (its app data = getExternalFilesDir) */
    public static File romFile(Activity act) {
        File ext = act.getExternalFilesDir(null);
        return new File(ext != null ? ext : act.getFilesDir(), "Sonic_Knuckles_wSonic3.bin");
    }

    public static void importAsync(Activity act, String gameId, Uri uri, Listener l) {
        new Thread(() -> {
            String err = null;
            boolean rom = "s3".equals(gameId);
            File dest = rom ? romFile(act) : "mania".equals(gameId) ? dev.awkto.sonic123.mania.ManiaFiles.dataFile(act)
                    : Games.dataFile(act, gameId);
            File tmp = new File(dest.getPath() + ".part");
            try {
                long total = -1;
                try (AssetFileDescriptor afd = act.getContentResolver().openAssetFileDescriptor(uri, "r")) {
                    if (afd != null) total = afd.getLength();
                } catch (Exception ignored) {}
                long done = 0;
                try (InputStream in = act.getContentResolver().openInputStream(uri);
                     OutputStream out = new FileOutputStream(tmp)) {
                    if (in == null) throw new Exception("Could not open the file.");
                    byte[] buf = new byte[1 << 20];
                    int n, lastPct = -1;
                    boolean first = true;
                    while ((n = in.read(buf)) > 0) {
                        // the first 64 KB in one piece (a provider may return short reads): the checks below look at the head
                        while (first && n < 65536) {
                            int m = in.read(buf, n, buf.length - n);
                            if (m <= 0) break;
                            n += m;
                        }
                        if (first && rom) {
                            first = false;
                        } else if (first) {
                            first = false;
                            // by content, not by name: RSDKv4 packs (Sonic 1 / 2) start with "RSDKvB", RSDKv5 packs (Sonic
                            // Mania) with "RSDKv5"; Sonic CD's RSDKv3 pack has no magic, only its folder table (isRsdkV3Pack)
                            String magic = n >= 6 ? new String(buf, 0, 6, "US-ASCII") : "";
                            boolean v4 = magic.equals("RSDKvB"), v5 = magic.equals("RSDKv5");
                            boolean v3 = !v4 && !v5 && isRsdkV3Pack(buf, n);
                            String other = v4 ? "That is Sonic 1 / 2 data: import it on its own row."
                                    : v3 ? "That is Sonic CD's Data.rsdk: import it on the Sonic CD row."
                                    : v5 ? "That is Sonic Mania's Data.rsdk: import it on the Sonic Mania row." : null;
                            if ("mania".equals(gameId) && !v5)
                                throw new Exception(other != null ? other : "That is not Sonic Mania's Data.rsdk.");
                            if ("cd".equals(gameId) && !v3)
                                throw new Exception(other != null ? other : "That is not Sonic CD's Data.rsdk (the 2011 game).");
                            if (!"cd".equals(gameId) && !"mania".equals(gameId) && !v4)
                                throw new Exception(other != null ? other : "That is not an RSDKv4 Data.rsdk (Sonic 1 / Sonic 2, 2013).");
                        }
                        out.write(buf, 0, n);
                        done += n;
                        if (total > 0) {
                            int pct = (int) (done * 100 / total);
                            if (pct != lastPct) {
                                lastPct = pct;
                                final int p = pct;
                                act.runOnUiThread(() -> l.onProgress(p));
                            }
                        }
                    }
                }
                if (rom && done != 4L * 1024 * 1024)
                    throw new Exception("That is not the Sonic 3 & Knuckles ROM (Sonic_Knuckles_wSonic3.bin, 4 MB).");
                if (!rom && done < 4L * 1024 * 1024) throw new Exception("That file is too small to be a game's Data.rsdk.");
                if (dest.exists() && !dest.delete()) throw new Exception("Could not replace the old Data.rsdk.");
                if (!tmp.renameTo(dest)) throw new Exception("Could not move the copied file into place.");
            } catch (Exception e) {
                tmp.delete();
                err = e.getMessage() != null ? e.getMessage() : e.toString();
            }
            final String fErr = err;
            act.runOnUiThread(() -> l.onDone(fErr));
        }).start();
    }

    /**
     * Sonic CD's RSDKv3 data pack (2011 release), which has no magic: a u32 header size and a u16 folder count, then per folder
     * a length byte, the name xor-ed with (0xFF - length) and a u32 offset. The folder table must fill the header exactly and
     * every folder name starts with "Data/" (CdArt.Pack reads the same table). head = the file's first bytes (the table is a
     * few KB; a short head that cuts it off is not a pack).
     */
    static boolean isRsdkV3Pack(byte[] head, int n) {
        if (n < 6) return false;
        long hs = (head[0] & 0xFFL) | (head[1] & 0xFFL) << 8 | (head[2] & 0xFFL) << 16 | (head[3] & 0xFFL) << 24;
        int dc = (head[4] & 0xFF) | (head[5] & 0xFF) << 8;
        if (hs < 12 || hs > n || dc < 1 || dc > 4096) return false;
        int p = 6;
        for (int i = 0; i < dc; i++) {
            if (p >= hs) return false;
            int len = head[p++] & 0xFF;
            if (len < 5 || p + len + 4 > hs) return false;
            byte[] want = { 'D', 'a', 't', 'a', '/' };
            for (int k = 0; k < 5; k++) if (((head[p + k] ^ (0xFF - len)) & 0xFF) != want[k]) return false;
            p += len + 4;
        }
        return p == hs;
    }

    /** a personal build's bundled data: asset name, game id */
    private static final String[][] BUNDLED = { { "bundled/s1/Data.rsdk", "s1" }, { "bundled/s2/Data.rsdk", "s2" },
        { "bundled/s3/Sonic_Knuckles_wSonic3.bin", "s3" }, { "bundled/cd/Data.rsdk", "cd" }, { "bundled/mania/Data.rsdk", "mania" } };

    private static File bundledTarget(Activity act, String id) {
        if ("mania".equals(id)) return dev.awkto.sonic123.mania.ManiaFiles.dataFile(act);
        return "s3".equals(id) ? romFile(act) : Games.dataFile(act, id);
    }

    /** a personal build: is any bundled file not installed yet (missing, or of another size than the APK's)? */
    public static boolean bundledPending(Activity act) {
        if (!BuildConfig.PERSONAL_DATA) return false;
        for (String[] b : BUNDLED) {
            long len = assetLength(act, b[0]);
            if (len > 0 && bundledTarget(act, b[1]).length() != len) return true;
        }
        return false;
    }

    private static long assetLength(Activity act, String name) {
        try (AssetFileDescriptor fd = act.getAssets().openFd(name)) {
            return fd.getLength(); // stored uncompressed (noCompress rsdk / bin)
        } catch (Exception e) {
            return -1;
        }
    }

    /** copies the bundled files that are not installed yet (a new or replaced file only; saves and art stay); listener on the UI thread */
    public static void installBundled(Activity act, Listener l) {
        new Thread(() -> {
            String err = null;
            try {
                long total = 0, done = 0;
                for (String[] b : BUNDLED) {
                    long len = assetLength(act, b[0]);
                    if (len > 0 && bundledTarget(act, b[1]).length() != len) total += len;
                }
                int lastPct = -1;
                for (String[] b : BUNDLED) {
                    long len = assetLength(act, b[0]);
                    File dest = bundledTarget(act, b[1]);
                    if (len <= 0 || dest.length() == len) continue;
                    File tmp = new File(dest.getPath() + ".part");
                    tmp.getParentFile().mkdirs();
                    try (InputStream in = act.getAssets().open(b[0]); OutputStream out = new FileOutputStream(tmp)) {
                        byte[] buf = new byte[1 << 20];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            out.write(buf, 0, n);
                            done += n;
                            int pct = total > 0 ? (int) (done * 100 / total) : 0;
                            if (pct != lastPct) {
                                lastPct = pct;
                                final int p = pct;
                                act.runOnUiThread(() -> l.onProgress(p));
                            }
                        }
                    }
                    if (dest.exists() && !dest.delete()) throw new Exception("Could not replace " + dest.getName());
                    if (!tmp.renameTo(dest)) throw new Exception("Could not move " + dest.getName() + " into place");
                    android.util.Log.i("sonic123", "bundled data installed: " + b[1] + " (" + len + " bytes)");
                }
            } catch (Exception e) {
                err = e.getMessage() != null ? e.getMessage() : e.toString();
            }
            final String fErr = err;
            act.runOnUiThread(() -> l.onDone(fErr));
        }).start();
    }
}

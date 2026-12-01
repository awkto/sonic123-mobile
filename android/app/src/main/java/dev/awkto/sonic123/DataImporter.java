// SPDX-License-Identifier: MIT
package dev.awkto.sonic123;

import android.app.Activity;
import android.content.res.AssetFileDescriptor;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/** Copies a user-picked Data.rsdk (Storage Access Framework) into a game's folder. Game data is never bundled. */
public final class DataImporter {
    public interface Listener {
        void onProgress(int percent);
        void onDone(String error); // null on success
    }

    private DataImporter() {}

    public static void importAsync(Activity act, String gameId, Uri uri, Listener l) {
        new Thread(() -> {
            String err = null;
            File dest = Games.dataFile(act, gameId);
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
                        if (first) {
                            first = false;
                            // RSDKv4 data packs start with "RSDKvB" (v3 has no magic, v5 is "RSDKv5")
                            if (n < 6 || !new String(buf, 0, 6, "US-ASCII").equals("RSDKvB"))
                                throw new Exception("That is not an RSDKv4 Data.rsdk (Sonic 1 / Sonic 2, 2013).");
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
                if (done < 4L * 1024 * 1024) throw new Exception("That file is too small to be a game's Data.rsdk.");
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
}

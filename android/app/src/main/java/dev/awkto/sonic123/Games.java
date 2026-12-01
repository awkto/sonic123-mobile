// SPDX-License-Identifier: MIT
package dev.awkto.sonic123;

import android.content.Context;

import java.io.File;

/** The games this app runs on the RSDKv4 engine. Each has its own folder (Data.rsdk, settings.ini, saves). */
public final class Games {
    private Games() {}

    public static final String[] IDS = { "s1", "s2" };
    public static final String[] TITLES = { "Sonic the Hedgehog", "Sonic the Hedgehog 2" };

    public static int index(String id) {
        for (int i = 0; i < IDS.length; i++)
            if (IDS[i].equals(id)) return i;
        return -1;
    }

    /** files/<id>/ in app-specific storage (the engine's gamePath, see RsdkActivity.getBasePath) */
    public static File dir(Context c, String id) {
        File d = new File(c.getFilesDir(), id);
        d.mkdirs();
        return d;
    }

    public static File dataFile(Context c, String id) {
        return new File(dir(c, id), "Data.rsdk");
    }

    public static boolean hasData(Context c, String id) {
        return dataFile(c, id).isFile();
    }
}

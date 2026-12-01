// SPDX-License-Identifier: MIT
package dev.awkto.sonic123;

import android.content.Context;

import java.io.File;

/** The games this app runs on the RSDKv4 engine. Each has its own folder (Data.rsdk, settings.ini, saves). */
public final class Games {
    private Games() {}

    public static final String[] IDS = { "s1", "s2" };
    public static final String[] TITLES = { "Sonic the Hedgehog", "Sonic the Hedgehog 2" };

    /** quick start (#19): each game's regular stage list, index = position in the game's stage list (same as the web page) */
    public static final String[][] STAGES = {
        { "Green Hill 1", "Green Hill 2", "Green Hill 3", "Marble 1", "Marble 2", "Marble 3", "Spring Yard 1", "Spring Yard 2",
          "Spring Yard 3", "Labyrinth 1", "Labyrinth 2", "Labyrinth 3", "Star Light 1", "Star Light 2", "Star Light 3",
          "Scrap Brain 1", "Scrap Brain 2", "Scrap Brain 3", "Final Zone" },
        { "Emerald Hill 1", "Emerald Hill 2", "Chemical Plant 1", "Chemical Plant 2", "Aquatic Ruin 1", "Aquatic Ruin 2",
          "Casino Night 1", "Casino Night 2", "Hill Top 1", "Hill Top 2", "Mystic Cave 1", "Mystic Cave 2", "Oil Ocean 1",
          "Oil Ocean 2", "Metropolis 1", "Metropolis 2", "Metropolis 3", "Sky Chase", "Wing Fortress", "Death Egg", "Hidden Palace" },
    };
    /** engine player ids 0..3 (s123player=) */
    public static final String[] PLAYERS = { "Sonic", "Tails", "Knuckles", "Sonic & Tails" };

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

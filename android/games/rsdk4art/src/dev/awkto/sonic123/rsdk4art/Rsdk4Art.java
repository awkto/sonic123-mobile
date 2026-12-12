// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.rsdk4art;

import dev.awkto.sonic123.menu.RsdkPack;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Extracts the menu art of the 2013 Sonic 1 / Sonic 2 (RSDKv4) from the player's own Data.rsdk: crops of sprite sheets and HD
 * menu textures, stage chunks and backgrounds, animation strips and bitmap fonts, as PNGs plus sizes.js / fonts.js / anims.js in
 * the format the menu pages read. Crop and transparency only, no recolouring. Plain Java (no Android classes), so it also runs
 * on the host; the pack is read with RsdkPack. Nothing it writes belongs in a repository.
 */
public final class Rsdk4Art {
    public enum Game { S1, S2 }

    public interface Progress {
        /** a picture was written; done counts the pictures so far */
        void picture(String name, int done);
    }

    interface Step {
        void run() throws Exception;
    }

    private Rsdk4Art() {}

    /**
     * Writes the art of game into outDir (created if needed). A picture group that cannot be read (a file the pack lacks) is
     * skipped; its description is in the returned list, which is empty when everything was extracted.
     */
    public static List<String> extract(File dataRsdk, File outDir, Game game, Progress p) throws IOException {
        if (!outDir.isDirectory() && !outDir.mkdirs()) throw new IOException("cannot create " + outDir);
        List<String> problems = new ArrayList<>();
        try (RsdkPack pack = new RsdkPack(dataRsdk)) {
            Lib lib = new Lib(pack, outDir, p);
            if (game == Game.S1) S1Art.run(lib, problems);
            else S2Art.run(lib, problems);
            lib.finish();
        }
        return problems;
    }

    static void step(List<String> problems, String what, Step s) {
        try {
            s.run();
        } catch (Exception e) {
            problems.add(what + ": " + e);
        }
    }
}

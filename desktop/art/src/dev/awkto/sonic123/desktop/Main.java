// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.desktop;

import android.graphics.Bitmap;

import dev.awkto.sonic123.games.s3.art.Img;
import dev.awkto.sonic123.games.s3.art.S3Art;
import dev.awkto.sonic123.menu.Art;
import dev.awkto.sonic123.menu.CdArt;
import dev.awkto.sonic123.menu.CdMenuArt;
import dev.awkto.sonic123.menu.ManiaArt;
import dev.awkto.sonic123.rsdk4art.Rsdk4Art;
import dev.awkto.sonic123.sk.SkArt;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import javax.imageio.ImageIO;

/** Cuts one game's menu pictures out of the player's own game data. The extractors are the Android app's. */
public final class Main {
    private Main() {}

    public static void main(String[] a) throws Exception {
        System.setProperty("java.awt.headless", "true");
        ImageIO.setUseCache(false);
        if (a.length < 3) {
            System.err.println("usage: java -jar art.jar <s1|s2|cd|mania> <Data.rsdk> <output folder>\n       java -jar art.jar s3k <ROM> <output folder> <A.I.R.'s gamedata.bin or sonic3air.data>");
            System.exit(2);
        }
        File in = new File(a[1]), out = new File(a[2]);
        Files.createDirectories(out.toPath());
        List<String> problems = new ArrayList<>();
        switch (a[0]) {
            case "s1":
                problems.addAll(Rsdk4Art.extract(in, out, Rsdk4Art.Game.S1, null));
                Titles.s1(out);
                break;
            case "s2":
                problems.addAll(Rsdk4Art.extract(in, out, Rsdk4Art.Game.S2, null));
                Titles.s2(out);
                break;
            case "cd":
                CdArt.extract(new Art(out), in);
                try (CdMenuArt c = new CdMenuArt(in, out)) {
                    problems.addAll(c.run());
                    text(out, "fonts.js", c.fontsJs());
                }
                Titles.cd(out);
                break;
            case "s3k":
                if (a.length < 4) throw new IOException("Sonic 3 & Knuckles also needs A.I.R.'s data package");
                s3k(in, out, new File(a[3]));
                Titles.s3k(out);
                break;
            case "mania":
                ManiaArt.extract(new Art(out), in);
                if (!new File(out, "player-0.png").isFile()) throw new IOException("no Sonic Mania data in " + in);
                text(out, "fonts.js", "window.FONTS = {};\n");
                Titles.mania(in, out);
                break;
            default:
                throw new IOException("unknown game " + a[0]);
        }
        for (String p : problems) System.err.println("not made: " + p);
        System.out.println(a[0] + ": " + out.list().length + " files in " + out);
    }

    private static void s3k(File rom, File out, File air) throws IOException {
        byte[] b = Files.readAllBytes(rom.toPath());
        if (!S3Art.isRom(b)) throw new IOException("not the Sonic 3 & Knuckles ROM");
        AirPack pack = new AirPack(air);
        String js = S3Art.extract(b, pack, (name, im) -> {
            try {
                png(out, name, im.w, im.h, im.px);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        for (String who : new String[] { "knuckles", "knuckles_tails" }) {
            Img im = pack.image("sprites/characters/menu_characters_" + who + ".png");
            png(out, "air-ch-" + who, im.w, im.h, im.px);
        }
        SkArt.extract(b, pack.forSk(), new SkArt.Out() {
            @Override
            public void put(String name, SkArt.Pic p) throws IOException {
                if (!new File(out, name + ".png").exists()) png(out, name, p.w, p.h, p.px);
            }

            @Override
            public void text(String name, String text) {}
        });
        text(out, "fonts.js", js + "\nwindow.FONTS.by = window.FONTS.b;\n");
    }

    private static void png(File out, String name, int w, int h, int[] px) throws IOException {
        ImageIO.write(Bitmap.createBitmap(px, Math.max(1, w), Math.max(1, h), Bitmap.Config.ARGB_8888).im, "png", new File(out, name + ".png"));
    }

    private static void text(File out, String name, String s) throws IOException {
        Files.write(new File(out, name).toPath(), s.getBytes(StandardCharsets.UTF_8));
    }
}

// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.desktop;

import dev.awkto.sonic123.games.s3.art.Img;
import dev.awkto.sonic123.games.s3.art.S3Art;
import dev.awkto.sonic123.sk.SkArt;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import javax.imageio.ImageIO;

/** Sonic 3 A.I.R.'s own data package (gamedata.bin, oxygen's "OPCK" format), on its own or inside the web build's sonic3air.data. */
final class AirPack implements S3Art.AirData {
    private final byte[] b;
    private final int base;
    private final Map<String, int[]> toc = new HashMap<>();

    AirPack(File f) throws IOException {
        b = Files.readAllBytes(f.toPath());
        int at = 0;
        while (at + 20 < b.length && !(b[at] == 'O' && b[at + 1] == 'P' && b[at + 2] == 'C' && b[at + 3] == 'K' && read(at))) at++;
        base = at;
        if (toc.isEmpty()) throw new IOException("no A.I.R. data package in " + f);
    }

    /** the table at a possible start; false (and nothing kept) unless it is the package with the menu pictures */
    private boolean read(int at) {
        toc.clear();
        int n = le32(at + 16), pos = at + 20;
        for (int i = 0; i < n && pos + 2 <= b.length; i++) {
            int len = (b[pos] & 0xFF) | (b[pos + 1] & 0xFF) << 8;
            if (pos + 10 + len > b.length) break;
            toc.put(new String(b, pos + 2, len, StandardCharsets.UTF_8), new int[] { le32(pos + 2 + len), le32(pos + 6 + len) });
            pos += 10 + len;
        }
        if (toc.containsKey("data/images/menu/levelselect_bg.png")) return true;
        toc.clear();
        return false;
    }

    private int le32(int o) { return (b[o] & 0xFF) | (b[o + 1] & 0xFF) << 8 | (b[o + 2] & 0xFF) << 16 | (b[o + 3] & 0xFF) << 24; }

    byte[] file(String path) {
        int[] e = toc.get("data/" + path);
        return e == null ? null : Arrays.copyOfRange(b, base + e[0], base + e[0] + e[1]);
    }

    Img find(String path) {
        try {
            byte[] f = file(path);
            BufferedImage i = f == null ? null : ImageIO.read(new ByteArrayInputStream(f));
            return i == null ? null : new Img(i.getWidth(), i.getHeight(), i.getRGB(0, 0, i.getWidth(), i.getHeight(), null, 0, i.getWidth()));
        } catch (IOException e) {
            return null;
        }
    }

    @Override
    public Img image(String path) {
        Img i = find(path);
        if (i == null) throw new IllegalStateException("A.I.R. data has no " + path);
        return i;
    }

    @Override
    public String text(String path) {
        byte[] f = file(path);
        if (f == null) throw new IllegalStateException("A.I.R. data has no " + path);
        return new String(f, StandardCharsets.UTF_8);
    }

    SkArt.Air forSk() {
        return new SkArt.Air() {
            @Override
            public byte[] file(String path) { return AirPack.this.file(path); }

            @Override
            public SkArt.Pic image(String path) {
                Img i = find(path);
                return i == null ? null : new SkArt.Pic(i.w, i.h, i.px);
            }
        };
    }
}

// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.SparseArray;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A bitmap font of the 2013 remasters' menus (BMFont text descriptor + glyph page from the player's Data.rsdk, cached by Art):
 * "heading", "label" and "text". Headings and labels are upper case, as in the games' menus.
 */
public final class BmFont {
    public final boolean upper;
    final Bitmap page;
    final int lineHeight, base;
    private final SparseArray<int[]> chars = new SparseArray<>(); // x, y, w, h, xoffset, yoffset, xadvance

    private BmFont(Bitmap page, String fnt, boolean upper) {
        this.page = page;
        this.upper = upper;
        int lh = 0, b = 0;
        Pattern kv = Pattern.compile("(\\w+)=(-?\\d+)");
        for (String line : fnt.split("\n")) {
            if (line.startsWith("common ")) {
                Matcher m = kv.matcher(line);
                while (m.find()) {
                    if (m.group(1).equals("lineHeight")) lh = Integer.parseInt(m.group(2));
                    if (m.group(1).equals("base")) b = Integer.parseInt(m.group(2));
                }
            } else if (line.startsWith("char ")) {
                Matcher m = kv.matcher(line);
                int id = -1;
                int[] c = new int[7];
                while (m.find()) {
                    int v = Integer.parseInt(m.group(2));
                    switch (m.group(1)) {
                        case "id": id = v; break;
                        case "x": c[0] = v; break;
                        case "y": c[1] = v; break;
                        case "width": c[2] = v; break;
                        case "height": c[3] = v; break;
                        case "xoffset": c[4] = v; break;
                        case "yoffset": c[5] = v; break;
                        case "xadvance": c[6] = v; break;
                        default: break;
                    }
                }
                if (id >= 0) chars.put(id, c);
            }
        }
        lineHeight = lh > 0 ? lh : 100;
        base = b > 0 ? b : lineHeight * 2 / 3;
    }

    /** loads art/<dir>/font-<name>.png + .fnt, or null */
    static BmFont load(File dir, String name) {
        try {
            File png = new File(dir, "font-" + name + ".png"), fnt = new File(dir, "font-" + name + ".fnt");
            if (!png.isFile() || !fnt.isFile()) return null;
            Bitmap bmp = BitmapFactory.decodeFile(png.getPath());
            if (bmp == null) return null;
            String text = new String(Files.readAllBytes(fnt.toPath()), StandardCharsets.ISO_8859_1);
            return new BmFont(bmp, text, !name.equals("text"));
        } catch (Exception e) {
            return null;
        }
    }

    private String prep(String s) {
        return upper ? s.toUpperCase(Locale.ROOT) : s;
    }

    private int[] glyph(char ch) {
        int[] c = chars.get(ch);
        return c != null ? c : chars.get('?');
    }

    /** width in pixels of the text drawn with a base line height of px pixels */
    public float measure(String s, float px) {
        float scale = px / base, pen = 0;
        String t = prep(s);
        for (int i = 0; i < t.length(); i++) {
            int[] c = glyph(t.charAt(i));
            if (c != null) pen += c[6];
        }
        return pen * scale;
    }

    public float height(float px) {
        return lineHeight * (px / base) * 0.86f;
    }

    public void draw(Canvas cv, String s, float x, float y, float px, Paint paint) {
        float scale = px / base, pen = 0;
        String t = prep(s);
        Rect src = new Rect();
        RectF dst = new RectF();
        for (int i = 0; i < t.length(); i++) {
            int[] c = glyph(t.charAt(i));
            if (c == null) continue;
            if (c[2] > 0 && c[3] > 0) {
                src.set(c[0], c[1], c[0] + c[2], c[1] + c[3]);
                float l = x + (pen + c[4]) * scale, tp = y + c[5] * scale;
                dst.set(l, tp, l + c[2] * scale, tp + c[3] * scale);
                cv.drawBitmap(page, src, dst, paint);
            }
            pen += c[6];
        }
    }
}

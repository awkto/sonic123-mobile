// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * The menu's pictures and fonts, taken at runtime from the player's own game data and cached in app storage (files/art/).
 * Nothing here ships with the app: without the data the menu shows neutral placeholders.
 *
 * Sonic 1 / Sonic 2 (Data.rsdk of the 2013 remasters, read with RsdkPack): the title logo, the HD character art of the player
 * select, the save slot sprites, emerald / item monitor / star post / signpost icons, the act select screenshots of every act
 * (4:3) and the three menu fonts. The crops are the ones of the approved mockup (#9). The A.I.R. games: A.I.R.'s own sprites
 * and the logos from the ROM, see AirArt (#33); the game picture captured when the pause sheet opens gives the slot
 * thumbnails, see GameMenuHost.
 */
public final class Art {
    private static final String TAG = "sonic123";
    private static final int VERSION = 2; // 2: the seventh emerald
    private final File root;
    private final Map<String, Bitmap> cache = new HashMap<>();
    private final Map<String, BmFont> fonts = new HashMap<>();

    public Art(Context c) {
        root = new File(c.getFilesDir(), "art");
    }

    public File dir(String sub) {
        File d = new File(root, sub);
        d.mkdirs();
        return d;
    }

    /** a cached picture ("s1/logo", "s2/zone-8", "s3/zone-0601", "thumb/s3k-0"), or null */
    public synchronized Bitmap get(String name) {
        if (name == null) return null;
        if (cache.containsKey(name)) return cache.get(name);
        File f = new File(root, name + ".png");
        Bitmap b = f.isFile() ? BitmapFactory.decodeFile(f.getPath()) : null;
        cache.put(name, b);
        return b;
    }

    /** the same picture from Sonic 1's data, else Sonic 2's (icons both games have) */
    public Bitmap any(String name) {
        Bitmap b = get("s1/" + name);
        return b != null ? b : get("s2/" + name);
    }

    public String anyName(String name) {
        return get("s1/" + name) != null ? "s1/" + name : "s2/" + name;
    }

    public synchronized BmFont font(String name) {
        if (fonts.containsKey(name)) return fonts.get(name);
        BmFont f = BmFont.load(new File(root, "s1"), name);
        if (f == null) f = BmFont.load(new File(root, "s2"), name);
        if (f != null || !hasAnyData()) fonts.put(name, f);
        return f;
    }

    private boolean hasAnyData() {
        return new File(root, "s1/.v" + VERSION).isFile() || new File(root, "s2/.v" + VERSION).isFile();
    }

    public synchronized void forget() {
        cache.clear();
        fonts.clear();
    }

    public synchronized void put(String name, Bitmap b) {
        File f = new File(root, name + ".png");
        f.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(f)) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        } catch (Exception e) {
            Log.w(TAG, "art: could not save " + name, e);
        }
        cache.put(name, b);
    }

    public boolean extracted(String game) {
        return new File(root, game + "/.v" + VERSION).isFile();
    }

    /** reads the menu art out of a game's Data.rsdk (Sonic 1 / Sonic 2) into files/art/<game>/; runs on a worker thread */
    public void extractRsdk(String game, File dataRsdk) {
        File out = dir(game);
        long t0 = System.currentTimeMillis();
        try (RsdkPack p = new RsdkPack(dataRsdk)) {
            String m = "Data/Game/Menu/";
            Bitmap logo = png(p, m + "SonicLogo.png");
            if (logo != null) save(out, "logo", trim(logo));
            Bitmap chars = png(p, m + "PlayerSelect.png");
            if (chars != null) {
                save(out, "char-sonic", crop(chars, 0, 0, 256, 256, true));
                save(out, "char-tails", crop(chars, 256, 0, 256, 256, true));
                save(out, "char-knuckles", crop(chars, 0, 256, 256, 256, true));
            }
            Bitmap sym = png(p, m + "Symbols.png");
            if (sym != null) {
                save(out, "px-sonic", crop(sym, 0, 168, 56, 88, true));
                save(out, "px-tails", crop(sym, 56, 168, 72, 88, true));
                save(out, "px-knuckles", crop(sym, 128, 168, 64, 88, true));
                save(out, "gem-off", crop(sym, 134, 2, 54, 66, true));
                save(out, "gem-white", crop(sym, 190, 2, 54, 66, true));
            }
            Bitmap help = png(p, m + "HelpGraphics.png");
            if (help != null) {
                for (int k = 0; k < 7; k++) { // Sonic 2 has a seventh emerald in the same row (Sonic 1 six)
                    Bitmap em = crop(help, 16 + 72 * k, 448, 48, 48, true);
                    if (em != null && !empty(em)) save(out, "emerald-" + k, em);
                }
                String[] mon = { "a", "b", "c", "d", "e" };
                for (int k = 0; k < 5; k++) save(out, "monitor-" + mon[k], crop(help, 155 + 104 * k, 10, 90, 90, true));
                save(out, "starpost", crop(help, 56, 152, 84, 84, true));
                save(out, "sign", crop(help, 80, 360, 72, 72, true));
            }
            Bitmap pad = png(p, m + "VirtualDPad.png");
            if (pad != null) save(out, "pause", crop(pad, 158, 256, 68, 68, true));
            // act select screenshots: 6 per sheet (3 x 2 of 320 x 240), in stage list order
            for (int s = 1; s <= 4; s++) {
                Bitmap sheet = png(p, m + "TimeAttack" + s + ".png");
                if (sheet == null) continue;
                for (int k = 0; k < 6; k++) {
                    int x = (k % 3) * 320, y = (k / 3) * 240;
                    if (x + 320 > sheet.getWidth() || y + 240 > sheet.getHeight()) continue;
                    Bitmap t = Bitmap.createBitmap(sheet, x, y, 320, 240);
                    if (!empty(t)) save(out, "zone-" + ((s - 1) * 6 + k), t);
                }
            }
            for (String f : new String[] { "Heading", "Label", "Text" }) {
                byte[] fnt = p.read(m + f + "_EN.fnt"), img = p.read(m + f + "_EN.png");
                if (fnt == null || img == null) continue;
                String n = f.toLowerCase();
                write(new File(out, "font-" + n + ".fnt"), fnt);
                write(new File(out, "font-" + n + ".png"), img);
            }
            write(new File(out, ".v" + VERSION), new byte[0]);
            Log.i(TAG, "art: " + game + " extracted in " + (System.currentTimeMillis() - t0) + " ms");
        } catch (Exception e) {
            Log.w(TAG, "art: extracting " + game + " failed", e);
        }
        forget();
    }

    private static Bitmap png(RsdkPack p, String name) throws Exception {
        byte[] b = p.read(name);
        if (b == null) return null;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inMutable = true;
        return BitmapFactory.decodeByteArray(b, 0, b.length, o);
    }

    private static Bitmap crop(Bitmap src, int x, int y, int w, int h, boolean trim) {
        w = Math.min(w, src.getWidth() - x);
        h = Math.min(h, src.getHeight() - y);
        if (w <= 0 || h <= 0) return null;
        Bitmap b = Bitmap.createBitmap(src, x, y, w, h).copy(Bitmap.Config.ARGB_8888, true);
        // RSDK sheets: magenta is the transparent colour
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        for (int i = 0; i < px.length; i++)
            if ((px[i] & 0xFFFFFF) == 0xFF00FF) px[i] = 0;
        b.setPixels(px, 0, w, 0, 0, w, h);
        return trim ? trim(b) : b;
    }

    /** crop to the visible pixels */
    private static Bitmap trim(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        int x0 = w, y0 = h, x1 = -1, y1 = -1;
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                if ((px[y * w + x] >>> 24) > 8) {
                    if (x < x0) x0 = x;
                    if (x > x1) x1 = x;
                    if (y < y0) y0 = y;
                    if (y > y1) y1 = y;
                }
        if (x1 < 0) return null;
        return Bitmap.createBitmap(b, x0, y0, x1 - x0 + 1, y1 - y0 + 1);
    }

    private static boolean empty(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        for (int p : px)
            if ((p >>> 24) > 8 && (p & 0xFFFFFF) != 0) return false;
        return true;
    }

    private static void save(File dir, String name, Bitmap b) throws Exception {
        if (b == null) return;
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    private static void write(File f, byte[] data) throws Exception {
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(data);
        }
    }
}

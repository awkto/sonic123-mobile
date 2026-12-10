// SPDX-License-Identifier: MIT
// From TimeFlash (android/.../GameFiles.java, MIT), for the Sonic Classics app (sonic123).
package dev.awkto.sonic123.cd;

import android.content.Context;
import android.content.res.AssetManager;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import dev.awkto.sonic123.BuildConfig;
import dev.awkto.sonic123.menu.MenuPrefs;
import dev.awkto.sonic123.menu.Slots;

/**
 * Sonic CD's game folder (files/cd: Data.rsdk, settings.ini, SData.bin + TimeFlashSaves.ini, mods/) before each start:
 *  - mods/TimeFlash + mods/modconfig.ini from the APK assets (cd-assets, tools/build-apk.sh), copied again when the APK changes
 *  - settings.ini from the APK's template (TimeFlash's native settings with its Android values) with what this start does
 *    ([TimeFlash] NativeStart, NativePlayer, AppMenu, ClassicMenus) and the app's settings (the Sonic CD groups, zoom,
 *    fast-forward, act end skip, full screen, the screen width for the orientation). In-game volumes and language carry over.
 */
public final class CdFiles {
    private CdFiles() {}
    private static final String TAG = "sonic123";

    public static File dir(Context c) { return Slots.cdDir(c); }

    public static File dataFile(Context c) { return new File(dir(c), "Data.rsdk"); }

    public static boolean hasData(Context c) {
        File f = dataFile(c);
        return f.isFile() && f.length() > 4L * 1024 * 1024;
    }

    // ---------------------------------------------------------------- the videos (bring your own: the Steam copy's videos/)
    /** the video files the game plays (LoadVideo: the 2011 data has none; the Steam release has them as loose files) */
    public static final String[] VIDEOS = { "Good_Ending", "Bad_Ending", "Opening", "Pencil_Test" };

    /** where the engine opens them: <game folder>/videos/<name>.ogv (TimeFlash's PlayVideoFile, gamePath on Android) */
    public static File videosDir(Context c) { return new File(dir(c), "videos"); }

    /** the canonical file for a picked file name (case-insensitive, with or without .ogv), or null if it is not one of VIDEOS */
    public static File videoFile(Context c, String pickedName) {
        if (pickedName == null) return null;
        String n = pickedName.trim();
        if (n.toLowerCase(java.util.Locale.ROOT).endsWith(".ogv")) n = n.substring(0, n.length() - 4);
        for (String v : VIDEOS)
            if (v.equalsIgnoreCase(n)) return new File(videosDir(c), v + ".ogv");
        return null;
    }

    /** the installed videos, in VIDEOS order */
    public static java.util.List<String> installedVideos(Context c) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String v : VIDEOS) {
            File f = new File(videosDir(c), v + ".ogv");
            if (f.isFile() && f.length() > 0) out.add(v);
        }
        return out;
    }

    /** total size of the installed videos, bytes */
    public static long videosSize(Context c) {
        long n = 0;
        for (String v : installedVideos(c)) n += new File(videosDir(c), v + ".ogv").length();
        return n;
    }

    public static void removeVideos(Context c) {
        File[] fs = videosDir(c).listFiles();
        if (fs != null) for (File f : fs) f.delete();
        videosDir(c).delete();
    }

    /** what one engine run starts, see TFFront.cpp NativeStart; player 0 Sonic, 1 Tails; appMenu: the app's pause sheet */
    public static void prepare(Context c, String nativeStart, int player, boolean appMenu, boolean classicMenus, int screenWidth) {
        prepare(c, nativeStart, player, appMenu, classicMenus, screenWidth, new String[0]);
    }

    /** overrides: "cdset:Key=value" launch arguments, a slot's own rules (EngineStart.Launch.cdSettings) over the app's settings */
    public static void prepare(Context c, String nativeStart, int player, boolean appMenu, boolean classicMenus, int screenWidth,
                               String[] overrides) {
        File dir = dir(c);
        try {
            installMod(c, dir);
        } catch (Exception e) {
            Log.e(TAG, "cd: mod install failed", e);
        }
        try {
            writeSettings(c, new File(dir, "settings.ini"), nativeStart, player, appMenu, classicMenus, screenWidth, overrides);
        } catch (Exception e) {
            Log.e(TAG, "cd: settings.ini failed", e);
        }
    }

    private static String stamp(Context c) {
        try {
            return BuildConfig.VERSION_CODE + "-" + c.getPackageManager().getPackageInfo(c.getPackageName(), 0).lastUpdateTime;
        } catch (Exception e) {
            return String.valueOf(BuildConfig.VERSION_CODE);
        }
    }

    private static void installMod(Context c, File dir) throws Exception {
        File stampFile = new File(dir, ".timeflash-mod-version");
        String want = stamp(c);
        if (stampFile.isFile() && want.equals(readAll(new FileInputStream(stampFile)).trim()))
            return;
        deleteTree(new File(dir, "mods/TimeFlash")); // scripts removed in a newer version must not linger
        copyAssetTree(c.getAssets(), "game/mods", new File(dir, "mods"));
        try (OutputStream out = new FileOutputStream(stampFile)) {
            out.write(want.getBytes(StandardCharsets.UTF_8));
        }
        Log.i(TAG, "cd: installed the TimeFlash mod files (" + want + ")");
    }

    private static void copyAssetTree(AssetManager am, String path, File dest) throws Exception {
        String[] list = am.list(path);
        if (list == null || list.length == 0) {
            dest.getParentFile().mkdirs();
            try (InputStream in = am.open(path); OutputStream out = new FileOutputStream(dest)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            return;
        }
        dest.mkdirs();
        for (String name : list)
            copyAssetTree(am, path + "/" + name, new File(dest, name));
    }

    private static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null)
            for (File k : kids) deleteTree(k);
        f.delete();
    }

    private static String readAll(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            char[] buf = new char[8192];
            int n;
            while ((n = r.read(buf)) > 0) sb.append(buf, 0, n);
        }
        return sb.toString();
    }

    /** replaces key=... in its section; a key the template does not have goes at the top of the section */
    private static String setKey(String ini, String section, String key, String value) {
        Matcher m = Pattern.compile("(?m)^" + Pattern.quote(key) + "=.*$").matcher(ini);
        if (m.find()) return m.replaceFirst(Matcher.quoteReplacement(key + "=" + value));
        Matcher sec = Pattern.compile("(?m)^\\[" + Pattern.quote(section) + "\\][^\\n]*\\n").matcher(ini);
        if (sec.find()) return ini.substring(0, sec.end()) + key + "=" + value + "\n" + ini.substring(sec.end());
        return ini + "\n[" + section + "]\n" + key + "=" + value + "\n";
    }

    private static String getKey(String ini, String key) {
        Matcher m = Pattern.compile("(?m)^" + Pattern.quote(key) + "=(.*)$").matcher(ini);
        return m.find() ? m.group(1).trim() : null;
    }

    static void writeSettings(Context c, File out, String nativeStart, int player, boolean appMenu, boolean classicMenus, int screenWidth,
                              String[] overrides)
            throws Exception {
        String ini = readAll(c.getAssets().open("game/settings.ini"));
        if (out.isFile()) {
            String old = readAll(new FileInputStream(out));
            for (String k : new String[] { "BGMVolume", "SFXVolume", "Language" }) {
                String v = getKey(old, k);
                if (v != null && !v.isEmpty()) ini = setKey(ini, "Game", k, v);
            }
        }
        Map<String, String> set = new LinkedHashMap<>();
        set.put("GameMode", MenuPrefs.CD_MODE_IDS[MenuPrefs.get(c, MenuPrefs.CD_MODE)]);
        set.put("TransitionStyle", MenuPrefs.cdTransitionValue(c));
        set.put("StartStage", "Title");
        set.put("TransitionSpeed", MenuPrefs.CD_SPEED_IDS[MenuPrefs.get(c, MenuPrefs.CD_SPEED)]);
        set.put("Soundtrack", MenuPrefs.get(c, MenuPrefs.CD_SOUNDTRACK) == 1 ? "us" : "jp");
        set.put("OriginalControls", MenuPrefs.get(c, MenuPrefs.CD_SPINDASH) == 1 ? "1" : "0");
        set.put("CameraStyle", MenuPrefs.get(c, MenuPrefs.CD_CAMERA) == 1 ? "mania" : "classic");
        set.put("JumpSound", MenuPrefs.CD_JUMP_IDS[MenuPrefs.get(c, MenuPrefs.CD_JUMP)]);
        set.put("JumpVolume", String.valueOf(MenuPrefs.CD_JUMP_VOLUMES[MenuPrefs.get(c, MenuPrefs.CD_JUMP_VOLUME)]));
        set.put("Zoom", String.valueOf(MenuPrefs.get(c, MenuPrefs.ZOOM)));
        set.put("FastForwardSpeed", String.valueOf(MenuPrefs.ffSpeed(c)));
        set.put("SkipActEnd", MenuPrefs.get(c, MenuPrefs.SKIP) != 0 ? "true" : "false");
        set.put("ClassicMenus", classicMenus ? "true" : "false");
        set.put("NativeFront", "true");
        set.put("NativeStart", nativeStart == null ? "" : nativeStart);
        set.put("NativePlayer", String.valueOf(player));
        set.put("AppMenu", appMenu ? "true" : "false");
        for (String o : overrides) {
            int eq = o.indexOf('=');
            if (o.startsWith("cdset:") && eq > 6) set.put(o.substring(6, eq), o.substring(eq + 1));
        }
        for (Map.Entry<String, String> e : set.entrySet()) ini = setKey(ini, "TimeFlash", e.getKey(), e.getValue());
        // music / SFX volume of all games (P11), the start value (CdActivity applies them live, nativeSetMusicVolume / nativeSetSfxVolume)
        if (MenuPrefs.volumeSet(c, MenuPrefs.MUSIC_VOLUME)) ini = setKey(ini, "Audio", "BGMVolume", String.format(java.util.Locale.ROOT, "%.2f", MenuPrefs.volume(c, MenuPrefs.MUSIC_VOLUME) / 100f));
        if (MenuPrefs.volumeSet(c, MenuPrefs.SFX_VOLUME)) ini = setKey(ini, "Audio", "SFXVolume", String.format(java.util.Locale.ROOT, "%.2f", MenuPrefs.volume(c, MenuPrefs.SFX_VOLUME) / 100f));
        ini = setKey(ini, "Window", "ScreenWidth", String.valueOf(screenWidth));
        ini = setKey(ini, "Window", "FullScreen", dev.awkto.sonic123.ui.FullScreen.on(c) ? "true" : "false");
        File tmp = new File(out.getPath() + ".tmp");
        try (OutputStream o = new FileOutputStream(tmp)) {
            o.write(ini.getBytes(StandardCharsets.UTF_8));
        }
        if (!tmp.renameTo(out)) throw new Exception("rename failed");
    }
}

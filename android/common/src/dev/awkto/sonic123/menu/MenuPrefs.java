// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The settings shared by all games (the menu's Settings tab and the pause sheet's Settings), in the app's "settings"
 * preferences (the same keys as dev.awkto.sonic123.Prefs, which RsdkActivity reads). A.I.R. keeps the orientation in its own
 * "sonic123" preferences (Sonic123Settings), so that one is written there too; its gameplay settings are applied to the
 * engine when a game starts (GameActivity, Sonic123Menu).
 */
public final class MenuPrefs {
    public static final class Row {
        public final String key, label;
        public final String[] values;
        public final int def;
        public final boolean inGame;

        Row(String key, String label, int def, boolean inGame, String... values) {
            this.key = key;
            this.label = label;
            this.values = values;
            this.def = def;
            this.inGame = inGame;
        }
    }

    public static final Row HOME = new Row("home", "Home screen", 0, false, "Card list", "Big carousel");
    /** the home screen's Continue card (quick resume of the last slot played): on by default */
    public static final Row CONTINUE_CARD = new Row("continueCard", "Continue card", 1, false, "Off", "On");
    public static final Row ORIENTATION = new Row("orientation", "Orientation", 0, true, "Rotate with device", "Portrait", "Landscape");
    /** #29: on hides the status and navigation bars (immersive), off keeps them visible (dev.awkto.sonic123.ui.FullScreen).
     *  Off by default (#34); stored only once the player changes it, so installs that never did get the new default. */
    public static final Row FULLSCREEN = new Row("fullscreen", "Full screen", 0, true, "Off", "On");
    public static final Row ZOOM = new Row("zoom", "Zoom", 0, true, "Normal", "Out 1", "Out 2");
    /** global: zoom out stays available in boss fights. Off (default): zoom snaps to 1x for the fight (BossZoom) */
    public static final Row BOSS_ZOOM = new Row("bossZoom", "Allow zoom out in boss fights", 0, true, "Off", "On");
    /** off: no touch controls at all in the games (gamepad play). Back still opens the pause sheet; every options page can turn it on again */
    public static final Row TOUCH = new Row("touchControls", "Touch controls", 1, true, "Off", "On");
    public static final Row SIZE = new Row("controlSize", "Button size", 1, true, "Small", "Normal", "Large");
    public static final Row OPACITY = new Row("controlOpacity", "Opacity (landscape)", 1, true, "Faint", "Normal", "Solid");
    public static final Row HAPTICS = new Row("haptics", "Vibration", 1, true, "Off", "On");
    public static final Row SECOND_JUMP = new Row("secondJump", "Second jump button", 0, true, "Off", "On");
    public static final Row FF = new Row("ffSpeed", "Fast-forward speed", 1, true, "2×", "3×", "4×");
    public static final Row SKIP = new Row("skipActEnd", "Skip end of act", 1, true, "Off", "On press", "Automatic");
    public static final Row SIDEKICK = new Row("sidekickMode", "Sidekick when you switch", 0, true, "AI controlled", "Stands still");
    public static final Row CLASSIC = new Row("classic", "Original title and menus", 0, false, "Off", "On");
    /** every game's save select: 4 slots (default) or 8; saves in slots 5-8 are kept while only 4 are shown */
    public static final Row SLOTS = new Row("slots8", "Save slots per game", 0, false, "4", "8");

    public static final String[] GROUPS = { "Screen", "Controls", "Gameplay" };
    public static final Row[][] ROWS = { { HOME, ORIENTATION, FULLSCREEN, ZOOM }, { TOUCH, SIZE, OPACITY, HAPTICS, SECOND_JUMP }, { FF, SKIP, SIDEKICK, CLASSIC, SLOTS } };

    // ---- Sonic CD (TimeFlash's settings page, as two groups; the rows above cover its zoom, fast-forward and act end skip)
    /** the time travel mode of No save games (a save slot keeps its own); TimeFlash's ids */
    public static final Row CD_MODE = new Row("cdMode", "Mode for No save", 0, false, "Rings", "Free", "Modern", "Classic", "Good Future", "Past", "Present", "Bad Future");
    public static final String[] CD_MODE_IDS = { "rings", "free", "modern", "classic", "future", "past", "present", "badfuture" };
    public static final String[] CD_MODE_CAPS = { "10 rings", "no cost", "post credits", "vanilla", "Good Future only", "Past only", "Present only", "Bad Future only" };
    public static final String[] CD_MODE_HINTS = { "BACK one period back, AHEAD one forward, 10 rings a trip",
        "PAST, NOW, FUTURE: go to that period, as often as you like", "Time posts give credits; BACK / AHEAD arm a trip, then run",
        "The original time posts: hit one, keep running at top speed",
        "Every act in its Good Future: no time travel, no Past, no Bad Future",
        "Every act in the Past: no time travel", "Every act in the Present: no time travel", "Every act in the Bad Future: no time travel" };
    public static final int[] CD_MODE_COLORS = { 0xFFFFC429, 0xFF6BE29A, 0xFF4D8DFF, 0xFFC89CFF, 0xFF4DD0E1, 0xFFFFC429, 0xFF4D8DFF, 0xFFFF6B6B };
    public static final Row CD_SPEED = new Row("cdSpeed", "Transition speed", 0, true, "Slow (1.3 s)", "Normal (0.7 s)", "Slower (2 s)");
    public static final String[] CD_SPEED_IDS = { "slow", "normal", "slower" };
    public static final int[] CD_SPEED_ENGINE = { 1, 0, 2 };
    public static final Row CD_SPINDASH = new Row("cdSpindash", "Spindash", 0, true, "Modern (Sonic 2 style)", "Sega CD");
    public static final Row CD_SOUNDTRACK = new Row("cdSoundtrack", "Soundtrack", 0, true, "JP / EU", "US");
    public static final Row CD_JUMP = new Row("cdJump", "Jump sound", 0, true, "Sonic CD", "Sonic 3 style", "Hybrid");
    public static final String[] CD_JUMP_IDS = { "cd", "classic", "hybrid" };
    public static final Row CD_JUMP_VOLUME = new Row("cdJumpVolume", "Jump volume", 0, true, "Full", "70%", "50%");
    public static final int[] CD_JUMP_VOLUMES = { 100, 70, 50 };
    public static final Row CD_CAMERA = new Row("cdCamera", "Camera", 0, true, "Classic (Sonic CD)", "Mania");
    /** time travel transitions (TimeFlash's picker order and engine names); the stored value is a bit per style (a pool: random) */
    public static final String CD_TRANSITIONS_KEY = "cdTransitions";
    public static final String[] CD_TRANSITIONS = { "tiles", "anchored", "sweep", "wind", "rip", "warpstrip", "radial", "dither", "blinds", "instant" };
    public static final String[] CD_TRANSITION_TITLES = { "Tiles", "Anchored", "Sweep", "Wind", "Rip", "Warp strip", "Radial", "Dither", "Blinds", "Instant" };
    private static final String[] CD_TRANSITIONS_ENGINE = { "instant", "tiles", "sweep", "wind", "rip", "radial", "dither", "blinds", "anchored", "warpstrip" };

    // ---- Sonic Mania (Mania Mobile's own settings; the rows above cover its zoom and fast-forward)
    /** the camera follows the player less tightly up and down, more so the further out the zoom */
    public static final Row MANIA_LOOSE = new Row("maniaLooseCamera", "Loose camera", 0, true, "Off", "On");
    /** portrait: Mania Mobile's full-screen touch menus, or the original menus in the game screen with the controls (next start) */
    public static final Row MANIA_MENUS = new Row("maniaMenus", "Menus in portrait", 0, false, "Touch", "Original");
    /** Plus content (Mighty, Ray, Encore Mode): asked when a Data.rsdk with Plus content is imported, off by default; the
     *  engine's plusContent. Not a settings row: Settings > Game data > Sonic Mania Data.rsdk reopens the question. */
    public static final String MANIA_PLUS_KEY = "maniaPlus";
    public static final String MANIA_GROUP = "Sonic Mania";
    /** the pocket for a second shield; the value is the engine's: 0 off, 1 kept through the acts of a zone, 2 in the next zones too */
    public static final Row MANIA_POCKET = new Row("maniaPocket", "Pocket shield", 0, true, "Off", "Same zone", "All zones");
    public static final Row[] MANIA_ROWS = { MANIA_LOOSE, MANIA_POCKET, MANIA_MENUS };
    /** zoom level -> lines Mania shows (Mania Mobile's Default, Zoom 1, Zoom 2) */
    public static final int[] MANIA_ZOOM_LINES = { 240, 288, 352 };

    // ---- Sonic 3 & Knuckles
    /** the same pocket there (the engine's -s123pocket= values are the same) */
    public static final Row S3K_POCKET = new Row("s3kPocket", "Pocket shield", 0, true, "Off", "Same zone", "All zones");

    public static final String[] CD_GROUPS = { "Sonic CD · time travel", "Sonic CD · game" };
    public static final Row[][] CD_ROWS = { { CD_MODE, CD_SPEED }, { CD_SPINDASH, CD_SOUNDTRACK, CD_JUMP, CD_JUMP_VOLUME, CD_CAMERA } };

    public static int cdTransitions(Context c) {
        int m = sp(c).getInt(CD_TRANSITIONS_KEY, 1) & ((1 << CD_TRANSITIONS.length) - 1);
        return m == 0 ? 1 : m;
    }

    public static void setCdTransitions(Context c, int mask) {
        sp(c).edit().putInt(CD_TRANSITIONS_KEY, mask == 0 ? 1 : mask).commit();
    }

    /** the engine's TransitionStyle value: one name, or a comma list (a random one of them on every trip) */
    public static String cdTransitionValue(Context c) {
        StringBuilder b = new StringBuilder();
        int m = cdTransitions(c);
        for (int i = 0; i < CD_TRANSITIONS.length; i++)
            if ((m >> i & 1) != 0) b.append(b.length() > 0 ? "," : "").append(CD_TRANSITIONS[i]);
        return b.toString();
    }

    /** a bit per engine style id (TimeFlash's nativeSetTransitionPool) */
    public static int cdTransitionEngineMask(Context c) {
        int m = cdTransitions(c), out = 0;
        for (int i = 0; i < CD_TRANSITIONS.length; i++)
            if ((m >> i & 1) != 0)
                for (int e = 0; e < CD_TRANSITIONS_ENGINE.length; e++)
                    if (CD_TRANSITIONS_ENGINE[e].equals(CD_TRANSITIONS[i])) out |= 1 << e;
        return out == 0 ? 2 : out;
    }

    /** TimeFlash's engine id of a mode name (0 debug, 1 classic, 2 modern, 3 free, 4 rings) */
    public static int cdModeEngineId(String mode) {
        if ("classic".equals(mode)) return 1;
        if ("modern".equals(mode)) return 2;
        if ("free".equals(mode)) return 3;
        if ("future".equals(mode)) return 5;
        if ("past".equals(mode)) return 6;
        if ("present".equals(mode)) return 7;
        if ("badfuture".equals(mode)) return 8;
        return 4;
    }

    public static int cdModeIndex(String mode) {
        for (int i = 0; i < CD_MODE_IDS.length; i++)
            if (CD_MODE_IDS[i].equals(mode)) return i;
        return 0;
    }

    private MenuPrefs() {}

    @SuppressWarnings("deprecation")
    private static SharedPreferences sp(Context c) {
        // the menu writes, the game processes read: MODE_MULTI_PROCESS reloads on every get
        return c.getSharedPreferences("settings", Context.MODE_MULTI_PROCESS);
    }

    /** a stored value that is not a settings row (e.g. MANIA_PLUS_KEY) */
    public static int getInt(Context c, String key, int def) { return sp(c).getInt(key, def); }
    public static void putInt(Context c, String key, int v) { sp(c).edit().putInt(key, v).commit(); }
    public static boolean has(Context c, String key) { return sp(c).contains(key); }

    public static int get(Context c, Row r) {
        int v = sp(c).getInt(r.key, r.def);
        return v < 0 || v >= r.values.length ? r.def : v;
    }

    public static void set(Context c, Row r, int v) {
        sp(c).edit().putInt(r.key, v).commit();
        // A.I.R.'s activity keeps the orientation and the controls in its own "sonic123" preferences (Sonic123Settings,
        // Sonic123Controls, the same keys)
        for (String k : AIR_KEYS)
            if (k.equals(r.key)) airPrefs(c).edit().putInt(k, v).commit();
        if (r == TOUCH) dev.awkto.sonic123.ui.GamePadView.touchChanged(); // a running game's pads follow at once
    }

    private static final String[] AIR_KEYS = { "orientation", "controlSize", "controlOpacity", "haptics", "secondJump" };

    @SuppressWarnings("deprecation")
    private static SharedPreferences airPrefs(Context c) {
        return c.getSharedPreferences("sonic123", Context.MODE_MULTI_PROCESS);
    }

    /** before an A.I.R. game: the shared settings into A.I.R.'s preferences */
    public static void toAir(Context c) {
        SharedPreferences.Editor e = airPrefs(c).edit();
        for (String k : AIR_KEYS)
            if (sp(c).contains(k)) e.putInt(k, sp(c).getInt(k, 0));
        e.commit();
    }

    /** after A.I.R.'s in-game settings: back into the shared settings (zoom / speed / skip: the engine's values) */
    public static void fromAir(Context c, int ffSpeed, int zoom, int skip, int sidekick) {
        SharedPreferences.Editor e = sp(c).edit();
        for (String k : AIR_KEYS)
            if (airPrefs(c).contains(k)) e.putInt(k, airPrefs(c).getInt(k, 0));
        if (ffSpeed >= 2 && ffSpeed <= 4) e.putInt(FF.key, ffSpeed - 2);
        if (zoom >= 0 && zoom <= 2) e.putInt(ZOOM.key, zoom);
        if (skip >= 0 && skip <= 2) e.putInt(SKIP.key, skip);
        if (sidekick >= 0 && sidekick <= 1) e.putInt(SIDEKICK.key, sidekick);
        e.commit();
    }

    // ---- sound, all games (P11): percent, 100 = the game's own level; only stored once the player moves a slider
    public static final String MUSIC_VOLUME = "musicVolume", SFX_VOLUME = "sfxVolume";

    public static int volume(Context c, String key) {
        return Math.max(0, Math.min(100, sp(c).getInt(key, 100)));
    }

    public static void setVolume(Context c, String key, int pct) { sp(c).edit().putInt(key, Math.max(0, Math.min(100, pct))).commit(); }

    public static boolean volumeSet(Context c, String key) { return sp(c).contains(key); }

    /** "Allow zoom out in boss fights" is on */
    public static boolean bossZoomAllowed(Context c) { return get(c, BOSS_ZOOM) == 1; }

    public static int ffSpeed(Context c) { return 2 + get(c, FF); }
}

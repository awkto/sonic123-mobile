// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games.s3k;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.os.Process;

import org.eukaryot.sonic3air.GameActivity;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import dev.awkto.sonic123.menu.AirSlotFile;
import dev.awkto.sonic123.menu.EngineStart;
import dev.awkto.sonic123.menu.IntroStart;
import dev.awkto.sonic123.menu.GameDef;
import dev.awkto.sonic123.menu.GameMenuHost;
import dev.awkto.sonic123.menu.MenuPrefs;
import dev.awkto.sonic123.menu.PlayModes;
import dev.awkto.sonic123.menu.S3Addon;
import dev.awkto.sonic123.menu.S3kModes;
import dev.awkto.sonic123.menu.Scope;
import dev.awkto.sonic123.menu.SlotConfig;
import dev.awkto.sonic123.menu.Slots;

/**
 * What the Sonic 3 &amp; Knuckles menu page knows and does. Every save slot plays one of three A.I.R. cartridges (S3kModes: s3, sk, s3k);
 * the launcher's own slot map (files/launchers/s3k/meta/s3k-slots.json, S3kSlots) says which, the record is in that cartridge's
 * slot file. The menu's own options (which games it offers, which title it shows) are in its own preferences (MenuEnv.prefsName).
 */
public final class Model {
    /** the Classics card these saves belong to (SlotConfig card): the one with the three cartridges */
    public static final String CARD = "s3k";
    /** the menu's 14 zones as the page names them, and their A.I.R. zone numbers (the high byte of zone/act; Hidden Palace is 0x16 act 1) */
    public static final String[] ZONES = { "aiz", "hcz", "mgz", "cnz", "icz", "lbz", "mhz", "fbz", "soz", "lrz", "hpz", "ssz", "dez", "ddz" };
    public static final int[] ZONE_NO = { 0, 1, 2, 3, 5, 6, 7, 4, 8, 9, 0x16, 10, 11, 12 };
    private static final String[] ZONE_NAMES = { "Angel Island", "Hydrocity", "Marble Garden", "Carnival Night", "IceCap", "Launch Base", "Mushroom Hill",
            "Flying Battery", "Sandopolis", "Lava Reef", "Hidden Palace", "Sky Sanctuary", "Death Egg", "The Doomsday" };

    private Model() {}

    public static GameDef game() { return GameDef.byId(CARD); }

    // ---------------------------------------------------------------- the menu's games (Options > Games)
    private static android.content.SharedPreferences prefs(Context c) { return c.getSharedPreferences(MenuEnv.get().prefsName(), Context.MODE_PRIVATE); }

    /** the Games switches (s3, sk, s3k), all on by default, never all off */
    public static boolean[] gamesOn(Context c) {
        android.content.SharedPreferences p = prefs(c);
        boolean[] on = new boolean[3];
        for (int i = 0; i < 3; i++) on[i] = p.getBoolean("game." + S3kModes.IDS[i], true);
        return S3kModes.normalise(on);
    }

    public static String titlePref(Context c) { return prefs(c).getString("title", S3kModes.TITLE_ALL); }

    /** all eight slots of the launcher (whatever slot count Classics' cards use) */
    static Slots.Slot[] readSlots(Context c) {
        // the standalone Sonic 3 app: its own Sonic 3 saves (made before the slot map, or by the plain menu) are S3 slots here
        if (MenuEnv.get().addonSupported(c)) S3Addon.adoptS3(Slots.airDir(c), Slots.metaDir(c));
        int was = MenuPrefs.get(c, MenuPrefs.SLOTS);
        MenuPrefs.set(c, MenuPrefs.SLOTS, 1);
        try {
            return Slots.read(c, game());
        } finally {
            MenuPrefs.set(c, MenuPrefs.SLOTS, was);
        }
    }

    /** the setup of a slot (>= 0) or the starting values of the next new slot (-1), with the slot's cartridge as its mode */
    public static SlotConfig config(Context c, int slot) {
        String m = slot >= 0 ? S3kModes.slotMode(Slots.metaDir(c), slot) : null;
        SlotConfig sc = slot >= 0 && m != null ? Slots.config(c, GameDef.byId(m), slot) : SlotConfig.defaults(CARD, Slots.metaDir(c), -1);
        sc.mode = S3kModes.engineGame(m);
        return sc;
    }

    // ---------------------------------------------------------------- state
    private static JSONObject slotJson(Context c, Slots.Slot s) throws Exception {
        if (s.empty || s.variant == null) return null;
        JSONObject o = new JSONObject();
        int zi = Math.max(0, s.zoneKey >> 8), z = 0, act = 1;
        if (s.zoneKey == 0x1601) zi = 0x16;
        else if (zi == 0x16 || zi == 0x17) { zi = 9; act = 2; } // Lava Reef 2's own zone numbers
        for (int i = 0; i < ZONE_NO.length; i++) if (ZONE_NO[i] == zi) z = i;
        if (s.act != null && s.act.startsWith(ZONE_NAMES[z]) && s.act.matches(".*\\s[12]$")) act = s.act.charAt(s.act.length() - 1) - '0';
        String clear = s.complete ? (s.variant.equals("s3") ? "zp-clear1" : "zp-cleark1") : "";
        o.put("zone", ZONES[z]).put("act", act).put("ch", S3kModes.pageChar(s.character)).put("lives", s.lives).put("em", s.emMask & 0x7F)
                .put("sem", (s.emMask >> 8) & 0x7F).put("mode", s.variant).put("clear", clear).put("played", s.playedMs > 0 ? Slots.played(s.playedMs) : "");
        return o;
    }

    public static JSONObject state(Context c, int ctxSlot) {
        JSONObject o = new JSONObject();
        try {
            o.put("ver", MenuEnv.get().versionName(c));
            o.put("rom", ArtStore.rom(c).isFile());
            o.put("art", ArtStore.ready(c));
            MenuEnv env = MenuEnv.get();
            Slots.Slot[] all = readSlots(c);
            JSONArray sl = new JSONArray();
            for (int i = 0; i < 8; i++) sl.put(i < all.length ? slotJson(c, all[i]) : null);
            o.put("slots", sl);
            boolean[] on = gamesOn(c);
            String tp = titlePref(c);
            o.put("modes", new JSONArray(S3kModes.newGameModes(on))).put("titles", new JSONArray(S3kModes.titles(on, tp))).put("gameRow", S3kModes.gameRow(on))
                    .put("title", tp).put("games", new JSONObject().put("s3", on[0]).put("sk", on[1]).put("s3k", on[2]));
            o.put("last", lastSlot(c, all));
            JSONObject op = new JSONObject();
            op.put("zoom", MenuPrefs.get(c, MenuPrefs.ZOOM) >= 1 ? 1 : 0);
            op.put("ff", MenuPrefs.get(c, MenuPrefs.FF));
            op.put("skip", MenuPrefs.get(c, MenuPrefs.SKIP));
            op.put("side", MenuPrefs.get(c, MenuPrefs.SIDEKICK));
            op.put("music", Math.round(MenuPrefs.volume(c, MenuPrefs.MUSIC_VOLUME) / 10f));
            op.put("sfx", Math.round(MenuPrefs.volume(c, MenuPrefs.SFX_VOLUME) / 10f));
            op.put("intro", introOn(c));
            op.put("touch", MenuPrefs.get(c, MenuPrefs.TOUCH) == 1);
            SlotConfig sc = config(c, ctxSlot);
            op.put("jump", sc.getInt(PlayModes.JUMP_VOL));
            op.put("assist", sc.on(PlayModes.FLIGHT_ASSIST));
            o.put("o", op);
            o.put("nosave", Math.max(0, Math.min(3, prefs(c).getInt("noSaveChar", 0))));
            o.put("st", env.soundtrack(c));
            if (env.addonSupported(c)) o.put("addon", new JSONObject().put("on", env.addonOn(c)));
            o.put("shortcut", env.shortcutSupported(c));
            o.put("pinned", env.shortcutAsked(c));
        } catch (Exception e) {
            android.util.Log.w("s3k", "state", e);
        }
        return o;
    }

    /** the slot Continue resumes: the one played last if it has a save, else the most recently played used one, else -1 */
    public static int lastSlot(Context c, Slots.Slot[] all) {
        String[] l = Slots.last(c);
        if (l != null && S3kModes.index(l[0]) >= 0) {
            try {
                int i = Integer.parseInt(l[1]);
                if (i >= 0 && i < all.length && !all[i].empty && l[0].equals(all[i].variant)) return i;
            } catch (NumberFormatException ignored) {
            }
        }
        int best = -1, first = -1;
        long bl = -1;
        for (int i = 0; i < all.length; i++) {
            if (all[i].empty) continue;
            if (first < 0) first = i;
            if (all[i].lastPlayed > bl) {
                bl = all[i].lastPlayed;
                best = i;
            }
        }
        return best < 0 ? first : best;
    }

    // ---------------------------------------------------------------- options
    /** one option of the page; slot >= 0: that slot's setup, -1: the starting values of the next new slot. Returns false when unknown. */
    public static boolean setOption(Context c, String key, String val, int slot) {
        if (key.equals("title")) { // Options > Games: the title screen, "all" or one game
            if (!S3kModes.TITLE_ALL.equals(val) && S3kModes.index(val) < 0) return false;
            prefs(c).edit().putString("title", val).apply();
            return true;
        }
        if (key.startsWith("game.")) { // Options > Games: a game on or off; the last one stays on
            String m = key.substring(5);
            if (S3kModes.index(m) < 0) return false;
            boolean on = !"0".equals(val);
            if (!on && !S3kModes.canTurnOff(gamesOn(c), m)) return false;
            prefs(c).edit().putBoolean(key, on).apply();
            return true;
        }
        int v;
        try {
            v = Integer.parseInt(val);
        } catch (NumberFormatException e) {
            return false;
        }
        switch (key) {
            case "zoom": MenuPrefs.set(c, MenuPrefs.ZOOM, v >= 1 ? 1 : 0); return true;
            case "ff": MenuPrefs.set(c, MenuPrefs.FF, Math.max(0, Math.min(2, v))); return true;
            case "skip": MenuPrefs.set(c, MenuPrefs.SKIP, Math.max(0, Math.min(2, v))); return true;
            case "side": MenuPrefs.set(c, MenuPrefs.SIDEKICK, v != 0 ? 1 : 0); return true;
            case "music": MenuPrefs.setVolume(c, MenuPrefs.MUSIC_VOLUME, v * 10); return true;
            case "sfx": MenuPrefs.setVolume(c, MenuPrefs.SFX_VOLUME, v * 10); return true;
            case "touch": MenuPrefs.set(c, MenuPrefs.TOUCH, v != 0 ? 1 : 0); return true;
            case "intro": MenuPrefs.putInt(c, IntroStart.prefKey(CARD), v != 0 ? 1 : 0); return true;
            case "jump":
            case "assist": {
                SlotConfig sc = config(c, slot);
                sc.set(key.equals("jump") ? PlayModes.JUMP_VOL : PlayModes.FLIGHT_ASSIST, key.equals("jump") ? Integer.toString(v) : (v != 0 ? "1" : "0"));
                if (slot >= 0) sc.write(Slots.metaDir(c));
                sc.remember(Slots.metaDir(c));
                return true;
            }
            default: return false;
        }
    }

    // ---------------------------------------------------------------- starting a game
    /** a new game of a mode (s3, sk, s3k) in a slot (-1: No save) with the page's character (st, sonic, tails, knuckles); a mode that is off is not started */
    public static void startNew(Activity a, int slot, String mode, String lead) {
        if (S3kModes.index(mode) < 0 || !S3kModes.isOn(gamesOn(a), mode)) return;
        SlotConfig sc = SlotConfig.defaults(CARD, Slots.metaDir(a), slot);
        EngineStart.Launch l = S3kModes.newGame(sc, slot, mode, lead);
        if (slot >= 0) {
            S3kModes.claim(Slots.airDir(a), Slots.metaDir(a), Slots.thumbDir(a), slot, mode);
            sc.writeNew(Slots.metaDir(a));
        } else {
            prefs(a).edit().putInt("noSaveChar", sc.character).apply();
        }
        sc.remember(Slots.metaDir(a));
        run(a, slot, mode, l, sc.character);
    }

    public static void continueSlot(Activity a, int slot) {
        Slots.Slot[] all = readSlots(a);
        if (slot < 0 || slot >= all.length || all[slot].empty || all[slot].variant == null) return;
        String mode = all[slot].variant;
        int ch = all[slot].character;
        String key = mode + ":" + slot;
        if (key.equals(running(a)) && processAlive(a, ":air")) { // still running in the background: back to it
            a.startActivity(new Intent(a, GameActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        }
        SlotConfig sc = config(a, slot);
        sc.character = ch;
        run(a, slot, mode, EngineStart.continueSlot(sc, slot), ch);
    }

    /** a zone and act with no save (A.I.R.'s quick start) of a mode, played as the page's character; zone is a page id (aiz..ddz) */
    public static void level(Activity a, String zone, int act, String mode, String lead) {
        if (S3kModes.index(mode) < 0) mode = CARD;
        SlotConfig sc = config(a, -1);
        sc.mode = S3kModes.engineGame(mode);
        sc.character = S3kModes.engineChar(mode, lead);
        run(a, -1, mode, EngineStart.quick(sc, zone + act, 0, GameDef.airCharArg(sc.character)), sc.character);
    }

    private static void run(Activity a, int slot, String mode, EngineStart.Launch l, int ch) {
        EngineStart.volumes(l, CARD, MenuPrefs.volumeSet(a, MenuPrefs.MUSIC_VOLUME) ? MenuPrefs.volume(a, MenuPrefs.MUSIC_VOLUME) : null,
                MenuPrefs.volumeSet(a, MenuPrefs.SFX_VOLUME) ? MenuPrefs.volume(a, MenuPrefs.SFX_VOLUME) : null);
        launch(a, slot, mode, l.argv(), GameDef.byId(mode).charName(ch), ch);
    }

    private static void launch(Activity a, int slot, String mode, String[] args, String who, int ch) {
        killGames(a);
        String scope = Scope.of(a);
        if (scope != null) { // a hosted launcher: its own slot files, not the card's (the engine reads -s123slots=)
            Slots.airDir(a).mkdirs();
            args = Arrays.copyOf(args, args.length + 1);
            args[args.length - 1] = "-s123slots=" + Slots.airDir(a).getAbsolutePath();
        }
        android.util.Log.i("s3k", "start " + mode + " slot " + slot + ": " + String.join(" ", args));
        MenuEnv env = MenuEnv.get();
        Intent i = new Intent(a, GameActivity.class)
                .putExtra(GameMenuHost.EXTRA_GAME, mode).putExtra(GameMenuHost.EXTRA_SLOT, slot)
                .putExtra(GameMenuHost.EXTRA_ARGS, args).putExtra(GameMenuHost.EXTRA_WHO, who)
                .putExtra(GameMenuHost.EXTRA_HOME, env.menu(a).getClassName())
                .putExtra(GameMenuHost.EXTRA_RETURN, env.menu(a).getClassName())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        if (mode.equals("sk")) i.putExtra(GameMenuHost.EXTRA_NO_SUPER_BUTTON, true).putExtra(GameMenuHost.EXTRA_SUPER_EMERALDS, true); // as the S&K menu
        else i.putExtra("s123noSuper", ch == 2); // Tails has no Super form in Sonic 3: no SUPER button
        String skin = env.skinFor(mode); // the S3 or the S&K pause page, by the slot's game
        if (skin != null) i.putExtra(GameMenuHost.EXTRA_SKIN, skin);
        if (scope != null) i.putExtra(GameMenuHost.EXTRA_SCOPE, scope);
        if (slot >= 0) Slots.setLast(a, mode, slot);
        setRunning(a, slot >= 0 ? mode + ":" + slot : "");
        a.startActivity(i);
    }

    // ---------------------------------------------------------------- the game's intro (#108)
    static boolean introOn(Context c) {
        String k = IntroStart.prefKey(CARD);
        return IntroStart.optionOn(MenuPrefs.has(c, k) ? MenuPrefs.getInt(c, k, 1) : null);
    }

    /** a fresh start from the app drawer: the game's own intro first (IntroStart.shouldPlay) */
    public static boolean introDue(Activity a, Intent i, boolean fresh) {
        boolean drawer = i != null && Intent.ACTION_MAIN.equals(i.getAction()) && i.hasCategory(Intent.CATEGORY_LAUNCHER)
                && i.getStringExtra(MenuHostActivity.EXTRA_SHORTCUT) == null && i.getStringExtra(MenuHostActivity.EXTRA_GO) == null;
        return IntroStart.shouldPlay(drawer, fresh, introOn(a), ArtStore.rom(a).isFile() && ArtStore.ready(a), processAlive(a, ":air"));
    }

    /** A.I.R.'s SEGA logo and title with its music over this menu (same task); GameMenuHost hands back with EXTRA_INTRO_DONE */
    public static void playIntro(Activity a) {
        // A.I.R. has Sonic 3's title intro only
        String[] args = IntroStart.airArgs("s3", MenuPrefs.volumeSet(a, MenuPrefs.MUSIC_VOLUME) ? MenuPrefs.volume(a, MenuPrefs.MUSIC_VOLUME) : null,
                MenuPrefs.volumeSet(a, MenuPrefs.SFX_VOLUME) ? MenuPrefs.volume(a, MenuPrefs.SFX_VOLUME) : null);
        setRunning(a, "");
        Intent i = new Intent(a, GameActivity.class)
                .putExtra(GameMenuHost.EXTRA_GAME, "s3").putExtra(GameMenuHost.EXTRA_SLOT, -1).putExtra(GameMenuHost.EXTRA_ARGS, args)
                .putExtra(GameMenuHost.EXTRA_RETURN, MenuEnv.get().menu(a).getClassName())
                .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
        a.startActivity(i);
        a.overridePendingTransition(0, 0);
    }

    /** A.I.R.'s own menus, untouched (its Options, Extras, sound test) */
    public static void airMenus(Activity a) {
        killGames(a);
        setRunning(a, "");
        a.startActivity(new Intent(a, GameActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
    }

    public static void delete(Context c, int slot) {
        if (slot < 0 || slot >= 8) return;
        String m = S3kModes.slotMode(Slots.metaDir(c), slot);
        S3kModes.delete(Slots.airDir(c), Slots.metaDir(c), Slots.thumbDir(c), slot);
        String[] l = Slots.last(c);
        if (m != null && l != null && l[0].equals(m) && l[1].equals(Integer.toString(slot))) new File(Slots.metaDir(c), "last.txt").delete();
    }

    // ---------------------------------------------------------------- processes
    private static String running(Context c) { return c.getSharedPreferences("launcher", Context.MODE_PRIVATE).getString("running", ""); }

    private static void setRunning(Context c, String s) { c.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit().putString("running", s).commit(); }

    static boolean processAlive(Context c, String suffix) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null || am.getRunningAppProcesses() == null) return false;
        for (ActivityManager.RunningAppProcessInfo p : am.getRunningAppProcesses()) if (p.processName.equals(c.getPackageName() + suffix)) return true;
        return false;
    }

    /** the engine keeps static state: a game never starts in a process that ran one before */
    static void killGames(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null || am.getRunningAppProcesses() == null) return;
        boolean killed = false;
        for (ActivityManager.RunningAppProcessInfo p : am.getRunningAppProcesses())
            if (p.processName.equals(c.getPackageName() + ":air")) {
                Process.killProcess(p.pid);
                killed = true;
            }
        if (killed) {
            try {
                Thread.sleep(300);
            } catch (InterruptedException ignored) {
            }
        }
    }
}

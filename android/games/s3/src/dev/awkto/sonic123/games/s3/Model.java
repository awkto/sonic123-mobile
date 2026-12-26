// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games.s3;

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
import dev.awkto.sonic123.menu.S3kSlots;
import dev.awkto.sonic123.menu.Scope;
import dev.awkto.sonic123.menu.SlotConfig;
import dev.awkto.sonic123.menu.Slots;

/**
 * What the menu page and the pause page know and do: the app's state as JSON and the actions behind its buttons. The save slots are
 * A.I.R.'s own data select slots of the Sonic 3 cartridge (sonic123/slots-s3.bin), read and written through the shared Slots code;
 * the setup of a slot (jump volume, Tails assist) is its record in files/meta, as in Sonic Classics.
 */
public final class Model {
    public static final String GAME = "s3";
    /** the six zones of Sonic 3, as the page names them, and their A.I.R. zone numbers (the high byte of zone/act) */
    public static final String[] ZONES = { "aiz", "hcz", "mgz", "cnz", "icz", "lbz" };
    public static final int[] ZONE_NO = { 0, 1, 2, 3, 5, 6 };
    private static final String[] ZONE_NAMES = { "Angel Island", "Hydrocity", "Marble Garden", "Carnival Night", "IceCap", "Launch Base" };
    /** A.I.R.'s stage keys of the quick start (-stage=) per zone */
    private static final String[] CHAR_IDS = { "st", "sonic", "tails" };

    private Model() {}

    public static GameDef game() { return GameDef.byId(GAME); }

    /**
     * The "& Knuckles" add-on's cartridge (sk, s3k) that holds a save in a place of this app's list, null when the place is free for Sonic 3.
     * The add-on is off whenever this menu shows: its saves stay where they are, are shown locked, and cannot be played, replaced or deleted here.
     */
    static String locked(Context c, int place) {
        return place >= 0 && MenuEnv.get().addonSupported(c) ? S3Addon.lockedMode(Slots.airDir(c), Slots.metaDir(c), place) : null;
    }

    public static String charId(int engineId) { return CHAR_IDS[Math.max(0, Math.min(2, engineId))]; }

    public static int charEngine(String id) {
        for (int i = 0; i < CHAR_IDS.length; i++) if (CHAR_IDS[i].equals(id)) return i;
        return 0;
    }

    /** the setup of a slot (>= 0) or the starting values of the next new slot (-1), always the Sonic 3 cartridge */
    public static SlotConfig config(Context c, int slot) {
        SlotConfig sc = slot >= 0 ? Slots.config(c, game(), slot) : SlotConfig.defaults("s3k", Slots.metaDir(c), -1);
        sc.mode = GAME;
        return sc;
    }

    // ---------------------------------------------------------------- state
    private static JSONObject slotJson(Context c, Slots.Slot s) throws Exception {
        if (s.empty) return null;
        JSONObject o = new JSONObject();
        int zi = Math.max(0, s.zoneKey >> 8), z = 0;
        for (int i = 0; i < ZONE_NO.length; i++) if (ZONE_NO[i] == zi) z = i;
        int act = 1;
        if (s.act != null && s.act.startsWith(ZONE_NAMES[z]) && s.act.matches(".*\\s[12]$")) act = s.act.charAt(s.act.length() - 1) - '0';
        o.put("zone", ZONES[z]).put("act", act).put("ch", charId(s.character)).put("lives", s.lives).put("em", s.emMask & 0x7F)
                .put("clear", s.complete).put("played", s.playedMs > 0 ? Slots.played(s.playedMs) : "");
        return o;
    }

    public static JSONObject state(Context c, int ctxSlot) {
        JSONObject o = new JSONObject();
        try {
            o.put("ver", MenuEnv.get().versionName(c));
            o.put("rom", ArtStore.rom(c).isFile());
            o.put("art", ArtStore.ready(c));
            MenuEnv env = MenuEnv.get();
            int was = MenuPrefs.get(c, MenuPrefs.SLOTS);
            if (env.sharedSlots()) MenuPrefs.set(c, MenuPrefs.SLOTS, 1); // the menu's eight TVs, whatever the host shows
            Slots.Slot[] all = Slots.read(c, game());
            if (env.sharedSlots()) MenuPrefs.set(c, MenuPrefs.SLOTS, was);
            JSONArray sl = new JSONArray();
            for (int i = 0; i < 8; i++) {
                int pl = env.slot(i);
                String lk = locked(c, pl);
                sl.put(lk != null ? new JSONObject().put("locked", lk) : pl >= 0 && pl < all.length ? slotJson(c, all[pl]) : null);
            }
            o.put("slots", sl);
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
            SlotConfig sc = config(c, ctxSlot >= 0 ? MenuEnv.get().slot(ctxSlot) : -1);
            op.put("jump", sc.getInt(PlayModes.JUMP_VOL));
            op.put("assist", sc.on(PlayModes.FLIGHT_ASSIST));
            o.put("o", op);
            o.put("nosave", MenuPrefs.getInt(c, "s3NoSaveChar", 0));
            o.put("st", env.soundtrack(c));
            if (env.addonSupported(c)) o.put("addon", new JSONObject().put("on", env.addonOn(c)));
            o.put("shortcut", env.shortcutSupported(c));
            o.put("pinned", env.shortcutAsked(c));
        } catch (Exception e) {
            android.util.Log.w("sonic3", "state", e);
        }
        return o;
    }

    /** the menu slot Continue resumes (of the places this menu shows): the one played last if it has a save, else the most recently played used one, else -1 */
    public static int lastSlot(Context c, Slots.Slot[] all) {
        MenuEnv env = MenuEnv.get();
        String[] l = Slots.last(c);
        if (l != null && l[0].equals(GAME)) {
            try {
                int i = Integer.parseInt(l[1]);
                if (i >= 0 && i < all.length && !all[i].empty && env.menuSlot(i) >= 0) return env.menuSlot(i);
            } catch (NumberFormatException ignored) {
            }
        }
        int best = -1, first = -1;
        long bl = -1;
        for (int i = 0; i < all.length; i++) {
            int m = env.menuSlot(i);
            if (all[i].empty || m < 0) continue;
            if (first < 0 || m < first) first = m;
            if (all[i].lastPlayed > bl) {
                bl = all[i].lastPlayed;
                best = m;
            }
        }
        return best < 0 ? first : best;
    }

    // ---------------------------------------------------------------- options
    /** one option of the page; slot >= 0: that slot's setup, -1: the starting values of the next new slot. Returns false when unknown. */
    public static boolean setOption(Context c, String key, String val, int slot) {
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
            case "intro": MenuPrefs.putInt(c, IntroStart.prefKey(GAME), v != 0 ? 1 : 0); return true;
            case "jump":
            case "assist": {
                if (slot >= 0 && ((slot = MenuEnv.get().slot(slot)) < 0 || locked(c, slot) != null)) return false; // a menu slot with no place, or a locked save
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
    private static String charName(int ch) { return game().charName(ch); }

    /** a new game in a slot (-1: No save) with a character (0 Sonic and Tails, 1 Sonic, 2 Tails) */
    public static void startNew(Activity a, int slot, int ch) {
        if (slot >= 0 && (slot = MenuEnv.get().slot(slot)) < 0) return; // a menu slot with no place: ignored, never started as No save
        if (locked(a, slot) != null) return; // an S&K / S3&K save of the add-on: never overwritten from here
        SlotConfig sc = SlotConfig.defaults("s3k", Slots.metaDir(a), slot);
        sc.mode = GAME;
        sc.character = ch;
        EngineStart.Launch l = EngineStart.newGame(sc, slot, game().startZone, null);
        if (slot >= 0) {
            sc.writeNew(Slots.metaDir(a));
            new File(Slots.thumbDir(a), GAME + "-" + slot + ".png").delete();
            S3kSlots.setOwner(Slots.metaDir(a), slot, GAME);
        } else {
            MenuPrefs.putInt(a, "s3NoSaveChar", ch);
        }
        sc.remember(Slots.metaDir(a));
        run(a, slot, l, ch);
    }

    public static void continueSlot(Activity a, int slot) {
        if (slot >= 0) slot = MenuEnv.get().slot(slot);
        Slots.Slot[] all = Slots.read(a, game());
        if (slot < 0 || slot >= all.length || all[slot].empty) return;
        int ch = all[slot].character;
        String key = GAME + ":" + slot;
        if (key.equals(running(a)) && processAlive(a, ":air")) { // still running in the background: back to it
            a.startActivity(new Intent(a, GameActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        }
        SlotConfig sc = config(a, slot);
        sc.character = ch;
        run(a, slot, EngineStart.continueSlot(sc, slot), ch);
    }

    /** a zone and act with no save (A.I.R.'s quick start), played as a character; zone is a page id (aiz..lbz) */
    public static void level(Activity a, String zone, int act, int ch) {
        SlotConfig sc = config(a, -1);
        sc.character = ch;
        String[] keys = { "aiz", "hcz", "mgz", "cnz", "fbz", "icz", "lbz" };
        String key = zone + act;
        EngineStart.Launch l = EngineStart.quick(sc, key, 0, GameDef.airCharArg(ch));
        run(a, -1, l, ch);
    }

    private static void run(Activity a, int slot, EngineStart.Launch l, int ch) {
        EngineStart.volumes(l, "s3k", MenuPrefs.volumeSet(a, MenuPrefs.MUSIC_VOLUME) ? MenuPrefs.volume(a, MenuPrefs.MUSIC_VOLUME) : null,
                MenuPrefs.volumeSet(a, MenuPrefs.SFX_VOLUME) ? MenuPrefs.volume(a, MenuPrefs.SFX_VOLUME) : null);
        launch(a, slot, l.argv(), charName(ch), ch);
    }

    private static void launch(Activity a, int slot, String[] args, String who, int ch) {
        killGames(a);
        String scope = Scope.of(a);
        if (scope != null) { // a hosted launcher: its own slot file, not the card's (the engine reads -s123slots=)
            Slots.airDir(a).mkdirs();
            args = Arrays.copyOf(args, args.length + 1);
            args[args.length - 1] = "-s123slots=" + Slots.airDir(a).getAbsolutePath();
        }
        Intent i = new Intent(a, GameActivity.class)
                .putExtra(GameMenuHost.EXTRA_GAME, GAME).putExtra(GameMenuHost.EXTRA_SLOT, slot)
                .putExtra(GameMenuHost.EXTRA_ARGS, args).putExtra(GameMenuHost.EXTRA_WHO, who)
                .putExtra(GameMenuHost.EXTRA_HOME, MenuEnv.get().menu(a).getClassName())
                .putExtra("s123noSuper", ch == 2) // Tails has no Super form in Sonic 3: no SUPER button
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        if (MenuEnv.get().skinId() != null) i.putExtra(GameMenuHost.EXTRA_SKIN, MenuEnv.get().skinId());
        if (scope != null) i.putExtra(GameMenuHost.EXTRA_SCOPE, scope);
        if (slot >= 0) Slots.setLast(a, GAME, slot);
        setRunning(a, slot >= 0 ? GAME + ":" + slot : "");
        a.startActivity(i);
    }

    // ---------------------------------------------------------------- the game's intro (#108)
    static boolean introOn(Context c) {
        String k = IntroStart.prefKey(GAME);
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
        String[] args = IntroStart.airArgs(GAME, MenuPrefs.volumeSet(a, MenuPrefs.MUSIC_VOLUME) ? MenuPrefs.volume(a, MenuPrefs.MUSIC_VOLUME) : null,
                MenuPrefs.volumeSet(a, MenuPrefs.SFX_VOLUME) ? MenuPrefs.volume(a, MenuPrefs.SFX_VOLUME) : null);
        setRunning(a, "");
        Intent i = new Intent(a, GameActivity.class)
                .putExtra(GameMenuHost.EXTRA_GAME, GAME).putExtra(GameMenuHost.EXTRA_SLOT, -1).putExtra(GameMenuHost.EXTRA_ARGS, args)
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
        slot = MenuEnv.get().slot(slot);
        if (slot < 0 || locked(c, slot) != null) return;
        S3kSlots.clearPlace(Slots.airDir(c), Slots.metaDir(c), Slots.thumbDir(c), GAME, slot);
        S3kSlots.clearOwnerIf(Slots.metaDir(c), slot, GAME);
        String[] l = Slots.last(c);
        if (l != null && l[0].equals(GAME) && l[1].equals(Integer.toString(slot))) new File(Slots.metaDir(c), "last.txt").delete();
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

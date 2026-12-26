// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games.s2;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.os.Process;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;

import dev.awkto.sonic123.menu.EngineStart;
import dev.awkto.sonic123.menu.GameDef;
import dev.awkto.sonic123.menu.GameMenuHost;
import dev.awkto.sonic123.menu.IntroStart;
import dev.awkto.sonic123.menu.MenuPrefs;
import dev.awkto.sonic123.menu.PlayModes;
import dev.awkto.sonic123.menu.SlotConfig;
import dev.awkto.sonic123.menu.Slots;

/**
 * What the menu page knows and does: the app's state as JSON and the actions behind its buttons. The save slots are the ones of the Sonic 2
 * card of Sonic Classics (SData.bin records, the setup of a slot in files/meta), read and written through the shared Slots code and started
 * through EngineStart, the same path as the card's own buttons. The pause is the game process's (GameMenuHost); the launch intent names this
 * menu as where Quit returns (EXTRA_RETURN).
 */
public final class Model {
    public static final String GAME = "s2";
    /** the page's zone ids in stage list order, and each one's first stage list index (Metropolis has 3 acts, the last four zones 1) */
    public static final String[] ZONES = { "ehz", "cpz", "arz", "cnz", "htz", "mcz", "ooz", "mpz", "scz", "wfz", "dez", "hpz" };
    private static final int[] FIRST = { 0, 2, 4, 6, 8, 10, 12, 14, 17, 18, 19, 20 };
    private static final int[] ACTS = { 2, 2, 2, 2, 2, 2, 2, 3, 1, 1, 1, 1 };
    /** the engine's player ids: 0 Sonic, 1 Tails, 2 Knuckles, 3 Sonic and Tails (the page's lead + buddy) */
    private static final String[] CHARS = { "sonic", "tails", "knuckles", "sonic" };
    private static final String[] BUDDIES = { "none", "none", "none", "tails" };
    private static final String[] CHAR_NAMES = { "Sonic", "Tails", "Knuckles", "Sonic & Tails" };
    private static final String BOX_KEY = "s2BoxArt";

    private Model() {}

    public static GameDef game() { return GameDef.byId(GAME); }

    /** the setup of a slot (>= 0) or the starting values of the next new slot (-1) */
    public static SlotConfig config(Context c, int slot) {
        return slot >= 0 ? Slots.config(c, game(), slot) : SlotConfig.defaults(GAME, Slots.metaDir(c), -1);
    }

    // ---------------------------------------------------------------- state
    private static JSONObject slotJson(Slots.Slot s) throws Exception {
        if (s.empty) return null;
        String zone;
        int act;
        boolean clear = false;
        if (s.complete) {
            zone = "dez";
            act = 1;
            clear = true;
        } else if ("Special Stage".equals(s.zone)) {
            zone = "ss";
            act = Math.max(1, Math.min(7, s.zoneKey + 1));
        } else {
            int z = ZONES.length - 1;
            while (z > 0 && FIRST[z] > Math.max(0, s.zoneKey)) z--;
            zone = ZONES[z];
            act = Math.max(1, Math.min(ACTS[z], Math.max(0, s.zoneKey) - FIRST[z] + 1));
        }
        int em = Math.max(0, Math.min(7, s.emeralds));
        int pl = Math.max(0, Math.min(3, s.character));
        return new JSONObject().put("zone", zone).put("act", act).put("ch", CHARS[pl]).put("bud", BUDDIES[pl]).put("lives", s.lives)
                .put("gems", (1 << em) - 1).put("clear", clear).put("played", s.playedMs > 0 ? Slots.played(s.playedMs) : "");
    }

    public static JSONObject state(Context c, int ctxSlot) {
        JSONObject o = new JSONObject();
        try {
            o.put("ver", MenuEnv.get().versionName(c));
            o.put("rom", ArtStore.data(c).isFile());
            o.put("art", ArtStore.ready(c));
            if (!processAlive(c, ":rsdk")) Slots.restoreBanks(c); // slots 1-4 back in SData.bin after a run of 5-8
            Slots.Slot[] all = Slots.read(c, game());
            JSONArray sl = new JSONArray();
            for (Slots.Slot s : all) sl.put(slotJson(s));
            o.put("slots", sl);
            o.put("last", lastSlot(c, all));
            JSONObject op = new JSONObject();
            op.put("zoom", Math.max(0, Math.min(2, MenuPrefs.get(c, MenuPrefs.ZOOM))));
            op.put("ff", MenuPrefs.ffSpeed(c));
            op.put("skip", MenuPrefs.get(c, MenuPrefs.SKIP) >= 1);
            op.put("music", Math.round(MenuPrefs.volume(c, MenuPrefs.MUSIC_VOLUME) / 10f));
            op.put("sfx", Math.round(MenuPrefs.volume(c, MenuPrefs.SFX_VOLUME) / 10f));
            SlotConfig sc = config(c, ctxSlot >= 0 && ctxSlot < all.length ? ctxSlot : -1);
            op.put("jump", Math.round(sc.getInt(PlayModes.JUMP_VOL) / 10f)); // 10, 5 or 2: the game keeps three levels
            op.put("assist", sc.on(PlayModes.FLIGHT_ASSIST));
            op.put("box", MenuPrefs.getInt(c, BOX_KEY, 0));
            op.put("intro", introOn(c));
            op.put("touch", MenuPrefs.get(c, MenuPrefs.TOUCH) == 1);
            o.put("o", op);
        } catch (Exception e) {
            android.util.Log.w("sonic2", "state", e);
        }
        return o;
    }

    /** the slot Continue resumes: the one played last if it has a save, else the most recently played used one, else the first used, else -1 */
    public static int lastSlot(Context c, Slots.Slot[] all) {
        String[] l = Slots.last(c);
        if (l != null && l[0].equals(GAME)) {
            try {
                int i = Integer.parseInt(l[1]);
                if (i >= 0 && i < all.length && !all[i].empty) return i;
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
        int v;
        try {
            v = Integer.parseInt(val);
        } catch (NumberFormatException e) {
            return false;
        }
        switch (key) {
            case "zoom": MenuPrefs.set(c, MenuPrefs.ZOOM, Math.max(0, Math.min(2, v))); return true;
            case "ff": MenuPrefs.set(c, MenuPrefs.FF, Math.max(0, Math.min(2, v - 2))); return true;
            case "skip": MenuPrefs.set(c, MenuPrefs.SKIP, v != 0 ? Math.max(1, MenuPrefs.get(c, MenuPrefs.SKIP)) : 0); return true;
            case "music": MenuPrefs.setVolume(c, MenuPrefs.MUSIC_VOLUME, Math.max(0, Math.min(10, v)) * 10); return true;
            case "sfx": MenuPrefs.setVolume(c, MenuPrefs.SFX_VOLUME, Math.max(0, Math.min(10, v)) * 10); return true;
            case "box": MenuPrefs.putInt(c, BOX_KEY, Math.max(0, Math.min(2, v))); return true;
            case "touch": MenuPrefs.set(c, MenuPrefs.TOUCH, v != 0 ? 1 : 0); return true;
            case "intro": MenuPrefs.putInt(c, IntroStart.prefKey(GAME), v != 0 ? 1 : 0); return true;
            case "jump":
            case "assist": {
                if (slot >= Slots.read(c, game()).length) slot = -1;
                SlotConfig sc = config(c, slot);
                if (key.equals("jump")) sc.set(PlayModes.JUMP_VOL, v >= 8 ? "100" : v >= 3 ? "50" : "20"); // the nearest of the three levels
                else sc.set(PlayModes.FLIGHT_ASSIST, v != 0 ? "1" : "0");
                if (slot >= 0) sc.write(Slots.metaDir(c));
                sc.remember(Slots.metaDir(c));
                return true;
            }
            default: return false;
        }
    }

    // ---------------------------------------------------------------- starting a game
    /** a new game in a slot (-1: No save) as an engine player id (0 Sonic, 1 Tails, 2 Knuckles, 3 Sonic and Tails), the card's own path: write the setup, then EngineStart */
    public static void startNew(Activity a, int slot, int ch) {
        ch = Math.max(0, Math.min(3, ch));
        SlotConfig sc = SlotConfig.defaults(GAME, Slots.metaDir(a), slot);
        sc.character = ch;
        EngineStart.Launch l = EngineStart.newGame(sc, slot, game().startZone, null);
        if (slot >= 0) {
            sc.writeNew(Slots.metaDir(a));
            new File(Slots.thumbDir(a), GAME + "-" + slot + ".png").delete();
        }
        sc.remember(Slots.metaDir(a));
        run(a, slot, l, ch, -1);
    }

    public static void continueSlot(Activity a, int slot) {
        Slots.Slot[] all = Slots.read(a, game());
        if (slot < 0 || slot >= all.length || all[slot].empty) return;
        int ch = all[slot].character;
        String key = GAME + ":" + slot;
        if (key.equals(running(a)) && processAlive(a, ":rsdk")) { // still running in the background: back to it
            a.startActivity(MenuEnv.get().gameIntent(a, -1, 0).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        }
        run(a, slot, EngineStart.continueSlot(config(a, slot), slot), ch, -1);
    }

    /** a zone and act with no save (the engine's stage list start); zone is a page id (ehz..hpz), the player an engine player id */
    public static void level(Activity a, String zone, int act, int ch) {
        int z = 0;
        for (int i = 0; i < ZONES.length; i++) if (ZONES[i].equals(zone)) z = i;
        int stage = FIRST[z] + Math.max(1, Math.min(ACTS[z], act)) - 1;
        ch = Math.max(0, Math.min(3, ch));
        SlotConfig sc = config(a, -1);
        sc.character = ch;
        run(a, -1, EngineStart.quick(sc, "", stage, null), ch, stage);
    }

    private static void run(Activity a, int slot, EngineStart.Launch l, int ch, int stage) {
        EngineStart.volumes(l, GAME, MenuPrefs.volumeSet(a, MenuPrefs.MUSIC_VOLUME) ? MenuPrefs.volume(a, MenuPrefs.MUSIC_VOLUME) : null,
                MenuPrefs.volumeSet(a, MenuPrefs.SFX_VOLUME) ? MenuPrefs.volume(a, MenuPrefs.SFX_VOLUME) : null);
        launch(a, slot, l.argv(), CHAR_NAMES[ch], stage, ch);
    }

    private static void launch(Activity a, int slot, String[] args, String who, int stage, int ch) {
        killGames(a);
        if (slot >= 4) { // slots 5-8: their records go into SData.bin for this run, the engine plays them as its slots 1-4
            Slots.swapBank(a, GAME);
            args = args.clone();
            for (int k = 0; k < args.length; k++) if (args[k].startsWith("s123slot=")) args[k] = "s123slot=" + (slot - 4);
        }
        Intent i = MenuEnv.get().gameIntent(a, stage, ch)
                .putExtra(GameMenuHost.EXTRA_GAME, GAME).putExtra(GameMenuHost.EXTRA_SLOT, slot)
                .putExtra(GameMenuHost.EXTRA_ARGS, args).putExtra(GameMenuHost.EXTRA_WHO, who)
                .putExtra(GameMenuHost.EXTRA_RETURN, MenuEnv.get().menu(a).getClassName())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        if (MenuEnv.get().skinId() != null) i.putExtra(GameMenuHost.EXTRA_SKIN, MenuEnv.get().skinId());
        if (slot >= 0) Slots.setLast(a, GAME, slot);
        setRunning(a, slot >= 0 ? GAME + ":" + slot : "");
        a.startActivity(i);
    }

    public static void delete(Context c, int slot) {
        Slots.Slot[] all = Slots.read(c, game());
        if (slot < 0 || slot >= all.length) return;
        Slots.delete(c, game(), slot);
        String[] l = Slots.last(c);
        if (l != null && l[0].equals(GAME) && l[1].equals(Integer.toString(slot))) new File(Slots.metaDir(c), "last.txt").delete();
    }

    // ---------------------------------------------------------------- the game's intro
    static boolean introOn(Context c) {
        String k = IntroStart.prefKey(GAME);
        return IntroStart.optionOn(MenuPrefs.has(c, k) ? MenuPrefs.getInt(c, k, 1) : null);
    }

    /** a fresh start from the app drawer: the game's own intro first (IntroStart.shouldPlay) */
    public static boolean introDue(Activity a, Intent i, boolean fresh) {
        boolean drawer = i != null && Intent.ACTION_MAIN.equals(i.getAction()) && i.hasCategory(Intent.CATEGORY_LAUNCHER)
                && i.getStringExtra(MenuHostActivity.EXTRA_SHORTCUT) == null && i.getStringExtra(MenuHostActivity.EXTRA_GO) == null;
        return IntroStart.shouldPlay(drawer, fresh, introOn(a), ArtStore.data(a).isFile() && ArtStore.ready(a), processAlive(a, ":rsdk"));
    }

    /** the engine's SEGA logo and title with its music over this menu (the menu stays in its task); GameMenuHost hands back with EXTRA_INTRO_DONE */
    public static void playIntro(Activity a) {
        String[] args = IntroStart.rsdkArgs(GAME, MenuPrefs.volumeSet(a, MenuPrefs.MUSIC_VOLUME) ? MenuPrefs.volume(a, MenuPrefs.MUSIC_VOLUME) : null,
                MenuPrefs.volumeSet(a, MenuPrefs.SFX_VOLUME) ? MenuPrefs.volume(a, MenuPrefs.SFX_VOLUME) : null);
        setRunning(a, "");
        Intent i = MenuEnv.get().gameIntent(a, -1, 0)
                .putExtra(GameMenuHost.EXTRA_GAME, GAME).putExtra(GameMenuHost.EXTRA_SLOT, -1).putExtra(GameMenuHost.EXTRA_ARGS, args)
                .putExtra(GameMenuHost.EXTRA_RETURN, MenuEnv.get().menu(a).getClassName())
                .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
        if (MenuEnv.get().skinId() != null) i.putExtra(GameMenuHost.EXTRA_SKIN, MenuEnv.get().skinId());
        a.startActivity(i);
        a.overridePendingTransition(0, 0);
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

    /** the engines keep static state: a game never starts in a process that ran one before (the same four as the card's launch) */
    static void killGames(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null || am.getRunningAppProcesses() == null) return;
        boolean killed = false;
        for (ActivityManager.RunningAppProcessInfo p : am.getRunningAppProcesses()) {
            String n = p.processName, pk = c.getPackageName();
            if (n.equals(pk + ":rsdk") || n.equals(pk + ":air") || n.equals(pk + ":cd") || n.equals(pk + ":mania")) {
                Process.killProcess(p.pid);
                killed = true;
            }
        }
        if (killed) {
            try {
                Thread.sleep(300);
            } catch (InterruptedException ignored) {
            }
        }
        Slots.restoreBanks(c);
    }
}

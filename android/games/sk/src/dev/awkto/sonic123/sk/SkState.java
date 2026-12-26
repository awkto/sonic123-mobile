// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.sk;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;

import dev.awkto.sonic123.menu.AirSlotFile;
import dev.awkto.sonic123.menu.EngineStart;
import dev.awkto.sonic123.menu.GameDef;
import dev.awkto.sonic123.menu.IntroStart;
import dev.awkto.sonic123.menu.MenuPrefs;
import dev.awkto.sonic123.menu.PlayModes;
import dev.awkto.sonic123.menu.Scope;
import dev.awkto.sonic123.menu.SlotConfig;
import dev.awkto.sonic123.menu.Slots;

/** What the menu page shows (slots, options) and how its option changes are stored; used by the menu and the in-game pause page. */
final class SkState {
    static final String[] ZONE_IDS = { "aiz", "hcz", "mgz", "cnz", "fbz", "icz", "lbz", "mhz", "soz", "lrz", "ssz", "dez", "ddz" };

    private SkState() {}

    static GameDef game() { return GameDef.byId(SkPaths.GAME); }

    /** the zone id of a zone/act word (high byte; 0x16 / 0x17 are Hidden Palace and the Lava Reef boss acts) */
    static String zoneId(int zoneAct) {
        int z = zoneAct >> 8;
        if (z == 0x16) return (zoneAct & 0xFF) == 1 ? "hpz" : "lrz";
        if (z == 0x17) return "lrz";
        return z >= 0 && z < ZONE_IDS.length ? ZONE_IDS[z] : "mhz";
    }

    private static String charId(int engineId) { return engineId == 3 || engineId == 4 ? "knuckles" : "sonic"; }

    /** the engine place of a menu slot (-1 and below stay as they are: No save, a new slot's defaults) */
    static int place(Context c, int menuSlot) {
        return menuSlot < 0 ? menuSlot : SkPaths.env().slotAdapter().engineSlot(c, menuSlot);
    }

    static JSONArray slots(Context c) throws Exception {
        boolean shared = Scope.of(c) != null; // a hosted launcher: not the host's own slot count
        int was = MenuPrefs.get(c, MenuPrefs.SLOTS);
        MenuPrefs.set(c, MenuPrefs.SLOTS, 1); // the mockup's eight TVs
        Slots.Slot[] all = Slots.read(c, game());
        if (shared) MenuPrefs.set(c, MenuPrefs.SLOTS, was); // not the host's own slot count
        JSONArray a = new JSONArray();
        File f = Slots.airSlots(c, SkPaths.GAME);
        for (int i = 0; i < 8; i++) {
            int pl = place(c, i);
            Slots.Slot s = pl >= 0 && pl < all.length ? all[pl] : null;
            if (s == null || s.empty) { a.put(JSONObject.NULL); continue; }
            JSONObject o = new JSONObject();
            o.put("zone", zoneId(s.zoneKey));
            int act = 1;
            if (s.act != null && s.act.matches(".*[12]$")) act = s.act.charAt(s.act.length() - 1) - '0';
            o.put("act", act);
            o.put("ch", charId(s.character));
            o.put("lives", s.lives);
            o.put("em", s.emMask & 0x7F);
            byte[] rec = AirSlotFile.read(f, pl);
            o.put("cont", rec != null ? rec[9] & 0xFF : 0);
            o.put("buddy", false);
            if (s.complete) o.put("clear", (charId(s.character).equals("knuckles") ? "zp-cleark" : "zp-clear") + (s.superEmeralds >= 7 ? 1 : 0));
            a.put(o);
        }
        return a;
    }

    /** the menu slot played last that still has a save, else -1 */
    static int last(Context c) {
        String[] l = Slots.last(c);
        if (l != null && SkPaths.GAME.equals(l[0])) {
            try {
                int i = Integer.parseInt(l[1]);
                if (i >= 0 && i < 8 && AirSlotFile.used(Slots.airSlots(c, SkPaths.GAME), i)) return SkPaths.env().slotAdapter().menuSlot(c, i);
            } catch (NumberFormatException ignored) {
            }
        }
        return -1;
    }

    static boolean used(Context c, int slot) {
        return slot >= 0 && AirSlotFile.used(Slots.airSlots(c, SkPaths.GAME), slot);
    }

    /** the setup of a slot (No save: -1; a slot without a save or "-2": the values a new slot starts from) */
    static SlotConfig config(Context c, int slot) {
        File meta = Slots.metaDir(c);
        SlotConfig sc = slot < -1 || (slot >= 0 && !used(c, slot)) ? SlotConfig.defaults("s3k", meta, slot < 0 ? -1 : slot) : Slots.config(c, game(), slot);
        sc.mode = SkPaths.GAME;
        return sc;
    }

    /** #108: the menu option "Play intro on start" (on by default) */
    static boolean introOn(Context c) {
        String k = IntroStart.prefKey(SkPaths.GAME);
        return IntroStart.optionOn(MenuPrefs.has(c, k) ? MenuPrefs.getInt(c, k, 1) : null);
    }

    /** #108: A.I.R.'s intro arguments with the volume sliders */
    static String[] introArgs(Context c) {
        return IntroStart.airArgs(SkPaths.GAME, MenuPrefs.volumeSet(c, MenuPrefs.MUSIC_VOLUME) ? MenuPrefs.volume(c, MenuPrefs.MUSIC_VOLUME) : null,
                MenuPrefs.volumeSet(c, MenuPrefs.SFX_VOLUME) ? MenuPrefs.volume(c, MenuPrefs.SFX_VOLUME) : null);
    }

    static JSONObject options(Context c, int slot) throws Exception {
        JSONObject o = new JSONObject();
        o.put("zoom", MenuPrefs.get(c, MenuPrefs.ZOOM) >= 1 ? 2 : 1);
        o.put("ff", MenuPrefs.ffSpeed(c));
        String sk = new String[] { "off", "on", "auto" }[Math.max(0, Math.min(2, MenuPrefs.get(c, MenuPrefs.SKIP)))];
        o.put("skipEnd", sk);
        o.put("skipCut", sk);
        o.put("music", MenuPrefs.volume(c, MenuPrefs.MUSIC_VOLUME) / 10);
        o.put("sfx", MenuPrefs.volume(c, MenuPrefs.SFX_VOLUME) / 10);
        o.put("intro", introOn(c));
        o.put("touch", MenuPrefs.get(c, MenuPrefs.TOUCH) == 1);
        int jv = 100;
        try { jv = Integer.parseInt(config(c, slot).get(PlayModes.JUMP_VOL)); } catch (NumberFormatException ignored) {}
        o.put("jump", Math.max(0, Math.min(10, jv / 10)));
        return o;
    }

    /** store one option (menu or pause); returns the engine value for a live change */
    static void setOption(Context c, String k, String v, int slot) {
        int n;
        try { n = Integer.parseInt(v); } catch (NumberFormatException e) { n = -1; }
        switch (k) {
            case "zoom": MenuPrefs.set(c, MenuPrefs.ZOOM, n >= 2 ? 1 : 0); break;
            case "ff": MenuPrefs.set(c, MenuPrefs.FF, Math.max(0, Math.min(2, n - 2))); break;
            case "skipEnd": case "skipCut": MenuPrefs.set(c, MenuPrefs.SKIP, v.equals("off") ? 0 : v.equals("on") ? 1 : 2); break;
            case "music": MenuPrefs.setVolume(c, MenuPrefs.MUSIC_VOLUME, n * 10); break;
            case "sfx": MenuPrefs.setVolume(c, MenuPrefs.SFX_VOLUME, n * 10); break;
            case "touch": MenuPrefs.set(c, MenuPrefs.TOUCH, n > 0 ? 1 : 0); break;
            case "intro": MenuPrefs.putInt(c, IntroStart.prefKey(SkPaths.GAME), n > 0 || v.equals("true") ? 1 : 0); break; // #108
            case "jump": {
                SlotConfig sc = config(c, slot);
                sc.set(PlayModes.JUMP_VOL, n >= 10 ? "100" : n >= 5 ? "50" : "20");
                File meta = Slots.metaDir(c);
                if (slot >= -1 && !(slot >= 0 && !used(c, slot))) sc.write(meta);
                sc.remember(meta);
                break;
            }
            default:
        }
    }

    /** the engine arguments of a continue / new game / level start (EngineStart, as the main app does) */
    static EngineStart.Launch continueLaunch(Context c, int slot) { return EngineStart.continueSlot(config(c, slot), slot); }

    /** slot: an engine place (or -1, No save) */
    static EngineStart.Launch newLaunch(Context c, int slot, int character) {
        SlotConfig sc = SlotConfig.defaults("s3k", Slots.metaDir(c), slot);
        sc.mode = SkPaths.GAME;
        sc.character = character;
        EngineStart.Launch l = EngineStart.newGame(sc, slot, game().startZone, null);
        if (slot >= 0) {
            SkPaths.env().slotAdapter().claim(c, slot);
            sc.writeNew(Slots.metaDir(c));
            new File(Slots.thumbDir(c), SkPaths.GAME + "-" + slot + ".png").delete();
        }
        sc.remember(Slots.metaDir(c));
        return l;
    }

    static EngineStart.Launch levelLaunch(Context c, String zone, int act, int character) {
        SlotConfig sc = config(c, -1);
        String key = zone.equals("hpz") ? "0x1601" : zone + act;
        return EngineStart.quick(sc, key, 0, GameDef.airCharArg(character));
    }

    /** add the music / SFX sliders the player moved */
    static void volumes(Context c, EngineStart.Launch l) {
        EngineStart.volumes(l, "s3k", MenuPrefs.volumeSet(c, MenuPrefs.MUSIC_VOLUME) ? MenuPrefs.volume(c, MenuPrefs.MUSIC_VOLUME) : null,
                MenuPrefs.volumeSet(c, MenuPrefs.SFX_VOLUME) ? MenuPrefs.volume(c, MenuPrefs.SFX_VOLUME) : null);
    }

    static JSONObject sound(Context c) throws Exception {
        return SkPaths.env().soundtrackState(c);
    }
}

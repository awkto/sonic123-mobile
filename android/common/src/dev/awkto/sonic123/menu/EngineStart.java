// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SlotConfig -&gt; what each engine needs to start a run (wave 2). The launcher's startNew / continueGame / quickStart call
 * only this; it knows the four channels (plan section A):
 * <ul>
 *   <li>RSDKv4 (Sonic 1 / 2): engine arguments s123slot= s123new= s123nosave= ...</li>
 *   <li>A.I.R. (Sonic 3 &amp; Knuckles): -s123game= -s123slot= -s123chars= -s123zone= ...</li>
 *   <li>TimeFlash (Sonic CD): a NativeStart line and [TimeFlash] settings</li>
 *   <li>Mania Mobile: the DirectStart numbers</li>
 * </ul>
 * A slot that has no setup record (every save made before wave 2) starts with exactly the arguments of 1.1.2: a rule only adds
 * an argument when the slot's record sets it to something other than the default.
 *
 * Plain Java (host tests). The slot passed to the RSDK arguments is the engine's own 0-3 (the launcher swaps slots 5-8 in).
 */
public final class EngineStart {
    /** what to hand the activity */
    public static final class Launch {
        /** engine arguments (RSDKv4, A.I.R., Sonic CD "intro" and the like; empty for Mania and CD) */
        public final List<String> args = new ArrayList<>();
        /** Sonic CD: TimeFlash's NativeStart value, null for other games */
        public String nativeStart;
        /** Sonic CD: [TimeFlash] settings this run adds on top of the app's (per slot rules) */
        public final Map<String, String> cdSettings = new LinkedHashMap<>();
        /** Sonic Mania: DirectStart.bin numbers: slot, newGame, character, zone, mode (0 Mania, 1 Encore), setup word (0 = none) */
        public int[] mania;
        public String who;

        public String[] argv() { return args.toArray(new String[0]); }
    }

    // The engines read these since wave 2 (docs/engine-options.md): RSDKv4 s123jumpvol= s123noflightassist=1 s123musicvol= s123sfxvol=,
    // A.I.R. -s123jumpvol= -s123opt=noflightassist -s123musicvol= -s123sfxvol=
    public static final boolean RSDK_RULES = true;
    public static final boolean AIR_RULES = true;
    /** A.I.R.'s own default music and sound effect volume is 80, RSDKv4's 100: the app's sliders are normalised so that 100% is
     *  what each engine does on its own (A.I.R.: the argument is 80 at 100%) */
    public static final int AIR_DEFAULT_VOLUME = 80;

    /** a slider percent (100 = the engine's own level) as the engine's value */
    public static int engineVolume(String card, int pct) {
        int p = Math.max(0, Math.min(100, pct));
        return card.equals("s3k") ? Math.round(p * AIR_DEFAULT_VOLUME / 100f) : p;
    }

    /** the music / SFX volume arguments of RSDKv4 and A.I.R. (the sliders of all games); null percent = not moved, no argument */
    public static void volumes(Launch l, String card, Integer musicPct, Integer sfxPct) {
        boolean air = card.equals("s3k"), rsdk = card.equals("s1") || card.equals("s2");
        if (!air && !rsdk) return;
        String pre = air ? "-s123" : "s123";
        if (musicPct != null) l.args.add(pre + "musicvol=" + engineVolume(card, musicPct));
        if (sfxPct != null) l.args.add(pre + "sfxvol=" + engineVolume(card, sfxPct));
    }
    /** Mania Mobile: DirectStart.bin version 2 (M1); until then the app writes version 1 and drops mode / setup */
    public static final boolean MANIA_DIRECTSTART_V2 = false;
    /** TimeFlash: NoBoss / NoFlight (T0, T2, T3); unknown keys in settings.ini are ignored by the pinned v0.9.12 */
    public static final boolean CD_RULES = true;

    private EngineStart() {}

    // ---------------------------------------------------------------- continue
    /** an existing save: its engine slot, the character it was saved with (for the pause sheet's name) */
    public static Launch continueSlot(SlotConfig c, int slot) {
        Launch l = new Launch();
        switch (c.card) {
            case "cd":
                l.nativeStart = "continue " + (slot + 1);
                break;
            case "mania":
                l.mania = new int[] { c.mode.equals("encore") && slot >= 0 ? c.encoreBank() : slot, 0, 0, -1, c.mode.equals("encore") ? 1 : 0, 0 };
                break;
            case "s3k":
                l.args.add("-s123game=" + c.variant());
                l.args.add("-s123slot=" + slot);
                break;
            default:
                l.args.add("s123slot=" + slot);
        }
        rules(c, l, true);
        return l;
    }

    /** a finished A.I.R. game: the zone to play (data select index) */
    public static Launch airZone(SlotConfig c, int slot, int zone) {
        Launch l = continueSlot(c, slot);
        l.args.add(2, "-s123zone=" + zone);
        return l;
    }

    // ---------------------------------------------------------------- new game
    /** a new game in a slot (slot -1: No save); startZone = A.I.R. data select zone of the variant (-1 = the game's first) */
    public static Launch newGame(SlotConfig c, int slot, int startZone, String cdStartFolder) {
        Launch l = new Launch();
        int ch = Math.max(0, c.character);
        switch (c.card) {
            case "cd": {
                String m = c.mode;
                if (slot < 0) l.nativeStart = "nosave " + m + (cdStartFolder != null ? " " + cdStartFolder : "");
                else if (cdStartFolder != null) l.nativeStart = "newlevel " + (slot + 1) + " " + m + " " + cdStartFolder;
                else l.nativeStart = "new " + (slot + 1) + " " + m;
                break;
            }
            case "mania":
                // Encore: the first number is the save bank (0-7), whatever the app slot; Mania Mode: the slot
                l.mania = new int[] { c.mode.equals("encore") && slot >= 0 ? c.encoreBank() : slot, 1, ch, -1, c.mode.equals("encore") ? 1 : 0, maniaSetup(c) };
                break;
            case "s3k":
                l.args.add("-s123game=" + c.variant());
                l.args.add("-s123slot=" + slot);
                l.args.add("-s123chars=" + ch);
                if (startZone >= 0) l.args.add("-s123zone=" + startZone);
                break;
            default:
                if (slot >= 0) {
                    l.args.add("s123slot=" + slot);
                    l.args.add("s123new=" + ch);
                } else l.args.add("s123nosave=" + ch);
        }
        rules(c, l, false);
        return l;
    }

    /** No save from a chosen act (the Extras / No save sheet): A.I.R. and RSDKv4 as before */
    public static Launch quick(SlotConfig c, String actKey, int actIndex, String airChar) {
        Launch l = new Launch();
        if (c.card.equals("cd")) {
            l.nativeStart = "nosave " + c.mode + " " + actKey;
            rules(c, l, false);
            return l;
        }
        if (c.card.equals("s3k")) {
            l.args.add("-s123game=" + c.variant());
            l.args.add("-s123slot=-1");
            l.args.add("-stage=" + actKey);
            l.args.add("-char=" + airChar);
        } else if (!c.card.equals("mania")) {
            l.args.add("s123menu=1"); // the stage and the player travel as intent extras (RsdkActivity)
        }
        rules(c, l, false);
        return l;
    }

    // ---------------------------------------------------------------- rules
    /** engine arguments of the slot's rules: only the ones a record sets (existing saves with no record add nothing) */
    private static void rules(SlotConfig c, Launch l, boolean existing) {
        boolean vol = c.isSet(PlayModes.JUMP_VOL) && !c.get(PlayModes.JUMP_VOL).equals("100");
        boolean noAssist = c.isSet(PlayModes.FLIGHT_ASSIST) && c.get(PlayModes.FLIGHT_ASSIST).equals("0")
                && PlayModes.hasTailsSidekick(c.card, c.mode, c.character, c.buddy);
        switch (c.card) {
            case "cd":
                if (!CD_RULES) break;
                if (c.isSet(PlayModes.SPIN_STYLE)) l.cdSettings.put("OriginalControls", c.get(PlayModes.SPIN_STYLE).equals("classic") ? "1" : "0");
                if (c.isSet(PlayModes.JUMP_VOL)) l.cdSettings.put("JumpVolume", c.get(PlayModes.JUMP_VOL));
                if (c.isSet(PlayModes.JUMP_SOUND)) l.cdSettings.put("JumpSound", c.get(PlayModes.JUMP_SOUND));
                if (c.isSet(PlayModes.SOUNDTRACK)) l.cdSettings.put("Soundtrack", c.get(PlayModes.SOUNDTRACK)); // jp | us, live: nativeSetSoundtrack
                // TODO(T0): [TimeFlash] NoBoss and the sidecar keys of the slot
                l.cdSettings.put("NoBoss", c.on(PlayModes.NO_BOSS) ? "true" : "false"); // [TimeFlash] NoBoss: a new game starts with it
                // no Tails sidekick in Sonic CD: no flight assist rule
                l.cdSettings.put("FlightCancel", flightCancel(c) ? "true" : "false"); // Down + Jump while a played Tails flies (off = the 2011 game)
                break;
            case "mania":
                // Mania: jump volume goes through Settings.ini (TODO M2), the rest through the setup word
                break;
            case "s3k":
                if (!AIR_RULES) break;
                if (vol) l.args.add("-s123jumpvol=" + c.get(PlayModes.JUMP_VOL));
                String opts = (noAssist ? "noflightassist" : "") + (flightCancel(c) ? (noAssist ? ":" : "") + "flightcancel" : "");
                if (!opts.isEmpty()) l.args.add("-s123opt=" + opts); // names are joined by ":"
                break;
            default:
                if (!RSDK_RULES) break;
                if (c.card.equals("s1") && c.isSet(PlayModes.SPIN_DASH)) l.args.add("s123spindash=" + c.get(PlayModes.SPIN_DASH)); // #67: on too (the game keeps the last value in its save RAM)
                if (vol) l.args.add("s123jumpvol=" + c.get(PlayModes.JUMP_VOL));
                if (noAssist) l.args.add("s123noflightassist=1");
                if (flightCancel(c)) l.args.add("s123flightcancel=1");
        }
    }

    /** the slot's Flight cancel switch is on (Down + Jump drops Tails out of flight; A.I.R. and Mania) */
    public static boolean flightCancel(SlotConfig c) {
        return c.on(PlayModes.FLIGHT_CANCEL); // unset: on for A.I.R., off for Mania (SlotConfig.get)
    }

    // ---------------------------------------------------------------- Mania
    private static boolean noAssist(SlotConfig c) {
        return c.isSet(PlayModes.FLIGHT_ASSIST) && c.get(PlayModes.FLIGHT_ASSIST).equals("0")
                && PlayModes.hasTailsSidekick(c.card, c.mode, c.character, c.buddy);
    }

    /** Mania's character flags (ID_*): the menu's ids 0 Sonic &amp; Tails, 1 Sonic, 2 Tails, 3 Knuckles, 4 Mighty, 5 Ray */
    public static int maniaFlag(int menuId) {
        return new int[] { 1, 1, 2, 4, 8, 16 }[Math.max(0, Math.min(5, menuId))];
    }

    /** SAVEGAME_SETUP_PACK(lead, buddy, swap, encoreLevels) | SAVEGAME_OPT_NOFLIGHT; 0 = the slot has no setup (a v1 start) */
    public static int maniaSetup(SlotConfig c) {
        if (!c.isSet(PlayModes.SWAP) && !c.isSet(PlayModes.FLIGHT_ASSIST) && !flightCancel(c) && c.buddy < 0 && !c.mode.equals("encore")) return 0;
        int ch = Math.max(0, c.character);
        int lead = maniaFlag(ch);
        int buddy = ch == 0 ? 2 : c.buddy >= 0 ? maniaFlag(c.buddy) : 0;
        int swap = c.get(PlayModes.SWAP).equals("free") ? 1 : c.get(PlayModes.SWAP).equals("encore") ? 2 : 0;
        int word = 0x5E000000 | lead | buddy << 8 | (swap & 0xF) << 16 | (c.mode.equals("encore") ? 1 : 0) << 20;
        if (noAssist(c)) word |= 1 << 21; // SAVEGAME_OPT_NOFLIGHT, now the sidekick flight assist
        if (flightCancel(c)) word |= 1 << 22; // SAVEGAME_OPT_FLIGHTCANCEL
        return word;
    }
}

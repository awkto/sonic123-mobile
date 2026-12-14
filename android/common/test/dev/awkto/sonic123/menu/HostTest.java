// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Host test of the menu's plain-Java data classes (no Android): MiniJson, PlayModes, SlotConfig, EngineStart, AirSlotFile and
 * S3kSlots with the 1.1.2 -> wave 2 save migration. tools/host-test.sh compiles and runs it.
 */
public final class HostTest {
    static int checks, fails;

    static boolean hasRule(String card, String key) {
        for (PlayModes.Rule r : PlayModes.rules(card, "x", 0, -1)) if (r.key.equals(key)) return true;
        return false;
    }

    static void ok(boolean cond, String what) {
        checks++;
        if (!cond) {
            fails++;
            System.out.println("FAIL: " + what);
        }
    }

    static void eq(Object a, Object b, String what) {
        ok(a == null ? b == null : a.equals(b), what + " (got " + a + ", want " + b + ")");
    }

    static File tmp() throws Exception {
        return Files.createTempDirectory("s123host").toFile();
    }

    public static void main(String[] args) throws Exception {
        json();
        configRoundTrip();
        launchArgs();
        migration();
        overflow();
        adoptAndCopy();
        launchPick();
        launcherScopes();
        cardResume();
        launcherPolicy();
        introStart();
        cdBossActs();
        s3kModes();
        s3kModeSlots();
        s3Addon();
        bossZoom();
        maniaSwap();
        System.out.println(checks + " checks, " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }

    /** Mania's SWAP button: a Classics slot start (setup word from the slot record) and a launcher / game-menu start (no record,
     *  the game picks the style itself) give the same answer for the same swap style, and a missing record never hides it */
    static void maniaSwap() {
        String[] ids = { "none", "free", "encore" };
        for (int style = 0; style <= 2; style++) {
            SlotConfig slot = new SlotConfig("mania", 0);
            slot.character = 0;
            slot.set(PlayModes.SWAP, ids[style]);
            int word = EngineStart.maniaSetup(slot);
            eq(ManiaSwap.ofWord(word), style, "slot start: the setup word carries swap style " + ids[style]);
            boolean fromSlot = ManiaSwap.show(true, ManiaSwap.ofWord(word), slot.get(PlayModes.SWAP));
            // the launcher has no slot record (slot -1, defaults = None): only the game's own report knows the style
            SlotConfig none = new SlotConfig("mania", -1);
            eq(none.get(PlayModes.SWAP), "none", "no record: the default style is none");
            boolean fromLauncher = ManiaSwap.show(true, style, none.get(PlayModes.SWAP));
            eq(fromLauncher, fromSlot, "launcher and slot agree for swap style " + ids[style]);
            eq(fromLauncher, style != 0, "SWAP shows for " + ids[style] + " only when a swap works");
        }
        ok(!ManiaSwap.show(false, 1, "free"), "no buddy in the act: no SWAP");
        ok(ManiaSwap.show(true, ManiaSwap.UNKNOWN, "free") && !ManiaSwap.show(true, ManiaSwap.UNKNOWN, "none"), "engine without a report: the record decides");
        eq(ManiaSwap.ofWord(0), 0, "no setup word: no swap");
    }

    /** #116: zoom is held at 1x in a boss fight unless the setting allows it; the player's level is never touched */
    static void bossZoom() {
        for (int wanted = 0; wanted <= 2; wanted++) {
            eq(BossZoom.level(wanted, false, false), wanted, "no boss: the player's zoom " + wanted + " stays");
            eq(BossZoom.level(wanted, false, true), 0, "boss, not allowed: 1x for zoom " + wanted);
            eq(BossZoom.level(wanted, true, true), wanted, "boss, allowed: zoom " + wanted + " stays");
            eq(BossZoom.level(wanted, true, false), wanted, "allowed, no boss: zoom " + wanted + " stays");
        }
        ok(BossZoom.locked(false, true), "locked: boss, not allowed");
        ok(!BossZoom.locked(true, true) && !BossZoom.locked(false, false) && !BossZoom.locked(true, false), "not locked in the other three cases");
        ok(!BossZoom.buttonVisible(false, true), "the zoom button hides in a boss fight");
        ok(BossZoom.buttonVisible(false, false) && BossZoom.buttonVisible(true, true), "the zoom button is back after the fight / when allowed");
        // a fight in a row: the level picked before the fight is what comes back
        int picked = 2;
        eq(BossZoom.level(picked, false, true), 0, "during the fight");
        eq(BossZoom.level(picked, false, false), 2, "after the fight the picked level returns");
    }

    /** the launchers' own save folders (ScopePaths): the layout under files/launchers/<scope>, the Data.rsdk link */
    /** #110: a Classics card brings back only a game a card started (the Mania launcher's run leaked into the card) */
    static void cardResume() {
        ok(ScopePaths.cardMayResume("mania:0", "mania:0", true, ""), "card run of this slot still running: resume");
        ok(!ScopePaths.cardMayResume("mania:0", "mania:0", true, "mania"), "the Mania launcher's run is never resumed by the card");
        ok(!ScopePaths.cardMayResume("mania:0", "mania:0", true, ScopePaths.runScope("mania")), "launcher scope written by the game process");
        ok(ScopePaths.cardMayResume("mania:0", "mania:0", true, ScopePaths.runScope(null)), "card launch writes the empty scope");
        ok(!ScopePaths.cardMayResume("mania:0", "mania:0", true, null), "no marker (unknown run): start fresh");
        ok(!ScopePaths.cardMayResume("mania:0", "mania:0", false, ""), "process gone: start fresh");
        ok(!ScopePaths.cardMayResume("mania:1", "mania:0", true, ""), "another slot is running: start fresh");
        ok(!ScopePaths.cardMayResume("cd:0", "cd:0", true, "cd"), "the CD launcher's run is not the CD card's");
    }

    static void launcherScopes() throws Exception {
        File base = tmp();
        eq(ScopePaths.dir(base, null), base, "no scope: the app's own folder");
        eq(ScopePaths.dir(base, ""), base, "empty scope: the app's own folder");
        eq(ScopePaths.dir(base, "../x"), base, "a path is not a scope");
        eq(ScopePaths.dir(base, "s3"), new File(new File(base, "launchers"), "s3"), "s3 launcher folder");
        eq(ScopePaths.dir(base, "sk").equals(ScopePaths.dir(base, "s3")), false, "launchers do not share a folder");
        eq(ScopePaths.dir(base, "sk").equals(base), false, "a launcher is not the card's folder");
        File real = new File(base, "s1/Data.rsdk");
        real.getParentFile().mkdirs();
        File link = new File(ScopePaths.dir(base, "s1"), "s1/Data.rsdk");
        eq(ScopePaths.link(real, link), false, "no data yet: no link");
        Files.write(real.toPath(), new byte[] { 1, 2, 3 });
        eq(ScopePaths.link(real, link), true, "link made");
        eq(Files.isSymbolicLink(link.toPath()), true, "it is a symbolic link, not a copy");
        eq(link.length(), 3L, "readable through the link");
        eq(ScopePaths.link(real, link), true, "again: nothing to do");
        File other = new File(base, "other.bin");
        Files.write(other.toPath(), new byte[] { 9 });
        Files.delete(link.toPath());
        Files.createSymbolicLink(link.toPath(), other.toPath());
        eq(ScopePaths.link(real, link), true, "a link that points elsewhere is replaced");
        eq(Files.readSymbolicLink(link.toPath()).equals(real.toPath()), true, "now points at the imported file");
        Files.delete(real.toPath());
        eq(ScopePaths.link(real, link), false, "data deleted: the link goes too");
        eq(Files.isSymbolicLink(link.toPath()), false, "no dangling link left");
        File cardSave = new File(base, "s1/SData.bin"), launcherSave = new File(ScopePaths.dir(base, "s1"), "s1/SData.bin");
        eq(cardSave.equals(launcherSave), false, "separate SData.bin");
        File air = new File(base, "ext"), a3 = ScopePaths.dir(air, "s3"), ak = ScopePaths.dir(air, "sk");
        AirSlotFile.write(AirSlotFile.file(new File(a3, "sonic123"), "s3"), 0, rec(0, 0, 0, 3));
        eq(AirSlotFile.used(AirSlotFile.file(new File(a3, "sonic123"), "s3"), 0), true, "the s3 launcher has its slot");
        eq(AirSlotFile.used(AirSlotFile.file(new File(ak, "sonic123"), "sk"), 0), false, "the sk launcher does not");
        eq(AirSlotFile.used(AirSlotFile.file(new File(air, "sonic123"), "s3"), 0), false, "the Classics card's s3 slots do not show it");
    }

    static void introStart() {
        ok(IntroStart.shouldPlay(true, true, true, true, false), "intro: drawer, fresh, on, ready, idle");
        ok(!IntroStart.shouldPlay(false, true, true, true, false), "intro: never from a shortcut");
        ok(!IntroStart.shouldPlay(true, false, true, true, false), "intro: not on a recreated activity");
        ok(!IntroStart.shouldPlay(true, true, false, true, false), "intro: option off");
        ok(!IntroStart.shouldPlay(true, true, true, false, false), "intro: no ROM / art yet");
        ok(!IntroStart.shouldPlay(true, true, true, true, true), "intro: a game runs in the background");
        ok(IntroStart.optionOn(null), "intro option on by default");
        ok(!IntroStart.optionOn(0), "intro option off");
        eq(IntroStart.prefKey("sk"), "introOnStart.sk", "intro pref key");
        eq(String.join(" ", IntroStart.airArgs("s3", null, null)), "-s123game=s3 -s123intro=2", "intro args, default volumes");
        eq(String.join(" ", IntroStart.airArgs("sk", 50, 100)), "-s123game=sk -s123intro=2 -s123musicvol=40 -s123sfxvol=80", "intro args with volumes");
        eq(String.join(" ", IntroStart.rsdkArgs("s1", null, null)), "s123intro=2", "rsdk intro args, default volumes");
        eq(String.join(" ", IntroStart.rsdkArgs("s2", 50, 100)), "s123intro=2 s123musicvol=" + EngineStart.engineVolume("s2", 50) + " s123sfxvol=" + EngineStart.engineVolume("s2", 100), "rsdk intro args with volumes");
        eq(IntroStart.CD_START, "intro 2", "cd intro start (the engine's S123Cd.cpp matches it)");
        ok(IntroStart.isTapArg("s123intro=2") && IntroStart.isTapArg("-s123intro=2"), "intro: both engines' tap arguments");
        ok(!IntroStart.isTapArg("s123intro=1") && !IntroStart.isTapArg("-s123intro=1") && !IntroStart.isTapArg(null), "intro: the Extras intro is not tap mode");
        ok(!IntroStart.titleOver(false, 0x08), "intro: demo before the title was seen is not the end");
        ok(!IntroStart.titleOver(true, 0x04), "intro: still on the title");
        ok(!IntroStart.titleOver(true, 0x84), "intro: title (loading bit)");
        ok(IntroStart.tap(0) == IntroStart.Tap.SKIP_ANIMATION, "intro: first tap while the title animates jumps to the finished title");
        ok(IntroStart.tap(1) == IntroStart.Tap.OPEN_MENU, "intro: a tap on the finished title opens the menu");
        ok(IntroStart.tap(-1) == IntroStart.Tap.OPEN_MENU, "intro: engine not loaded yet, a tap opens the menu");
        ok(IntroStart.titleOver(true, 0x08), "intro: the demo after the title ends it");
        ok(!IntroStart.titleOver(true, -1), "intro: unknown mode");
    }

    static void launcherPolicy() {
        eq(LauncherPolicy.enabled(false, false), Boolean.FALSE, "no data, shown: off");
        eq(LauncherPolicy.enabled(false, true), Boolean.FALSE, "no data, hidden: off");
        eq(LauncherPolicy.enabled(true, false), Boolean.TRUE, "data, shown: on");
        eq(LauncherPolicy.enabled(true, true), Boolean.FALSE, "data, hidden: off");
    }

    static void launchPick() {
        eq(LaunchPick.pick("intent", "static", "dflt"), "intent", "intent beats static");
        eq(LaunchPick.pick(null, "static", "dflt"), "static", "static beats default");
        eq(LaunchPick.pick(null, null, "dflt"), "dflt", "default last");
        eq(LaunchPick.pick(Boolean.FALSE, Boolean.TRUE, true), Boolean.FALSE, "intent false beats static true");
        eq(LaunchPick.pick(null, null, false), Boolean.FALSE, "flag default");
    }

    static void json() {
        Map<String, Object> m = MiniJson.parseObject("{\"a\":1,\"b\":\"x\\\"y\\/z\",\"c\":[1,\"s\",null,true],\"d\":{\"e\":-2.5}}");
        eq(m.get("a"), 1L, "int");
        eq(m.get("b"), "x\"y/z", "escapes");
        eq(((List<?>) m.get("c")).size(), 4, "list");
        eq(MiniJson.write(MiniJson.parse(MiniJson.write(m))), MiniJson.write(m), "write/parse/write");
        ok(MiniJson.parse("{bad") == null, "invalid json is null");
    }

    // every card, every mode, rule values on and off: write, read back, the record's other keys survive
    static void configRoundTrip() throws Exception {
        File meta = tmp();
        int n = 0;
        for (String card : PlayModes.CARDS) {
            for (PlayModes.Mode mode : PlayModes.modes(card)) {
                for (int idx : new int[] { -1, 0, 3 }) {
                    SlotConfig c = new SlotConfig(card, idx);
                    c.mode = mode.id;
                    c.character = mode.chars != null ? mode.chars[0] : 1;
                    if (card.equals("mania")) c.buddy = c.character == 0 ? -1 : 2;
                    for (PlayModes.Rule r : PlayModes.rules(card, mode.id, c.character, c.buddy)) c.set(r.key, r.ids[r.ids.length - 1]);
                    if (card.equals("s3k")) S3kSlots.setOwner(meta, Math.max(idx, 0), mode.id);
                    if (idx >= 0) { // the record already has the game's keys
                        File f = new File(meta, c.fileBase() + ".json");
                        Files.write(f.toPath(), "{\"played\":123456,\"last\":99,\"act\":\"Green Hill Zone 2\",\"who\":\"Sonic\"}".getBytes());
                    }
                    c.write(meta);
                    SlotConfig back = SlotConfig.read(card, idx, meta);
                    if (card.equals("cd")) { // the mode and a save's no-boss rule live in TimeFlash's sidecar
                        back.mode = c.mode;
                        if (idx >= 0) back.set(PlayModes.NO_BOSS, c.get(PlayModes.NO_BOSS));
                    }
                    eq(back, c, "roundtrip " + c);
                    if (idx >= 0) {
                        Map<String, Object> raw = SlotConfig.readMap(new File(meta, c.fileBase() + ".json"));
                        eq(raw.get("played"), 123456L, "played kept " + c);
                        eq(raw.get("who"), "Sonic", "who kept " + c);
                        ok(card.equals("cd") != raw.containsKey("mode"), "cd mode never in meta " + c);
                    }
                    n++;
                }
            }
        }
        // a record of 1.1.2 (no setup keys) reads as the defaults
        File old = new File(meta, "s1-1.json");
        Files.write(old.toPath(), "{\"played\":5}".getBytes());
        SlotConfig d = SlotConfig.read("s1", 1, meta);
        eq(d.get(PlayModes.JUMP_VOL), "100", "default jump volume");
        ok(!d.isSet(PlayModes.JUMP_VOL) && !SlotConfig.hasRecord("s1", 1, meta), "old record has no setup");
        // writeNew: the old time played goes
        SlotConfig nw = new SlotConfig("s1", 1);
        nw.character = 1;
        nw.set(PlayModes.JUMP_VOL, "50");
        nw.writeNew(meta);
        Map<String, Object> raw = SlotConfig.readMap(old);
        ok(!raw.containsKey("played") && "50".equals(raw.get("o.jumpVol")) && raw.get("char").equals(1L), "writeNew replaces the record");
        // new slots start from the last values chosen
        nw.remember(meta);
        SlotConfig def = SlotConfig.defaults("s1", meta, 2);
        eq(def.get(PlayModes.JUMP_VOL), "50", "defaults follow the last choice");
        eq(def.character, -1, "character is picked again");
        System.out.println("config roundtrips: " + n);
    }

    static SlotConfig plain(String card, int idx, String mode, int ch) {
        SlotConfig c = new SlotConfig(card, idx);
        c.mode = mode;
        c.character = ch;
        return c;
    }

    // 1.1.2 launch arguments, exactly, for a slot with no setup record
    static void launchArgs() {
        eq(Arrays.asList(EngineStart.continueSlot(plain("s1", 2, "normal", 0), 2).argv()), Arrays.asList("s123slot=2"), "s1 continue");
        eq(Arrays.asList(EngineStart.newGame(plain("s2", 1, "normal", 3), 1, -1, null).argv()), Arrays.asList("s123slot=1", "s123new=3"), "s2 new");
        eq(Arrays.asList(EngineStart.newGame(plain("s2", -1, "normal", 1), -1, -1, null).argv()), Arrays.asList("s123nosave=1"), "s2 nosave");
        eq(Arrays.asList(EngineStart.continueSlot(plain("s3k", 4, "sk", 3), 4).argv()), Arrays.asList("-s123game=sk", "-s123slot=4", "-s123opt=flightcancel"), "sk continue");
        eq(Arrays.asList(EngineStart.newGame(plain("s3k", 0, "s3k", 2), 0, -1, null).argv()),
                Arrays.asList("-s123game=s3k", "-s123slot=0", "-s123chars=2", "-s123opt=flightcancel"), "s3k new");
        eq(Arrays.asList(EngineStart.newGame(plain("s3k", 5, "sk", 3), 5, 6, null).argv()),
                Arrays.asList("-s123game=sk", "-s123slot=5", "-s123chars=3", "-s123zone=6", "-s123opt=flightcancel"), "sk new with start zone");
        eq(Arrays.asList(EngineStart.airZone(plain("s3k", 1, "s3", 0), 1, 4).argv()),
                Arrays.asList("-s123game=s3", "-s123slot=1", "-s123zone=4", "-s123opt=flightcancel"), "air zone pick");
        eq(Arrays.asList(EngineStart.quick(plain("s3k", -1, "s3", 1), "aiz1", 0, "sonic").argv()),
                Arrays.asList("-s123game=s3", "-s123slot=-1", "-stage=aiz1", "-char=sonic", "-s123opt=flightcancel"), "air quick");
        eq(Arrays.asList(EngineStart.quick(plain("s1", -1, "normal", 1), "0", 0, null).argv()), Arrays.asList("s123menu=1"), "rsdk quick");
        eq(EngineStart.continueSlot(plain("cd", 3, "rings", 0), 3).nativeStart, "continue 4", "cd continue");
        eq(EngineStart.newGame(plain("cd", 2, "free", 0), 2, -1, null).nativeStart, "new 3 free", "cd new");
        eq(EngineStart.newGame(plain("cd", 2, "free", 0), 2, -1, "R31A").nativeStart, "newlevel 3 free R31A", "cd newlevel");
        eq(EngineStart.newGame(plain("cd", -1, "modern", 1), -1, -1, "R11A").nativeStart, "nosave modern R11A", "cd nosave");
        eq(Arrays.toString(EngineStart.continueSlot(plain("mania", 1, "mania", 0), 1).mania), "[1, 0, 0, -1, 0, 0]", "mania continue");
        eq(Arrays.toString(EngineStart.newGame(plain("mania", 0, "mania", 3), 0, -1, null).mania), "[0, 1, 3, -1, 0, 0]", "mania new = v1 numbers");
        // rules add arguments only when set to a non-default
        SlotConfig r = plain("s2", 0, "normal", 0);
        r.set(PlayModes.JUMP_VOL, "20");
        r.set(PlayModes.FLIGHT_ASSIST, "0");
        eq(Arrays.asList(EngineStart.continueSlot(r, 0).argv()), Arrays.asList("s123slot=0", "s123jumpvol=20"), "rsdk: a Tails-less slot has no assist rule");
        r.character = 3; // Sonic & Tails
        eq(Arrays.asList(EngineStart.continueSlot(r, 0).argv()), Arrays.asList("s123slot=0", "s123jumpvol=20", "s123noflightassist=1"), "rsdk rules");
        SlotConfig a = plain("s3k", 0, "s3k", 0);
        a.set(PlayModes.JUMP_VOL, "50");
        a.set(PlayModes.FLIGHT_ASSIST, "0");
        eq(Arrays.asList(EngineStart.continueSlot(a, 0).argv()),
                Arrays.asList("-s123game=s3k", "-s123slot=0", "-s123jumpvol=50", "-s123opt=noflightassist:flightcancel"), "air rules");
        // flight cancel: off by default (no argument), on joins the option list
        SlotConfig fc = plain("s3k", 0, "s3k", 2);
        eq(Arrays.asList(EngineStart.continueSlot(fc, 0).argv()), Arrays.asList("-s123game=s3k", "-s123slot=0", "-s123opt=flightcancel"), "A.I.R. flight cancel unset = on (existing slots)");
        fc.set(PlayModes.FLIGHT_CANCEL, "0");
        eq(Arrays.asList(EngineStart.continueSlot(fc, 0).argv()), Arrays.asList("-s123game=s3k", "-s123slot=0"), "A.I.R. flight cancel off adds nothing");
        fc.set(PlayModes.FLIGHT_CANCEL, "1");
        eq(Arrays.asList(EngineStart.continueSlot(fc, 0).argv()), Arrays.asList("-s123game=s3k", "-s123slot=0", "-s123opt=flightcancel"), "air flight cancel");
        fc.character = 0;
        fc.set(PlayModes.FLIGHT_ASSIST, "0");
        eq(Arrays.asList(EngineStart.continueSlot(fc, 0).argv()), Arrays.asList("-s123game=s3k", "-s123slot=0", "-s123opt=noflightassist:flightcancel"), "air options joined");
        ok(hasRule("s3k", PlayModes.FLIGHT_CANCEL) && hasRule("mania", PlayModes.FLIGHT_CANCEL)
                && hasRule("s1", PlayModes.FLIGHT_CANCEL) && hasRule("s2", PlayModes.FLIGHT_CANCEL) && hasRule("cd", PlayModes.FLIGHT_CANCEL), "flight cancel row in every game with a flying Tails");
        for (String g : new String[] { "s1", "s2" }) {
            SlotConfig rs = plain(g, 0, g, 1);
            ok(!rs.on(PlayModes.FLIGHT_CANCEL), g + " flight cancel default off");
            ok(!EngineStart.continueSlot(rs, 0).argv().toString().contains("flightcancel"), g + " off sends no argument");
            rs.set(PlayModes.FLIGHT_CANCEL, "1");
            ok(Arrays.asList(EngineStart.continueSlot(rs, 0).argv()).contains("s123flightcancel=1"), g + " on sends s123flightcancel=1");
            rs.set(PlayModes.FLIGHT_CANCEL, "0");
            ok(!Arrays.asList(EngineStart.continueSlot(rs, 0).argv()).contains("s123flightcancel=1"), g + " set to off sends nothing");
        }
        SlotConfig cdf = plain("cd", 0, "cd", 1);
        eq(EngineStart.continueSlot(cdf, 0).cdSettings.get("FlightCancel"), "false", "cd flight cancel default off");
        cdf.set(PlayModes.FLIGHT_CANCEL, "1");
        eq(EngineStart.continueSlot(cdf, 0).cdSettings.get("FlightCancel"), "true", "cd flight cancel on");
        ok(plain("s3k", 0, "s3k", 0).on(PlayModes.FLIGHT_CANCEL) && !plain("mania", 0, "mania", 0).on(PlayModes.FLIGHT_CANCEL), "flight cancel default: on for A.I.R., off for Mania");
        SlotConfig mf = plain("mania", 0, "mania", 2);
        eq(EngineStart.maniaSetup(mf), 0, "mania: no rule set = off, no setup word");
        mf.set(PlayModes.FLIGHT_CANCEL, "0");
        eq(EngineStart.maniaSetup(mf), 0, "mania: flight cancel off = no setup word");
        mf.set(PlayModes.FLIGHT_CANCEL, "1");
        eq(EngineStart.maniaSetup(mf), 0x5E000000 | 2 | 1 << 22, "mania: flight cancel option bit 22");
        SlotConfig k = plain("s3k", 0, "sk", 3);
        k.set(PlayModes.FLIGHT_ASSIST, "0");
        eq(Arrays.asList(EngineStart.continueSlot(k, 0).argv()), Arrays.asList("-s123game=sk", "-s123slot=0", "-s123opt=flightcancel"), "Knuckles alone has no Tails sidekick");
        ok(PlayModes.hasTailsSidekick("s3k", "sk", 0, -1) && PlayModes.hasTailsSidekick("s3k", "sk", 4, -1) && !PlayModes.hasTailsSidekick("s3k", "sk", 2, -1), "Tails sidekick in Sonic & Knuckles (Sonic & Tails, Knuckles & Tails)");
        ok(PlayModes.mode("s3k", "sk").allows(0) && PlayModes.mode("s3k", "sk").allows(4), "Sonic & Knuckles allows every character");
        eq(PlayModes.cdFolder(0, 1, 0), "R11A", "Palmtree Panic 1: A is the Present");
        eq(PlayModes.cdFolder(0, 1, 1), "R11B", "Palmtree Panic 1: B is the Past");
        eq(PlayModes.cdFolder(0, 1, 2) + PlayModes.cdFolder(0, 1, 3), "R11CR11D", "Palmtree Panic 1: C Good, D Bad Future");
        SlotConfig cd = plain("cd", 0, "rings", 0);
        cd.set(PlayModes.JUMP_VOL, "20");
        cd.set(PlayModes.JUMP_SOUND, "hybrid");
        cd.set(PlayModes.NO_BOSS, "1");
        eq(EngineStart.continueSlot(cd, 0).cdSettings.get("JumpVolume"), "20", "cd jump volume");
        eq(EngineStart.continueSlot(cd, 0).cdSettings.get("JumpSound"), "hybrid", "cd jump sound");
        eq(EngineStart.continueSlot(cd, 0).cdSettings.get("NoBoss"), "true", "cd no boss");
        for (String pm : new String[] { "past", "present", "future", "badfuture" }) {
            eq(EngineStart.newGame(plain("cd", 1, pm, 0), 1, -1, null).nativeStart, "new 2 " + pm, "cd one-period new " + pm);
            ok(PlayModes.isPeriodMode(pm), "period mode " + pm);
        }
        ok(!PlayModes.isPeriodMode("free"), "free is not a period mode");
        eq(PlayModes.periodOf("badfuture"), 3, "bad future period");
        eq(CdSlots.modeName("goodfuture"), "future", "alias goodfuture");
        eq(CdSlots.modeName("bad"), "badfuture", "alias bad");
        eq(CdSlots.modeName("6"), "past", "engine id 6");
        SlotConfig sd = plain("s1", 0, "normal", 0);
        sd.set(PlayModes.SPIN_DASH, "0");
        eq(Arrays.asList(EngineStart.continueSlot(sd, 0).argv()), Arrays.asList("s123slot=0", "s123spindash=0"), "s1 spin dash off");
        SlotConfig sd1 = plain("s1", 0, "normal", 0);
        sd1.set(PlayModes.SPIN_DASH, "1");
        eq(Arrays.asList(EngineStart.continueSlot(sd1, 0).argv()), Arrays.asList("s123slot=0", "s123spindash=1"), "s1 spin dash on is sent too (the game keeps its last value)");
        SlotConfig cs = plain("cd", 0, "rings", 0);
        cs.set(PlayModes.SPIN_STYLE, "classic");
        eq(EngineStart.continueSlot(cs, 0).cdSettings.get("OriginalControls"), "1", "cd classic spin dash");
        // volumes: the sliders are 100% = the engine's own level
        EngineStart.Launch vl = EngineStart.continueSlot(plain("s2", 0, "normal", 0), 0);
        EngineStart.volumes(vl, "s2", 70, null);
        eq(Arrays.asList(vl.argv()), Arrays.asList("s123slot=0", "s123musicvol=70"), "rsdk music volume");
        EngineStart.Launch va = EngineStart.continueSlot(plain("s3k", 0, "s3k", 0), 0);
        EngineStart.volumes(va, "s3k", 100, 50);
        eq(Arrays.asList(va.argv()), Arrays.asList("-s123game=s3k", "-s123slot=0", "-s123opt=flightcancel", "-s123musicvol=80", "-s123sfxvol=40"), "air volumes normalised");
        EngineStart.Launch vn = EngineStart.continueSlot(plain("s1", 0, "normal", 0), 0);
        EngineStart.volumes(vn, "s1", null, null);
        eq(Arrays.asList(vn.argv()), Arrays.asList("s123slot=0"), "no slider moved, no argument");
        // Mania setup word, as SAVEGAME_SETUP_PACK: Knuckles lead, Tails buddy, free swap, no sidekick flight assist
        SlotConfig m = plain("mania", 0, "mania", 3);
        m.buddy = 2;
        m.set(PlayModes.SWAP, "free");
        m.set(PlayModes.FLIGHT_ASSIST, "0");
        eq(EngineStart.maniaSetup(m), 0x5E000000 | 4 | 2 << 8 | 1 << 16 | 1 << 21, "mania setup word");
        SlotConfig e = plain("mania", 0, "encore", 0);
        e.set(PlayModes.SWAP, "encore");
        eq(EngineStart.maniaSetup(e), 0x5E000000 | 1 | 2 << 8 | 2 << 16 | 1 << 20, "encore setup word");
        eq(PlayModes.swapChoices("mania").length, 2, "no Encore swap in Mania mode");
        eq(PlayModes.swapChoices("encore").length, 3, "Encore swap in Encore mode");
    }

    // ---------------------------------------------------------------- S3K migration
    static byte[] rec(int status, int ch, int zoneIdx, int lives) {
        byte[] d = new byte[AirSlotFile.RECORD + AirSlotFile.SCORE];
        d[0] = (byte) status;
        d[2] = (byte) (ch << 4);
        d[3] = (byte) zoneIdx;
        d[8] = (byte) lives;
        d[10] = (byte) (zoneIdx + 1); // a score marker
        return d;
    }

    static void seed(File air, String v, int i, int ch, int zone, int lives) throws Exception {
        AirSlotFile.write(AirSlotFile.file(air, v), i, rec(0, ch, zone, lives));
    }

    static void meta(File meta, String v, int i, long last) throws Exception {
        Files.write(new File(meta, v + "-" + i + ".json").toPath(), ("{\"played\":60000,\"last\":" + last + ",\"act\":\"x\"}").getBytes());
    }

    static void migration() throws Exception {
        File air = tmp(), meta = tmp(), th = tmp();
        // 1.1.2 with saves in all three cards; place 0 used by all three, place 1 by s3k and s3, place 2 by sk, place 5 by s3
        seed(air, "s3k", 0, 0, 0, 3);
        seed(air, "s3", 0, 1, 3, 4);
        seed(air, "sk", 0, 3, 7, 5);
        seed(air, "s3k", 1, 2, 1, 6);
        seed(air, "s3", 1, 0, 2, 7);
        seed(air, "sk", 2, 1, 8, 8);
        seed(air, "s3", 5, 0, 5, 9);
        meta(meta, "s3k", 0, 100);
        meta(meta, "s3", 0, 300); // the most recent of place 0
        meta(meta, "sk", 0, 200);
        meta(meta, "s3k", 1, 500);
        meta(meta, "s3", 1, 400);
        Files.write(new File(th, "sk-0.png").toPath(), new byte[] { 1, 2, 3 });
        Files.write(new File(meta, "last.txt").toPath(), "sk:0".getBytes());
        byte[][] before = new byte[3][];
        for (int k = 0; k < 3; k++) before[k] = Files.readAllBytes(AirSlotFile.file(air, S3kSlots.VARIANTS[k]).toPath());

        S3kSlots.Result r = S3kSlots.ensure(air, meta, th);
        ok(r.migrated, "migrated");
        eq(S3kSlots.owner(meta, 0), "s3", "most recent keeps place 0");
        eq(S3kSlots.owner(meta, 1), "s3k", "most recent keeps place 1");
        eq(S3kSlots.owner(meta, 2), "sk", "place 2 stays with sk");
        eq(S3kSlots.owner(meta, 5), "s3", "place 5 stays with s3");
        ok(r.earlier.isEmpty(), "nothing earlier: every save has a place");
        ok(r.needs8, "a save beyond the fourth place: 8 slots");
        // every one of the 7 old saves is reachable in some place, as its own record
        int reach = 0;
        for (int i = 0; i < 8; i++) {
            String o = S3kSlots.owner(meta, i);
            if (o != null && AirSlotFile.used(AirSlotFile.file(air, o), i)) reach++;
        }
        eq(reach, 7, "7 saves reachable");
        // s3k's place 0 (older) was copied to a free place, with its meta, and sk's too (sk's thumbnail follows it)
        boolean s3kMoved = false, skMoved = false;
        for (int i = 0; i < 8; i++) {
            if (i != 0 && "s3k".equals(S3kSlots.owner(meta, i)) && Arrays.equals(AirSlotFile.read(AirSlotFile.file(air, "s3k"), i), rec(0, 0, 0, 3))) s3kMoved = true;
            if (i != 0 && "sk".equals(S3kSlots.owner(meta, i)) && Arrays.equals(AirSlotFile.read(AirSlotFile.file(air, "sk"), i), rec(0, 3, 7, 5))) {
                skMoved = true;
                ok(new File(th, "sk-" + i + ".png").isFile(), "thumbnail followed the move");
                ok(new File(meta, "sk-" + i + ".json").isFile(), "meta followed the move");
                eq(new String(Files.readAllBytes(new File(meta, "last.txt").toPath())), "sk:" + i, "last.txt follows the moved save");
            }
        }
        ok(s3kMoved && skMoved, "colliding saves copied to free places");
        // nothing deleted: the old files still hold every old record
        for (int k = 0; k < 3; k++) {
            byte[] now = Files.readAllBytes(AirSlotFile.file(air, S3kSlots.VARIANTS[k]).toPath());
            for (int i = 0; i < 8; i++)
                if ((before[k][i * 10] & 0x80) == 0) ok(Arrays.equals(Arrays.copyOfRange(before[k], i * 10, i * 10 + 10), Arrays.copyOfRange(now, i * 10, i * 10 + 10)), "old record kept " + S3kSlots.VARIANTS[k] + i);
        }
        // idempotent, and the slot config follows the map
        S3kSlots.Result r2 = S3kSlots.ensure(air, meta, th);
        ok(!r2.migrated, "second start does not migrate again");
        eq(SlotConfig.read("s3k", 0, meta).variant(), "s3", "config variant from the map");
        eq(SlotConfig.read("s3k", 2, meta).variant(), "sk", "config variant from the map (2)");
        eq(SlotConfig.read("s3k", 2, meta, "s3").variant(), "s3", "an earlier save reads its own cartridge");
    }

    static void overflow() throws Exception {
        File air = tmp(), meta = tmp(), th = tmp();
        for (String v : S3kSlots.VARIANTS)
            for (int i = 0; i < 8; i++) {
                seed(air, v, i, 1, i, 3);
                meta(meta, v, i, 10 + i + (v.equals("s3") ? 100 : v.equals("sk") ? 200 : 0));
            }
        S3kSlots.Result r = S3kSlots.ensure(air, meta, th);
        eq(r.earlier.size(), 16, "24 saves, 8 places: 16 earlier");
        for (int i = 0; i < 8; i++) eq(S3kSlots.owner(meta, i), "sk", "sk is the most recent everywhere " + i);
        for (String v : S3kSlots.VARIANTS)
            for (int i = 0; i < 8; i++) ok(AirSlotFile.used(AirSlotFile.file(air, v), i), "nothing deleted " + v + i);
        // an earlier save can be copied into a place (the save there is replaced and cleared), then it leaves the list
        S3kSlots.Earlier e = r.earlier.get(0);
        ok(!S3kSlots.adopt(air, meta, th, e.variant, e.index, (e.index + 1) % 8), "no copy over another save of its own cartridge");
        ok(S3kSlots.adopt(air, meta, th, e.variant, e.index, e.index), "an earlier save takes its place over");
        eq(S3kSlots.owner(meta, e.index), e.variant, "adopted place");
        eq(S3kSlots.earlier(air, meta).size(), 15, "one fewer earlier");
        ok(!AirSlotFile.used(AirSlotFile.file(air, "sk"), e.index), "the replaced save was cleared");
    }

    static void adoptAndCopy() throws Exception {
        File air = tmp(), meta = tmp(), th = tmp();
        S3kSlots.ensure(air, meta, th); // a fresh install: an empty map
        eq(S3kSlots.owner(meta, 0), null, "fresh: no owner");
        ok(!S3kSlots.ensure(air, meta, th).needs8, "fresh: 4 slots");
        S3kSlots.setOwner(meta, 0, "sk");
        eq(SlotConfig.read("s3k", 0, meta).variant(), "sk", "new game claims the place");
        // copy into a place across cartridges: AirSlotFile record + score block
        seed(air, "s3", 1, 2, 4, 9);
        byte[] d = AirSlotFile.read(AirSlotFile.file(air, "s3"), 1);
        AirSlotFile.write(AirSlotFile.file(air, "s3"), 6, d);
        ok(Arrays.equals(AirSlotFile.read(AirSlotFile.file(air, "s3"), 6), d), "record + score block copy");
        AirSlotFile.clear(AirSlotFile.file(air, "s3"), 6);
        ok(!AirSlotFile.used(AirSlotFile.file(air, "s3"), 6), "clear");
    }

    /** #103 Sonic CD "Boss acts (act 3)": a switch where on = act 3 is played; it keeps the old stored no-boss value ("o.noBoss",
     *  "1" = skip), so records and remembered defaults written by 1.2.0-rc1 and earlier read the same way */
    static void cdBossActs() throws Exception {
        PlayModes.Rule r = PlayModes.rule(PlayModes.NO_BOSS);
        ok(r.label.startsWith("Boss acts"), "cd boss acts: the label names what the switch turns on (" + r.label + ")");
        eq(r.ids[r.onIndex], "0", "cd boss acts: switch on stores the old no-boss value 0 (act 3 played)");
        eq(r.ids[1 - r.onIndex], "1", "cd boss acts: switch off stores the old no-boss value 1 (act 3 skipped)");
        File d = tmp();
        Files.write(new File(d, "defaults-cd.json").toPath(), "{\"v\":1,\"mode\":\"classic\",\"o.noBoss\":\"1\"}".getBytes("UTF-8"));
        SlotConfig old = SlotConfig.defaults("cd", d, 0);
        ok(r.indexOf(old.get(PlayModes.NO_BOSS)) != r.onIndex, "cd boss acts: an old remembered no boss = 1 shows the switch off");
        eq(EngineStart.newGame(old, 0, -1, null).cdSettings.get("NoBoss"), "true", "cd boss acts off: the new game asks TimeFlash for NoBoss");
        SlotConfig fresh = SlotConfig.defaults("cd", tmp(), 0);
        ok(r.indexOf(fresh.get(PlayModes.NO_BOSS)) == r.onIndex, "cd boss acts: on by default");
        eq(EngineStart.newGame(fresh, 0, -1, null).cdSettings.get("NoBoss"), "false", "cd boss acts on: NoBoss false");
    }
    static boolean[] on(boolean s3, boolean sk, boolean s3k) { return new boolean[] { s3, sk, s3k }; }

    /** the S3K launcher's games (#109): enabled modes -> titles, the GAME row of a new game, the preselect, the fallback; the mode -> engine mapping */
    static void s3kModes() {
        boolean[] all = on(true, true, true), only = on(false, false, true), noSk = on(true, false, true);
        eq(S3kModes.titles(all, "all").toString(), "[s3, sk, s3k]", "all: carousel of three");
        ok(S3kModes.carousel(all, "all") && S3kModes.gameRow(all), "all: arrows and GAME row");
        eq(S3kModes.titles(only, "all").toString(), "[s3k]", "(a) only S3&K: one title");
        ok(!S3kModes.carousel(only, "all") && !S3kModes.gameRow(only), "(a) no carousel, no GAME row");
        eq(S3kModes.newGameModes(only).toString(), "[s3k]", "(a) new game only S3&K");
        eq(S3kModes.preselect(only, "s3"), "s3k", "(a) preselect falls to S3&K");
        eq(S3kModes.titles(noSk, "all").toString(), "[s3, s3k]", "(b) S3 + S3&K titles");
        eq(S3kModes.newGameModes(noSk).toString(), "[s3, s3k]", "(b) new game modes");
        ok(S3kModes.gameRow(noSk), "(b) GAME row");
        eq(S3kModes.preselect(noSk, "sk"), "s3", "(b) a disabled title preselects the first enabled");
        eq(S3kModes.titles(noSk, "sk").toString(), "[s3]", "fixed title of a disabled game: first enabled");
        eq(S3kModes.titles(all, "sk").toString(), "[sk]", "fixed title");
        ok(!S3kModes.carousel(all, "s3k"), "fixed title: no arrows");
        eq(S3kModes.titles(all, "bogus").toString(), "[s3, sk, s3k]", "unknown title setting = all");
        eq(S3kModes.enabled(on(false, false, false)).toString(), "[s3k]", "none on: S3&K stays");
        ok(!S3kModes.canTurnOff(only, "s3k") && S3kModes.canTurnOff(noSk, "s3k") && S3kModes.canTurnOff(only, "sk"), "the last switch stays on");
        // engine: the cartridge, start zone and characters per mode
        eq(S3kModes.engineGame("sk"), "sk", "sk cartridge");
        eq(S3kModes.engineGame(null), "s3k", "no mode: S3&K");
        eq(S3kModes.effectiveLead("sk", "st"), "sonic", "S&K has no Tails");
        eq(S3kModes.effectiveLead("s3k", "st"), "st", "the choice comes back in S3&K");
        eq(S3kModes.engineChar("s3", "knuckles"), 1, "S3 alone has no Knuckles");
        eq(S3kModes.engineChar("s3k", "knuckles"), 3, "Knuckles in S3&K");
        eq(S3kModes.engineChar("s3", "tails"), 2, "Tails in S3");
        eq(S3kModes.pageChar(4), "knuckles", "Knuckles & Tails shows as Knuckles");
        String[][] want = { { "s3", "-s123game=s3", null }, { "sk", "-s123game=sk", "-s123zone=6" }, { "s3k", "-s123game=s3k", null } };
        for (String[] w : want) {
            String a = String.join(" ", S3kModes.newGame(SlotConfig.defaults("s3k", new File("/nonexistent"), 2), 2, w[0], "knuckles").argv());
            ok(a.contains(w[1]) && a.contains("-s123slot=2"), "new " + w[0] + " -> " + a);
            ok(w[2] == null ? !a.contains("-s123zone=") : a.contains(w[2]), "start zone " + w[0] + ": " + a);
            ok(a.contains("-s123chars=" + (w[0].equals("s3") ? 1 : 3)), "character " + w[0] + ": " + a);
        }
        SlotConfig c = SlotConfig.defaults("s3k", new File("/nonexistent"), 4);
        c.mode = "sk";
        ok(String.join(" ", EngineStart.continueSlot(c, 4).argv()).contains("-s123game=sk"), "continue keeps the slot's cartridge");
    }

    /** the S3K launcher's slot file: the mode per slot (the owner of the place), a new game of another mode replaces the old save */
    static void s3kModeSlots() throws Exception {
        File air = tmp(), meta = tmp(), th = tmp();
        S3kModes.claim(air, meta, th, 0, "s3"); seed(air, "s3", 0, 0, 2, 3);
        S3kModes.claim(air, meta, th, 1, "sk"); seed(air, "sk", 1, 3, 7, 3);
        S3kModes.claim(air, meta, th, 2, "s3k"); seed(air, "s3k", 2, 1, 9, 3);
        eq(S3kModes.slotMode(meta, 0), "s3", "slot 0 S3");
        eq(S3kModes.slotMode(meta, 1), "sk", "slot 1 S&K");
        eq(S3kModes.slotMode(meta, 2), "s3k", "slot 2 S3&K");
        eq(S3kModes.slotMode(meta, 3), null, "slot 3 empty");
        S3kModes.claim(air, meta, th, 0, "sk");
        ok(!AirSlotFile.used(AirSlotFile.file(air, "s3"), 0), "the S3 save of slot 0 is replaced");
        eq(S3kModes.slotMode(meta, 0), "sk", "slot 0 now S&K");
        ok(AirSlotFile.used(AirSlotFile.file(air, "sk"), 1), "slot 1 untouched");
        S3kModes.delete(air, meta, th, 2);
        ok(S3kModes.slotMode(meta, 2) == null && !AirSlotFile.used(AirSlotFile.file(air, "s3k"), 2), "delete clears record and mode");
    }


    /** the standalone Sonic 3 app's "& Knuckles" add-on: what it needs, old S3 saves, and the saves of the add-on's games while it is off */
    static void s3Addon() throws Exception {
        // what turning it on needs: the ROM first, then the menu pictures, then the S&K pause pictures
        eq(S3Addon.check(false, false, false), S3Addon.Need.ROM, "add-on: no ROM");
        eq(S3Addon.check(true, false, true), S3Addon.Need.ART, "add-on: menu pictures missing");
        eq(S3Addon.check(true, true, false), S3Addon.Need.PAUSE_ART, "add-on: pause pictures missing");
        eq(S3Addon.check(true, true, true), S3Addon.Need.NONE, "add-on: all there");
        ok(S3Addon.message(S3Addon.Need.NONE) == null, "add-on: no message when nothing is missing");
        ok(S3Addon.message(S3Addon.Need.ROM).contains("ROM") && S3Addon.message(S3Addon.Need.ART).contains("Sonic_Knuckles_wSonic3.bin"), "add-on: messages name the file");
        ok(S3Addon.isAddonMode("sk") && S3Addon.isAddonMode("s3k") && !S3Addon.isAddonMode("s3") && !S3Addon.isAddonMode(null), "add-on modes");

        // Sonic 3 saves from before the slot map: no owner, one record each in slots-s3.bin
        File air = tmp(), meta = tmp(), th = tmp();
        seed(air, "s3", 0, 0, 2, 3);
        seed(air, "s3", 2, 3, 1, 3);
        eq(S3kModes.slotMode(meta, 0), null, "old S3 save has no owner yet");
        eq(S3Addon.adoptS3(air, meta), 2, "two old S3 saves adopted");
        eq(S3kModes.slotMode(meta, 0), "s3", "old S3 slot 0 shows as S3");
        eq(S3kModes.slotMode(meta, 2), "s3", "old S3 slot 2 shows as S3");
        eq(S3kModes.slotMode(meta, 1), null, "free slot stays free");
        eq(S3Addon.adoptS3(air, meta), 0, "adopting twice changes nothing");

        // the add-on plays: S&K in slot 1, S3&K in slot 3; an S3 game in slot 4 made by the S3K menu
        S3kModes.claim(air, meta, th, 1, "sk"); seed(air, "sk", 1, 6, 7, 3);
        S3kModes.claim(air, meta, th, 3, "s3k"); seed(air, "s3k", 3, 1, 9, 3);
        S3kModes.claim(air, meta, th, 4, "s3"); seed(air, "s3", 4, 1, 3, 3);
        eq(S3kModes.slotMode(meta, 0), "s3", "old S3 slot still S3 beside the new games");
        byte[] s3before = Files.readAllBytes(AirSlotFile.file(air, "s3").toPath());

        // add-on off: the plain S3 menu sees the add-on's saves as locked, never as free
        eq(S3Addon.lockedMode(air, meta, 1), "sk", "S&K save locked while off");
        eq(S3Addon.lockedMode(air, meta, 3), "s3k", "S3&K save locked while off");
        eq(S3Addon.lockedMode(air, meta, 0), null, "S3 save not locked");
        eq(S3Addon.lockedMode(air, meta, 4), null, "S3 save made by the add-on menu not locked");
        eq(S3Addon.lockedMode(air, meta, 5), null, "free place not locked");
        // an owner whose record is gone (the engine cleared it) protects nothing
        S3kSlots.setOwner(meta, 6, "sk");
        eq(S3Addon.lockedMode(air, meta, 6), null, "stale owner without a record is free");
        // switching changes no file: the S&K and S3&K records are still there for when the add-on is back on
        ok(AirSlotFile.used(AirSlotFile.file(air, "sk"), 1) && AirSlotFile.used(AirSlotFile.file(air, "s3k"), 3), "add-on records kept");
        ok(Arrays.equals(s3before, Files.readAllBytes(AirSlotFile.file(air, "s3").toPath())), "the S3 file is not touched by the add-on's saves");
        // the S3 menu starts a new game in a place the S3 file shows free but the add-on owns? It must be refused: lockedMode says so
        ok(S3Addon.lockedMode(air, meta, 1) != null, "a new S3 game in slot 1 would be refused");
        // turning back on: adopt does not touch owners that exist
        eq(S3Addon.adoptS3(air, meta), 0, "back on: nothing re-claimed");
        eq(S3kModes.slotMode(meta, 1), "sk", "back on: slot 1 plays S&K");
        eq(S3kModes.slotMode(meta, 3), "s3k", "back on: slot 3 plays S3&K");
        // the S3 menu deleting its own save leaves the add-on's alone
        S3kSlots.clearPlace(air, meta, th, "s3", 0);
        S3kSlots.clearOwnerIf(meta, 0, "s3");
        ok(AirSlotFile.used(AirSlotFile.file(air, "sk"), 1) && S3kModes.slotMode(meta, 1).equals("sk"), "deleting S3 slot 0 leaves S&K slot 1");
    }

}

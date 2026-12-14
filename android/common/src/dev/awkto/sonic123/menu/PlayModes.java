// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

/**
 * What can be chosen for a new game or in a slot's Options, per card (wave 2): the play modes (id, label, hint, colour,
 * which characters may play it) and the rules (jump volume, jump sound, Tails flight, no boss, swap style). Plain Java without
 * Android classes (host tests). The card ids are the menu's: s1, s2, cd, s3k (one card: Sonic 3 & Knuckles with its three
 * play modes s3k / s3 / sk), mania.
 *
 * Character ids are each engine's own (the ones GameDef.Char carries).
 */
public final class PlayModes {
    public static final String[] CARDS = { "s1", "s2", "cd", "s3k", "mania" };

    /** one play mode; chars null = every character of the card may play it; pending = the engine cannot do it yet (hidden) */
    public static final class Mode {
        public final String id, label, hint;
        public final int color;
        public final int[] chars;
        public final boolean pending;

        Mode(String id, String label, String hint, int color, boolean pending, int... chars) {
            this.id = id;
            this.label = label;
            this.hint = hint;
            this.color = color;
            this.pending = pending;
            this.chars = chars.length == 0 ? null : chars;
        }

        public boolean allows(int ch) {
            if (chars == null) return true;
            for (int c : chars) if (c == ch) return true;
            return false;
        }
    }

    /** one rule / option row: stored as its value id (a string) in the slot's record; def = index of the default */
    public static final class Rule {
        public final String key, label, hint;
        public final String[] ids, labels;
        public final int def;
        /** "slot" = per save slot (every row now: the user's choice), "global" kept for later */
        public final boolean perSlot;
        /** the cards that have the row (null = all) */
        final String[] cards;
        /** a two-value row shown as a switch: index of the value that is "on" (-1: a segmented control) */
        public int onIndex = -1;
        /** the Jump volume row: speaker icons with 100 / 50 / 20 */
        public boolean volume;

        Rule(String key, String label, String hint, int def, String[] cards, String[] ids, String[] labels) {
            this.key = key;
            this.label = label;
            this.hint = hint;
            this.def = def;
            this.cards = cards;
            this.ids = ids;
            this.labels = labels;
            this.perSlot = true;
        }

        public String defId() { return ids[def]; }

        public int indexOf(String id) {
            for (int i = 0; i < ids.length; i++) if (ids[i].equals(id)) return i;
            return def;
        }

        public boolean has(String card) {
            if (cards == null) return true;
            for (String c : cards) if (c.equals(card)) return true;
            return false;
        }
    }

    public static final String JUMP_VOL = "jumpVol", JUMP_SOUND = "jumpSound", FLIGHT_ASSIST = "flightAssist", NO_BOSS = "noBoss", SWAP = "swap", SOUNDTRACK = "soundtrack", SPIN_DASH = "spinDash", SPIN_STYLE = "spinStyle", FLIGHT_CANCEL = "flightCancel";

    private static Rule sw(Rule r, int on) { r.onIndex = on; return r; }

    private static Rule vol(Rule r) { r.volume = true; return r; }

    public static final Rule[] RULES = {
        sw(new Rule(SPIN_DASH, "Spin dash", "Off: the original 1991 moves", 0, new String[] { "s1" },
                new String[] { "1", "0" }, new String[] { "On", "Off" }), 0),
        new Rule(SPIN_STYLE, "Spin dash", "Classic is the Sega CD rev-up, Modern the Sonic 2 style", 0, new String[] { "cd" },
                new String[] { "classic", "modern" }, new String[] { "Classic", "Modern" }),
        vol(new Rule(JUMP_VOL, "Jump volume", "How loud the jump sound is, against everything else", 0, null,
                new String[] { "100", "50", "20" }, new String[] { "100", "50", "20" })),
        new Rule(JUMP_SOUND, "Jump sound", "Sonic CD's own, the Sonic 3 style, or both mixed", 0, new String[] { "cd" },
                new String[] { "cd", "classic", "hybrid" }, new String[] { "Sonic CD", "Sonic 3 style", "Hybrid" }),
        // only the sidekick: off = the Tails who follows you does not help you fly (a Tails you play flies as always)
        sw(new Rule(FLIGHT_ASSIST, "Sidekick flight assist", "Tails lifts you when he follows", 0, new String[] { "s2", "s3k", "mania" },
                new String[] { "1", "0" }, new String[] { "On", "Off" }), 0),
        // default: ON on the A.I.R. card (the engine always had it), OFF everywhere else: Mania, Sonic 1, Sonic 2, Sonic CD (SlotConfig.get). The Tails you play (lead or after a swap): Down + Jump while flying drops him into a normal fall; off = the game as it was
        sw(new Rule(FLIGHT_CANCEL, "Flight cancel", "Down + Jump while Tails flies drops him out of flight", 0, new String[] { "s1", "s2", "s3k", "cd", "mania" },
                new String[] { "0", "1" }, new String[] { "Off", "On" }), 1),
        new Rule(SOUNDTRACK, "Soundtrack", "Sonic CD's Japanese / European or US music", 0, new String[] { "cd" },
                new String[] { "jp", "us" }, new String[] { "JP / EU", "US" }),
        // stored as the old no-boss flag ("o.noBoss", TimeFlash's sidecar NoBoss=1): "0" = switch on = act 3 is played
        sw(new Rule(NO_BOSS, "Boss acts (act 3)", "Off: act 2 leads straight to the next zone, act 3 and its boss are skipped", 0, new String[] { "cd" },
                new String[] { "0", "1" }, new String[] { "Play them", "Skip them" }), 0),
        new Rule(SWAP, "Swap style", "Who you can switch to while playing", 0, new String[] { "mania" },
                new String[] { "none", "free", "encore" }, new String[] { "None", "Free swap", "Encore swap" }),
    };

    private static final Mode ONE = new Mode("normal", "Original", "The game as it was", 0xFFFFC429, false);

    private static final Mode[] CD = {
        new Mode("rings", "Rings", "BACK one period back, AHEAD one forward, 10 rings a trip", 0xFFFFC429, false),
        new Mode("free", "Free", "PAST, NOW, FUTURE: go to that period, as often as you like", 0xFF6BE29A, false),
        new Mode("modern", "Modern", "Time posts give credits; BACK / AHEAD arm a trip, then run", 0xFF4D8DFF, false),
        new Mode("classic", "Classic", "The original time posts: hit one, keep running at top speed", 0xFFC89CFF, false),
        new Mode("future", "Good Future", "Good Future only, no time travel", 0xFF4DD0E1, false),
        new Mode("past", "Past", "Past only, no time travel", 0xFFFFC429, false),
        new Mode("present", "Present", "Present only, no time travel", 0xFF4D8DFF, false),
        new Mode("badfuture", "Bad Future", "Bad Future only, no time travel", 0xFFFF6B6B, false),
    };

    // A.I.R. character ids: 0 Sonic & Tails, 1 Sonic, 2 Tails, 3 Knuckles, 4 Knuckles & Tails
    private static final Mode[] S3K = {
        new Mode("s3k", "Sonic 3 & Knuckles", "The whole game, from Angel Island to the Doomsday Zone", 0xFFE5484D, false),
        new Mode("s3", "Sonic 3", "Ends after Launch Base; no Knuckles", 0xFF2E9BD6, false, 0, 1, 2),
        new Mode("sk", "Sonic & Knuckles", "From Mushroom Hill", 0xFF19A974, false),
    };

    // Mania: 0 Sonic & Tails, 1 Sonic, 2 Tails, 3 Knuckles, 4 Mighty, 5 Ray
    private static final Mode[] MANIA = {
        new Mode("mania", "Mania", "Mania Mode", 0xFF1D6FE5, false),
        // plus only (Encore needs Plus content on: the caller filters with plusOn)
        new Mode("encore", "Encore", "Encore Mode: two characters, Encore levels", 0xFFE5484D, false),
    };

    private static final String[] CD_FOLDER = { "R1", "R3", "R4", "R5", "R6", "R7", "R8" };

    /** the stage folder of a Sonic CD act in a time period: 0 Present = A, 1 Past = B, 2 Good Future = C, 3 Bad Future = D (act 3 has no
     *  Present / Past of its own: C or D) */
    public static String cdFolder(int zone, int act, int period) {
        if (act == 3 && period < 2) period = 2;
        return CD_FOLDER[zone] + act + (char) ('A' + period);
    }

    private PlayModes() {}

    /** Sonic CD modes that play one time period only (Past / Present / Good Future / Bad Future, no travel): the New game sheet adds a
     *  period row for them. TODO(TimeFlash lane): the mode ids and the setting key, once TimeFlash has them. */
    public static boolean isPeriodMode(String cdMode) {
        return "future".equals(cdMode) || "past".equals(cdMode) || "present".equals(cdMode) || "badfuture".equals(cdMode);
    }

    /** the period (0 Present, 1 Past, 2 Good Future, 3 Bad Future) a one-period mode plays, -1 for the travel modes */
    public static int periodOf(String cdMode) {
        return "present".equals(cdMode) ? 0 : "past".equals(cdMode) ? 1 : "future".equals(cdMode) ? 2 : "badfuture".equals(cdMode) ? 3 : -1;
    }

    /** the One time period choice, in display order: the CD mode ids */
    public static final String[] CD_PERIOD_MODES = { "past", "present", "future", "badfuture" };
    public static final String[] CD_PERIOD_LABELS = { "Past", "Present", "Good Future", "Bad Future" };

    public static Mode[] modes(String card) {
        switch (card) {
            case "cd": return CD;
            case "s3k": return S3K;
            case "mania": return MANIA;
            default: return new Mode[] { ONE };
        }
    }

    /** the modes a New game sheet offers (pending ones and Encore without Plus left out) */
    public static Mode[] offered(String card, boolean plusOn) {
        java.util.ArrayList<Mode> l = new java.util.ArrayList<>();
        for (Mode m : modes(card)) {
            if (m.pending) continue;
            if (card.equals("mania") && m.id.equals("encore") && !plusOn) continue;
            l.add(m);
        }
        return l.toArray(new Mode[0]);
    }

    public static Mode mode(String card, String id) {
        for (Mode m : modes(card)) if (m.id.equals(id)) return m;
        return modes(card)[0];
    }

    public static String defaultMode(String card) { return modes(card)[0].id; }

    /** the rows an Options page shows for a card and mode (in the card's order) */
    public static Rule[] rules(String card, String mode, int character, int buddy) {
        java.util.ArrayList<Rule> l = new java.util.ArrayList<>();
        for (Rule r : RULES) {
            if (!r.has(card)) continue;
            l.add(r);
        }
        return l.toArray(new Rule[0]);
    }

    /** the slot has a Tails who follows the player (never a Tails lead alone): Sonic 2 "Sonic & Tails", A.I.R. "Sonic & Tails" and
     *  "Knuckles & Tails" (not in Sonic &amp; Knuckles), Mania "Sonic & Tails" or a Tails buddy (Mania ids: 0 S&amp;T, 2 Tails) */
    public static boolean hasTailsSidekick(String card, String mode, int character, int buddy) {
        switch (card) {
            case "s2": return character == 3;
            case "s3k": return character == 0 || character == 4;
            case "mania": return character == 0 || (character >= 0 && buddy == 2 && character != 2);
            default: return false;
        }
    }

    public static Rule rule(String key) {
        for (Rule r : RULES) if (r.key.equals(key)) return r;
        return null;
    }

    /** Mania's swap styles a mode offers: Encore swap only in Encore mode (Free needs a buddy: the caller checks) */
    public static String[] swapChoices(String mode) {
        return mode.equals("encore") ? new String[] { "none", "free", "encore" } : new String[] { "none", "free" };
    }

    /** the card's variant ids (the three A.I.R. cartridges are variants of the s3k card; a game's own id otherwise) */
    public static String[] variants(String card) {
        return card.equals("s3k") ? new String[] { "s3k", "s3", "sk" } : new String[] { card };
    }
}

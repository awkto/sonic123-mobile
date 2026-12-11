// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

/**
 * The five games of the menu: Sonic 1 and Sonic 2 on RSDKv4, and three ways to play the Sonic 3 & Knuckles ROM on Sonic 3
 * A.I.R. (the whole game from Angel Island, Sonic 3 alone which ends after Launch Base, Sonic & Knuckles from Mushroom Hill),
 * Sonic CD on TimeFlash's RSDKv3 (8 save slots, a time travel mode per slot), and Sonic Mania on RSDKv5 (Mania Mobile's
 * engine and game; for now it starts at its own title and menus, with its own save files).
 */
public final class GameDef {
    public static final int RSDK = 0, AIR = 1, CD = 2, MANIA = 3;

    /** a "Who's playing?" choice: label, note, the engine's id, the art (null = placeholder) */
    public static final class Char {
        public final String label, note;
        public final int id;
        public final String[] art;

        Char(String label, String note, int id, String... art) {
            this.label = label;
            this.note = note;
            this.id = id;
            this.art = art;
        }
    }

    public final String id, data, title, shortName, sub;
    public final int engine, color, emeralds;
    public final String[] acts;      // "Start at any act" list, display names
    public final String[] actKeys;   // engine values: RSDK stage list index, A.I.R. quick start stage (aiz1)
    public final Char[] chars;
    public final int startZone;      // A.I.R. data select zone index of a new game (-1 = the game's first)

    private GameDef(String id, int engine, String data, String title, String shortName, String sub, int color, int emeralds,
                    String[] acts, String[] actKeys, int startZone, Char... chars) {
        this.id = id;
        this.engine = engine;
        this.data = data;
        this.title = title;
        this.shortName = shortName;
        this.sub = sub;
        this.color = color;
        this.emeralds = emeralds;
        this.acts = acts;
        this.actKeys = actKeys;
        this.startZone = startZone;
        this.chars = chars;
    }

    public boolean isAir() { return engine == AIR; }
    public boolean isCd() { return engine == CD; }
    public boolean isMania() { return engine == MANIA; }
    /** save slots on the slot screen: 4 or 8 for every game (Settings > Save slots per game). Sonic CD: TimeFlash's 8 (1-4 the
     *  2011 game's own, 5-8 TimeFlash's); Sonic Mania: its Mania Mode save file's 8 (slots 1-4 are its first 4) */
    public int slotCount(android.content.Context c) { return MenuPrefs.get(c, MenuPrefs.SLOTS) == 1 ? 8 : 4; }
    public String firstAct() { return acts[0]; }

    // ---------------------------------------------------------------- the stage lists
    public static final String[] S1_ACTS = { "Green Hill Zone 1", "Green Hill Zone 2", "Green Hill Zone 3", "Marble Zone 1", "Marble Zone 2",
        "Marble Zone 3", "Spring Yard Zone 1", "Spring Yard Zone 2", "Spring Yard Zone 3", "Labyrinth Zone 1", "Labyrinth Zone 2",
        "Labyrinth Zone 3", "Star Light Zone 1", "Star Light Zone 2", "Star Light Zone 3", "Scrap Brain Zone 1", "Scrap Brain Zone 2",
        "Scrap Brain Zone 3", "Final Zone" };
    public static final String[] S2_ACTS = { "Emerald Hill Zone 1", "Emerald Hill Zone 2", "Chemical Plant Zone 1", "Chemical Plant Zone 2",
        "Aquatic Ruin Zone 1", "Aquatic Ruin Zone 2", "Casino Night Zone 1", "Casino Night Zone 2", "Hill Top Zone 1", "Hill Top Zone 2",
        "Mystic Cave Zone 1", "Mystic Cave Zone 2", "Oil Ocean Zone 1", "Oil Ocean Zone 2", "Metropolis Zone 1", "Metropolis Zone 2",
        "Metropolis Zone 3", "Sky Chase Zone", "Wing Fortress Zone", "Death Egg Zone", "Hidden Palace Zone" };

    /** Sonic CD: the seven zones, their stage folder prefixes and art names; acts 1-2 start in the Present, act 3 in the Good
     *  Future (TimeFlash's level select) */
    public static final String[] CD_ZONES = { "Palmtree Panic", "Collision Chaos", "Tidal Tempest", "Quartz Quadrant", "Wacky Workbench",
        "Stardust Speedway", "Metallic Madness" };
    public static final String[] CD_ZONE_KEYS = { "pp", "cc", "tt", "qq", "ww", "ss", "mm" };
    private static final String[] CD_FOLDER = { "R1", "R3", "R4", "R5", "R6", "R7", "R8" };
    /** the stage folder of an act in a time period (0 Present, 1 Past, 2 Good Future, 3 Bad Future); act 3 has no Present / Past */
    public static String cdFolder(int zone, int act, int period) {
        if (act == 3 && period < 2) period = 2;
        return CD_FOLDER[zone] + act + (char) ('A' + period);
    }
    private static final String[][] CD_ACTS = cdActs();
    private static String[][] cdActs() {
        String[] n = new String[21], k = new String[21];
        for (int z = 0; z < 7; z++)
            for (int a = 1; a <= 3; a++) {
                n[z * 3 + a - 1] = CD_ZONES[z] + " " + a;
                k[z * 3 + a - 1] = cdFolder(z, a, a == 3 ? 2 : 0);
            }
        return new String[][] { n, k };
    }

    /** Sonic Mania: its zones in Mania Mode order (the acts of the "Mania Mode" scene list; not used by the menu yet: the game
     *  starts at its own title and menus) */
    public static final String[] MANIA_ZONES = { "Green Hill", "Chemical Plant", "Studiopolis", "Flying Battery", "Press Garden",
        "Stardust Speedway", "Hydrocity", "Mirage Saloon", "Oil Ocean", "Lava Reef", "Metallic Madness", "Titanic Monarch" };
    private static final String[][] MANIA_ACTS = maniaActs();
    private static String[][] maniaActs() {
        String[] n = new String[MANIA_ZONES.length * 2], k = new String[n.length];
        for (int z = 0; z < MANIA_ZONES.length; z++)
            for (int a = 0; a < 2; a++) {
                n[z * 2 + a] = MANIA_ZONES[z] + " Zone " + (a + 1);
                k[z * 2 + a] = Integer.toString(z * 2 + a);
            }
        return new String[][] { n, k };
    }

    /** A.I.R. zone ids (high byte of zone/act) */
    public static final String[] AIR_ZONES = { "Angel Island", "Hydrocity", "Marble Garden", "Carnival Night", "Flying Battery", "IceCap",
        "Launch Base", "Mushroom Hill", "Sandopolis", "Lava Reef", "Sky Sanctuary", "Death Egg", "The Doomsday" };
    private static final String[] AIR_KEYS = { "aiz", "hcz", "mgz", "cnz", "fbz", "icz", "lbz", "mhz", "soz", "lrz", "ssz", "dez", "ddz" };
    /** data select zone index (save slots) -> zone/act, as the ROM's table A.I.R. uses */
    public static final int[] AIR_INDEX_ZONEACT = { 0x0000, 0x0100, 0x0200, 0x0300, 0x0500, 0x0600, 0x0700, 0x0400, 0x0800, 0x0900, 0x1601,
        0x0a00, 0x0b00, 0x0c00 };

    public static String airZoneAct(int zoneAct) {
        int z = zoneAct >> 8, a = zoneAct & 0xFF;
        if (z == 0x16 && a == 1) return "Hidden Palace Zone";
        if (z == 0x16 || z == 0x17) return "Lava Reef Zone 2";
        if (z < 0 || z >= AIR_ZONES.length) return "Bonus Stage";
        if (z == 12) return "The Doomsday Zone";
        return AIR_ZONES[z] + " Zone " + (a + 1);
    }

    /** a save slot's zone (data select index): the zone without an act */
    public static String airIndexName(int index) {
        if (index < 0 || index >= AIR_INDEX_ZONEACT.length) return "Complete";
        int za = AIR_INDEX_ZONEACT[index];
        if (za == 0x1601) return "Hidden Palace Zone";
        if ((za >> 8) == 12) return "The Doomsday Zone";
        return AIR_ZONES[za >> 8] + " Zone";
    }

    private static String[][] airActs(int[] zones) {
        java.util.ArrayList<String> names = new java.util.ArrayList<>(), keys = new java.util.ArrayList<>();
        for (int z : zones) {
            int acts = (z == 10 || z == 12) ? 1 : 2; // Sky Sanctuary, Doomsday: one act
            for (int a = 0; a < acts; a++) {
                names.add(z == 12 ? "The Doomsday Zone" : AIR_ZONES[z] + " Zone" + (acts > 1 ? " " + (a + 1) : ""));
                keys.add(AIR_KEYS[z] + (a + 1));
            }
        }
        return new String[][] { names.toArray(new String[0]), keys.toArray(new String[0]) };
    }

    private static String[] indices(int n) {
        String[] s = new String[n];
        for (int i = 0; i < n; i++) s[i] = Integer.toString(i);
        return s;
    }

    private static final String[][] S3_ACTS = airActs(new int[] { 0, 1, 2, 3, 5, 6 });
    private static final String[][] SK_ACTS = airActs(new int[] { 7, 4, 8, 9, 10, 11, 12 });
    private static final String[][] S3K_ACTS = airActs(new int[] { 0, 1, 2, 3, 5, 6, 7, 4, 8, 9, 10, 11, 12 });

    // A.I.R. character values (levelselect.characters): 0 Sonic & Tails, 1 Sonic, 2 Tails, 3 Knuckles, 4 Knuckles & Tails
    public static final GameDef[] ALL = {
        new GameDef("s1", RSDK, "s1", "Sonic the Hedgehog", "Sonic 1", "2013 remaster · RSDKv4", 0xFF2F6BFF, 6, S1_ACTS, indices(S1_ACTS.length), -1,
            new Char("Sonic", "Classic", 0, "s1/char-sonic"), new Char("Tails", "Flies, swims", 1, "s1/char-tails"),
            new Char("Knuckles", "Glides, climbs", 2, "s1/char-knuckles")),
        new GameDef("s2", RSDK, "s2", "Sonic the Hedgehog 2", "Sonic 2", "2013 remaster · RSDKv4", 0xFFF5A623, 7, S2_ACTS, indices(S2_ACTS.length), -1,
            new Char("Sonic & Tails", "Tails follows", 3, "s2/char-sonic", "s2/char-tails"), new Char("Sonic", "Alone", 0, "s2/char-sonic"),
            new Char("Tails", "Alone", 1, "s2/char-tails"), new Char("Knuckles", "Glides, climbs", 2, "s2/char-knuckles")),
        new GameDef("s3k", AIR, "s3", "Sonic 3 & Knuckles", "Sonic 3 & K", "Sonic 3 A.I.R. · three ways to play", 0xFFE5484D, 7,
            S3K_ACTS[0], S3K_ACTS[1], -1,
            new Char("Sonic & Tails", "Tails follows", 0, "air/char-sonic_tails"), new Char("Sonic", "Alone", 1, "air/char-sonic"),
            new Char("Tails", "Alone", 2, "air/char-tails"), new Char("Knuckles", "Own route", 3, "air/char-knuckles"),
            new Char("Knuckles & Tails", "Tails follows", 4, "air/char-knuckles_tails")),
        // #28: the two cartridges on their own, with their own rules (the engine's -s123game=s3 / sk) and their own characters:
        // Sonic 3 has no Knuckles to play
        new GameDef("s3", AIR, "s3", "Sonic 3", "Sonic 3", "Sonic 3 A.I.R. · ends after Launch Base", 0xFF2E9BD6, 7, S3_ACTS[0], S3_ACTS[1], -1,
            new Char("Sonic & Tails", "Tails follows", 0, "air/char-sonic_tails"), new Char("Sonic", "Alone", 1, "air/char-sonic"),
            new Char("Tails", "Alone", 2, "air/char-tails")),
        new GameDef("sk", AIR, "s3", "Sonic & Knuckles", "Sonic & Knuckles", "Sonic 3 A.I.R. · from Mushroom Hill", 0xFF19A974, 7,
            SK_ACTS[0], SK_ACTS[1], 6,
            new Char("Sonic & Tails", "Tails follows", 0, "air/char-sonic_tails"), new Char("Sonic", "Alone", 1, "air/char-sonic"),
            new Char("Tails", "Alone", 2, "air/char-tails"), new Char("Knuckles", "Own story", 3, "air/char-knuckles"),
            new Char("Knuckles & Tails", "Tails follows", 4, "air/char-knuckles_tails")),
        // Sonic CD (TimeFlash): after Sonic 3 & Knuckles, before Sonic Mania; Tails is unlocked by a finished game
        new GameDef("cd", CD, "cd", "Sonic CD", "Sonic CD", "2011 remaster · RSDKv3 · TimeFlash", 0xFF8E5CF7, 7, CD_ACTS[0], CD_ACTS[1], -1,
            new Char("Sonic", "The game's hero", 0, "cd/ig-sonic"), new Char("Tails", "Finish the game", 1, "cd/ig-tails")),
        // Sonic Mania (RSDKv5, Mania Mobile): the card starts the game's own title and menus; Plus content (Mighty, Ray, Encore)
        // is off, as in Mania Mobile's releases. The characters are Mania's save select choices (for a later menu-side pick).
        new GameDef("mania", MANIA, "mania", "Sonic Mania", "Sonic Mania", "2017 · RSDKv5 · Mania Mobile", 0xFF1D6FE5, 7,
            MANIA_ACTS[0], MANIA_ACTS[1], -1,
            new Char("Sonic & Tails", "Tails follows", 0, "mania/player-3"), new Char("Sonic", "Alone", 1, "mania/player-0"),
            new Char("Tails", "Flies, swims", 2, "mania/player-1"), new Char("Knuckles", "Glides, climbs", 3, "mania/player-2")),
    };

    /** Sonic Mania's Plus characters (with Plus content on): Mania's save select ids 4 and 5 */
    public static final Char[] MANIA_PLUS_CHARS = { new Char("Mighty", "Hammer Drop", 4, "mania/player-4"), new Char("Ray", "Glides", 5, "mania/player-5") };

    /** the five cards of the menu (home, carousel, Extras, soundtrack lines): the three A.I.R. cartridges are variants of the
     *  s3k card. ALL keeps every id: the :air process, meta files, thumbnails, last.txt and the running key use the variant's id. */
    public static final GameDef[] CARDS = cards();

    private static GameDef[] cards() {
        java.util.ArrayList<GameDef> l = new java.util.ArrayList<>();
        for (GameDef g : ALL)
            if (!g.id.equals("s3") && !g.id.equals("sk")) l.add(g);
        return l.toArray(new GameDef[0]);
    }

    /** the card a game id belongs to (s3 and sk: the s3k card) */
    public static GameDef cardOf(GameDef g) {
        return g != null && (g.id.equals("s3") || g.id.equals("sk")) ? byId("s3k") : g;
    }

    /** the card has play modes that are separate A.I.R. cartridges (one list of places, a slot map) */
    public boolean hasVariants() { return id.equals("s3k"); }

    /** the PlayModes card id (the same as the id of a card) */
    public String card() { return cardOf(this).id; }

    public static GameDef byId(String id) {
        for (GameDef g : ALL)
            if (g.id.equals(id)) return g;
        return null;
    }

    /** A.I.R. -char= value for a character id */
    public static String airCharArg(int id) {
        return new String[] { "sonictails", "sonic", "tails", "knuckles", "knucklestails" }[Math.max(0, Math.min(4, id))];
    }

    public String charName(int engineId) {
        if (isMania()) return new String[] { "Sonic & Tails", "Sonic", "Tails", "Knuckles", "Mighty", "Ray" }[Math.max(0, Math.min(5, engineId))];
        if (isCd()) return engineId == 1 ? "Tails" : "Sonic";
        if (isAir()) return new String[] { "Sonic & Tails", "Sonic", "Tails", "Knuckles", "Knuckles & Tails" }[Math.max(0, Math.min(4, engineId))];
        return new String[] { "Sonic", "Tails", "Knuckles", "Sonic & Tails" }[Math.max(0, Math.min(3, engineId))];
    }

    /** the save slot sprite of the lead character (Sonic 1 / 2 data) */
    public String charSprite(int engineId) {
        String lead = charName(engineId).split(" & ")[0].toLowerCase();
        return lead;
    }

    /** #33: the A.I.R. games' card and header art: the title logo read from the ROM (S3&K: both logos as one), the zone a new
     *  game starts in, the character shown when there is no save yet (A.I.R. engine id) */
    public String airLogo() { return "air/logo-" + id; }
    public int airStartZone() { return id.equals("sk") ? 0x0700 : 0x0000; }
    public int airDefaultChar() { return id.equals("sk") ? 3 : id.equals("s3") ? 1 : 0; }

    /** a zone picture for an act of this game: the act select screenshot (S1 / S2) or a captured frame (S3&K) */
    public String zoneArt(int key) {
        if (isCd()) return "cd/ta-" + CD_ZONE_KEYS[Math.max(0, Math.min(6, key))];
        if (isMania()) return "mania/zone-" + Math.max(0, Math.min(12, key)); // the save select's zone pictures
        if (!isAir()) return data + "/zone-" + key;
        return "s3/zone-" + String.format(java.util.Locale.ROOT, "%04x", key & 0xFF00);
    }

}

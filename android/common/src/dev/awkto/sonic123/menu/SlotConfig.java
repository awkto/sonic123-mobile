// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One slot's play setup, as the menu keeps it in the slot's record (files/meta/&lt;game&gt;-&lt;slot&gt;.json, the same file that
 * holds time played, last played and the act; read-modify-write so those keys survive):
 * <pre>
 *   "v":1  schema          "mode":"rings"   play mode (PlayModes ids; Sonic CD's lives in TimeFlash's sidecar, not here)
 *   "char":3  lead (engine id)   "buddy":2  Mania's second character (-1 none)
 *   "o.jumpVol":"50" "o.jumpSound":"hybrid" "o.flightAssist":"0" "o.noBoss":"1" "o.swap":"free"   rules (PlayModes.RULES)
 * </pre>
 * The engine's own save still wins for progress and character; this holds what the engine cannot (rules, mode, buddy).
 * A card's No save draft lives in meta/&lt;card&gt;-nosave.json; "defaults-&lt;card&gt;.json" keeps the last values chosen,
 * which a new slot starts from. A record without these keys (any save made before wave 2) reads as the card's defaults.
 *
 * Plain Java (no Android classes): the menu process, the game processes and the host tests share it.
 */
public final class SlotConfig {
    public static final int SCHEMA = 1;
    public static final String PREFIX = "o.";

    public final String card;
    /** save slot 0-7, -1 = No save */
    public final int index;
    public String mode;
    public int character = -1;
    public int buddy = -1;
    /** Sonic Mania Encore: the game's Encore save bank (0-7) this slot plays in, -1 = none yet (a slot of before: its own number) */
    public int bank = -1;
    private final Map<String, String> rules = new LinkedHashMap<>();

    public SlotConfig(String card, int index) {
        this.card = card;
        this.index = index;
        this.mode = PlayModes.defaultMode(card);
    }

    public SlotConfig copyFor(int newIndex) {
        SlotConfig c = new SlotConfig(card, newIndex);
        c.mode = mode;
        c.character = character;
        c.buddy = buddy;
        c.rules.putAll(rules);
        return c;
    }

    /** the rule's value id (the default's when not set) */
    public String get(String key) {
        String v = rules.get(key);
        PlayModes.Rule r = PlayModes.rule(key);
        if (v == null && key.equals(PlayModes.FLIGHT_CANCEL)) return card.equals("s3k") ? "1" : "0"; // A.I.R. already cancels by default; Mania off
        if (v == null) return r != null ? r.defId() : "";
        return r != null ? r.ids[r.indexOf(v)] : v;
    }

    /** the Encore save bank this slot uses: its own, else (a slot made before banks were chosen) the slot's number */
    public int encoreBank() { return bank >= 0 ? bank : Math.max(0, Math.min(7, index)); }

    public boolean isSet(String key) { return rules.containsKey(key); }

    public void set(String key, String id) { rules.put(key, id); }

    public int getInt(String key) {
        try {
            return Integer.parseInt(get(key));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public boolean on(String key) { return "1".equals(get(key)); }

    /** the variant (A.I.R. cartridge, = GameDef id) this slot plays: the mode of the s3k card, else the card itself */
    public String variant() { return card.equals("s3k") ? mode : card; }

    /** the file base of this slot's record: the game id and slot, "&lt;card&gt;-nosave" for the No save draft */
    public String fileBase() { return index < 0 ? card + "-nosave" : variant() + "-" + index; }

    // ---------------------------------------------------------------- files
    private static File file(File metaDir, String base) { return new File(metaDir, base + ".json"); }

    static Map<String, Object> readMap(File f) {
        try {
            if (!f.isFile()) return new LinkedHashMap<>();
            Map<String, Object> m = MiniJson.parseObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            return m != null ? m : new LinkedHashMap<>();
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    static void writeMap(File f, Map<String, Object> m) {
        File tmp = new File(f.getPath() + ".tmp");
        try {
            f.getParentFile().mkdirs();
            Files.write(tmp.toPath(), MiniJson.write(m).getBytes(StandardCharsets.UTF_8));
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception ignored) {
        }
    }

    private static int num(Object o, int def) { return o instanceof Number ? ((Number) o).intValue() : def; }

    private void load(Map<String, Object> m) {
        Object md = m.get("mode");
        if (md instanceof String && !card.equals("cd")) mode = (String) md;
        character = num(m.get("char"), character);
        buddy = num(m.get("buddy"), buddy);
        bank = num(m.get("bank"), bank);
        for (PlayModes.Rule r : PlayModes.RULES) {
            Object v = m.get(PREFIX + r.key);
            if (v != null) rules.put(r.key, String.valueOf(v));
        }
    }

    /**
     * The slot's setup. For the s3k card the variant comes from the slot map (S3kSlots), the mode key of the record being only a
     * copy. index -1 reads the No save draft; a record or draft that does not exist reads as defaults(card).
     */
    public static SlotConfig read(String card, int index, File metaDir) {
        return read(card, index, metaDir, null);
    }

    /** variant: the cartridge to read for (an earlier save of the s3k card that is not the place's owner), null = the owner's */
    public static SlotConfig read(String card, int index, File metaDir, String variant) {
        SlotConfig c = new SlotConfig(card, index);
        if (index < 0) {
            Map<String, Object> m = readMap(file(metaDir, card + "-nosave"));
            if (m.isEmpty()) return defaults(card, metaDir, -1);
            c.load(m);
            return c;
        }
        if (card.equals("s3k")) {
            String owner = variant != null ? variant : S3kSlots.owner(metaDir, index);
            if (owner != null) c.mode = owner;
        }
        c.load(readMap(file(metaDir, c.fileBase())));
        if (card.equals("s3k")) { // the slot map is the truth
            String owner = variant != null ? variant : S3kSlots.owner(metaDir, index);
            if (owner != null) c.mode = owner;
        }
        return c;
    }

    /** a record that holds a setup (any save made or changed after wave 2) */
    public static boolean hasRecord(String card, int index, File metaDir) {
        String base = index < 0 ? card + "-nosave" : (card.equals("s3k") ? nz(S3kSlots.owner(metaDir, index), "s3k") : card) + "-" + index;
        return readMap(file(metaDir, base)).containsKey("v");
    }

    private static String nz(String s, String d) { return s != null ? s : d; }

    /** the starting values of a new game: the last values chosen on this card, else the plain defaults */
    public static SlotConfig defaults(String card, File metaDir, int index) {
        SlotConfig c = new SlotConfig(card, index);
        Map<String, Object> m = readMap(file(metaDir, "defaults-" + card));
        c.load(m);
        c.buddy = -1;
        c.character = -1; // the character is picked each time
        return c;
    }

    /** write the setup into the slot's record: the other keys stay (read-modify-write) */
    public void write(File metaDir) {
        File f = file(metaDir, fileBase());
        writeInto(readMap(f), f);
    }

    /** a new game: the old record (time played, act) goes, only the setup is written */
    public void writeNew(File metaDir) {
        File f = file(metaDir, fileBase());
        writeInto(new LinkedHashMap<>(), f);
    }

    private void writeInto(Map<String, Object> m, File f) {
        m.put("v", SCHEMA);
        if (!card.equals("cd")) m.put("mode", mode); // Sonic CD's mode is TimeFlash's sidecar (CdSlots), never copied here
        if (character >= 0) m.put("char", character);
        if (buddy >= 0 || m.containsKey("buddy")) m.put("buddy", buddy);
        if (bank >= 0) m.put("bank", bank);
        else m.remove("bank");
        for (PlayModes.Rule r : PlayModes.RULES) { // the config is the truth: a rule that is not set leaves the record
            String v = rules.get(r.key);
            if (card.equals("cd") && index >= 0 && r.key.equals(PlayModes.NO_BOSS)) v = null; // Sonic CD: a save's sidecar keeps it, never copied here
            if (v != null) m.put(PREFIX + r.key, v);
            else m.remove(PREFIX + r.key);
        }
        writeMap(f, m);
    }

    /** remember the rules and mode as the starting values of the next new slot on this card */
    public void remember(File metaDir) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("v", SCHEMA);
        m.put("mode", mode);
        for (PlayModes.Rule r : PlayModes.RULES) if (r.has(card)) m.put(PREFIX + r.key, get(r.key));
        writeMap(file(metaDir, "defaults-" + card), m);
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof SlotConfig)) return false;
        SlotConfig c = (SlotConfig) o;
        if (!card.equals(c.card) || index != c.index || !mode.equals(c.mode) || character != c.character || buddy != c.buddy) return false;
        for (PlayModes.Rule r : PlayModes.RULES) if (!get(r.key).equals(c.get(r.key))) return false;
        return true;
    }

    @Override
    public int hashCode() { return card.hashCode() * 31 + index; }

    @Override
    public String toString() {
        return card + "#" + index + " mode=" + mode + " char=" + character + " buddy=" + buddy + " rules=" + rules;
    }
}

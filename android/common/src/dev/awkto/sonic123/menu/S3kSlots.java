// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The one Sonic 3 &amp; Knuckles card's slots. A.I.R. keeps one slot file per cartridge (s3k, s3, sk), 8 places each; the card
 * shows one list of places and the slot map (files/meta/s3k-slots.json) says which cartridge plays each place:
 * <pre>{"v":1,"slots":["s3k","s3",null,"sk",null,null,null,null],"moved":["s3:0>2"]}</pre>
 * "moved" lists old records ("cartridge:from&gt;to") that were copied to another place (they are no longer "Earlier saves").
 *
 * First start after the update ({@link #ensure}): a place used by one cartridge maps to it; where two or three cartridges use
 * the same place the most recently played keeps it, the others are copied (record, score block, meta, thumbnail) to a free place
 * of their own cartridge's file. What does not fit stays in its file and is listed by {@link #earlier} until copied
 * ({@link #adopt}) or deleted. Nothing is deleted. Plain Java (host tests).
 */
public final class S3kSlots {
    public static final String[] VARIANTS = { "s3k", "s3", "sk" };
    public static final int PLACES = AirSlotFile.PLACES;

    /** a saved game that has no place of its own (more than 8 old saves) */
    public static final class Earlier {
        public final String variant;
        public final int index;

        Earlier(String variant, int index) {
            this.variant = variant;
            this.index = index;
        }
    }

    /** what ensure() found: the places in use beyond the first 4 mean the slot list must show 8 */
    public static final class Result {
        public boolean migrated, needs8;
        public final List<Earlier> earlier = new ArrayList<>();
    }

    private S3kSlots() {}

    public static File mapFile(File metaDir) { return new File(metaDir, "s3k-slots.json"); }

    private static final class Map8 {
        final String[] owner = new String[PLACES];
        final List<String> moved = new ArrayList<>();
    }

    @SuppressWarnings("unchecked")
    private static Map8 load(File metaDir) {
        File f = mapFile(metaDir);
        if (!f.isFile()) return null;
        Map<String, Object> m = SlotConfig.readMap(f);
        Map8 r = new Map8();
        Object s = m.get("slots");
        if (s instanceof List) {
            List<Object> l = (List<Object>) s;
            for (int i = 0; i < PLACES && i < l.size(); i++) {
                Object v = l.get(i);
                if (v instanceof String && isVariant((String) v)) r.owner[i] = (String) v;
            }
        }
        Object mv = m.get("moved");
        if (mv instanceof List) for (Object o : (List<Object>) mv) if (o instanceof String) r.moved.add((String) o);
        return r;
    }

    private static void save(File metaDir, Map8 m) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("v", 1);
        List<Object> l = new ArrayList<>();
        for (String s : m.owner) l.add(s);
        o.put("slots", l);
        o.put("moved", new ArrayList<Object>(m.moved));
        SlotConfig.writeMap(mapFile(metaDir), o);
    }

    private static boolean isVariant(String s) {
        for (String v : VARIANTS) if (v.equals(s)) return true;
        return false;
    }

    /** the cartridge that plays place i, or null (nothing there, or no map yet) */
    public static String owner(File metaDir, int i) {
        Map8 m = load(metaDir);
        return m == null || i < 0 || i >= PLACES ? null : m.owner[i];
    }

    public static void setOwner(File metaDir, int i, String variant) {
        Map8 m = load(metaDir);
        if (m == null) m = new Map8();
        if (i < 0 || i >= PLACES) return;
        m.owner[i] = variant;
        m.moved.removeIf(e -> e.startsWith(variant + ":" + i + ">"));
        save(metaDir, m);
    }

    public static void clearOwner(File metaDir, int i) {
        Map8 m = load(metaDir);
        if (m == null || i < 0 || i >= PLACES) return;
        m.owner[i] = null;
        save(metaDir, m);
    }

    public static void clearOwnerIf(File metaDir, int i, String variant) {
        if (variant.equals(owner(metaDir, i))) clearOwner(metaDir, i);
    }

    /**
     * The places a cartridge's own menu (the Sonic &amp; Knuckles launcher) can use, in order: the places it owns, and the free ones
     * (no owner and no save of another cartridge there). Its menu slot k is the k-th of these.
     */
    public static int[] placesFor(File airDir, File metaDir, String variant) {
        Map8 m = load(metaDir);
        int[] tmp = new int[PLACES];
        int n = 0;
        for (int i = 0; i < PLACES; i++) {
            String o = m == null ? null : m.owner[i];
            boolean ok = variant.equals(o);
            if (!ok && o == null) {
                ok = true;
                for (String v : VARIANTS) if (!v.equals(variant) && AirSlotFile.used(AirSlotFile.file(airDir, v), i)) ok = false;
            }
            if (ok) tmp[n++] = i;
        }
        return java.util.Arrays.copyOf(tmp, n);
    }

    /** make the slot map when there is none (the migration), and say what the list needs */
    public static Result ensure(File airDir, File metaDir, File thumbDir) {
        Map8 m = load(metaDir);
        Result res = new Result();
        if (m == null) {
            m = migrate(airDir, metaDir, thumbDir);
            res.migrated = true;
        }
        for (int i = 4; i < PLACES; i++) if (m.owner[i] != null && AirSlotFile.used(AirSlotFile.file(airDir, m.owner[i]), i)) res.needs8 = true;
        res.earlier.addAll(earlier(airDir, metaDir));
        return res;
    }

    private static long lastPlayed(File metaDir, String v, int i) {
        Object o = SlotConfig.readMap(new File(metaDir, v + "-" + i + ".json")).get("last");
        return o instanceof Number ? ((Number) o).longValue() : 0;
    }

    private static Map8 migrate(File airDir, File metaDir, File thumbDir) {
        Map8 m = new Map8();
        List<String[]> losers = new ArrayList<>(); // {variant, index}
        for (int i = 0; i < PLACES; i++) {
            String best = null;
            long bl = -1, bm = -1;
            List<String> claim = new ArrayList<>();
            for (String v : VARIANTS) {
                File f = AirSlotFile.file(airDir, v);
                if (!AirSlotFile.used(f, i)) continue;
                claim.add(v);
                long l = lastPlayed(metaDir, v, i), mt = f.lastModified();
                if (best == null || l > bl || (l == bl && mt > bm)) {
                    best = v;
                    bl = l;
                    bm = mt;
                }
            }
            m.owner[i] = best;
            for (String v : claim) if (!v.equals(best)) losers.add(new String[] { v, Integer.toString(i) });
        }
        // the most recently played losers get the free places first
        losers.sort((a, b) -> Long.compare(lastPlayed(metaDir, b[0], Integer.parseInt(b[1])), lastPlayed(metaDir, a[0], Integer.parseInt(a[1]))));
        for (String[] l : losers) {
            int from = Integer.parseInt(l[1]), to = -1;
            for (int j = 0; j < PLACES && to < 0; j++) if (m.owner[j] == null) to = j;
            if (to < 0) break; // no place left: stays an earlier save
            if (copy(airDir, metaDir, thumbDir, l[0], from, to)) {
                m.owner[to] = l[0];
                m.moved.add(l[0] + ":" + from + ">" + to);
            }
        }
        save(metaDir, m);
        remapLast(metaDir, m);
        return m;
    }

    /** the place a save was copied to, or -1 */
    private static int movedTo(Map8 m, String v, int from) {
        String pre = v + ":" + from + ">";
        for (String e : m.moved) if (e.startsWith(pre)) return Integer.parseInt(e.substring(pre.length()));
        return -1;
    }

    /** last.txt names variant:slot; after the migration that place may hold another save: follow the moved one */
    private static void remapLast(File metaDir, Map8 m) {
        File f = new File(metaDir, "last.txt");
        try {
            String[] p = new String(Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).trim().split(":");
            if (p.length != 2 || !isVariant(p[0])) return;
            int i = Integer.parseInt(p[1]), to = movedTo(m, p[0], i);
            if (i >= 0 && i < PLACES && !p[0].equals(m.owner[i]) && to >= 0)
                Files.write(f.toPath(), (p[0] + ":" + to).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    private static boolean copy(File airDir, File metaDir, File thumbDir, String v, int from, int to) {
        try {
            File f = AirSlotFile.file(airDir, v);
            byte[] d = AirSlotFile.read(f, from);
            if (d == null) return false;
            AirSlotFile.write(f, to, d);
            File mf = new File(metaDir, v + "-" + from + ".json");
            if (mf.isFile()) Files.copy(mf.toPath(), new File(metaDir, v + "-" + to + ".json").toPath(), StandardCopyOption.REPLACE_EXISTING);
            File t = new File(thumbDir, v + "-" + from + ".png");
            if (t.isFile()) Files.copy(t.toPath(), new File(thumbDir, v + "-" + to + ".png").toPath(), StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** the saves that have no place in the list */
    public static List<Earlier> earlier(File airDir, File metaDir) {
        List<Earlier> l = new ArrayList<>();
        Map8 m = load(metaDir);
        if (m == null) return l;
        for (String v : VARIANTS)
            for (int i = 0; i < PLACES; i++)
                if (AirSlotFile.used(AirSlotFile.file(airDir, v), i) && !v.equals(m.owner[i]) && movedTo(m, v, i) < 0)
                    l.add(new Earlier(v, i));
        return l;
    }

    /**
     * A save of a cartridge can go to place {@code to} when that cartridge's own file has no other save there to overwrite
     * (an empty record, the cartridge's own place, or the save itself: it takes the place over from the other cartridge)
     */
    public static boolean canPlace(File airDir, File metaDir, String variant, int from, int to) {
        if (to < 0 || to >= PLACES) return false;
        if (to == from) return true;
        return !AirSlotFile.used(AirSlotFile.file(airDir, variant), to) || variant.equals(owner(metaDir, to));
    }

    /** copy an earlier save into a place (an empty one, or one that is replaced: its old save is cleared) and hide it from the list */
    public static boolean adopt(File airDir, File metaDir, File thumbDir, String variant, int from, int to) {
        Map8 m = load(metaDir);
        if (m == null || !canPlace(airDir, metaDir, variant, from, to)) return false;
        if (m.owner[to] != null && !m.owner[to].equals(variant)) clearPlace(airDir, metaDir, thumbDir, m.owner[to], to);
        if (to != from && !copy(airDir, metaDir, thumbDir, variant, from, to)) return false;
        m.owner[to] = variant;
        if (to != from && movedTo(m, variant, from) < 0) m.moved.add(variant + ":" + from + ">" + to);
        save(metaDir, m);
        return true;
    }

    /** clear a save: its record, score block, meta and thumbnail (a replaced save or a delete) */
    public static void clearPlace(File airDir, File metaDir, File thumbDir, String variant, int i) {
        AirSlotFile.clear(AirSlotFile.file(airDir, variant), i);
        new File(metaDir, variant + "-" + i + ".json").delete();
        new File(thumbDir, variant + "-" + i + ".png").delete();
    }
}

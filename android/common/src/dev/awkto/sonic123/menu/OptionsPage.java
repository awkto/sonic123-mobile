// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;

/**
 * The Options page, the same everywhere (slot screen, New game, pause sheet): the slot's rules, then Sound. Booleans are switches,
 * the jump volume is three speaker icons, the rest are segmented controls. A row that does not apply right now (Tails assist
 * without a Tails buddy, a rule a running game cannot change) is dimmed, never hidden: nothing moves.
 * In the pause sheet the Music and SFX sliders (all games) sit at the bottom; on the slot screen a quiet link leads to them.
 */
public final class OptionsPage {
    /** a rule was changed (live in a game when the engine can) / a volume slider moved / the Sound link was tapped */
    public interface Listener {
        void rule(PlayModes.Rule r, String id);

        void volume(String key, int pct);

        default void openSound() {}
    }

    private OptionsPage() {}

    public static LinearLayout build(MenuUi ui, GameDef g, SlotConfig sc, File metaDir, java.util.function.Predicate<String> editable,
                                     Listener l, boolean sound) {
        return build(ui, g, sc, metaDir, metaDir, editable, l, sound);
    }

    /** recordDir: where the slot's record is written (null: a draft of a New game, only remembered as the next defaults) */
    public static LinearLayout build(MenuUi ui, GameDef g, SlotConfig sc, File recordDir, File metaDir,
                                     java.util.function.Predicate<String> editable, Listener l, boolean sound) {
        LinearLayout page = ui.column();
        populate(ui, page, g, sc, recordDir, metaDir, editable, l, sound);
        return page;
    }

    private static void populate(MenuUi ui, LinearLayout page, GameDef g, SlotConfig sc, File recordDir, File metaDir,
                                 java.util.function.Predicate<String> editable, Listener l, boolean sound) {
        page.removeAllViews();
        TextView k = ui.kicker("This slot only", MenuUi.MUTE);
        k.setPadding(0, ui.dp(6), 0, 0);
        page.addView(k);
        for (PlayModes.Rule r : PlayModes.rules(g.card(), sc.mode, sc.character, sc.buddy)) {
            boolean locked = editable != null && !editable.test(r.key);
            String why = null;
            if (r.key.equals(PlayModes.FLIGHT_ASSIST) && !PlayModes.hasTailsSidekick(g.card(), sc.mode, sc.character, sc.buddy))
                why = g.card().equals("s3k") && sc.mode.equals("sk") ? "Not in this mode" : "Needs Tails as buddy";
            boolean dim = why != null || locked;
            String hint = why != null ? why : locked ? "Change from the slot screen" : r.hint;
            final PlayModes.Rule rule = r;
            java.util.function.Consumer<String> set = id -> {
                sc.set(rule.key, id);
                if (recordDir != null) sc.write(recordDir);
                sc.remember(metaDir);
                if (l != null) l.rule(rule, id);
                populate(ui, page, g, sc, recordDir, metaDir, editable, l, sound);
            };
            View control;
            boolean inline = r.onIndex >= 0;
            int cur = r.indexOf(sc.get(r.key));
            if (inline) {
                boolean on = cur == r.onIndex;
                control = Widgets.sw(ui, on, !dim, r.label, v -> set.accept(r.ids[v ? r.onIndex : 1 - r.onIndex]));
            } else if (r.volume) {
                control = Widgets.speakers(ui, r.labels, cur, r.label, i -> { if (!dim) set.accept(r.ids[i]); });
            } else {
                String[] ids = r.key.equals(PlayModes.SWAP) ? PlayModes.swapChoices(sc.mode) : r.ids;
                String[] labels = new String[ids.length];
                for (int i = 0; i < ids.length; i++) labels[i] = r.labels[r.indexOf(ids[i])];
                int sel = 0;
                for (int i = 0; i < ids.length; i++) if (ids[i].equals(sc.get(r.key))) sel = i;
                final String[] fids = ids;
                control = Widgets.seg(ui, labels, sel, null, r.label, i -> { if (!dim) set.accept(fids[i]); });
            }
            LinearLayout row = Widgets.row(ui, r.label, hint, control, inline, dim);
            row.setContentDescription(null);
            page.addView(row);
        }
        if (sound) page.addView(soundGroup(ui, l));
        else if (l != null) {
            LinearLayout link = ui.row();
            link.setGravity(android.view.Gravity.CENTER_VERTICAL);
            link.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
            link.setBackground(ui.roundDp(MenuUi.PANEL2, 12));
            link.addView(ui.text("Sound \u00b7 all games", 14, MenuUi.MUTE, true), new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
            link.addView(ui.glyph('>', MenuUi.DIM, 2.2f), new LinearLayout.LayoutParams(ui.dp(18), ui.dp(18)));
            link.setContentDescription("Sound, all games");
            MenuUi.pressable(link, v -> l.openSound());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP);
            lp.topMargin = ui.dp(16);
            page.addView(link, lp);
        }
    }

    /** Music volume and SFX volume (all games) */
    public static LinearLayout soundGroup(MenuUi ui, Listener l) {
        LinearLayout box = ui.column();
        TextView k = ui.kicker("Sound \u00b7 all games", MenuUi.MUTE);
        k.setPadding(0, ui.dp(16), 0, ui.dp(2));
        box.addView(k);
        box.addView(slider(ui, "Music volume", MenuPrefs.MUSIC_VOLUME, l));
        box.addView(slider(ui, "SFX volume", MenuPrefs.SFX_VOLUME, l));
        return box;
    }

    public static View slider(MenuUi ui, String label, String key, Listener l) {
        return Widgets.slider(ui, label, MenuPrefs.volume(ui.c, key), pct -> {
            MenuPrefs.setVolume(ui.c, key, pct);
            if (l != null) l.volume(key, pct);
        });
    }
}

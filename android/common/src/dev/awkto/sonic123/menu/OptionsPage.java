// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * The Options page, the same everywhere (slot screen, pause sheet): the slot's rules as chips (SlotConfig, per slot), and the
 * sound sliders that apply to every game (MenuPrefs music / SFX volume). A rule can be read-only (a game is running: it takes
 * a change on the next start; "change it from the slot screen").
 */
public final class OptionsPage {
    /** a rule was changed (live in a game when the engine can) / a volume slider moved */
    public interface Listener {
        void rule(PlayModes.Rule r, String id);

        void volume(String key, int pct);
    }

    private OptionsPage() {}

    /** editable: which rules can change now (null = all) */
    public static LinearLayout build(MenuUi ui, GameDef g, SlotConfig sc, File metaDir, java.util.function.Predicate<String> editable,
                                     Listener l, boolean sound) {
        return build(ui, g, sc, metaDir, metaDir, editable, l, sound);
    }

    /** recordDir: where the slot's record is written (null: a draft of a New game, only remembered as the next defaults) */
    public static LinearLayout build(MenuUi ui, GameDef g, SlotConfig sc, File recordDir, File metaDir,
                                     java.util.function.Predicate<String> editable, Listener l, boolean sound) {
        LinearLayout page = ui.column();
        PlayModes.Rule[] rules = PlayModes.rules(g.card(), sc.mode, sc.character, sc.buddy);
        if (rules.length > 0) {
            TextView k = ui.kicker("This slot", MenuUi.MUTE);
            k.setPadding(0, ui.dp(10), 0, 0);
            page.addView(k);
        }
        for (PlayModes.Rule r : rules) {
            boolean ok = editable == null || editable.test(r.key);
            LinearLayout box = ui.column();
            box.setPadding(0, ui.dp(10), 0, 0);
            box.addView(ui.text(r.label, 15, 0xFFFFFFFF, true));
            box.addView(ui.text(ok ? r.hint : r.hint + " · change it from the slot screen", 12, MenuUi.MUTE, false));
            LinearLayout chips = ui.row();
            List<LinearLayout> views = new ArrayList<>();
            String[] ids = r.key.equals(PlayModes.SWAP) ? PlayModes.swapChoices(sc.mode) : r.ids;
            for (int i = 0; i < ids.length; i++) {
                final String id = ids[i];
                LinearLayout chip = ui.column();
                chip.setGravity(Gravity.CENTER);
                chip.setPadding(ui.dp(6), ui.dp(9), ui.dp(6), ui.dp(9));
                String label = r.labels[r.indexOf(id)];
                chip.addView(ui.text(label, 13.5f, 0xFFFFFFFF, true));
                chip.setTag(id);
                chip.setContentDescription(r.label + " " + label);
                if (ok) MenuUi.pressable(chip, v -> {
                    sc.set(r.key, id);
                    if (recordDir != null) sc.write(recordDir);
                    sc.remember(metaDir);
                    for (LinearLayout c : views) paint(ui, c, c.getTag().equals(sc.get(r.key)));
                    if (l != null) l.rule(r, id);
                });
                else chip.setAlpha(0.45f);
                views.add(chip);
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f);
                if (i > 0) cp.leftMargin = ui.dp(8);
                chips.addView(chip, cp);
                paint(ui, chip, id.equals(sc.get(r.key)));
            }
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP);
            bp.topMargin = ui.dp(6);
            box.addView(chips, bp);
            page.addView(box);
        }
        if (sound) page.addView(soundGroup(ui, l));
        return page;
    }

    /** Music volume and SFX volume (all games) */
    public static LinearLayout soundGroup(MenuUi ui, Listener l) {
        LinearLayout box = ui.column();
        TextView k = ui.kicker("Sound · all games", MenuUi.MUTE);
        k.setPadding(0, ui.dp(16), 0, ui.dp(2));
        box.addView(k);
        box.addView(slider(ui, "Music volume", MenuPrefs.MUSIC_VOLUME, l));
        box.addView(slider(ui, "SFX volume", MenuPrefs.SFX_VOLUME, l));
        return box;
    }

    public static View slider(MenuUi ui, String label, String key, Listener l) {
        LinearLayout box = ui.column();
        box.setPadding(0, ui.dp(8), 0, 0);
        LinearLayout top = ui.row();
        top.addView(ui.text(label, 15, 0xFFFFFFFF, true), new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        TextView val = ui.text(MenuPrefs.volume(ui.c, key) + "%", 14, MenuUi.GOLD, true);
        top.addView(val);
        box.addView(top);
        SeekBar bar = new SeekBar(ui.c);
        bar.setMax(100);
        bar.setProgress(MenuPrefs.volume(ui.c, key));
        bar.setContentDescription(label);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar b, int p, boolean fromUser) {
                int pct = Math.round(p / 5f) * 5; // steps of 5
                val.setText(pct + "%");
                if (!fromUser) return;
                MenuPrefs.setVolume(ui.c, key, pct);
                if (l != null) l.volume(key, pct);
            }

            @Override
            public void onStartTrackingTouch(SeekBar b) {}

            @Override
            public void onStopTrackingTouch(SeekBar b) {}
        });
        box.addView(bar, new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP));
        return box;
    }

    private static void paint(MenuUi ui, LinearLayout chip, boolean on) {
        android.graphics.drawable.GradientDrawable d = ui.roundDp(on ? 0xFF1D2650 : MenuUi.PANEL2, 12);
        d.setStroke(ui.dp(on ? 2.5f : 1), on ? MenuUi.GOLD : MenuUi.LINE2);
        chip.setBackground(d);
    }
}

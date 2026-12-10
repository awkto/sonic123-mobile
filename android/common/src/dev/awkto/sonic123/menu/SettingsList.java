// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The settings as groups of rows; tapping a row steps to its next value (the mockup's Settings screen). */
public final class SettingsList {
    private SettingsList() {}

    /** inGame: only the rows that matter while playing; onChange runs after a change (row key) */
    public static LinearLayout build(MenuUi ui, boolean inGame, java.util.function.Consumer<String> onChange) {
        return build(ui, inGame, null, onChange);
    }

    /**
     * game: the game being played (in-game settings) or null (the menu's Settings, shared by all games). Zoom only exists on
     * Sonic 1 / 2 (S3&K has none, #22): its row is left out in an A.I.R. game and says so in the menu.
     */
    public static LinearLayout build(MenuUi ui, boolean inGame, GameDef game, java.util.function.Consumer<String> onChange) {
        LinearLayout list = ui.column();
        for (int g = 0; g < MenuPrefs.GROUPS.length; g++) {
            LinearLayout group = null;
            for (MenuPrefs.Row r : MenuPrefs.ROWS[g]) {
                if (inGame && !r.inGame) continue;
                if (r == MenuPrefs.ZOOM && game != null && game.isAir()) continue;
                if (group == null) {
                    TextView k = ui.kicker(MenuPrefs.GROUPS[g], MenuUi.MUTE);
                    k.setPadding(ui.dp(2), ui.dp(14), 0, ui.dp(8));
                    list.addView(k);
                    group = ui.column();
                    group.setBackground(ui.roundDp(MenuUi.PANEL2, 14));
                    ui.clipRound(group, 14);
                    list.addView(group, new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP));
                } else {
                    View line = new View(ui.c);
                    line.setBackgroundColor(MenuUi.LINE);
                    group.addView(line, new LinearLayout.LayoutParams(MenuUi.MATCH, Math.max(1, ui.dp(1))));
                }
                group.addView(row(ui, r, onChange));
            }
        }
        list.addView(OptionsPage.soundGroup(ui, new OptionsPage.Listener() {
            @Override
            public void rule(PlayModes.Rule r, String id) {}

            @Override
            public void volume(String key, int pct) {
                if (onChange != null) onChange.accept(key);
            }
        }));
        if (game == null || game.isCd()) addCd(ui, list, inGame, onChange);
        if (game == null || game.isMania()) addMania(ui, list, inGame, onChange);
        return list;
    }

    /** Sonic Mania's group (Mania Mobile's settings that the shared rows do not cover) */
    private static void addMania(MenuUi ui, LinearLayout list, boolean inGame, java.util.function.Consumer<String> onChange) {
        TextView k = ui.kicker(MenuPrefs.MANIA_GROUP, MenuUi.MUTE);
        k.setPadding(ui.dp(2), ui.dp(14), 0, ui.dp(8));
        list.addView(k);
        LinearLayout group = ui.column();
        group.setBackground(ui.roundDp(MenuUi.PANEL2, 14));
        ui.clipRound(group, 14);
        list.addView(group, new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP));
        boolean first = true;
        for (MenuPrefs.Row r : MenuPrefs.MANIA_ROWS) {
            if (inGame && !r.inGame) continue;
            if (!first) line(ui, group);
            first = false;
            group.addView(row(ui, r, onChange));
        }
    }

    /** sonic123: Sonic CD's groups (TimeFlash's settings page): the time travel mode, transitions, speed; its game options */
    private static void addCd(MenuUi ui, LinearLayout list, boolean inGame, java.util.function.Consumer<String> onChange) {
        for (int g = 0; g < MenuPrefs.CD_GROUPS.length; g++) {
            TextView k = ui.kicker(MenuPrefs.CD_GROUPS[g], MenuUi.MUTE);
            k.setPadding(ui.dp(2), ui.dp(14), 0, ui.dp(8));
            list.addView(k);
            LinearLayout group = ui.column();
            group.setBackground(ui.roundDp(MenuUi.PANEL2, 14));
            ui.clipRound(group, 14);
            list.addView(group, new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP));
            boolean first = true;
            for (MenuPrefs.Row r : MenuPrefs.CD_ROWS[g]) {
                if (inGame && !r.inGame) continue;
                if (!first) line(ui, group);
                first = false;
                group.addView(row(ui, r, onChange));
                if (r == MenuPrefs.CD_MODE) {
                    TextView h = ui.text("Save slots keep the mode they were started in", 12, MenuUi.DIM, false);
                    h.setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(10));
                    group.addView(h);
                }
            }
            if (g == 0) {
                if (!first) line(ui, group);
                group.addView(transitionChips(ui, onChange));
            }
        }
    }

    private static void line(MenuUi ui, LinearLayout group) {
        View line = new View(ui.c);
        line.setBackgroundColor(MenuUi.LINE);
        group.addView(line, new LinearLayout.LayoutParams(MenuUi.MATCH, Math.max(1, ui.dp(1))));
    }

    /** the transition styles as chips: tick one, or several for a random one on every time travel */
    private static View transitionChips(MenuUi ui, java.util.function.Consumer<String> onChange) {
        LinearLayout box = ui.column();
        box.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
        box.addView(ui.text("Transition", 15, 0xFFFFFFFF, false));
        TextView hint = ui.text("", 12, MenuUi.DIM, false);
        hint.setPadding(0, ui.dp(2), 0, ui.dp(8));
        box.addView(hint);
        java.util.List<TextView> chips = new java.util.ArrayList<>();
        Runnable paint = () -> {
            int m = MenuPrefs.cdTransitions(ui.c), n = Integer.bitCount(m);
            hint.setText(n > 1 ? "Random (" + n + "): each trip picks one of the ticked styles" : "One style; tick more for a random one each trip");
            for (int i = 0; i < chips.size(); i++) {
                boolean on = (m >> i & 1) != 0;
                TextView c = chips.get(i);
                c.setTextColor(on ? MenuUi.INK : 0xFFDDE3F6);
                c.setBackground(ui.roundDp(on ? MenuUi.GOLD : MenuUi.LINE, 16));
            }
        };
        LinearLayout row = null;
        for (int i = 0; i < MenuPrefs.CD_TRANSITIONS.length; i++) {
            if (i % 4 == 0) {
                row = ui.row();
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP);
                rp.topMargin = ui.dp(i == 0 ? 0 : 6);
                box.addView(row, rp);
            }
            final int bit = i;
            TextView c = ui.text(MenuPrefs.CD_TRANSITION_TITLES[i], 13, 0xFFFFFFFF, true);
            c.setGravity(Gravity.CENTER);
            c.setPadding(ui.dp(6), ui.dp(7), ui.dp(6), ui.dp(7));
            c.setContentDescription("Transition " + MenuPrefs.CD_TRANSITION_TITLES[i]);
            MenuUi.pressable(c, v -> {
                int m = MenuPrefs.cdTransitions(ui.c) ^ (1 << bit);
                if (m == 0) return; // one stays ticked
                MenuPrefs.setCdTransitions(ui.c, m);
                paint.run();
                if (onChange != null) onChange.accept(MenuPrefs.CD_TRANSITIONS_KEY);
            });
            chips.add(c);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f);
            cp.rightMargin = ui.dp(6);
            row.addView(c, cp);
        }
        for (int i = MenuPrefs.CD_TRANSITIONS.length % 4; i > 0 && i < 4; i++) row.addView(new View(ui.c), new LinearLayout.LayoutParams(0, 1, 1f));
        paint.run();
        return box;
    }

    public static LinearLayout row(MenuUi ui, MenuPrefs.Row r, java.util.function.Consumer<String> onChange) {
        LinearLayout row = ui.row();
        row.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
        row.setMinimumHeight(ui.dp(50));
        TextView lab = ui.text(r.label, 15, 0xFFFFFFFF, false);
        row.addView(lab, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        TextView val = ui.text(r.values[MenuPrefs.get(ui.c, r)], 15, MenuUi.GOLD, true);
        val.setGravity(Gravity.END);
        row.addView(val);
        row.setContentDescription(r.label);
        MenuUi.pressable(row, v -> {
            int n = (MenuPrefs.get(ui.c, r) + 1) % r.values.length;
            MenuPrefs.set(ui.c, r, n);
            val.setText(r.values[n]);
            val.setScaleX(1.12f);
            val.setScaleY(1.12f);
            val.animate().scaleX(1f).scaleY(1f).setDuration(250).start();
            if (r == MenuPrefs.FULLSCREEN && ui.c instanceof android.app.Activity)
                dev.awkto.sonic123.ui.FullScreen.apply((android.app.Activity) ui.c); // #29: at once, in the menu and in a game
            if (onChange != null) onChange.accept(r.key);
        });
        return row;
    }
}

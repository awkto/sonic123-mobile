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
        return list;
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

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
     * Sonic 1 / 2. 1.2 design: Sound first (two sliders), then Screen, Controls, Gameplay as switches and
     * segmented controls, then one collapsible section per game. Removed: Original title and menus, Second jump button, the Sonic CD
     * No-save mode (they keep their stored values), and the per-slot rows (spin dash, soundtrack, jump sound and volume).
     */
    public static LinearLayout build(MenuUi ui, boolean inGame, GameDef game, java.util.function.Consumer<String> onChange) {
        return build(ui, inGame, game, true, onChange);
    }

    /** zoom: false = no Zoom row (in game, where the engine cannot zoom this scene: Sonic Mania's Angel Island intro) */
    public static LinearLayout build(MenuUi ui, boolean inGame, GameDef game, boolean zoom, java.util.function.Consumer<String> onChange) {
        LinearLayout list = ui.column();
        list.addView(OptionsPage.soundGroup(ui, new OptionsPage.Listener() {
            @Override
            public void rule(PlayModes.Rule r, String id) {}

            @Override
            public void volume(String key, int pct) {
                if (onChange != null) onChange.accept(key);
            }
        }));
        LinearLayout screen = group(ui, list, "Screen");
        if (!inGame) segRow(ui, screen, MenuPrefs.HOME, "Home screen", "Card list or one big card", new String[] { "Card list", "Carousel" }, onChange);
        if (!inGame) switchRow(ui, screen, MenuPrefs.CONTINUE_CARD, "Continue card", "Quick resume of the last slot you played, on the home screen", onChange);
        segRow(ui, screen, MenuPrefs.ORIENTATION, "Orientation", "Games turn with the phone", new String[] { "Auto", "Portrait", "Landscape" }, onChange);
        switchRow(ui, screen, MenuPrefs.FULLSCREEN, "Full screen", "Hide the system bars", onChange);
        if (!zoom) {
            // no Zoom row here
        } else if (game != null && game.isAir()) // S3&K: 1.25x (Out 1); Out 2 comes later
            segRow(ui, screen, MenuPrefs.ZOOM, "Zoom", "Out 1 shows 1.25x of the level. Out 2: coming later", new String[] { "Normal", "Out 1", "Out 2" },
                    new boolean[] { true, true, false }, 1, onChange);
        else segRow(ui, screen, MenuPrefs.ZOOM, "Zoom", game == null ? "Out 2 is not in Sonic 3 & Knuckles yet" : "Zoom the picture out",
                new String[] { "Normal", "Out 1", "Out 2" }, onChange);
        switchRow(ui, screen, MenuPrefs.BOSS_ZOOM, "Allow zoom out in boss fights", "Zooming out during boss fights can break arenas or camera locks", onChange);
        LinearLayout ctl = group(ui, list, "Controls");
        switchRow(ui, ctl, MenuPrefs.TOUCH, "Touch controls", "Off: no buttons on screen, for a gamepad. Turn them on again here", onChange);
        segRow(ui, ctl, MenuPrefs.SIZE, "Button size", "Touch buttons on screen", new String[] { "Small", "Normal", "Large" }, onChange);
        segRow(ui, ctl, MenuPrefs.OPACITY, "Opacity", "Landscape only", new String[] { "Faint", "Normal", "Solid" }, onChange);
        switchRow(ui, ctl, MenuPrefs.HAPTICS, "Vibration", "Buzz on button presses", onChange);
        switchRow(ui, ctl, MenuPrefs.SECOND_JUMP, "Second jump button", "A B button left of JUMP, for two thumbs", onChange);
        LinearLayout play = group(ui, list, "Gameplay");
        segRow(ui, play, MenuPrefs.FF, "Fast-forward speed", "Hold to speed up", new String[] { "2\u00d7", "3\u00d7", "4\u00d7" }, onChange);
        segRow(ui, play, MenuPrefs.SKIP, "Skip end of act", "Jump past the results screen", new String[] { "Off", "On press", "Automatic" }, onChange);
        segRow(ui, play, MenuPrefs.SIDEKICK, "Sidekick when you switch", "What your buddy does after a swap", new String[] { "AI controlled", "Stands still" }, onChange);
        if (!inGame) segRow(ui, play, MenuPrefs.SLOTS, "Save slots per game", "How many slots each game lists; saves in slots 5-8 are kept when only 4 show", new String[] { "4", "8" }, onChange);
        if (game == null || game.isAir()) list.addView(section(ui, "Sonic 3 & Knuckles", game != null, false, box -> pocketRow(ui, box, MenuPrefs.S3K_POCKET, onChange)));
        if (game == null || game.isCd()) list.addView(section(ui, "Sonic CD", game != null, false, box -> addCd(ui, box, onChange)));
        if (game == null || game.isMania()) list.addView(section(ui, "Sonic Mania", game != null, false, box -> addMania(ui, box, onChange)));
        return list;
    }

    private interface Fill { void fill(LinearLayout box); }

    /** a titled card; returns its inside */
    private static LinearLayout group(MenuUi ui, LinearLayout list, String title) {
        TextView k = ui.kicker(title, MenuUi.MUTE);
        k.setPadding(ui.dp(2), ui.dp(16), 0, ui.dp(6));
        list.addView(k);
        LinearLayout box = ui.column();
        box.setBackground(ui.roundDp(MenuUi.PANEL2, 14));
        box.setPadding(ui.dp(14), ui.dp(4), ui.dp(14), ui.dp(12));
        list.addView(box, new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP));
        return box;
    }

    /** a collapsible card per game; open = open from the start */
    private static View section(MenuUi ui, String title, boolean open, boolean unused, Fill fill) {
        LinearLayout wrap = ui.column();
        wrap.setPadding(0, ui.dp(16), 0, 0);
        LinearLayout box = ui.column();
        box.setBackground(ui.roundDp(MenuUi.PANEL2, 14));
        box.setPadding(ui.dp(14), 0, ui.dp(14), ui.dp(12));
        LinearLayout inner = ui.column();
        final boolean[] state = { open };
        LinearLayout head = ui.row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setMinimumHeight(ui.dp(52));
        head.addView(ui.kicker(title, 0xFFE6EBFA), new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        View chev = ui.glyph('>', MenuUi.DIM, 2.2f);
        head.addView(chev, new LinearLayout.LayoutParams(ui.dp(18), ui.dp(18)));
        Runnable paint = () -> {
            inner.setVisibility(state[0] ? View.VISIBLE : View.GONE);
            chev.setRotation(state[0] ? 90 : 0);
            head.setContentDescription(title + (state[0] ? ", expanded" : ", collapsed"));
        };
        fill.fill(inner);
        MenuUi.pressable(head, v -> {
            state[0] = !state[0];
            paint.run();
        });
        paint.run();
        box.addView(head);
        box.addView(inner);
        wrap.addView(box, new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP));
        return wrap;
    }

    private static void segRow(MenuUi ui, LinearLayout box, MenuPrefs.Row r, String label, String hint, String[] labels,
                               java.util.function.Consumer<String> onChange) {
        segRow(ui, box, r, label, hint, labels, null, -1, onChange);
    }

    /** enabled: the options that can be picked (null = all); max: the highest value shown as picked (-1 = no limit) */
    private static void segRow(MenuUi ui, LinearLayout box, MenuPrefs.Row r, String label, String hint, String[] labels, boolean[] enabled, int max,
                               java.util.function.Consumer<String> onChange) {
        android.widget.FrameLayout holder = ui.frame();
        Runnable[] paint = new Runnable[1];
        paint[0] = () -> {
            holder.removeAllViews();
            View control = Widgets.seg(ui, labels, max >= 0 ? Math.min(max, MenuPrefs.get(ui.c, r)) : MenuPrefs.get(ui.c, r), enabled, label, i -> {
                MenuPrefs.set(ui.c, r, i);
                if (onChange != null) onChange.accept(r.key);
                paint[0].run();
            });
            holder.addView(Widgets.row(ui, label, hint, control, false, false));
        };
        paint[0].run();
        box.addView(holder, new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP));
    }

    private static void switchRow(MenuUi ui, LinearLayout box, MenuPrefs.Row r, String label, String hint, java.util.function.Consumer<String> onChange) {
        View s = Widgets.sw(ui, MenuPrefs.get(ui.c, r) == 1, true, label, on -> {
            MenuPrefs.set(ui.c, r, on ? 1 : 0);
            if (r == MenuPrefs.FULLSCREEN && ui.c instanceof android.app.Activity) dev.awkto.sonic123.ui.FullScreen.apply((android.app.Activity) ui.c);
            if (onChange != null) onChange.accept(r.key);
        });
        box.addView(Widgets.row(ui, label, hint, s, true, false));
    }

    private static void pocketRow(MenuUi ui, LinearLayout box, MenuPrefs.Row r, java.util.function.Consumer<String> onChange) {
        segRow(ui, box, r, "Pocket shield", "A second shield keeps the first in your pocket; POCKET swaps them. How long it stays there",
                new String[] { "Off", "Same zone", "All zones" }, onChange);
    }

    private static void addMania(MenuUi ui, LinearLayout box, java.util.function.Consumer<String> onChange) {
        switchRow(ui, box, MenuPrefs.MANIA_LOOSE, "Loose camera", "The camera lags behind you a little", onChange);
        pocketRow(ui, box, MenuPrefs.MANIA_POCKET, onChange);
        segRow(ui, box, MenuPrefs.MANIA_MENUS, "Menus in portrait", "Mania's own touch menus or the original ones", new String[] { "Touch", "Original" }, onChange);
    }

    /** Sonic CD's global rows: the transition picker and speed, the camera (spin dash, soundtrack and jump are per slot now) */
    private static void addCd(MenuUi ui, LinearLayout box, java.util.function.Consumer<String> onChange) {
        box.addView(transitionChips(ui, onChange));
        segRow(ui, box, MenuPrefs.CD_SPEED, "Transition speed", "How long the effect takes", new String[] { "Slow", "Normal", "Slower" }, onChange);
        segRow(ui, box, MenuPrefs.CD_CAMERA, "Camera", "How the screen follows Sonic", new String[] { "Classic", "Mania" }, onChange);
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

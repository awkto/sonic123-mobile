// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import org.json.JSONObject;

/**
 * The menu's side inside a running game (both engines, each in its own process): the pause sheet that replaces the games'
 * own pause menus (Resume, Restart act, Map, Settings, Save and quit to slots), the end of a game (back to the slot screen;
 * "Sonic 3 complete" after Launch Base, "Sonic & Knuckles complete" after its ending, #38), the slot's record (time played, act) and the captured game picture (slot thumbnail;
 * the S3&K zone pictures of the menu, since A.I.R.'s art is only available as what the engine renders).
 *
 * The engine pauses itself when the player pauses (pause button, Start, Back, losing focus) and reports it in its state; this
 * host polls the state and shows the sheet. Started by the activity when the intent came from the menu (extra "s123game").
 */
public final class GameMenuHost {
    private static final String TAG = "sonic123";
    public static final String EXTRA_GAME = "s123game", EXTRA_SLOT = "s123slot", EXTRA_ARGS = "s123menuArgs", EXTRA_WHO = "s123who";
    public static final int STATE_PAUSED = 1, STATE_ENDED = 2, STATE_STAGE = 4, STATE_COMPLETE = 8;

    /** what the host needs from an engine */
    public interface Engine {
        int state();
        void request(int request);   // 1 resume, 2 restart the act
        void pauseNow();             // Back key: pause as the pause button does
        String where();              // the act being played, or null
        int zoneKey();               // RSDK stage list index / A.I.R. zone/act, -1 unknown
        boolean canRestart();
        boolean hasMap();
        void openMap();              // the game is paused by this host; the map takes over and resumes the game when it closes
        void openSettings(Runnable onClosed);
        void applySettings();
        /** Sonic CD: values for the pause sheet's status card (S123Cd.cpp S123_CdInfo), -1 unknown */
        default int info(int what) { return -1; }
        /** the game is about to end (Save and quit, the end of a run): last writes on the engine side */
        default void leaving() {}
        /** the slot's rules that can change while the game runs (Options in the pause sheet): the others wait for the next start */
        default boolean liveRule(String key) { return false; }
        default void applyRule(String key, String id) {}
        /** music / SFX volume of all games changed (percent); TODO(engines): RSDKv4, A.I.R., TimeFlash and Mania live setters */
        default void applyVolume(String key, int pct) {}
    }

    private final Activity act;
    private final GameDef game;
    private final int slot;
    /** where the time played, the act and the picture are kept: the slot */
    private final int recSlot;
    private final String who;
    private final Engine engine;
    private final SurfaceView surface;
    private final MenuUi ui;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Sheet sheet;
    private boolean leaving, resumed = true, settingsOpen, intro, menusOnly;
    private long playStart = -1, playedMs;
    private String lastAct;

    public static GameMenuHost attach(Activity a, SurfaceView surface, Engine engine) {
        Intent i = a.getIntent();
        GameDef g = i != null ? GameDef.byId(i.getStringExtra(EXTRA_GAME) != null ? i.getStringExtra(EXTRA_GAME) : "") : null;
        if (g == null) return null;
        GameMenuHost h = new GameMenuHost(a, g, i.getIntExtra(EXTRA_SLOT, -1), i.getStringExtra(EXTRA_WHO), surface, engine);
        for (String arg : arguments(a))
            if (arg.contains("intro=1")) h.intro = true;
            else if (arg.equals("menus=1")) h.menusOnly = true; // the game's own title and menus (Sonic Mania menus)
        h.handler.post(h.poll);
        return h;
    }

    /** engine arguments the menu passed (RsdkActivity / GameActivity getArguments) */
    public static String[] arguments(Activity a) {
        Intent i = a.getIntent();
        String[] args = i != null ? i.getStringArrayExtra(EXTRA_ARGS) : null;
        return args != null ? args : new String[0];
    }

    private GameMenuHost(Activity a, GameDef g, int slot, String who, SurfaceView surface, Engine engine) {
        act = a;
        game = g;
        this.slot = slot;
        this.recSlot = slot;
        this.who = who;
        this.engine = engine;
        this.surface = surface;
        ui = new MenuUi(a, new Art(a));
        JSONObject m = recSlot >= 0 ? Slots.meta(a, g.id, recSlot) : null;
        playedMs = m != null ? m.optLong("played") : 0;
        if (slot >= 0) Slots.setLast(a, g.id, slot);
    }

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (leaving) return;
            int st = 0;
            try {
                st = engine.state();
            } catch (Throwable t) {
                // the engine library is not loaded (yet)
            }
            boolean paused = (st & STATE_PAUSED) != 0;
            if ((st & STATE_ENDED) != 0) {
                ended((st & STATE_COMPLETE) != 0);
                return;
            }
            if ((st & STATE_STAGE) != 0) {
                String w = engine.where();
                if (w != null) lastAct = w;
            }
            if (paused && sheet == null && !settingsOpen) {
                stopClock();
                showPause();
            } else if (!paused && resumed && !settingsOpen && playStart < 0) {
                playStart = SystemClock.elapsedRealtime();
            }
            handler.postDelayed(this, 100);
        }
    };

    private void stopClock() {
        if (playStart >= 0) playedMs += SystemClock.elapsedRealtime() - playStart;
        playStart = -1;
    }

    /** activity lifecycle: time only counts while the game is on screen */
    public void onPause() {
        resumed = false;
        stopClock();
        saveMeta();
    }

    public void onResume() {
        resumed = true;
    }

    /** Back: open the pause sheet (the engine pauses first), or close it */
    public boolean onBack() {
        if (intro) { // the intro extra: Back ends it
            backToMenu();
            return true;
        }
        if (sheet != null) {
            resume();
            return true;
        }
        try {
            engine.pauseNow();
        } catch (Throwable ignored) {
        }
        return true;
    }

    /** the pause sheet (or its settings) is up */
    public boolean sheetOpen() {
        return sheet != null || settingsOpen;
    }

    /** the game is over without the sheet (Sonic Mania: the engine's loop ended): record the time and go back to the menu */
    public void quitToMenu() {
        quit();
    }

    public boolean dispatchKey(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) onBack();
            return true;
        }
        return false;
    }

    private void saveMeta() {
        if (recSlot < 0) return;
        try {
            JSONObject m = Slots.meta(act, game.id, recSlot);
            if (m == null) m = new JSONObject();
            m.put("played", playedMs);
            m.put("last", System.currentTimeMillis());
            if (lastAct != null) m.put("act", lastAct);
            if (who != null) m.put("who", who);
            Slots.writeMeta(act, game.id, recSlot, m);
        } catch (Exception ignored) {
        }
    }

    /** the picture on screen now: the slot's thumbnail and, for S3&K, the zone's picture in the menu */
    private void capture() {
        if (surface == null || surface.getWidth() <= 0 || surface.getHeight() <= 0) return;
        final int key = engine.zoneKey();
        final boolean inStage = (engine.state() & STATE_STAGE) != 0;
        if (game.isMania() && !inStage) return; // Mania's card shows a picture of the last act, not of its menus
        int w = surface.getWidth(), h = surface.getHeight();
        final Bitmap full = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        try {
            PixelCopy.request(surface, full, result -> {
                if (result != PixelCopy.SUCCESS) return;
                new Thread(() -> {
                    int tw = 400, th = Math.max(1, Math.round(tw * h / (float) w));
                    Bitmap small = Bitmap.createScaledBitmap(full, tw, th, true);
                    if (recSlot >= 0) ui.art.put("thumb/" + game.id + "-" + recSlot, small);
                    if (game.isAir() && inStage && key >= 0) ui.art.put(game.zoneArt(key), small);
                }).start();
            }, handler);
        } catch (Exception e) {
            Log.w(TAG, "capture failed", e);
        }
    }

    // ---------------------------------------------------------------- the pause sheet
    private void showPause() {
        capture();
        saveMeta();
        ViewGroup root = (ViewGroup) act.getWindow().getDecorView();
        sheet = new Sheet(ui, root, true).onDismiss(this::resumeEngine);
        LinearLayout head = ui.row();
        head.setPadding(0, ui.dp(4), 0, ui.dp(6));
        head.addView(ui.bm("Paused", "label", 34), new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        String where = lastAct != null ? lastAct : game.title;
        String line2 = menusOnly ? "The game's own menus" : (who != null ? who : "") + (slot >= 0 ? " · Slot " + (slot + 1) : " · No save");
        android.widget.TextView k = ui.kicker(where + "\n" + line2, MenuUi.MUTE);
        k.setGravity(android.view.Gravity.END);
        k.setLineSpacing(ui.dp(2), 1f);
        head.addView(k);
        sheet.body.addView(head);
        String fam = !game.isAir() && !game.isCd() && ui.art.extracted(game.data) ? game.data : ui.art.extracted("s2") ? "s2" : "s1";
        if (game.isCd()) cdStatus();
        addButton("Resume", null, true, true, v -> resume());
        boolean canRestart = engine.canRestart();
        addButton("Restart act", fam + "/starpost", false, canRestart, v -> {
            close();
            engine.request(2);
        });
        addButton("Map", fam + "/sign", false, engine.hasMap(), v -> {
            close();
            engine.openMap();
        });
        if (game.isCd()) {
            int m = engine.info(16); // TimeFlash's engine mode: 1 classic, 2 modern, 3 free, 4 rings
            int idx = m == 8 ? 7 : m == 7 ? 6 : m == 6 ? 5 : m == 5 ? 4 : m == 4 ? 0 : m == 3 ? 1 : m == 2 ? 2 : 3;
            addButton("Time travel: " + MenuPrefs.CD_MODE.values[idx], "cd/post-future", false, true, v ->
                    android.widget.Toast.makeText(act, slot >= 0 ? "This slot's mode; change it on the slot screen (hold the slot)"
                            : "No save games use the mode in Settings", android.widget.Toast.LENGTH_SHORT).show());
        }
        addButton("Options", fam + "/monitor-a", false, true, v -> {
            close();
            settingsOpen = true;
            showOptions();
        });
        addButton("Settings", fam + "/monitor-c", false, true, v -> {
            close();
            settingsOpen = true;
            engine.openSettings(() -> {
                settingsOpen = false;
                engine.applySettings();
                showPause();
            });
        });
        addButton(menusOnly ? "Quit to Sonic Classics" : slot >= 0 ? "Save and quit to slots" : "Quit to slots", fam + "/monitor-e", false,
                true, v -> quit());
        sheet.show();
    }

    /** the Options page of the pause sheet: this slot's rules (live where the engine can) and the sound sliders of all games */
    private void showOptions() {
        ViewGroup root = (ViewGroup) act.getWindow().getDecorView();
        Runnable back = () -> {
            settingsOpen = false;
            showPause();
        };
        Sheet s = new Sheet(ui, root, true).onDismiss(back);
        s.body.addView(ui.bm("Options", "label", 30));
        SlotConfig sc = Slots.config(act, game, slot);
        if (sc.character < 0 && slot >= 0) {
            Slots.Slot[] all = Slots.read(act, GameDef.cardOf(game));
            if (slot < all.length) sc.character = all[slot].character;
        }
        s.body.addView(OptionsPage.build(ui, game, sc, Slots.metaDir(act), engine::liveRule, new OptionsPage.Listener() {
            @Override
            public void rule(PlayModes.Rule r, String id) {
                try {
                    engine.applyRule(r.key, id);
                } catch (Throwable t) {
                    Log.w(TAG, "rule " + r.key, t);
                }
            }

            @Override
            public void volume(String key, int pct) {
                try {
                    engine.applyVolume(key, pct);
                } catch (Throwable t) {
                    Log.w(TAG, "volume " + key, t);
                }
            }
        }, true));
        LinearLayout b = ui.row();
        b.setGravity(android.view.Gravity.CENTER);
        b.setMinimumHeight(ui.dp(50));
        b.setBackground(ui.goldFace(12));
        b.addView(ui.text("Back to the pause menu", 16, MenuUi.INK, true));
        b.setContentDescription("Back to the pause menu");
        MenuUi.pressable(b, v -> s.dismiss());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP);
        p.topMargin = ui.dp(16);
        s.body.addView(b, p);
        s.show();
    }

    /** Sonic CD: TimeFlash's pause status card (TFPause.cpp) as native rows: period, the Past's machine, the hologram, stones */
    private void cdStatus() {
        int zone = engine.info(10), actNo = engine.info(11), period = engine.info(12);
        if (zone < 0) return;
        LinearLayout card = ui.column();
        card.setBackground(ui.roundDp(MenuUi.PANEL2, 12));
        card.setPadding(ui.dp(14), ui.dp(8), ui.dp(14), ui.dp(10));
        String[] names = { "Present", "Past", "Good Future", "Bad Future" };
        int[] cols = { 0xFF4D8DFF, 0xFFFFC429, 0xFF6BE29A, 0xFFFF6B6B };
        int p = Math.max(0, Math.min(3, period));
        statusRow(card, "Time period", null, names[p].toUpperCase(java.util.Locale.ROOT), cols[p]);
        if (actNo == 3) {
            statusRow(card, "Act 3: only the Good or the Bad Future", null, null, 0);
        } else {
            boolean machine = engine.info(13) == 1, holo = engine.info(14) == 1;
            statusRow(card, "Robot machine", "in the Past; destroy it for a Good Future", machine ? "Destroyed" : "Still running",
                    machine ? 0xFF6BE29A : 0xFFFF6B6B);
            statusRow(card, "Metal Sonic hologram", "in the Past", holo ? "Destroyed" : "Still there", holo ? 0xFF6BE29A : 0xFFFF6B6B);
        }
        int bits = Math.max(0, engine.info(15));
        LinearLayout r = ui.row();
        r.setPadding(0, ui.dp(6), 0, ui.dp(2));
        r.addView(ui.text("Time stones", 14, 0xFFFFFFFF, false), new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        for (int k = 0; k < 7; k++) {
            ArtView st = ui.art("cd/stone-" + k, true).mode(ArtView.CONTAIN);
            if (((bits >> k) & 1) == 0) st.setAlpha(0.25f);
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(ui.dp(18), ui.dp(18));
            sp.leftMargin = ui.dp(3);
            r.addView(st, sp);
        }
        card.addView(r);
        card.setContentDescription("Sonic CD status");
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP);
        cp.topMargin = ui.dp(4);
        sheet.body.addView(card, cp);
    }

    private void statusRow(LinearLayout card, String label, String sub, String value, int color) {
        LinearLayout r = ui.row();
        r.setPadding(0, ui.dp(6), 0, ui.dp(6));
        LinearLayout t = ui.column();
        t.addView(ui.text(label, 14, 0xFFFFFFFF, false));
        if (sub != null) t.addView(ui.text(sub, 11.5f, MenuUi.DIM, false));
        r.addView(t, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        if (value != null) {
            android.widget.TextView v = ui.text(value, 12, color, true);
            android.graphics.drawable.GradientDrawable bg = ui.roundDp((color & 0x00FFFFFF) | 0x29000000, 10);
            bg.setStroke(ui.dp(1), color);
            v.setBackground(bg);
            v.setPadding(ui.dp(9), ui.dp(3), ui.dp(9), ui.dp(3));
            r.addView(v);
        }
        card.addView(r);
    }

    private void addButton(String label, String icon, boolean gold, boolean enabled, View.OnClickListener l) {
        LinearLayout b = ui.row();
        b.setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(gold ? 13 : 10));
        b.setMinimumHeight(ui.dp(52));
        b.setBackground(gold ? ui.goldFace(12) : ui.roundDp(MenuUi.PANEL2, 12));
        if (icon != null) {
            ArtView iv = ui.art(icon, true);
            iv.mode(ArtView.CONTAIN);
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(ui.dp(30), ui.dp(30));
            ip.rightMargin = ui.dp(12);
            b.addView(iv, ip);
        }
        b.addView(ui.bm(label, gold ? "heading" : "label", 20).fallbackColor(gold ? MenuUi.INK : 0xFFFFFFFF));
        if (!enabled) b.setAlpha(0.4f);
        else MenuUi.pressable(b, l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP);
        p.topMargin = ui.dp(12);
        sheet.body.addView(b, p);
    }

    private void close() {
        if (sheet != null) sheet.close();
        sheet = null;
    }

    private void resume() {
        close();
        resumeEngine();
    }

    private void resumeEngine() {
        sheet = null;
        engine.request(1);
    }

    // ---------------------------------------------------------------- leaving the game
    private void quit() {
        close();
        stopClock();
        saveMeta();
        backToMenu();
    }

    private void ended(boolean complete) {
        stopClock();
        saveMeta();
        close();
        if (!complete) {
            backToMenu();
            return;
        }
        boolean sk = game.id.equals("sk");   // #38: Sonic & Knuckles after its ending, else Sonic 3 after Launch Base
        ViewGroup root = (ViewGroup) act.getWindow().getDecorView();
        sheet = new Sheet(ui, root, false);
        sheet.body.addView(ui.kicker(game.title, MenuUi.MUTE));
        sheet.body.addView(ui.bm(sk ? "Sonic & Knuckles complete!" : "Sonic 3 complete!", "label", 30));
        android.widget.TextView t = ui.text(sk
                ? "You saw the ending. The slot is marked clear; it keeps your emeralds and lets you replay any zone."
                : "You made it through Launch Base. Sonic 3 ends here; play Sonic 3 & Knuckles to go on to "
                + "Mushroom Hill. The slot keeps your emeralds and lets you replay any zone.", 15, MenuUi.MUTE, false);
        t.setPadding(0, ui.dp(10), 0, ui.dp(4));
        sheet.body.addView(t);
        LinearLayout b = ui.row();
        b.setGravity(android.view.Gravity.CENTER);
        b.setMinimumHeight(ui.dp(52));
        b.setBackground(ui.goldFace(12));
        b.addView(ui.text("Back to slots", 16, MenuUi.INK, true));
        MenuUi.pressable(b, v -> backToMenu());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP);
        p.topMargin = ui.dp(14);
        sheet.body.addView(b, p);
        sheet.show();
    }

    private void backToMenu() {
        if (leaving) return;
        leaving = true;
        try {
            engine.leaving();
        } catch (Throwable ignored) {
        }
        // back to the slots, or to Extras after an intro or a game's own menus (Sonic Mania menus)
        boolean toTab = intro || menusOnly;
        Intent i = new Intent().setComponent(new ComponentName(act.getPackageName(), "dev.awkto.sonic123.LauncherActivity"))
                .putExtra(toTab ? "openTab" : "openSlots", toTab ? "extras" : game.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        try {
            act.startActivity(i);
        } catch (Exception e) {
            Log.w(TAG, "menu", e);
        }
        act.finish();
        // the engine keeps static state: this process ends with the game (the next start is a fresh one)
        handler.postDelayed(() -> Process.killProcess(Process.myPid()), 700);
    }

    /** the settings that matter in a game, as a sheet over it (Engine.openSettings of both engines) */
    public static void settingsSheet(Activity a, GameDef game, Runnable onClosed) {
        MenuUi ui = new MenuUi(a, new Art(a));
        Sheet s = new Sheet(ui, (ViewGroup) a.getWindow().getDecorView(), true).onDismiss(onClosed);
        s.body.addView(ui.bm("Settings", "label", 30));
        android.widget.TextView t = ui.text("Shared by all games. Tap a row to change it.", 13, MenuUi.MUTE, false);
        t.setPadding(0, ui.dp(4), 0, ui.dp(6));
        s.body.addView(t);
        s.body.addView(SettingsList.build(ui, true, game, null)); // no zoom row in S3&K (#22)
        LinearLayout b = ui.row();
        b.setGravity(android.view.Gravity.CENTER);
        b.setMinimumHeight(ui.dp(50));
        b.setBackground(ui.goldFace(12));
        b.addView(ui.text("Back to the game", 16, MenuUi.INK, true));
        MenuUi.pressable(b, v -> s.dismiss());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP);
        p.topMargin = ui.dp(16);
        s.body.addView(b, p);
        s.show();
    }
}

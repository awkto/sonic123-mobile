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
    /** a standalone app: the class name of the activity that is the app's menu (where a game goes back to), default Sonic Classics' */
    public static final String EXTRA_HOME = "s123home";
    /** per launch (beats the statics below): the id of a registered pause skin; none = the app's static skin / custom pause / the sheet */
    public static final String EXTRA_SKIN = "s123skin";
    /** per launch: the component class name the pause's quit returns to (beats EXTRA_HOME and launcherClass) */
    public static final String EXTRA_RETURN = "s123return";
    /** per launch, boolean: the game was opened straight from a drawer entry or shortcut, so its quit closes the task instead of opening the
     *  app's home; with EXTRA_RETURN as well, quit starts that component instead (the Mania launcher: back to Mania's own title, #114) */
    public static final String EXTRA_CLOSE = "s123close";
    /** #108: set on the menu's intent when the game's own intro (IntroStart) hands over: the menu opens past its own title */
    public static final String EXTRA_INTRO_DONE = "s123introDone";
    /** #108: this process plays the game's intro before a menu (IntroStart.AIR_ARG): no pad, any tap or key fades it out */
    public static boolean introTap;
    /** a hosted launcher's own save folder (menu.Scope, files/launchers/&lt;scope&gt;/); absent for the Classics cards */
    public static final String EXTRA_SCOPE = "s123scope";
    /** per launch, boolean extras: override the noSuperButton / superWithEmeralds statics */
    public static final String EXTRA_NO_SUPER_BUTTON = "s123noSuperBtn", EXTRA_SUPER_EMERALDS = "s123superEmeralds";

    /**
     * A standalone app's own pause screen in place of the sheet (set once in the game process, e.g. from the Application). When it is
     * null, or show() returns null, the sheet is used as before.
     */
    public interface PauseSkin {
        /** the pause screen over the game; the handle is closed when the game resumes or ends */
        Handle show(Activity act, Control ctl);
    }

    public interface Handle {
        void close();
        /** Back / Start while the screen is up: true = handled by the screen (e.g. one page back), false = resume the game */
        boolean back();
    }

    /** what a pause skin can do */
    public interface Control {
        void resume();
        void restart();
        void openMap();
        /** back to the app's menu (the slot is saved) */
        void quit();
        Engine engine();
        /** the slot of this run (-1 No save) */
        int slot();
        /** who plays ("Sonic", "Knuckles"), null unknown */
        default String who() { return null; }
        /** the act being played (A.I.R. zone/act), -1 unknown */
        int zoneKey();
        /** the run's slot setup, with the lead filled in */
        SlotConfig config();
    }

    public static volatile PauseSkin skin;

    /** a registered pause skin: how to make it and the pad rules that go with it */
    public interface Factory {
        PauseSkin create();
        default boolean noSuperButton() { return false; }
        default boolean superWithEmeralds() { return false; }
    }

    private static final java.util.Map<String, Factory> SKINS = new java.util.concurrent.ConcurrentHashMap<>();

    /** make a pause skin available to launch intents (EXTRA_SKIN = id); call from the Application */
    public static void registerSkin(String id, Factory f) {
        if (id == null) return;
        if (f == null) SKINS.remove(id);
        else SKINS.put(id, f);
    }

    private static Boolean boolExtra(Intent i, String key) {
        return i != null && i.hasExtra(key) ? Boolean.valueOf(i.getBooleanExtra(key, false)) : null;
    }

    /** the process-wide pad statics as the app set them, restored when a launch without a skin follows one with */
    private static boolean baseNoSuper, baseEmeralds, baseSaved;
    /** this launch's skin from the registry (null: use the static skin / custom pause) */
    private Factory launchSkin;
    private String returnClass;
    public static final int STATE_PAUSED = 1, STATE_ENDED = 2, STATE_STAGE = 4, STATE_COMPLETE = 8;

    /** the activity the pause sheet's "quit" returns to (the standalone apps name their own); the default is Sonic Classics' menu */
    public static String launcherClass = "dev.awkto.sonic123.LauncherActivity";

    /**
     * An app's own pause screen instead of the sheet (the standalone apps, #86): set before a game starts, null = the sheet. The
     * engine is paused already when show() is called; the screen ends with one of the host's custom* calls.
     */
    public interface CustomPause {
        /** put the screen up over the activity; false = not available, the sheet shows */
        boolean show(Activity act, GameMenuHost host);
        /** Back while it is up: true = it went back a page itself, false = the host resumes the game */
        boolean back();
        /** take the screen down (resume, restart, leaving) */
        void close();
    }

    public static CustomPause customPause;
    /** the standalone apps play with JUMP alone on the right (the second press in mid-air transforms): no SUPER button */
    public static boolean noSuperButton;
    /** with noSuperButton: SUPER still shows while the player can transform (all 7 Chaos Emeralds), the pad polls this */
    public static boolean superWithEmeralds;
    private boolean customUp;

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
        /** the emeralds collected, a bitmask (bit i = emerald i; A.I.R.: bits 8-14 are the Super Emeralds), -1 = the engine cannot say */
        default int emeralds() { return -1; }
        /** the game is about to end (Save and quit, the end of a run): last writes on the engine side */
        default void leaving() {}
        /** the slot's rules that can change while the game runs (Options in the pause sheet): the others wait for the next start */
        default boolean liveRule(String key) { return false; }
        default void applyRule(String key, String id) {}
        /** music / SFX volume of all games changed (percent); TODO(engines): RSDKv4, A.I.R., TimeFlash and Mania live setters */
        default void applyVolume(String key, int pct) {}
        /** the engine can zoom the running scene (false: the Settings page has no Zoom row, e.g. Sonic Mania's Angel Island intro) */
        default boolean zoomHere() { return true; }
        /** the game's mode (A.I.R.: 0xfffff600, IntroStart.MODE_TITLE on the title screen), -1 unknown */
        default int gameMode() { return -1; }
        /** #113, the intro's title: 1 finished (waits for a button), 0 still animating, -1 the engine cannot say */
        default int introIdle() { return -1; }
        /** #113: the intro's first tap: the engine jumps to the finished title (as a press of Start does) */
        default void introSkip() {}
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
    private Handle custom;
    private boolean leaving, resumed = true, settingsOpen, intro, menusOnly;
    private boolean introTapMode, titleSeen, fading;
    private int lastMode = -2;
    private View fadeView;
    private int page; // in the pause sheet: 0 the pause page, 1 Options, 2 Settings (changed in place, the sheet stays)
    private long playStart = -1, playedMs;
    private String lastAct;

    public static GameMenuHost attach(Activity a, SurfaceView surface, Engine engine) {
        Intent i = a.getIntent();
        Scope.setProcess(i != null ? i.getStringExtra(EXTRA_SCOPE) : null); // before anything reads a slot: a launcher's own folder, else the app's
        Scope.markRun(a, i != null ? i.getStringExtra(EXTRA_SCOPE) : null); // who started this run: a card may only bring back its own (#110)
        GameDef g = i != null ? GameDef.byId(i.getStringExtra(EXTRA_GAME) != null ? i.getStringExtra(EXTRA_GAME) : "") : null;
        if (g == null) return null;
        GameMenuHost h = new GameMenuHost(a, g, i.getIntExtra(EXTRA_SLOT, -1), i.getStringExtra(EXTRA_WHO), surface, engine);
        for (String arg : arguments(a))
            if (arg.equals(IntroStart.AIR_ARG)) h.intro = h.introTapMode = true;
            else if (arg.contains("intro=1")) h.intro = true;
            else if (arg.equals("menus=1")) h.menusOnly = true; // the game's own title and menus (Sonic Mania menus)
        introTap = h.introTapMode;
        h.resolveLaunch(i);
        h.taskDescription(a, i.getStringExtra(EXTRA_SKIN));
        if (h.introTapMode) h.introOverlay();
        h.handler.post(h.poll);
        return h;
    }

    /** the running game's entry in Recents: the skin's label and its composed logo icon (hosted launchers only) */
    private void taskDescription(Activity a, String skin) {
        LauncherIcon.Style st = LauncherIcon.Style.byId(skin);
        if (st == null) return;
        try {
            Bitmap logo = new Art(a).get("air/logo-" + skin);
            if (logo != null) a.setTaskDescription(new android.app.ActivityManager.TaskDescription(st.label, LauncherIcon.compose(logo, st)));
        } catch (RuntimeException ignored) {
        }
    }

    /** skin, return target and the pad flags from the launching intent, falling back to the statics */
    private void resolveLaunch(Intent i) {
        if (!baseSaved) { baseNoSuper = noSuperButton; baseEmeralds = superWithEmeralds; baseSaved = true; }
        String id = i.getStringExtra(EXTRA_SKIN);
        launchSkin = id != null ? SKINS.get(id) : null;
        returnClass = LaunchPick.pick(i.getStringExtra(EXTRA_RETURN), i.getStringExtra(EXTRA_HOME), launcherClass);
        Factory f = launchSkin;
        noSuperButton = LaunchPick.pick(boolExtra(i, EXTRA_NO_SUPER_BUTTON), f != null ? Boolean.valueOf(f.noSuperButton()) : null, baseNoSuper);
        superWithEmeralds = LaunchPick.pick(boolExtra(i, EXTRA_SUPER_EMERALDS), f != null ? Boolean.valueOf(f.superWithEmeralds()) : null, baseEmeralds);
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

    /** the engine takes a moment to act on a resume / restart / map request: until then it still reports paused, which must not reopen the pause screen */
    private long quietUntil;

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
            if (introTapMode) { // #108: the title (or a gamepad's Start there) ends the intro: fade out, then the menu
                int mode = -1;
                try {
                    mode = engine.gameMode();
                } catch (Throwable ignored) {
                }
                if (mode != lastMode) Log.i(TAG, "intro: game mode " + Integer.toHexString(mode));
                lastMode = mode;
                if (mode >= 0 && (mode & 0x7f) == IntroStart.MODE_TITLE) titleSeen = true;
                if ((st & STATE_ENDED) != 0 || IntroStart.titleOver(titleSeen, mode)) {
                    finishIntro();
                    return;
                }
                handler.postDelayed(this, 100);
                return;
            }
            if ((st & STATE_ENDED) != 0) {
                ended((st & STATE_COMPLETE) != 0);
                return;
            }
            if ((st & STATE_STAGE) != 0) {
                String w = engine.where();
                if (w != null) lastAct = w;
            }
            if (paused && sheet == null && custom == null && !customUp && !settingsOpen && SystemClock.uptimeMillis() >= quietUntil) {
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
            if (introTapMode) finishIntro();
            else backToMenu();
            return true;
        }
        if (custom != null) {
            if (!custom.back()) resume();
            return true;
        }
        if (customUp) {
            if (!customPause.back()) customResume();
            return true;
        }
        if (sheet != null) {
            if (page != 0) toPause();
            else resume();
            return true;
        }
        try {
            engine.pauseNow();
        } catch (Throwable ignored) {
        }
        return true;
    }

    /**
     * Start (the pad's pill, a gamepad's Start, the keyboard's Enter): in a stage it opens our pause sheet exactly as Back does,
     * so the engine's own pause menu never shows. Elsewhere (the game's menus, the title) it is the game's own button.
     * true = taken, the engine must not see it.
     */
    public boolean onStart() {
        if (intro) return false;
        if (custom != null) {
            if (!custom.back()) resume();
            return true;
        }
        if (customUp) {
            customResume();
            return true;
        }
        if (sheet != null) {
            resume();
            return true;
        }
        if (settingsOpen) return true;
        try {
            if ((engine.state() & STATE_STAGE) == 0) return false;
            engine.pauseNow();
        } catch (Throwable ignored) {
        }
        return true;
    }

    /** the pause sheet (or its settings) is up */
    public boolean sheetOpen() {
        return sheet != null || custom != null || settingsOpen || customUp;
    }

    // ---------------------------------------------------------------- an app's own pause screen (CustomPause)
    public Engine engine() { return engine; }
    public GameDef game() { return game; }
    public int slot() { return slot; }
    public String who() { return who; }
    /** the act being played, "Mushroom Hill Zone 1" (null before the first act) */
    public String lastAct() { return lastAct; }

    private void customClose() {
        if (!customUp) return;
        customUp = false;
        try {
            customPause.close();
        } catch (Throwable t) {
            Log.w(TAG, "custom pause", t);
        }
    }

    /** Resume from the app's pause screen */
    public void customResume() {
        customClose();
        resumeEngine();
    }

    /** Restart the act */
    public void customRestart() {
        quietUntil = SystemClock.uptimeMillis() + 1500;
        customClose();
        engine.request(2);
    }

    /** the level map: the game resumes, the map takes over */
    public void customMap() {
        quietUntil = SystemClock.uptimeMillis() + 1500;
        customClose();
        engine.openMap();
    }

    /** Save and quit to the app's menu */
    public void customQuit() {
        customClose();
        stopClock();
        saveMeta();
        backToMenu();
    }

    /** the game is over without the sheet (Sonic Mania: the engine's loop ended): record the time and go back to the menu */
    public void quitToMenu() {
        quit();
    }

    public boolean dispatchKey(KeyEvent e) {
        int kc = e.getKeyCode();
        if (introTapMode && kc != KeyEvent.KEYCODE_VOLUME_UP && kc != KeyEvent.KEYCODE_VOLUME_DOWN && kc != KeyEvent.KEYCODE_VOLUME_MUTE) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) introTapped(); // any button, as a tap
            return true;
        }
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) onBack();
            return true;
        }
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_BUTTON_START || (k == KeyEvent.KEYCODE_ENTER && sheet == null && !settingsOpen
                && (engine.state() & STATE_STAGE) != 0)) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) onStart();
            return (engine.state() & STATE_STAGE) != 0 || sheetOpen();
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
    /** this run's slot setup (the No save draft without a slot) with the lead character filled in from the save */
    private SlotConfig currentConfig() {
        SlotConfig sc = Slots.config(act, game, slot);
        if (sc.character < 0 && slot >= 0) {
            Slots.Slot[] all = Slots.read(act, GameDef.cardOf(game));
            if (slot < all.length) sc.character = all[slot].character;
        }
        return sc;
    }

    private void showPause() {
        capture();
        saveMeta();
        PauseSkin sk = launchSkin != null ? launchSkin.create() : skin;
        if (sk != null) {
            try {
                custom = sk.show(act, new Control() {
                    @Override public void resume() { GameMenuHost.this.resume(); }
                    @Override public void restart() { quietUntil = SystemClock.uptimeMillis() + 1500; closeCustom(); engine.request(2); }
                    @Override public void openMap() { quietUntil = SystemClock.uptimeMillis() + 1500; closeCustom(); engine.openMap(); }
                    @Override public void quit() { GameMenuHost.this.quit(); }
                    @Override public Engine engine() { return engine; }
                    @Override public int slot() { return slot; }
                    @Override public String who() { return GameMenuHost.this.who(); }
                    @Override public int zoneKey() { return engine.zoneKey(); }
                    @Override public SlotConfig config() { return currentConfig(); }
                });
            } catch (RuntimeException e) {
                Log.w(TAG, "pause skin", e);
                custom = null;
            }
            if (custom != null) return;
        }
        if (customPause != null && launchSkin == null && !customUp) {
            try {
                customUp = customPause.show(act, this);
            } catch (Throwable t) {
                Log.w(TAG, "custom pause", t);
                customUp = false;
            }
            if (customUp) return;
        }
        ViewGroup root = (ViewGroup) act.getWindow().getDecorView();
        page = 0;
        sheet = new Sheet(ui, root, true).onDismiss(this::resumeEngine).intercept(() -> {
            if (page == 0) return false;
            toPause(); // Back or the scrim on a sub-page: the pause page, in place
            return true;
        });
        fillPause();
        sheet.show();
    }

    /** the pause sheet's contents (also called again to update them in place: no new sheet, no animation) */
    private void fillPause() {
        String fam = !game.isAir() && !game.isCd() && ui.art.extracted(game.data) ? game.data : ui.art.extracted("s2") ? "s2" : "s1";
        // the standard status header: zone and act, character and slot (Sonic CD adds the period), the gems
        sheet.body.addView(ui.kicker("Paused", MenuUi.MUTE));
        String where = lastAct != null ? lastAct : game.title;
        LinearLayout head = ui.row();
        head.setGravity(android.view.Gravity.CENTER_VERTICAL);
        head.setPadding(0, ui.dp(2), 0, 0);
        head.addView(ui.bm(where, "label", 26).maxWidth(ui.dp(250)), new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        if (game.isCd()) {
            int period = engine.info(12);
            if (period >= 0 && period <= 3) {
                String[] names = { "Present", "Past", "Good Future", "Bad Future" };
                int[] cols = { 0xFF4D8DFF, 0xFFFFC429, 0xFF6BE29A, 0xFFFF6B6B };
                android.widget.TextView tag = Widgets.pill(ui, names[period], cols[period], true);
                LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(MenuUi.WRAP, MenuUi.WRAP);
                tp.leftMargin = ui.dp(8);
                head.addView(tag, tp);
            }
        }
        sheet.body.addView(head);
        String line2 = menusOnly ? "The game's own menus" : (who != null ? who : "") + (slot >= 0 ? " \u00b7 Slot " + (slot + 1) : " \u00b7 No save");
        android.widget.TextView sub = ui.text(line2, 14, MenuUi.MUTE, false);
        sub.setPadding(0, ui.dp(2), 0, ui.dp(8));
        sheet.body.addView(sub);
        if (!menusOnly) sheet.body.addView(emeraldRow());
        if (game.isCd() && engine.info(10) >= 0 && engine.info(11) != 3) sheet.body.addView(machinesRow());
        addButton("Resume", null, true, true, v -> resume());
        // the same four tiles in every game: Restart act, Map, Options, and a quick toggle
        View tRestart = tile(fam + "/starpost", "Restart act", null, engine.canRestart(), v -> {
            quietUntil = SystemClock.uptimeMillis() + 1500;
            close();
            engine.request(2);
        });
        View tMap = tile(fam + "/sign", "Map", null, engine.hasMap(), v -> {
            quietUntil = SystemClock.uptimeMillis() + 1500;
            close();
            engine.openMap();
        });
        View tOpts = tile(fam + "/monitor-a", "Options", null, true, v -> {
            settingsOpen = true;
            page = 1;
            sheet.swap(this::fillOptions);
        });
        View tQuick = quickTile();
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP);
        rp.topMargin = ui.dp(12);
        if (act.getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
            // landscape: the same four tiles in one row, so nothing falls below the screen
            LinearLayout one = ui.row();
            View[] all = { tRestart, tMap, tOpts, tQuick };
            for (int i = 0; i < 4; i++) {
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ui.dp(84), 1f);
                if (i > 0) p.leftMargin = ui.dp(8);
                one.addView(all[i], p);
            }
            sheet.body.addView(one, rp);
        } else {
            LinearLayout r1 = ui.row(), r2 = ui.row();
            r1.addView(tRestart, tileLp(false));
            r1.addView(tMap, tileLp(true));
            r2.addView(tOpts, tileLp(false));
            r2.addView(tQuick, tileLp(true));
            sheet.body.addView(r1, rp);
            sheet.body.addView(r2, rp);
        }
        // quiet row
        LinearLayout quiet = ui.row();
        quiet.setPadding(0, ui.dp(10), 0, 0);
        android.widget.TextView st = ui.text("Settings", 15, MenuUi.MUTE, true);
        st.setGravity(android.view.Gravity.CENTER);
        st.setMinHeight(ui.dp(48));
        st.setContentDescription("Settings");
        MenuUi.pressable(st, v -> {
            settingsOpen = true;
            page = 2;
            sheet.swap(() -> fillSettings(sheet, ui, game, engine.zoomHere(), this::toPause));
        });
        String quitLabel = menusOnly ? (launcherMode() ? "Quit to title" : "Quit to Sonic Classics") : slot >= 0 ? "Save and quit to slots" : "Quit to slots";
        android.widget.TextView qt = ui.text(quitLabel, 15, MenuUi.MUTE, true);
        qt.setGravity(android.view.Gravity.CENTER);
        qt.setMinHeight(ui.dp(48));
        qt.setContentDescription(quitLabel);
        MenuUi.pressable(qt, v -> quit());
        quiet.addView(st, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        quiet.addView(qt, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1.4f));
        sheet.body.addView(quiet);
    }

    private LinearLayout.LayoutParams tileLp(boolean right) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ui.dp(96), 1f);
        if (right) p.leftMargin = ui.dp(10);
        return p;
    }

    /** a grid tile: picture, name, a second line; dimmed (not hidden) when it does not apply */
    private View tile(String artName, String label, String subText, boolean enabled, View.OnClickListener l) {
        LinearLayout t = ui.column();
        t.setGravity(android.view.Gravity.CENTER);
        t.setBackground(ui.roundDp(MenuUi.PANEL2, 14));
        t.setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6));
        if (artName != null) {
            ArtView iv = ui.art(artName, true).mode(ArtView.CONTAIN);
            t.addView(iv, new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)));
        }
        android.widget.TextView lt = ui.text(label, 15, 0xFFFFFFFF, true);
        lt.setGravity(android.view.Gravity.CENTER);
        t.addView(lt, new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP));
        if (subText != null) {
            android.widget.TextView st = ui.text(subText, 12, MenuUi.MUTE, false);
            st.setGravity(android.view.Gravity.CENTER);
            t.addView(st, new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP));
        }
        t.setContentDescription(label + (subText != null ? ", " + subText : ""));
        if (!enabled) t.setAlpha(0.4f);
        else MenuUi.pressable(t, l);
        return t;
    }

    /** the fourth tile: Sonic 1 spin dash on/off, Sonic CD spin dash Classic/Modern, elsewhere Tails assist on/off (grey without a Tails buddy) */
    private View quickTile() {
        final SlotConfig sc = currentConfig();
        String card = game.card();
        final String key, a, b, lbl;
        String art;
        if (card.equals("s1")) {
            key = PlayModes.SPIN_DASH; a = "1"; b = "0"; lbl = "Spin dash";
            art = "cd/spin-modern";
        } else if (card.equals("cd")) {
            key = PlayModes.SPIN_STYLE; a = "classic"; b = "modern"; lbl = "Spin dash";
            art = "classic".equals(sc.get(key)) ? "cd/spin-classic" : "cd/spin-modern";
        } else {
            key = PlayModes.FLIGHT_ASSIST; a = "1"; b = "0"; lbl = "Tails assist";
            art = card.equals("s3k") ? "air/char-tails" : card.equals("mania") ? "mania/player-1" : "s2/px-tails";
        }
        boolean tails = !key.equals(PlayModes.FLIGHT_ASSIST) || PlayModes.hasTailsSidekick(card, sc.mode, sc.character, sc.buddy);
        String cur = sc.get(key);
        final boolean mode = key.equals(PlayModes.SPIN_STYLE), on = mode ? "classic".equals(cur) : cur.equals(a);
        View.OnClickListener click = v -> {
            String next = sc.get(key).equals(a) ? b : a;
            sc.set(key, next);
            if (slot >= 0) sc.write(Slots.metaDir(act));
            sc.remember(Slots.metaDir(act));
            try {
                engine.applyRule(key, next);
            } catch (Throwable t) {
                Log.w(TAG, "rule " + key, t);
            }
            if (sheet != null) { // update the tiles in place
                sheet.clear();
                fillPause();
            }
        };
        return stateTile(art, lbl, mode ? (on ? "CLASSIC" : "MODERN") : on ? "ON" : "OFF", mode ? 2 : on ? 1 : 0, tails, tails ? null : "No Tails", click);
    }

    /**
     * The quick toggle: the state is shown, not just written. kind 1 = on (gold outline, full colour, gold pill), 0 = off (no outline,
     * dimmed icon with a slash, grey pill), 2 = a two-way choice (Classic / Modern: no outline, full colour, pill), not available = dimmed,
     * a lock and the reason. The outline is always there (clear when off) and the pill has the same place, so nothing shifts.
     */
    private View stateTile(String artName, String label, String stateText, int kind, boolean available, String reason, View.OnClickListener l) {
        final boolean on = kind != 0 && available;
        FrameLayout f = new FrameLayout(act);
        android.graphics.drawable.GradientDrawable bg = ui.roundDp(MenuUi.PANEL2, 14);
        bg.setStroke(ui.dp(2), on && kind == 1 ? MenuUi.GOLD : 0x00000000);
        f.setBackground(bg);
        if (on && kind == 1) f.setElevation(ui.dp(6));
        LinearLayout t = ui.column();
        t.setGravity(android.view.Gravity.CENTER);
        t.setPadding(ui.dp(6), ui.dp(26), ui.dp(6), ui.dp(6));
        FrameLayout icon = new FrameLayout(act);
        ArtView iv = ui.art(artName, true).mode(ArtView.CONTAIN);
        if (!on) {
            android.graphics.ColorMatrix cm = new android.graphics.ColorMatrix();
            cm.setSaturation(0f);
            android.graphics.Paint grey = new android.graphics.Paint();
            grey.setColorFilter(new android.graphics.ColorMatrixColorFilter(cm));
            iv.setLayerType(View.LAYER_TYPE_HARDWARE, grey);
            iv.setAlpha(0.5f);
        }
        icon.addView(iv, new FrameLayout.LayoutParams(ui.dp(34), ui.dp(34)));
        if (available && kind == 0) { // a slash over the dimmed icon
            icon.addView(new View(act) {
                @Override
                protected void onDraw(android.graphics.Canvas c) {
                    android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                    p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                    p.setStrokeWidth(ui.dp(5));
                    p.setColor(0xCC0B1228);
                    c.drawLine(getWidth() * 0.86f, getHeight() * 0.1f, getWidth() * 0.14f, getHeight() * 0.9f, p);
                    p.setStrokeWidth(ui.dp(2.5f));
                    p.setColor(0xFFE6E9F5);
                    c.drawLine(getWidth() * 0.86f, getHeight() * 0.1f, getWidth() * 0.14f, getHeight() * 0.9f, p);
                }
            }, new FrameLayout.LayoutParams(ui.dp(34), ui.dp(34)));
        }
        t.addView(icon, new LinearLayout.LayoutParams(ui.dp(34), ui.dp(34)));
        android.widget.TextView lt = ui.text(label, 15, 0xFFFFFFFF, true);
        lt.setGravity(android.view.Gravity.CENTER);
        t.addView(lt, new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP));
        f.addView(t, new FrameLayout.LayoutParams(MenuUi.MATCH, MenuUi.MATCH));
        // the pill in the corner
        LinearLayout pill = ui.row();
        pill.setGravity(android.view.Gravity.CENTER_VERTICAL);
        pill.setPadding(ui.dp(7), ui.dp(2), ui.dp(7), ui.dp(2));
        int fill, ink;
        if (!available) { fill = 0xFF2A3466; ink = MenuUi.MUTE; }
        else if (kind == 1) { fill = MenuUi.GOLD; ink = MenuUi.INK; }
        else if (kind == 2) { fill = stateText.equals("CLASSIC") ? MenuUi.GOLD : 0xFF4D8DFF; ink = MenuUi.INK; }
        else { fill = 0xFF3A4272; ink = 0xFFC4CBE4; }
        pill.setBackground(ui.roundDp(fill, 10));
        if (!available) {
            pill.addView(new View(act) { // a small lock
                @Override
                protected void onDraw(android.graphics.Canvas c) {
                    android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                    float w = getWidth(), h = getHeight();
                    p.setColor(MenuUi.MUTE);
                    c.drawRoundRect(w * 0.12f, h * 0.45f, w * 0.88f, h * 0.95f, w * 0.12f, w * 0.12f, p);
                    p.setStyle(android.graphics.Paint.Style.STROKE);
                    p.setStrokeWidth(w * 0.14f);
                    c.drawArc(w * 0.26f, h * 0.05f, w * 0.74f, h * 0.85f, 180, 180, false, p);
                    c.drawLine(w * 0.26f, h * 0.45f, w * 0.26f, h * 0.46f, p);
                    c.drawLine(w * 0.74f, h * 0.45f, w * 0.74f, h * 0.46f, p);
                }
            }, new LinearLayout.LayoutParams(ui.dp(13), ui.dp(15)));
        }
        android.widget.TextView pt = ui.text(available ? stateText : reason, 15, ink, true);
        pt.setSingleLine(true);
        if (!available) pt.setPadding(ui.dp(4), 0, 0, 0);
        pill.addView(pt);
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(MenuUi.WRAP, MenuUi.WRAP, android.view.Gravity.TOP | android.view.Gravity.END);
        pp.topMargin = ui.dp(6);
        pp.rightMargin = ui.dp(6);
        f.addView(pill, pp);
        f.setContentDescription(label + ", " + (available ? stateText : "not available, " + reason));
        if (!available) {
            t.setAlpha(0.55f);
        } else {
            MenuUi.pressable(f, l);
        }
        return f;
    }

    /** the gems of this game, as in the slot list: collected in colour, missing dimmed, with a count */
    private View emeraldRow() {
        int n = game.isCd() || game.isMania() || game.isAir() || game.id.equals("s2") ? 7 : 6;
        int mask = engine.emeralds();
        if (mask < 0) { // the engine does not say (yet): what the save has
            int have = 0;
            if (slot >= 0) {
                Slots.Slot[] all = Slots.read(act, GameDef.cardOf(game));
                if (slot < all.length) have = all[slot].emeralds;
            }
            mask = (1 << Math.min(n, have)) - 1;
        }
        String fam = ui.art.extracted(game.data) && !game.isAir() && !game.isCd() ? game.data : ui.art.extracted("s2") ? "s2" : "s1";
        LinearLayout r = ui.row();
        r.setGravity(android.view.Gravity.CENTER_VERTICAL);
        int got = 0, supers = 0;
        boolean showSuper = game.id.equals("s3k"); // Sonic 3 & Knuckles: Chaos and Super; Sonic 3 and Sonic & Knuckles: Chaos only
        for (int k = 0; k < n; k++) {
            boolean sup = showSuper && (mask >> (8 + k) & 1) != 0;
            boolean have = (mask >> k & 1) != 0 || sup; // a Super Emerald implies its Chaos Emerald
            if (have) got++;
            if (sup) supers++;
            String name = game.isCd() ? "cd/stone-" + k : game.isMania() ? "mania/em-" + (have ? k : 7)
                    : game.isAir() ? (sup ? "air/super-" + k : "air/emerald-" + k) : have ? fam + "/emerald-" + k : fam + "/gem-off";
            ArtView a = ui.art(name, true).mode(ArtView.CONTAIN);
            if (!a.has() && !game.isMania()) a = ui.art(have ? fam + "/gem-white" : fam + "/gem-off", true).mode(ArtView.CONTAIN);
            boolean traded = showSuper && !have && (mask >> (16 + k) & 1) != 0; // traded at Hidden Palace, not won yet: shown, never as Super
            if (traded) a.setAlpha(0.6f);
            else if (!have && !sup && !game.isMania() && !name.endsWith("gem-off")) a.setAlpha(0.3f);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ui.dp(26), ui.dp(26));
            p.rightMargin = ui.dp(4);
            r.addView(a, p);
        }
        android.widget.TextView c = ui.text(showSuper ? "Chaos " + got + " \u00b7 Super " + supers : got + "/" + n, 14, MenuUi.GOLD, true);
        c.setPadding(ui.dp(6), 0, 0, 0);
        r.addView(c);
        r.setContentDescription(showSuper ? got + " Chaos Emeralds, " + supers + " Super Emeralds" : got + " of " + n + (game.isCd() ? " time stones" : " emeralds"));
        return r;
    }

    /** Sonic CD: the Past's robot generator and Metal Sonic's hologram, real sprites, intact or destroyed (this act) */
    private View machinesRow() {
        LinearLayout r = ui.row();
        r.setPadding(0, ui.dp(10), 0, 0);
        boolean gen = engine.info(13) == 1, holo = engine.info(14) == 1;
        r.addView(machine("Generator", gen ? "cd/gen-broken" : "cd/gen-ok", gen), new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        r.addView(machine("Hologram", "cd/holo", holo), new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        return r;
    }

    private View machine(String label, String art, boolean destroyed) {
        LinearLayout m = ui.row();
        m.setGravity(android.view.Gravity.CENTER_VERTICAL);
        ArtView a = ui.art(art, true).mode(ArtView.CONTAIN);
        if (destroyed && art.endsWith("holo")) a.setAlpha(0.35f);
        m.addView(a, new LinearLayout.LayoutParams(ui.dp(46), ui.dp(34)));
        LinearLayout tx = ui.column();
        tx.setPadding(ui.dp(8), 0, 0, 0);
        tx.addView(ui.text(label, 13, 0xFFFFFFFF, true));
        tx.addView(ui.text(destroyed ? "Destroyed" : label.equals("Generator") ? "Still running" : "Still there", 12, destroyed ? 0xFF6BE29A : 0xFFFF7B7B, true));
        m.addView(tx);
        m.setContentDescription(label + ", " + (destroyed ? "destroyed" : "intact"));
        return m;
    }

    /** the Options page of the pause sheet: this slot's rules (live where the engine can) and the sound sliders of all games */
    private void fillOptions() {
        Sheet s = sheet;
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
        MenuUi.pressable(b, v -> toPause());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP);
        p.topMargin = ui.dp(16);
        s.body.addView(b, p);
    }

    /** back to the pause page from Options or Settings, in the same sheet */
    private void toPause() {
        if (sheet == null) return;
        if (page == 2) engine.applySettings();
        page = 0;
        settingsOpen = false;
        sheet.swap(this::fillPause);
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
        customClose();
        closeCustom();
    }

    private void closeCustom() {
        Handle h = custom;
        custom = null;
        if (h != null) h.close();
    }

    private void resume() {
        if (page == 2) engine.applySettings();
        page = 0;
        settingsOpen = false;
        close();
        resumeEngine();
    }

    private void resumeEngine() {
        sheet = null;
        quietUntil = SystemClock.uptimeMillis() + 1000;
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

    /** #108: the intro's surface: one tap anywhere (also while the engine still loads) skips to the menu */
    private void introOverlay() {
        View v = new View(act);
        v.setClickable(true);
        v.setBackgroundColor(0xFF000000);
        v.setAlpha(0f);
        v.setOnTouchListener((x, ev) -> {
            if (ev.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) introTapped();
            return true;
        });
        ((ViewGroup) act.getWindow().getDecorView()).addView(v, new FrameLayout.LayoutParams(MenuUi.MATCH, MenuUi.MATCH));
        fadeView = v;
    }

    /** #113: a tap in the intro: the first one jumps to the finished title, the next one (or a tap on the finished title) opens the menu */
    private void introTapped() {
        int idle = -1;
        try {
            idle = engine.introIdle();
        } catch (Throwable ignored) { // the engine library is not loaded yet
        }
        if (IntroStart.tap(idle) == IntroStart.Tap.SKIP_ANIMATION) {
            try {
                engine.introSkip();
                return;
            } catch (Throwable ignored) {
            }
        }
        finishIntro();
    }

    /** #108: fade the music, the sound and the picture out (about 0.4 s), then the menu */
    private void finishIntro() {
        if (fading || leaving) return;
        fading = true;
        final int music = MenuPrefs.volume(act, MenuPrefs.MUSIC_VOLUME), sfx = MenuPrefs.volume(act, MenuPrefs.SFX_VOLUME);
        final int steps = 8;
        for (int k = 1; k <= steps; k++) {
            final int n = k;
            handler.postDelayed(() -> {
                float f = 1f - n / (float) steps;
                try {
                    engine.applyVolume(MenuPrefs.MUSIC_VOLUME, Math.round(music * f));
                    engine.applyVolume(MenuPrefs.SFX_VOLUME, Math.round(sfx * f));
                } catch (Throwable ignored) { // the engine is not loaded yet
                }
                if (fadeView != null) fadeView.setAlpha(1f - f);
                if (n == steps) backToMenu();
            }, k * 50L);
        }
    }

    /** the game was opened from a launcher's drawer entry or shortcut (not from a Sonic Classics card) */
    private boolean launcherMode() {
        Intent i = act.getIntent();
        return i != null && i.getBooleanExtra(EXTRA_CLOSE, false);
    }

    /** the pause sheet has sent the player back to a menu (its own start of the menu is done; the activity is finishing) */
    public boolean hasLeft() {
        return leaving;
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
        Intent i = new Intent().setComponent(new ComponentName(act.getPackageName(), returnClass))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        if (introTapMode) i.putExtra(EXTRA_INTRO_DONE, true); // the game's intro before a game menu: on to its main screen
        else i.putExtra(toTab ? "openTab" : "openSlots", toTab ? "extras" : game.id);
        // a launcher's own game (EXTRA_CLOSE): its EXTRA_RETURN if it has one (the Mania launcher restarts the game's title), else the
        // task just closes. Everything else: always an explicit start of the menu, never a finish() that relies on what is below (#114)
        if (!launcherMode() || act.getIntent().getStringExtra(EXTRA_RETURN) != null) {
            try {
                act.startActivity(i);
            } catch (Exception e) {
                Log.w(TAG, "menu", e);
                Intent home = act.getPackageManager().getLaunchIntentForPackage(act.getPackageName());
                if (home != null && !launcherMode()) {
                    try {
                        act.startActivity(home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (Exception e2) {
                        Log.w(TAG, "home", e2);
                    }
                }
            }
        }
        act.finish();
        // the engine keeps static state: this process ends with the game (the next start is a fresh one)
        handler.postDelayed(() -> Process.killProcess(Process.myPid()), 700);
    }

    /** the settings that matter in a game, as a sheet over it (Engine.openSettings of both engines) */
    public static void settingsSheet(Activity a, GameDef game, Runnable onClosed) {
        settingsSheet(a, game, true, onClosed);
    }

    /** zoom: false = no Zoom row (the engine cannot zoom the running scene) */
    public static void settingsSheet(Activity a, GameDef game, boolean zoom, Runnable onClosed) {
        MenuUi ui = new MenuUi(a, new Art(a));
        Sheet s = new Sheet(ui, (ViewGroup) a.getWindow().getDecorView(), true).onDismiss(onClosed);
        fillSettings(s, ui, game, zoom, s::dismiss);
        s.show();
    }

    /** the Settings page into a sheet (alone over a game, or in place of the pause page); back: the Back button's action */
    static void fillSettings(Sheet s, MenuUi ui, GameDef game, boolean zoom, Runnable back) {
        s.body.addView(ui.bm("Settings", "label", 30));
        android.widget.TextView t = ui.text("Shared by all games. Tap a row to change it.", 13, MenuUi.MUTE, false);
        t.setPadding(0, ui.dp(4), 0, ui.dp(6));
        s.body.addView(t);
        s.body.addView(SettingsList.build(ui, true, game, zoom, null)); // no zoom row in S3&K (#22)
        LinearLayout b = ui.row();
        b.setGravity(android.view.Gravity.CENTER);
        b.setMinimumHeight(ui.dp(50));
        b.setBackground(ui.goldFace(12));
        b.addView(ui.text("Back", 16, MenuUi.INK, true));
        MenuUi.pressable(b, v -> back.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP);
        p.topMargin = ui.dp(16);
        s.body.addView(b, p);
    }
}

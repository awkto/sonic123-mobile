// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.mania;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ProgressBar;

import androidx.core.view.ViewCompat;

import com.google.androidgamesdk.GameActivity;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import dev.awkto.sonic123.LauncherActivity;
import dev.awkto.sonic123.Prefs;
import dev.awkto.sonic123.menu.GameDef;
import dev.awkto.sonic123.menu.GameMenuHost;
import dev.awkto.sonic123.menu.MenuPrefs;
import dev.awkto.sonic123.menu.Scope;
import dev.awkto.sonic123.ui.FullScreen;
import dev.awkto.sonic123.ui.GamePadView;

/**
 * Sonic Mania on RSDKv5 (Mania Mobile's engine and game, the engines/sonicmania submodule: libRetroEngineV5.so + libGame.so) in
 * the ":mania" process, with the app's controls, settings sheet and pause sheet. For now the game starts at its own title and
 * menus and keeps its own save files (files/mania/, ManiaFiles); Plus content is off.
 *
 * The engine runs on the Android Game Development Kit's GameActivity (native_app_glue). Its JNI functions are built for this
 * class (CMake RETRO_ANDROID_JNI_CLASS, Mania Mobile's embedding options), and it calls back the methods Mania Mobile's activity has
 * for it (getFD, writeLog, the loading icon, setPixSize, the fs* file walk), here on the app's game folder.
 *
 * Portrait: the game in a 4:3 band on top with the controls below; Mania Mobile's touch menus run full screen (no controls) and
 * the logos / title sit in the 4:3 band on its backdrop. Landscape: full screen with the controls over it. Follows the device
 * rotation unless the setting locks it.
 *
 * Back: in an act or on the title, the app's pause sheet (the engine's loop parks as for the level map, the sound pauses):
 * Resume, Map, Settings, Quit to Sonic Classics (Quit to title from the Mania launcher). In Mania's menus Back is the game's back button. Start opens Mania's own pause
 * menu (Restart, Exit to its menu).
 */
public class ManiaActivity extends GameActivity {
    private static final String TAG = "sonic123";

    static {
        System.loadLibrary("c++_shared");
        System.loadLibrary("RetroEngineV5");
    }

    // ---------------------------------------------------------------- the engine (androidHelpers.cpp, Mania Mobile)
    public static native byte[] nativeLoadFile(String file);
    public static native void nativeOnTouch(int fingerID, int action, float x, float y);
    public static native void nativeSetTouchPad(int mask);
    public static native void nativeSetGameSpeed(int speed);
    public static native void nativeSetZoom(int lines);
    public static native void nativeSetBossZoom(int allow); // #116: 1 zoom stays in boss fights, 0 (the app's default) the level is held at 240 lines for the fight
    public static native int nativeBossZoomHeld();          // #116: 1 while a boss fight holds the view (the zoom button hides)
    public static native void nativeSetLooseCamera(int on);
    public static native void nativeSetPocket(int mode); // the pocket for a second shield: 0 off, 1 same zone, 2 all zones
    public static native int nativePocketHeld();         // the shield in it: 0 none, 1 blue, 2 bubble, 3 fire, 4 lightning
    public static native void nativeUsePocket();         // its button
    public static native void nativeSetFlightCancel(boolean on); // Down + Jump drops the Tails you play out of flight (live, from the pause)
    public static native void nativeSetNoFlightAssist(boolean on); // the CPU Tails does not fly / carry (live, from the pause)
    public static native int nativeGetEmeralds(); // the emeralds of this game, bit i = emerald i (the pause shows them)
    // Mania Mobile wave2-mania (PR 5): live volumes, percent 0-100, 100 = full; an older engine lacks them (UnsatisfiedLinkError is caught)
    public static native void nativeSetMusicVolume(int percent);
    public static native void nativeSetSfxVolume(int percent);
    public static native void nativeSetJumpVolume(int percent);
    public static native void nativeSetMenuScreen(int w, int h);
    public static native int nativeMenuActive(); // 0 level, 1 menu, 2 logos / title, 3 title video
    public static native boolean nativeInLevel();
    public static native boolean nativeInPlay(); // an act, a special stage or a bonus stage is on (Mania Mobile #8)
    public static native void nativeSetHostPause(boolean on); // Start never opens the game's own PauseMenu in a stage (Mania Mobile #8)
    public static native int nativeSkipKind(); // what Start would skip now: 0 nothing, 1 a cutscene, 2 the act results, 3 the credits
    public static native void nativeSkip();    // skip it: one Start press for the game, never our pause

    /** a stage is on: acts, and special / bonus stages with an engine that says so */
    private static boolean inPlay() {
        if (nativeInLevel()) return true;
        try {
            return nativeInPlay();
        } catch (UnsatisfiedLinkError e) {
            return false;
        }
    }
    public static native boolean nativeMapPause(boolean pause);
    public static native String nativeMapInfo();
    public static native void nativeMapRender(int layer, int px, int py, int w, int h, int shift, int[] out);
    public static native boolean nativeMapSprite(int slot, int[] out, int[] meta);
    public static native void nativeMapBackdrop(int camX, int camY, int w, int h, int[] out);
    public static native void nativeMapPlayer(int[] out);
    public static native boolean nativeMapAvailable();
    public static native boolean nativeMenuTouch(); // the menu or title scene is up
    // level maps from the menus (Mania Mobile #9): every act, loaded frozen one at a time, then back to the menu
    public static native String nativeMapScenes();
    public static native void nativeMapLoad(int category, int pos);
    public static native int nativeMapStatus(); // 1 = the act is loaded and parked
    public static native void nativeMapCurrent(int[] out); // {category, pos} of the running scene
    public static native void nativeMapReturn(int category, int pos);
    // the app's bridge (jni/mania/S123Mania.cpp)
    public static native String nativeSceneName();
    public static native String nativeSceneFolder();
    public static native boolean nativeBuddy(); // a second player (the buddy) is in the act
    public static native int nativeSwapStyle(); // the swap style the game plays under (0 none, 1 free, 2 Encore); -1 before a setup is applied

    /** the engine's touch pad bits (TouchPadInputDevice.hpp TOUCHPAD_*) */
    private static final int TP_UP = 1, TP_DOWN = 2, TP_LEFT = 4, TP_RIGHT = 8, TP_A = 16, TP_B = 32, TP_Y = 128, TP_START = 256;
    /** Extras > Sonic Mania level maps: the game's menus with the level maps open; closing them ends the run */
    public static final String EXTRA_MAPS = "maniaMaps";
    private static final int SCREEN_GAME = 0, SCREEN_MENU = 1, SCREEN_INTRO = 2, SCREEN_INTRO_VIDEO = 3; // nativeMenuActive()
    /** Mania Mobile's portrait menu width (the engine's lines follow the screen's shape) */
    private static final int MENU_W = 320;

    private static File baseDir;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private GameRoot root;
    private FrameLayout gameFrame;
    private ProgressBar loading;
    private IntroBackdrop backdrop;
    private GamePadView padPortrait, padLandscape;
    private GameMenuHost menuHost;
    private MapOverlayView mapOverlay;
    private boolean portraitLayout, layoutKnown, touchMenus, settingsOpen;
    private volatile boolean menuPaused;
    /** started from a save slot or No save (not the game's own menus): the run ends when the game is back at its menus */
    private boolean slotRun, seenLevel, mapsRun, mapsOpened, swapShown;
    private volatile boolean zoomHere = true; // the engine zooms this scene (an act): the zoom button and the Settings row
    private int padMask, screenState = SCREEN_GAME, lastMenuW = -1, lastMenuH = -1;
    private boolean ffHeld, videoPlaying;
    private long menuStartUntil;
    private int appliedZoom = -1, appliedLoose = -1;
    public int pixWidth, pixHeight;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Scope.setProcess(getIntent().getStringExtra(GameMenuHost.EXTRA_SCOPE)); // the launcher's own game folder (saves, Settings.ini), else the app's
        baseDir = ManiaFiles.dir(this);
        if (!ManiaFiles.hasData(this)) {
            super.onCreate(savedInstanceState);
            startActivity(new Intent(this, LauncherActivity.class));
            finish();
            return;
        }
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        applyOrientation();
        touchMenus = MenuPrefs.get(this, MenuPrefs.MANIA_MENUS) == 0;
        ManiaFiles.prepare(this);
        super.onCreate(savedInstanceState); // GameActivity: onCreateSurfaceView, then the engine's thread (android_main)
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        applyFullScreen();
        // the engine sets its own window flags (full screen) when it starts: the setting again once it has
        for (int d : new int[] { 300, 1200, 3000 }) handler.postDelayed(this::applyFullScreen, d);
        try {
            nativeSetHostPause(true); // our pause sheet is the only pause menu
        } catch (UnsatisfiedLinkError ignored) {
        }
        if (getIntent().getBooleanExtra(GameMenuHost.EXTRA_CLOSE, false)) { // from the drawer entry / shortcut: its own Recents card
            android.graphics.Bitmap ti = null;
            try {
                ti = dev.awkto.sonic123.Launchers.icon(this, dev.awkto.sonic123.Launchers.byId("mania"));
            } catch (RuntimeException ignored) {
            }
            setTaskDescription(new android.app.ActivityManager.TaskDescription("Sonic Mania", ti));
        }
        menuHost = GameMenuHost.attach(this, mSurfaceView, new MenuEngine());
        slotRun = menuHost != null && !java.util.Arrays.asList(GameMenuHost.arguments(this)).contains("menus=1");
        mapsRun = getIntent().getBooleanExtra(EXTRA_MAPS, false) && savedInstanceState == null;
    }

    // ---------------------------------------------------------------- layout
    @Override
    protected void onCreateSurfaceView() {
        mSurfaceView = new GameActivity.InputEnabledSurfaceView(this);
        contentViewId = ViewCompat.generateViewId();
        root = new GameRoot(this);
        root.setId(contentViewId);
        backdrop = new IntroBackdrop(IntroBackdrop.SKY_AND_SEA);
        gameFrame = new FrameLayout(this);
        gameFrame.addView(mSurfaceView, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        loading = new ProgressBar(this);
        loading.setVisibility(View.GONE);
        int s = (int) (28 * getResources().getDisplayMetrics().density);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(s, s, Gravity.BOTTOM | Gravity.END);
        lp.setMargins(0, 0, s / 2, s / 2);
        gameFrame.addView(loading, lp);
        root.addView(gameFrame);
        padPortrait = new GamePadView(this, padHost, false);
        root.addView(padPortrait);
        padLandscape = new GamePadView(this, padHost, true);
        root.addView(padLandscape);
        padPortrait.setOpenMap(this::openMap);
        padLandscape.setOpenMap(this::openMap);
        applyPadStyle();
        setContentView(root);
        mSurfaceView.setOnTouchListener((v, e) -> {
            sendTouch(e);
            return true;
        });
        mSurfaceView.getHolder().addCallback(this);
        ViewCompat.setOnApplyWindowInsetsListener(mSurfaceView, this);
        mSurfaceView.requestFocus();
        if (touchMenus) { // start full screen (no controls before the logos): the engine reports its scene from then on
            menuStartUntil = SystemClock.uptimeMillis() + 15000;
            screenState = SCREEN_INTRO;
            backdrop.holdBlack();
        }
        handler.post(menuPoll);
    }

    private class GameRoot extends FrameLayout {
        final android.graphics.Rect safe = new android.graphics.Rect();
        private WindowInsets last;
        private int cutoutTop;

        GameRoot(Context c) { super(c); }

        @Override
        public WindowInsets onApplyWindowInsets(WindowInsets in) {
            last = in;
            cutoutTop = 0;
            if (Build.VERSION.SDK_INT >= 28) {
                DisplayCutout dc = in.getDisplayCutout();
                if (dc != null) cutoutTop = dc.getSafeInsetTop();
            }
            requestLayout();
            for (int i = 0; i < getChildCount(); i++) getChildAt(i).dispatchApplyWindowInsets(in);
            return in;
        }

        private void updateSafe(boolean portrait) {
            if (FullScreen.on(getContext())) safe.set(0, portrait ? cutoutTop : 0, 0, 0);
            else safe.set(FullScreen.safe(last, false));
        }

        @Override
        protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws), h = MeasureSpec.getSize(hs);
            setMeasuredDimension(w, h);
            boolean portrait = h > w;
            updateSafe(portrait);
            int iw = Math.max(1, w - safe.left - safe.right), ih = Math.max(1, h - safe.top - safe.bottom);
            View pad = getChildAt(1), over = getChildAt(2);
            int exact = MeasureSpec.EXACTLY, none = MeasureSpec.makeMeasureSpec(0, exact);
            if (portrait != portraitLayout || !layoutKnown) setPortrait(portrait);
            if (portrait) {
                int band = Math.min(iw * 3 / 4, ih * 55 / 100);
                boolean full = screenState == SCREEN_MENU, noPad = screenState != SCREEN_GAME;
                gameFrame.measure(MeasureSpec.makeMeasureSpec(iw, exact), MeasureSpec.makeMeasureSpec(full ? ih : band, exact));
                pad.measure(MeasureSpec.makeMeasureSpec(iw, exact), noPad ? none : MeasureSpec.makeMeasureSpec(ih - band, exact));
                over.measure(none, none);
            } else {
                gameFrame.measure(MeasureSpec.makeMeasureSpec(iw, exact), MeasureSpec.makeMeasureSpec(ih, exact));
                pad.measure(none, none);
                over.measure(MeasureSpec.makeMeasureSpec(iw, exact), MeasureSpec.makeMeasureSpec(ih, exact));
            }
            for (int i = 3; i < getChildCount(); i++) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(w, exact), MeasureSpec.makeMeasureSpec(h, exact));
            if (portrait && touchMenus) menuScreenFor(iw, ih);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            View pad = getChildAt(1), over = getChildAt(2);
            int x = safe.left, y = safe.top, ih = (b - t) - safe.top - safe.bottom;
            if (portraitLayout) {
                int gy = y;
                if (screenState == SCREEN_INTRO || (screenState == SCREEN_GAME && padPortrait.isOff())) gy = y + Math.max(0, (ih - gameFrame.getMeasuredHeight()) / 2); // centred on the backdrop
                gameFrame.layout(x, gy, x + gameFrame.getMeasuredWidth(), gy + gameFrame.getMeasuredHeight());
                int py = y + gameFrame.getMeasuredHeight();
                pad.layout(x, py, x + pad.getMeasuredWidth(), py + pad.getMeasuredHeight());
                over.layout(0, 0, 0, 0);
            } else {
                gameFrame.layout(x, y, x + gameFrame.getMeasuredWidth(), y + gameFrame.getMeasuredHeight());
                pad.layout(0, 0, 0, 0);
                over.layout(x, y, x + over.getMeasuredWidth(), y + over.getMeasuredHeight());
            }
            for (int i = 3; i < getChildCount(); i++) getChildAt(i).layout(0, 0, r - l, b - t);
        }
    }

    private void setPortrait(boolean portrait) {
        portraitLayout = portrait;
        layoutKnown = true;
        if (portrait && touchMenus) root.setBackground(backdrop); // around the logos / title
        else root.setBackgroundColor(0xFF000000);
        if (!portrait || !touchMenus) {
            screenState = SCREEN_GAME; // landscape: Mania's menus in the game screen, with the controls over it
            menuStartUntil = 0;
            handler.post(() -> menuScreen(0, 0));
        } else {
            lastMenuW = -1;
        }
        padPortrait.release();
        padLandscape.release();
        updatePads();
    }

    private void updatePads() {
        boolean pads = screenState == SCREEN_GAME;
        padPortrait.setVisibility(portraitLayout && pads ? View.VISIBLE : View.GONE);
        padLandscape.setVisibility(!portraitLayout && pads ? View.VISIBLE : View.GONE);
    }

    /** portrait touch menus: the menu scene runs at 320 x (the space's shape), the engine switches to it in its menus */
    private void menuScreenFor(int w, int h) {
        if (w <= 0 || h <= w) return;
        int mh = Math.min(800, (MENU_W * h / w) / 16 * 16);
        if (MENU_W == lastMenuW && mh == lastMenuH) return;
        lastMenuW = MENU_W;
        lastMenuH = mh;
        handler.post(() -> menuScreen(MENU_W, mh));
    }

    private void menuScreen(int w, int h) {
        try {
            nativeSetMenuScreen(w, h);
        } catch (UnsatisfiedLinkError ignored) {
        }
    }

    /** follows the engine's scene (level, menu, logos / title) in portrait with the touch menus */
    private final Runnable menuPoll = new Runnable() {
        @Override
        public void run() {
            handler.removeCallbacks(this);
            if (isFinishing()) return;
            if (portraitLayout && touchMenus && !menuPaused && !settingsOpen) {
                int state = SCREEN_GAME;
                try {
                    state = nativeMenuActive();
                } catch (UnsatisfiedLinkError ignored) {
                }
                boolean video = state == SCREEN_INTRO_VIDEO; // the intro video: the bars go black and fade in again
                if (video) {
                    state = SCREEN_INTRO;
                    if (!videoPlaying) backdrop.startFade();
                }
                videoPlaying = video;
                if (state != SCREEN_GAME) {
                    if (menuStartUntil != 0 && state == SCREEN_INTRO) backdrop.startFade();
                    menuStartUntil = 0;
                } else if (menuStartUntil != 0 && SystemClock.uptimeMillis() < menuStartUntil) {
                    state = SCREEN_INTRO; // still starting up (the logos come first)
                }
                if (state != screenState) {
                    if (state == SCREEN_INTRO && screenState != SCREEN_INTRO) backdrop.startFade();
                    screenState = state;
                    if (state != SCREEN_GAME) releasePads();
                    updatePads();
                    root.requestLayout();
                }
            }
            updateSwap();
            updatePocket();
            if (mapsRun && mapOverlay == null && !mapsOpened && atMenus()) { // Extras > level maps: once the menus are up
                mapsOpened = true;
                handler.postDelayed(ManiaActivity.this::openMap, 600);
            }
            handler.postDelayed(this, 100);
        }
    };

    // ---------------------------------------------------------------- settings
    private void applyOrientation() {
        int o = Prefs.orientation(this);
        setRequestedOrientation(o == 1 ? ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
                : o == 2 ? ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR);
    }

    @SuppressWarnings("deprecation")
    private void applyFullScreen() {
        if (isFinishing()) return;
        FullScreen.apply(this);
        if (!FullScreen.on(this)) getWindow().clearFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        if (root != null) root.requestLayout();
    }

    private void applyPadStyle() {
        float size = Prefs.SIZES[Prefs.controlSize(this)], opacity = Prefs.OPACITIES[Prefs.controlOpacity(this)];
        boolean haptics = Prefs.haptics(this), second = Prefs.secondJump(this);
        if (padPortrait != null) padPortrait.setStyle(size, opacity, haptics, second);
        if (padLandscape != null) padLandscape.setStyle(size, opacity, haptics, second);
    }

    /** the shared settings the engine takes live: zoom (lines), loose camera; the controls' look */
    /** the sliders of all games (percent of Mania's own levels: music 0.8, effects 1.0), once the player has moved them */
    private void applyVolumes() {
        try {
            if (MenuPrefs.volumeSet(this, MenuPrefs.MUSIC_VOLUME)) nativeSetMusicVolume(Math.round(MenuPrefs.volume(this, MenuPrefs.MUSIC_VOLUME) * 0.8f));
            if (MenuPrefs.volumeSet(this, MenuPrefs.SFX_VOLUME)) nativeSetSfxVolume(MenuPrefs.volume(this, MenuPrefs.SFX_VOLUME));
        } catch (UnsatisfiedLinkError e) {
            Log.e(TAG, "mania: volume bridge missing", e);
        }
    }

    private void applyFeaturePrefs() {
        int z = Math.max(0, Math.min(2, MenuPrefs.get(this, MenuPrefs.ZOOM)));
        int loose = MenuPrefs.get(this, MenuPrefs.MANIA_LOOSE);
        try {
            if (z != appliedZoom) nativeSetZoom(MenuPrefs.MANIA_ZOOM_LINES[z]);
            nativeSetBossZoom(MenuPrefs.bossZoomAllowed(this) ? 1 : 0); // #116
            nativeSetPocket(MenuPrefs.get(this, MenuPrefs.MANIA_POCKET));
            if (loose != appliedLoose) nativeSetLooseCamera(loose);
            appliedZoom = z;
            appliedLoose = loose;
        } catch (UnsatisfiedLinkError e) {
            Log.e(TAG, "mania: engine bridge missing", e);
        }
        applyVolumes();
        ManiaFiles.prepare(this); // the zoom for the next start too
        applyPadStyle();
    }

    /** the gear (in an act) and the pause sheet's Settings: the shared settings sheet with Sonic Mania's group */
    private void openSettings(Runnable onClosed) {
        if (settingsOpen) return;
        settingsOpen = true;
        releasePads();
        if (onClosed == null) pauseEngine(true); // the gear: the game waits while the sheet is up
        GameMenuHost.settingsSheet(this, GameDef.byId("mania"), zoomHere, () -> {
            settingsOpen = false;
            applyFeaturePrefs();
            applyOrientation();
            applyFullScreen();
            if (onClosed == null) pauseEngine(false);
            else onClosed.run();
            mSurfaceView.requestFocus();
        });
    }

    private void pauseEngine(boolean pause) {
        try {
            nativeMapPause(pause); // parks / resumes the engine's loop and its sound (the level map's pause)
        } catch (UnsatisfiedLinkError ignored) {
        }
    }

    // ---------------------------------------------------------------- the controls
    private final GamePadView.Host padHost = new GamePadView.Host() {
        @Override public void setButtons(int m) {
            padMask = m;
            sendPad();
        }
        @Override public void setFastForwardHeld(boolean held) {
            ffHeld = held;
            try {
                nativeSetGameSpeed(held ? MenuPrefs.ffSpeed(ManiaActivity.this) : 1);
            } catch (UnsatisfiedLinkError ignored) {
            }
        }
        @Override public void toggleFastForward() {
            setFastForwardHeld(false);
        }
        @Override public void cycleZoom() {
            int z = (MenuPrefs.get(ManiaActivity.this, MenuPrefs.ZOOM) + 1) % 3;
            MenuPrefs.set(ManiaActivity.this, MenuPrefs.ZOOM, z);
            applyFeaturePrefs();
        }
        /** no zoom outside the Mania / Encore Mode acts (the Angel Island intros, special and bonus stages): the engine zooms acts only */
        @Override public int zoomLevels() { return zoomHere ? 3 : 1; }
        @Override public void openSettings() { ManiaActivity.this.openSettings(null); }
        @Override public void requestSkip() {
            try {
                nativeSkip();
            } catch (UnsatisfiedLinkError ignored) {
            }
        }
        @Override public boolean onStart() { return menuHost != null && menuHost.onStart(); } // our pause sheet, as Back
        @Override public boolean hasSuper() { return false; }
        /** polled by the controls (~6 Hz): the SKIP pill while the game would take a Start skip, not while our pause sheet is up */
        @Override public int state() {
            int skip = 0;
            try {
                zoomHere = nativeInLevel();
                if (!menuPaused && nativeSkipKind() != 0) skip = GamePadView.STATE_SKIPPABLE;
            } catch (UnsatisfiedLinkError ignored) {
            }
            return skip | (ffHeld ? GamePadView.STATE_FF_ACTIVE : 0) | (MenuPrefs.get(ManiaActivity.this, MenuPrefs.ZOOM) << 8)
                    | (MenuPrefs.ffSpeed(ManiaActivity.this) << 12) | (bossHeld() ? GamePadView.STATE_ZOOM_LOCKED : 0);
        }
    };

    /** #116: a boss fight holds the zoom at 1x: the zoom button is hidden */
    private static boolean bossHeld() {
        try {
            return nativeBossZoomHeld() != 0;
        } catch (UnsatisfiedLinkError e) {
            return false;
        }
    }

    private void sendPad() {
        int m = padMask, t = 0;
        if ((m & GamePadView.UP) != 0) t |= TP_UP;
        if ((m & GamePadView.DOWN) != 0) t |= TP_DOWN;
        if ((m & GamePadView.LEFT) != 0) t |= TP_LEFT;
        if ((m & GamePadView.RIGHT) != 0) t |= TP_RIGHT;
        if ((m & GamePadView.A) != 0) t |= TP_A;
        if ((m & GamePadView.B) != 0) t |= TP_B; // the second jump button: Mania's B (jumps too; back in its menus)
        if ((m & GamePadView.START) != 0) t |= TP_START;
        try {
            nativeSetTouchPad(t);
        } catch (UnsatisfiedLinkError ignored) {
        }
    }

    private void releasePads() {
        if (padPortrait != null) padPortrait.release();
        if (padLandscape != null) padLandscape.release();
        if (ffHeld) padHost.setFastForwardHeld(false);
        padMask = 0;
        sendPad();
    }

    /** a short press of one engine button (Back in Mania's menus = its B) */
    private void tapButton(int bit) {
        try {
            nativeSetTouchPad(bit);
        } catch (UnsatisfiedLinkError e) {
            return;
        }
        handler.postDelayed(this::sendPad, 80);
    }

    /** touches on the game picture: Mania Mobile's touch menus (positions relative to the picture) */
    private void sendTouch(MotionEvent e) {
        int w = Math.max(1, mSurfaceView.getWidth()), h = Math.max(1, mSurfaceView.getHeight());
        int action = e.getActionMasked();
        try {
            switch (action) {
                case MotionEvent.ACTION_MOVE:
                    for (int i = 0; i < e.getPointerCount(); i++)
                        nativeOnTouch(e.getPointerId(i), action, e.getX(i) / w, e.getY(i) / h);
                    break;
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_POINTER_UP: {
                    int i = e.getActionIndex();
                    nativeOnTouch(e.getPointerId(i), action, e.getX(i) / w, e.getY(i) / h);
                    break;
                }
                case MotionEvent.ACTION_CANCEL:
                    for (int i = 0; i < e.getPointerCount(); i++)
                        nativeOnTouch(e.getPointerId(i), MotionEvent.ACTION_UP, e.getX(i) / w, e.getY(i) / h);
                    break;
                default:
                    break;
            }
        } catch (UnsatisfiedLinkError ignored) {
        }
    }

    // ---------------------------------------------------------------- the pause sheet
    private class MenuEngine implements GameMenuHost.Engine {
        @Override public int state() {
            int s = menuPaused ? GameMenuHost.STATE_PAUSED : 0;
            boolean level = inPlay();
            if (level) {
                s |= GameMenuHost.STATE_STAGE;
                seenLevel = true;
            } else if (slotRun && seenLevel && atMenus()) {
                s |= GameMenuHost.STATE_ENDED; // game over, Exit in Mania's pause menu, the ending: back to the slots
            }
            return s;
        }
        @Override public void request(int r) {
            if (r == 1) { // resume
                menuPaused = false;
                pauseEngine(false);
                mSurfaceView.requestFocus();
            }
        }
        @Override public void pauseNow() {
            releasePads();
            menuPaused = true;
            pauseEngine(true);
        }
        @Override public String where() {
            try {
                return nativeInLevel() ? nativeSceneName() : null;
            } catch (UnsatisfiedLinkError e) {
                return null;
            }
        }
        @Override public int zoneKey() { return -1; }
        @Override public boolean zoomHere() { return zoomHere; }
        @Override public boolean liveRule(String key) { return key.equals("jumpVol") || key.equals("flightAssist") || key.equals("flightCancel"); }
        @Override public int emeralds() { return dev.awkto.sonic123.menu.Native.getInt("dev.awkto.sonic123.mania.ManiaActivity", "nativeGetEmeralds"); }
        @Override public void applyRule(String key, String id) {
            try {
                if (key.equals("jumpVol")) nativeSetJumpVolume(Integer.parseInt(id));
                else if (key.equals("flightCancel")) dev.awkto.sonic123.menu.Native.setFlag("dev.awkto.sonic123.mania.ManiaActivity", "nativeSetFlightCancel", "1".equals(id));
                else if (key.equals("flightAssist")) dev.awkto.sonic123.menu.Native.setFlag("dev.awkto.sonic123.mania.ManiaActivity", "nativeSetNoFlightAssist", "0".equals(id));
            } catch (UnsatisfiedLinkError | NumberFormatException e) {
                android.util.Log.w("sonic123", "mania rule " + key, e);
            }
        }
        /** the sliders are percent of Mania's own default levels (music 0.8, effects 1.0) */
        @Override public void applyVolume(String key, int pct) {
            try {
                if (key.equals(dev.awkto.sonic123.menu.MenuPrefs.MUSIC_VOLUME)) nativeSetMusicVolume(Math.round(pct * 0.8f));
                else if (key.equals(dev.awkto.sonic123.menu.MenuPrefs.SFX_VOLUME)) nativeSetSfxVolume(pct);
            } catch (UnsatisfiedLinkError e) {
                android.util.Log.w("sonic123", "mania volume " + key, e);
            }
        }
        @Override public boolean canRestart() { return false; } // Mania's own pause menu (Start) restarts
        @Override public boolean hasMap() {
            try {
                return nativeMapAvailable() || nativeMenuTouch(); // in the menus / on the title: every act's map
            } catch (UnsatisfiedLinkError e) {
                return false;
            }
        }
        @Override public void openMap() {
            menuPaused = false; // the map keeps the loop parked and resumes it when it closes
            handler.postDelayed(ManiaActivity.this::openMap, 50);
        }
        @Override public void openSettings(Runnable onClosed) { ManiaActivity.this.openSettings(onClosed); }
        @Override public void applySettings() {
            applyFeaturePrefs();
            applyOrientation();
            applyFullScreen();
        }
    }

    /** the swap button on the pad while the act has a buddy (Mania Mobile's play setup: the game swaps on its Y button) */
    private long swapReadAt;
    private boolean swapStyleOn = true;

    /** a swap would work: the game's own swap style is not None (it reports it on every start: a slot, or its own menus in a
     *  launcher). Only an engine that does not report it falls back to the slot's record, read live so a change in the pause
     *  Options shows at once */
    private boolean swapAllowed() {
        int engine = dev.awkto.sonic123.menu.ManiaSwap.UNKNOWN;
        try {
            engine = nativeSwapStyle();
        } catch (UnsatisfiedLinkError ignored) {
        }
        if (engine >= 0) return dev.awkto.sonic123.menu.ManiaSwap.show(true, engine, null);
        long now = SystemClock.uptimeMillis();
        if (now - swapReadAt > 400) {
            swapReadAt = now;
            try {
                int slot = getIntent().getIntExtra(GameMenuHost.EXTRA_SLOT, -1);
                dev.awkto.sonic123.menu.SlotConfig sc = dev.awkto.sonic123.menu.Slots.config(this, GameDef.byId("mania"), slot);
                swapStyleOn = dev.awkto.sonic123.menu.ManiaSwap.show(true, dev.awkto.sonic123.menu.ManiaSwap.UNKNOWN, sc.get(dev.awkto.sonic123.menu.PlayModes.SWAP));
            } catch (RuntimeException ignored) {
            }
        }
        return swapStyleOn;
    }

    private void updateSwap() {
        boolean on = false;
        try {
            on = nativeBuddy() && swapAllowed();
        } catch (UnsatisfiedLinkError ignored) {
        }
        if (on == swapShown || padPortrait == null) return;
        swapShown = on;
        Runnable swap = on ? () -> tapButton(TP_Y) : null;
        padPortrait.setSwap(swap);
        padLandscape.setSwap(swap);
    }

    private int pocketShown = -1; // -1 = no button, else the shield in it

    /** the pocket button on the pad while the setting is on, in the acts */
    private void updatePocket() {
        int held = -1;
        try {
            if (MenuPrefs.get(this, MenuPrefs.MANIA_POCKET) != 0 && nativeInLevel()) held = nativePocketHeld();
        } catch (UnsatisfiedLinkError ignored) {
        }
        if (held == pocketShown || padPortrait == null) return;
        pocketShown = held;
        Runnable use = held >= 0 ? ManiaActivity::nativeUsePocket : null;
        padPortrait.setPocket(use, held);
        padLandscape.setPocket(use, held);
    }

    /** the level map (Mania Mobile's): over everything, the engine's loop parked while it is open. In a Mania Mode act its
     *  map; in the game's menus or on its title every act's map (Mania Mobile #9), back to the menu when it closes */
    void openMap() {
        if (mapOverlay != null || settingsOpen || menuPaused) return;
        boolean inAct, browse;
        try {
            inAct = nativeMapAvailable();
            browse = !inAct && nativeMenuTouch();
        } catch (UnsatisfiedLinkError e) {
            return;
        }
        if (!inAct && !browse) return;
        releasePads();
        mapOverlay = new MapOverlayView(this, () -> {
            mapOverlay = null;
            mSurfaceView.requestFocus();
            if (mapsRun && menuHost != null) menuHost.quitToMenu(); // Extras > level maps: back to Extras
        }, browse);
        ((ViewGroup) getWindow().getDecorView()).addView(mapOverlay,
                new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        mapOverlay.requestFocus();
        mapOverlay.requestApplyInsets();
    }

    private static boolean fromGamepad(KeyEvent e) {
        int s = e.getSource();
        return (s & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD || (s & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (mapOverlay != null) { // the map: Back / Select / B close it, other keys never reach the game
            if ((k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_BUTTON_SELECT || k == KeyEvent.KEYCODE_BUTTON_B)
                    && e.getAction() == KeyEvent.ACTION_UP) mapOverlay.close();
            return true;
        }
        if (settingsOpen && k == KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(e);
        if (k == KeyEvent.KEYCODE_BUTTON_SELECT && !settingsOpen && !menuPaused) {
            if (e.getAction() == KeyEvent.ACTION_UP) openMap();
            return true;
        }
        if (k == KeyEvent.KEYCODE_BACK) {
            if (menuHost != null && (menuHost.sheetOpen() || menuPaused || pauseHere())) return menuHost.dispatchKey(e);
            if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) tapButton(TP_B); // Mania's menus: its back button
            return true;
        }
        if (menuHost != null && !settingsOpen && (k == KeyEvent.KEYCODE_BUTTON_START || k == KeyEvent.KEYCODE_ENTER) && menuHost.dispatchKey(e)) return true; // Start: our sheet, as Back
        if (menuPaused && fromGamepad(e)) return true; // the sheet is up: the game gets no buttons
        return super.dispatchKeyEvent(e);
    }

    /** where Back opens the pause sheet: in an act, and on the title / logos (the way back to Sonic Classics) */
    private boolean pauseHere() {
        try {
            if (inPlay()) return true;
            String f = nativeSceneFolder();
            return "Title".equals(f) || "Logos".equals(f);
        } catch (UnsatisfiedLinkError e) {
            return false;
        }
    }

    /** the game is at its own menus or title */
    private static boolean atMenus() {
        try {
            String f = nativeSceneFolder();
            return "Menu".equals(f) || "Title".equals(f) || "Logos".equals(f);
        } catch (UnsatisfiedLinkError e) {
            return false;
        }
    }

    @Override
    public void onBackPressed() {
        // keys go through dispatchKeyEvent; a gesture back without a key event lands here
        if (mapOverlay != null) mapOverlay.close();
        else if (menuHost != null && (menuHost.sheetOpen() || menuPaused || pauseHere())) menuHost.onBack();
        else tapButton(TP_B);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applyFullScreen();
    }

    @Override
    protected void onPause() {
        releasePads();
        super.onPause();
        if (menuHost != null) menuHost.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (root != null) {
            applyFeaturePrefs();
            applyOrientation();
            applyFullScreen();
        }
        if (menuHost != null) menuHost.onResume();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        // the engine keeps static state, so the ":mania" process ends with the game; the next start is a fresh one. The
        // engine's own Exit finishes the activity (RETRO_ANDROID_FINISH_ON_EXIT): back to the games list then.
        boolean end = isFinishing();
        // the Mania drawer entry: the engine's own Exit closes the task. The pause sheet's quit has already started its menu (a second
        // start here, from a window no longer shown, would replace the slots with the home tab or be blocked)
        if (end && !getIntent().getBooleanExtra(GameMenuHost.EXTRA_CLOSE, false)) {
            if (menuHost == null || !menuHost.hasLeft()) {
                try {
                    startActivity(new Intent(this, LauncherActivity.class).putExtra("openTab", "home")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                } catch (Exception ignored) {
                }
            }
            Thread killer = new Thread(() -> {
                try { Thread.sleep(400); } catch (InterruptedException ignored) {}
                Process.killProcess(Process.myPid());
            });
            killer.setDaemon(true);
            killer.start();
        }
        super.onDestroy();
        if (end) Process.killProcess(Process.myPid());
    }

    // ---------------------------------------------------------------- called by the engine (JNI, its thread)
    public void setPixSize(int width, int height) {
        pixWidth = width;
        pixHeight = height;
    }

    public void setLoadingIcon(byte[] waitSpinner) {
        // the engine hands over its spinner animation; the app shows a plain progress spinner instead
    }

    public void showLoadingIcon() {
        runOnUiThread(() -> { if (loading != null) loading.setVisibility(View.VISIBLE); });
    }

    public void hideLoadingIcon() {
        runOnUiThread(() -> { if (loading != null && loading.getVisibility() != View.GONE) loading.setVisibility(View.GONE); });
    }

    public void writeLog(byte[] array, int priority) {
        Log.println(priority, "RSDKv5", new String(array));
    }

    private static File resolve(byte[] path) {
        return new File(baseDir, new String(path));
    }

    /** a file of the game folder, opened for the engine: mode 'r' read, 'a' append, else write (truncated); 0 = none */
    public int getFD(byte[] file, byte mode) {
        File f = resolve(file);
        try {
            int m;
            if (mode == 'r') {
                if (!f.isFile()) return 0;
                m = ParcelFileDescriptor.MODE_READ_ONLY;
            } else {
                File parent = f.getParentFile();
                if (parent != null) parent.mkdirs();
                m = ParcelFileDescriptor.MODE_WRITE_ONLY | ParcelFileDescriptor.MODE_CREATE
                        | (mode == 'a' ? ParcelFileDescriptor.MODE_APPEND : ParcelFileDescriptor.MODE_TRUNCATE);
            }
            return ParcelFileDescriptor.open(f, m).detachFd();
        } catch (Exception e) {
            Log.w("RSDKv5", "getFD " + f + ": " + e);
            return 0;
        }
    }

    public boolean fsExists(byte[] path) {
        return resolve(path).exists();
    }

    public boolean fsIsDir(byte[] path) {
        return resolve(path).isDirectory();
    }

    /** the folders in a folder, as paths relative to the game folder */
    public String[] fsDirIter(byte[] path) {
        File[] children = resolve(path).listFiles();
        if (children == null) return new String[0];
        List<String> out = new ArrayList<>();
        String prefix = new String(path);
        for (File c : children)
            if (c.isDirectory()) out.add(prefix + "/" + c.getName());
        return out.toArray(new String[0]);
    }

    /** every file under a folder, one per call (paths relative to the game folder), then null */
    private static final HashMap<String, ArrayDeque<String>> walks = new HashMap<>();

    public String fsRecurseIter(byte[] path) {
        String key = new String(path);
        ArrayDeque<String> q = walks.get(key);
        if (q == null) {
            q = new ArrayDeque<>();
            collect(resolve(path), key, q);
            walks.put(key, q);
        }
        String next = q.poll();
        if (next == null) walks.remove(key);
        return next;
    }

    private static void collect(File dir, String rel, ArrayDeque<String> out) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File c : children) {
            String r = rel + "/" + c.getName();
            if (c.isDirectory()) collect(c, r, out);
            else out.add(r);
        }
    }
}

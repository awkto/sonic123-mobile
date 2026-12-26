// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.cd;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.Log;
import android.view.DisplayCutout;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;

import org.libsdl.app.SDLActivity;

import dev.awkto.sonic123.LauncherActivity;
import dev.awkto.sonic123.Prefs;
import dev.awkto.sonic123.games.CdMenuActivity;
import dev.awkto.sonic123.games.ClassicsCdHost;
import dev.awkto.sonic123.menu.Art;
import dev.awkto.sonic123.menu.GameDef;
import dev.awkto.sonic123.menu.GameMenuHost;
import dev.awkto.sonic123.menu.IntroStart;
import dev.awkto.sonic123.menu.MenuPrefs;
import dev.awkto.sonic123.menu.Scope;
import dev.awkto.sonic123.ui.FullScreen;
import dev.awkto.timeflash.TouchControlsView;

/**
 * Sonic CD on TimeFlash's RSDKv3 (libRetroEngineV3.so: instant time travel, its four modes, the level map, zoom, fast-forward),
 * in the ":cd" process, with the app's own controls, pause sheet and settings instead of TimeFlash's.
 *
 * What to start comes from the menu as TimeFlash's NativeStart ("continue N", "new N <mode>", "newlevel N <mode> <folder>",
 * "level N <folder>", "nosave <mode> [folder]", "intro", or empty = the classic menus), written into settings.ini with the app's
 * settings before the engine starts (CdFiles). With the menu (AppMenu=true) the engine parks its loop when the game pauses and
 * where it would go back to its title (engines/rsdkv3/RSDKv3/S123Cd.cpp); GameMenuHost shows the pause sheet and returns to the
 * slots. Portrait: the game in a 4:3 (320 x 240) band on top, the controls below; landscape: full screen with the controls
 * over it. The controls are TimeFlash's own (its TouchControlsView, built from the submodule: the dark round d-pad and the
 * coloured face buttons, A JUMP, X PAST / BACK, Y PRESENT, B FUTURE / AHEAD, labelled by the time travel mode; Classic shows
 * only JUMP), with its gear, map, zoom and fast-forward buttons. Follows the device rotation unless the setting locks it (the engine's screen width follows the surface's shape).
 */
public class CdActivity extends SDLActivity {
    private static final String TAG = "sonic123";
    public static final String EXTRA_START = "cdStart", EXTRA_PLAYER = "cdPlayer", EXTRA_CLASSIC = "cdClassic", EXTRA_OPEN_MAP = "cdOpenMap";

    // TimeFlash's bridge (engines/rsdkv3/RSDKv3/TFAndroid.cpp, TFFast.cpp)
    public static native void nativeSetTouchPad(int mask);
    public static native int nativeControlMode(); // TFGameMode, + 16 in the menus (the presentation stage list)
    public static native void nativeSetGameMode(int engineMode);
    public static native void nativeSetTransitionPool(int styleBits);
    public static native void nativeSetTransitionSpeed(int speed);
    public static native void nativeSetSoundtrack(int soundtrack);
    public static native void nativeSetSpindash(int segaCd);
    public static native void nativeSetFullscreen(int on);
    public static native void nativeSetCameraStyle(int mania);
    public static native void nativeSetJumpVolume(int percent);
    public static native void nativeSetJumpSound(int sound);
    public static native void nativeSetFlightCancel(int on); // #87: 1 = Down + Jump drops the Tails you play out of flight
    public static native void nativeSetMusicVolume(int percent); // 0-100, live (TimeFlash wave 2)
    public static native void nativeSetSfxVolume(int percent);
    public static native void nativeSetFastForwardSpeed(int speed);
    public static native void nativeSetSkipActEnd(int on);
    public static native int nativeSkipKind(); // what the SKIP pill would skip now (TimeFlash TF_SKIP_*: 1 act end, 2 title card, 3 video, 4 credits)
    public static native void nativeSkip();    // skip it: the game's own Start skip (never a pause), or run through the title card
    public static native void nativeSetZoom(int level);
    public static native void nativeSetBossZoom(int allow); // #116: 1 zoom stays in boss fights, 0 (the app's default) the view is held at the default level for the fight
    public static native int nativeBossZoomHeld();          // #116: 1 while a boss fight holds the view (the zoom button hides)
    public static native void nativeBackKey(boolean mayQuit);
    // the game's own pause menu, for the launcher's three-page pause (TFPause.cpp)
    public static native void nativePauseInfo(int[] out);
    public static native void nativePauseSelect(int button); // 0 continue, 1 restart, 2 exit
    public static native void nativeSetPausePanel(int on);   // 0: the app draws the pause screen, the game's list is hidden
    public static native void nativeQuit();
    // the app's menu (S123Cd.cpp)
    public static native int nativeMenuState();
    public static native void nativeMenuRequest(int request); // 1 resume, 2 restart the act, 3 map, 4 pause now, 5 leaving
    public static native int nativeMenuInfo(int what);
    public static native void nativeSetScreenWidth(int width);

    /** TimeFlash's touch bits (TimeFlash.hpp TF_TOUCH_*) */
    private static final int TF_UP = 1, TF_DOWN = 2, TF_LEFT = 4, TF_RIGHT = 8, TF_JUMP = 16, TF_START = 32, TF_PAST = 64,
            TF_FUTURE = 128, TF_PRESENT = 256, TF_FF = 512;

    static final int PORTRAIT_GAME_WIDTH = 320;
    private TouchControlsView padPortrait, padLandscape;
    private GameMenuHost menuHost;
    /**
     * True in the Sonic CD launcher (not the Classics CD card): the pause is TimeFlash's three-page one (library PauseOverlay,
     * its Options and Sound pages write the launcher's own prefs, menu.cd) over the game's own pause logic; the card keeps
     * Classics' pause sheet. Per process (":cd"), read by ClassicsCdHost.usesLibraryPause().
     */
    public static volatile boolean libraryPause;
    private boolean libPause, returning, panelOff;
    private dev.awkto.timeflash.LibraryPause lib;
    private View pauseView;
    private final int[] pauseInfo = new int[9];
    private String lMode, lTrans, lSpeed, lOst, lSpin, lCam, lJs;
    private int lJv, lMv, lSv, lFF, lZoom;
    private boolean lSkip;
    private MapOverlayView mapOverlay;
    private GameRoot root;
    private boolean portraitLayout, layoutKnown, restored, settingsOpen;
    private int lastWidth = -1;
    private Art art;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int appliedZoom, appliedFF, appliedSkip, appliedTrans, appliedSpeed, appliedOst, appliedSpin, appliedCam, appliedJump, appliedJumpVol;

    @Override
    protected String[] getLibraries() {
        // the last one is the library with SDL_main
        return new String[] { "c++_shared", "SDL2", "RetroEngineV3" };
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        restored = savedInstanceState != null;
        Scope.setProcess(getIntent().getStringExtra(GameMenuHost.EXTRA_SCOPE)); // the launcher's own game folder (CdFiles.dir), else the app's
        if (!CdFiles.hasData(this)) {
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
        SDLActivity.sonic123SetFullscreenAllowed(FullScreen.on(this));
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);

        Intent in = getIntent();
        String start = in.getStringExtra(EXTRA_START);
        if (start == null) start = "";
        boolean classic = in.getBooleanExtra(EXTRA_CLASSIC, false);
        if (restored) start = continueForm(start); // recreated by the system: the same game again, not started over
        boolean introTap = false; // the launcher's intro: the app's overlay takes the taps, no library pause (S123Cd.cpp)
        for (String a : GameMenuHost.arguments(this)) introTap |= IntroStart.isTapArg(a);
        libPause = !classic && !introTap && ClassicsCdHost.SCOPE.equals(in.getStringExtra(GameMenuHost.EXTRA_SCOPE));
        libraryPause = libPause;
        // the launcher: the game's own pause menu runs (AppMenu off) and the library pause screen is drawn over it
        boolean appMenu = !classic && !libPause && in.getStringExtra(GameMenuHost.EXTRA_GAME) != null;
        int o = Prefs.orientation(this);
        boolean portraitStart = o == 1 || (o == 0 && getResources().getConfiguration().orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE);
        CdFiles.prepare(this, start, in.getIntExtra(EXTRA_PLAYER, 0), appMenu, classic, portraitStart ? PORTRAIT_GAME_WIDTH : 424,
                GameMenuHost.arguments(this));
        rememberApplied();
        // test aid (adb as root only: the activity is not exported): TimeFlash's test harness variables for this run, e.g.
        // --es s123testenv "RSDK_INPUT=<file>" to spawn the ending's FadeScreen (engines/timeflash tests/check_ending.sh)
        String testEnv = in.getStringExtra("s123testenv");
        if (testEnv != null && !restored)
            for (String kv : testEnv.split(";")) {
                int eq = kv.indexOf('=');
                if (eq <= 0) continue;
                try {
                    android.system.Os.setenv(kv.substring(0, eq), kv.substring(eq + 1), true);
                } catch (Exception e) {
                    Log.w(TAG, "cd: test env", e);
                }
            }

        super.onCreate(savedInstanceState);
        if (SDLActivity.mBrokenLibraries) return;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        art = new Art(this);
        buildLayout();
        if (in.getBooleanExtra(EXTRA_OPEN_MAP, false) && !restored) autoOpenMap(0);
    }

    /** "new N mode" -> "continue N", "newlevel N mode folder" -> "level N folder" */
    static String continueForm(String start) {
        String[] p = start == null ? new String[0] : start.trim().split("\\s+");
        if (p.length >= 2 && p[0].equals("new")) return "continue " + p[1];
        if (p.length >= 4 && p[0].equals("newlevel")) return "level " + p[1] + " " + p[3];
        return start == null ? "" : start;
    }

    private void rememberApplied() {
        if (libPause) {
            rememberLib();
            return;
        }
        appliedZoom = MenuPrefs.get(this, MenuPrefs.ZOOM);
        appliedFF = MenuPrefs.ffSpeed(this);
        appliedSkip = MenuPrefs.get(this, MenuPrefs.SKIP);
        appliedTrans = MenuPrefs.cdTransitions(this);
        appliedSpeed = MenuPrefs.get(this, MenuPrefs.CD_SPEED);
        appliedOst = MenuPrefs.get(this, MenuPrefs.CD_SOUNDTRACK);
        appliedSpin = MenuPrefs.get(this, MenuPrefs.CD_SPINDASH);
        appliedCam = MenuPrefs.get(this, MenuPrefs.CD_CAMERA);
        appliedJump = MenuPrefs.get(this, MenuPrefs.CD_JUMP);
        appliedJumpVol = MenuPrefs.get(this, MenuPrefs.CD_JUMP_VOLUME);
    }

    /** #116: "Allow zoom out in boss fights" to the engine */
    private void applyBossZoom() {
        try {
            nativeSetBossZoom(MenuPrefs.bossZoomAllowed(this) ? 1 : 0);
        } catch (UnsatisfiedLinkError ignored) {
        }
    }

    private boolean bossHeld; // a boss fight holds the zoom: the zoom button is hidden
    /** #116: the zoom button follows the boss fight (the engine holds the view at the default level for it) */
    private final Runnable bossPoller = new Runnable() {
        @Override public void run() {
            try {
                boolean held = nativeBossZoomHeld() != 0;
                if (held != bossHeld) {
                    bossHeld = held;
                    applyPadStyle();
                }
            } catch (UnsatisfiedLinkError e) {
                return;
            }
            handler.postDelayed(this, 200);
        }
    };

    /** the settings changed in a settings sheet (or in the menu while the game was in the background), applied live */
    private void applyFeaturePrefs() {
        applyBossZoom();
        if (libPause) {
            applyLibPrefs();
            return;
        }
        try {
            int z = MenuPrefs.get(this, MenuPrefs.ZOOM);
            if (z != appliedZoom) nativeSetZoom(z);
            int ff = MenuPrefs.ffSpeed(this);
            if (ff != appliedFF) nativeSetFastForwardSpeed(ff);
            int sk = MenuPrefs.get(this, MenuPrefs.SKIP);
            if (sk != appliedSkip) nativeSetSkipActEnd(sk != 0 ? 1 : 0);
            int tr = MenuPrefs.cdTransitions(this);
            if (tr != appliedTrans) nativeSetTransitionPool(MenuPrefs.cdTransitionEngineMask(this));
            int sp = MenuPrefs.get(this, MenuPrefs.CD_SPEED);
            if (sp != appliedSpeed) nativeSetTransitionSpeed(MenuPrefs.CD_SPEED_ENGINE[sp]);
            int st = MenuPrefs.get(this, MenuPrefs.CD_SOUNDTRACK);
            if (st != appliedOst) nativeSetSoundtrack(st);
            int sd = MenuPrefs.get(this, MenuPrefs.CD_SPINDASH);
            if (sd != appliedSpin) nativeSetSpindash(sd);
            int cam = MenuPrefs.get(this, MenuPrefs.CD_CAMERA);
            if (cam != appliedCam) nativeSetCameraStyle(cam);
            int js = MenuPrefs.get(this, MenuPrefs.CD_JUMP);
            if (js != appliedJump) nativeSetJumpSound(js);
            applyVolumes();
            int jv = MenuPrefs.get(this, MenuPrefs.CD_JUMP_VOLUME);
            if (jv != appliedJumpVol) nativeSetJumpVolume(MenuPrefs.CD_JUMP_VOLUMES[jv]);
        } catch (UnsatisfiedLinkError e) {
            Log.e(TAG, "cd: engine bridge missing", e);
        }
        rememberApplied();
        applyPadStyle();
    }

    // ---- the launcher's own settings (the library's Prefs, file menu.cd): what its Options and Sound pages change
    private void rememberLib() {
        lMode = dev.awkto.timeflash.Prefs.mode(this);
        lTrans = dev.awkto.timeflash.Prefs.transition(this);
        lSpeed = dev.awkto.timeflash.Prefs.transitionSpeed(this);
        lOst = dev.awkto.timeflash.Prefs.soundtrack(this);
        lSpin = dev.awkto.timeflash.Prefs.spindash(this);
        lCam = dev.awkto.timeflash.Prefs.camera(this);
        lJs = dev.awkto.timeflash.Prefs.jumpSound(this);
        lJv = dev.awkto.timeflash.Prefs.jumpVolume(this);
        lMv = dev.awkto.timeflash.Prefs.musicVolume(this);
        lSv = dev.awkto.timeflash.Prefs.sfxVolume(this);
        lFF = dev.awkto.timeflash.Prefs.ffSpeed(this);
        lZoom = dev.awkto.timeflash.Prefs.zoom(this);
        lSkip = dev.awkto.timeflash.Prefs.skipActEnd(this);
    }

    /** as TimeFlash's GameActivity.applyPrefs: only what changed, live */
    private void applyLibPrefs() {
        try {
            String m = dev.awkto.timeflash.Prefs.mode(this), t = dev.awkto.timeflash.Prefs.transition(this);
            String sp = dev.awkto.timeflash.Prefs.transitionSpeed(this), st = dev.awkto.timeflash.Prefs.soundtrack(this);
            String sd = dev.awkto.timeflash.Prefs.spindash(this), cam = dev.awkto.timeflash.Prefs.camera(this);
            String js = dev.awkto.timeflash.Prefs.jumpSound(this);
            if (!m.equals(lMode)) nativeSetGameMode(dev.awkto.timeflash.Prefs.modeEngineId(m));
            if (!t.equals(lTrans)) nativeSetTransitionPool(dev.awkto.timeflash.Prefs.transitionMask(t));
            if (!sp.equals(lSpeed)) nativeSetTransitionSpeed(dev.awkto.timeflash.Prefs.speedEngineId(sp));
            if (!st.equals(lOst)) nativeSetSoundtrack("us".equals(st) ? 1 : 0);
            if (!sd.equals(lSpin)) nativeSetSpindash("classic".equals(sd) ? 1 : 0);
            if (!cam.equals(lCam)) nativeSetCameraStyle("mania".equals(cam) ? 1 : 0);
            if (!js.equals(lJs)) nativeSetJumpSound(dev.awkto.timeflash.Prefs.jumpSoundEngineId(js));
            int jv = dev.awkto.timeflash.Prefs.jumpVolume(this), mv = dev.awkto.timeflash.Prefs.musicVolume(this);
            int sv = dev.awkto.timeflash.Prefs.sfxVolume(this), ff = dev.awkto.timeflash.Prefs.ffSpeed(this);
            int z = dev.awkto.timeflash.Prefs.zoom(this);
            boolean skip = dev.awkto.timeflash.Prefs.skipActEnd(this);
            if (jv != lJv) nativeSetJumpVolume(jv);
            if (mv != lMv) nativeSetMusicVolume(mv);
            if (sv != lSv) nativeSetSfxVolume(sv);
            if (ff != lFF) nativeSetFastForwardSpeed(ff);
            if (z != lZoom) nativeSetZoom(z);
            if (skip != lSkip) nativeSetSkipActEnd(skip ? 1 : 0);
        } catch (UnsatisfiedLinkError e) {
            Log.e(TAG, "cd: engine bridge missing", e);
        }
        rememberLib();
        applyPadStyle();
    }

    /** the sliders of all games (music / SFX volume, percent): only once the player has moved them */
    private void applyVolumes() {
        try {
            if (MenuPrefs.volumeSet(this, MenuPrefs.MUSIC_VOLUME)) nativeSetMusicVolume(MenuPrefs.volume(this, MenuPrefs.MUSIC_VOLUME));
            if (MenuPrefs.volumeSet(this, MenuPrefs.SFX_VOLUME)) nativeSetSfxVolume(MenuPrefs.volume(this, MenuPrefs.SFX_VOLUME));
        } catch (UnsatisfiedLinkError e) {
            Log.e(TAG, "cd: volume bridge missing", e);
        }
    }

    private boolean touchOff; // the "Touch controls" setting: no pad at all

    /** the card follows the shared setting, the launcher its own Options page (ON SCREEN: off) */
    private void applyTouch() {
        boolean o = libPause ? "off".equals(dev.awkto.timeflash.Prefs.controls(this)) : MenuPrefs.get(this, MenuPrefs.TOUCH) == 0;
        if (o == touchOff) return;
        touchOff = o;
        if (layoutKnown) setPortrait(portraitLayout);
        if (root != null) root.requestLayout();
    }

    private void applyPadStyle() {
        applyTouch();
        if (padPortrait != null) padPortrait.reloadPrefs();
        if (padLandscape != null) padLandscape.reloadPrefs();
        int z = libPause ? dev.awkto.timeflash.Prefs.zoom(this) : MenuPrefs.get(this, MenuPrefs.ZOOM);
        Runnable cycle = bossHeld ? null : this::cycleZoom; // #116: no button while a boss fight holds the zoom
        if (padPortrait != null) padPortrait.setZoom(z, cycle);
        if (padLandscape != null) padLandscape.setZoom(z, cycle);
    }

    private void applyOrientation() {
        int o = Prefs.orientation(this);
        setRequestedOrientation(o == 1 ? ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
                : o == 2 ? ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR);
    }

    private void applyFullScreen() {
        boolean fs = FullScreen.on(this);
        FullScreen.apply(this);
        try {
            nativeSetFullscreen(fs ? 1 : 0);
        } catch (UnsatisfiedLinkError ignored) {
        }
        if (root != null) root.requestLayout();
    }

    // ---------------------------------------------------------------- layout (as RsdkActivity's)
    private class GameRoot extends FrameLayout {
        final android.graphics.Rect safe = new android.graphics.Rect();
        private int cutoutTop;
        private WindowInsets last;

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
            for (int i = extraFrom(); i < getChildCount(); i++) getChildAt(i).dispatchApplyWindowInsets(in);
            return in;
        }

        private void updateSafe(boolean portrait) {
            if (SDLActivity.sonic123IsFullscreenAllowed()) safe.set(0, portrait ? cutoutTop : 0, 0, 0);
            else safe.set(FullScreen.safe(last, false));
        }

        @Override
        protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws), h = MeasureSpec.getSize(hs);
            setMeasuredDimension(w, h);
            boolean portrait = h > w;
            updateSafe(portrait);
            int iw = Math.max(1, w - safe.left - safe.right), ih = Math.max(1, h - safe.top - safe.bottom);
            View game = getChildAt(0), pad = getChildAt(1), over = getChildAt(2);
            int full = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), fullH = MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY);
            int inner = MeasureSpec.makeMeasureSpec(iw, MeasureSpec.EXACTLY), innerH = MeasureSpec.makeMeasureSpec(ih, MeasureSpec.EXACTLY);
            int none = MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY);
            int gw, gh;
            if (portrait) {
                int band = Math.min(iw * 240 / PORTRAIT_GAME_WIDTH, ih * 55 / 100);
                game.measure(inner, MeasureSpec.makeMeasureSpec(band, MeasureSpec.EXACTLY));
                pad.measure(inner, MeasureSpec.makeMeasureSpec(ih - band, MeasureSpec.EXACTLY));
                over.measure(none, none);
                gw = iw;
                gh = band;
            } else {
                game.measure(inner, innerH);
                pad.measure(none, none);
                over.measure(inner, innerH);
                gw = iw;
                gh = ih;
            }
            if (pauseView != null) { // the launcher's pause: the controls' place under the game, the left half in landscape
                if (portrait) pauseView.measure(inner, MeasureSpec.makeMeasureSpec(ih - gh, MeasureSpec.EXACTLY));
                else pauseView.measure(MeasureSpec.makeMeasureSpec(iw * 52 / 100, MeasureSpec.EXACTLY), innerH);
            }
            for (int i = extraFrom(); i < getChildCount(); i++) getChildAt(i).measure(full, fullH);
            if (portrait != portraitLayout || !layoutKnown) setPortrait(portrait);
            screenWidthFor(portrait, gw, gh);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            View game = getChildAt(0), pad = getChildAt(1), over = getChildAt(2);
            int x = safe.left, y = safe.top;
            if (portraitLayout) {
                if (touchOff && pauseView == null) y += pad.getMeasuredHeight() / 2; // no controls: the picture in the middle
                game.layout(x, y, x + game.getMeasuredWidth(), y + game.getMeasuredHeight());
                int py = y + game.getMeasuredHeight();
                pad.layout(x, py, x + pad.getMeasuredWidth(), py + pad.getMeasuredHeight());
                over.layout(0, 0, 0, 0);
            } else {
                game.layout(x, y, x + game.getMeasuredWidth(), y + game.getMeasuredHeight());
                pad.layout(0, 0, 0, 0);
                over.layout(x, y, x + over.getMeasuredWidth(), y + over.getMeasuredHeight());
            }
            if (pauseView != null) {
                if (portraitLayout) {
                    int py = y + game.getMeasuredHeight();
                    pauseView.layout(x, py, x + pauseView.getMeasuredWidth(), py + pauseView.getMeasuredHeight());
                } else {
                    pauseView.layout(x, y, x + pauseView.getMeasuredWidth(), y + pauseView.getMeasuredHeight());
                }
            }
            for (int i = extraFrom(); i < getChildCount(); i++) getChildAt(i).layout(0, 0, r - l, b - t);
        }

        private int extraFrom() { return pauseView != null ? 4 : 3; }
    }

    /** the engine's screen width for the game surface's shape: 320 (4:3) in portrait, up to 424 (TimeFlash's wide) in landscape */
    private void screenWidthFor(boolean portrait, int w, int h) {
        int width = portrait || h <= 0 ? PORTRAIT_GAME_WIDTH : Math.max(PORTRAIT_GAME_WIDTH, Math.min(424, (240 * w / h) & ~1));
        if (width == lastWidth) return;
        lastWidth = width;
        try {
            nativeSetScreenWidth(width);
        } catch (UnsatisfiedLinkError ignored) {
        }
    }

    private void setPortrait(boolean portrait) {
        portraitLayout = portrait;
        layoutKnown = true;
        if (padPortrait != null) {
            padPortrait.release();
            padPortrait.setVisibility(portrait && !touchOff && !GameMenuHost.introTap ? View.VISIBLE : View.GONE); // no pad in the launcher intro
        }
        if (padLandscape != null) {
            padLandscape.release();
            padLandscape.setVisibility(portrait || touchOff || GameMenuHost.introTap ? View.GONE : View.VISIBLE);
        }
    }

    private void buildLayout() {
        ViewGroup sdl = mLayout;
        root = new GameRoot(this);
        root.setBackgroundColor(0xFF000000);
        setContentView(root);
        root.addView(sdl);
        TouchControlsView.setEmbed(padHost);
        padPortrait = new TouchControlsView(this, false, this::gear);
        root.addView(padPortrait);
        padLandscape = new TouchControlsView(this, true, this::gear);
        root.addView(padLandscape);
        padPortrait.setOpenMap(this::openMap);
        padLandscape.setOpenMap(this::openMap);
        applyPadStyle();
        if (mSurface != null) mSurface.requestFocus();
        if (libPause) {
            lib = new dev.awkto.timeflash.LibraryPause(this, libActions());
            pauseView = lib.view();
            root.addView(pauseView); // placed by GameRoot: under the game in portrait, the left half in landscape
        } else {
            menuHost = GameMenuHost.attach(this, mSurface, new MenuEngine());
            if (GameMenuHost.introTap) { // the launcher's intro: no pad (setPortrait keeps it hidden)
                padPortrait.setVisibility(View.GONE);
                padLandscape.setVisibility(View.GONE);
            }
        }
    }

    /** the gear: the launcher opens the pause (its Options page is the settings), the card the settings sheet */
    private void gear() {
        if (libPause) pressStart();
        else openSettings(null);
    }

    /** a tap on the game's own Start: opens its pause menu, which the library pause screen then shows */
    private void pressStart() {
        try {
            nativeSetTouchPad(TF_START);
            handler.postDelayed(() -> {
                try {
                    nativeSetTouchPad(0);
                } catch (UnsatisfiedLinkError ignored) {
                }
            }, 120);
        } catch (UnsatisfiedLinkError ignored) {
        }
    }

    private dev.awkto.timeflash.LibraryPause.Actions libActions() {
        return new dev.awkto.timeflash.LibraryPause.Actions() {
            @Override public void pick(int b) {
                try {
                    nativePauseSelect(b);
                } catch (UnsatisfiedLinkError e) {
                    Log.e(TAG, "cd: pause bridge missing", e);
                }
            }
            @Override public boolean hasMap() {
                try { return MapNative.nativeInStage(); } catch (UnsatisfiedLinkError e) { return false; }
            }
            @Override public void map() { openMap(); }
            @Override public void apply() { applyLibPrefs(); }
        };
    }

    /** polled on the UI thread while the activity is resumed: the game's pause menu -> the library pause screen */
    private final Runnable pausePoller = new Runnable() {
        @Override public void run() {
            try {
                if (!panelOff) {
                    nativeSetPausePanel(0);
                    panelOff = true;
                }
                nativePauseInfo(pauseInfo);
                if (lib != null && mapOverlay == null) {
                    boolean was = lib.visible();
                    lib.update(pauseInfo);
                    if (was && !lib.visible() && mSurface != null) mSurface.requestFocus(); // closed: keys go to the game again
                }
            } catch (UnsatisfiedLinkError e) {
                return;
            }
            handler.postDelayed(this, 100);
        }
    };

    /** the launcher's game ends (Exit in the pause, the game's own quit): back to the launcher's menu, as the card's sheet does */
    @Override
    public void finish() {
        if (libPause && !returning && !SDLActivity.mBrokenLibraries) {
            returning = true;
            try {
                startActivity(new Intent().setComponent(new android.content.ComponentName(getPackageName(), CdMenuActivity.class.getName()))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            } catch (Exception e) {
                Log.w(TAG, "cd: menu", e);
            }
        }
        super.finish();
    }

    // ---------------------------------------------------------------- the controls
    /** TimeFlash's controls: the engine's play mode and touch bits (TimeFlash.hpp TF_TOUCH_*, the same bits), the app's settings */
    private final TouchControlsView.Embed padHost = new TouchControlsView.Embed() {
        @Override public int opacity(Context c) { return Math.round(Prefs.OPACITIES[Prefs.controlOpacity(c)] * 100); }
        @Override public boolean haptics(Context c) { return Prefs.haptics(c); }
        @Override public int ffSpeed(Context c) { return libPause ? dev.awkto.timeflash.Prefs.ffSpeed(c) : MenuPrefs.ffSpeed(c); }
        @Override public boolean onStart() { return menuHost != null && menuHost.onStart(); }
        /** the SKIP pill (polled ~4 Hz by the controls): hidden while the app's pause sheet has the parked loop */
        @Override public int skipKind() {
            if ((nativeMenuState() & 3) != 0) return 0; // paused / ended (S123Cd.cpp)
            int k = nativeSkipKind();
            if (k == 1 && MenuPrefs.get(CdActivity.this, MenuPrefs.SKIP) == 2) { // Skip end of act: Automatic
                nativeSkip();
                return 0;
            }
            return k;
        }
        @Override public void skip() { nativeSkip(); }
    };

    /** the zoom button on the controls: the next of the three levels, at once and for the next start */
    private void cycleZoom() {
        int z = ((libPause ? dev.awkto.timeflash.Prefs.zoom(this) : MenuPrefs.get(this, MenuPrefs.ZOOM)) + 1) % 3;
        if (libPause) dev.awkto.timeflash.Prefs.set(this, "zoom", String.valueOf(z));
        else MenuPrefs.set(this, MenuPrefs.ZOOM, z);
        try {
            nativeSetZoom(z);
        } catch (UnsatisfiedLinkError ignored) {
        }
        appliedZoom = z;
        lZoom = z;
        applyPadStyle();
    }

    private void releasePads() {
        if (padPortrait != null) padPortrait.release();
        if (padLandscape != null) padLandscape.release();
        try {
            nativeSetTouchPad(0);
        } catch (UnsatisfiedLinkError ignored) {
        }
    }

    // ---------------------------------------------------------------- the menu's pause sheet, slots and settings
    private class MenuEngine implements GameMenuHost.Engine {
        @Override public int state() { return nativeMenuState(); }
        @Override public void request(int r) { nativeMenuRequest(r); }
        @Override public void pauseNow() { nativeMenuRequest(4); }
        @Override public String where() {
            int zone = nativeMenuInfo(10), act = nativeMenuInfo(11);
            if (zone >= 0 && zone < 7) return GameDef.CD_ZONES[zone] + " " + act;
            return nativeMenuInfo(5) == 2 ? "Special Stage" : null;
        }
        @Override public int zoneKey() { return nativeMenuInfo(10); }
        @Override public boolean canRestart() { return nativeMenuInfo(2) > 1 && nativeMenuInfo(5) == 1; }
        @Override public boolean hasMap() {
            try { return MapNative.nativeInStage(); } catch (UnsatisfiedLinkError e) { return false; }
        }
        @Override public void openMap() {
            nativeMenuRequest(3); // the loop stays parked; the map resumes it when it closes
            handler.postDelayed(CdActivity.this::openMap, 50);
        }
        @Override public void openSettings(Runnable onClosed) { CdActivity.this.openSettings(onClosed); }
        @Override public void applySettings() {
            applyFeaturePrefs();
            applyOrientation();
            applyFullScreen();
        }
        @Override public int info(int what) { return nativeMenuInfo(what); }
        /** the launcher intro (NativeStart "intro 2"): 1 the title waits for a button, 0 the logos or the title's animation run */
        @Override public int introIdle() { return nativeMenuInfo(20); }
        @Override public void introSkip() { nativeMenuRequest(6); }
        @Override public void leaving() { nativeMenuRequest(5); }
        @Override public int emeralds() { int m = nativeMenuInfo(15); return m < 0 ? -1 : m; } // the time stones, bit 0 = stone 1
        @Override public boolean liveRule(String key) {
            return key.equals("soundtrack") || key.equals("jumpVol") || key.equals("jumpSound") || key.equals("spinStyle") || key.equals("flightCancel");
        }
        @Override public void applyRule(String key, String id) {
            try {
                if (key.equals("soundtrack")) nativeSetSoundtrack("us".equals(id) ? 1 : 0);
                else if (key.equals("spinStyle")) nativeSetSpindash("classic".equals(id) ? 1 : 0); // 1 = Classic (Sega CD), 0 = Modern
                else if (key.equals("flightCancel")) nativeSetFlightCancel("1".equals(id) ? 1 : 0);
                else if (key.equals("jumpVol")) nativeSetJumpVolume(Integer.parseInt(id));
                else if (key.equals("jumpSound")) nativeSetJumpSound(java.util.Arrays.asList(MenuPrefs.CD_JUMP_IDS).indexOf(id));
            } catch (UnsatisfiedLinkError | NumberFormatException e) {
                Log.e(TAG, "cd: rule " + key, e);
            }
        }
        @Override public void applyVolume(String key, int pct) { applyVolumes(); }
    }

    /** the gear and the pause sheet's Settings: the shared settings sheet (with Sonic CD's groups) over the paused game */
    private void openSettings(Runnable onClosed) {
        if (settingsOpen) return;
        settingsOpen = true;
        releasePads();
        if (onClosed == null) pauseNativeThread();
        GameMenuHost.settingsSheet(this, GameDef.byId("cd"), () -> {
            settingsOpen = false;
            applyFeaturePrefs();
            applyOrientation();
            applyFullScreen();
            if (onClosed == null) resumeNativeThread();
            else onClosed.run();
            if (mSurface != null) mSurface.requestFocus();
        });
    }

    /** the level map (TimeFlash's): over everything; the engine loop parks while it is open. Only inside a zone. */
    void openMap() {
        if (mapOverlay != null || settingsOpen) return;
        try {
            if (!MapNative.nativeInStage()) return;
        } catch (UnsatisfiedLinkError e) {
            return;
        }
        releasePads();
        mapOverlay = new MapOverlayView(this, () -> {
            mapOverlay = null;
            if (mSurface != null) mSurface.requestFocus();
        });
        ((ViewGroup) getWindow().getDecorView()).addView(mapOverlay,
                new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        mapOverlay.requestFocus();
        mapOverlay.requestApplyInsets();
    }

    /** Extras > Sonic CD level maps: the map opens as soon as the act runs */
    private void autoOpenMap(int tries) {
        handler.postDelayed(() -> {
            if (isFinishing() || mapOverlay != null) return;
            boolean in = false;
            try {
                in = MapNative.nativeInStage() && (nativeMenuState() & GameMenuHost.STATE_STAGE) != 0;
            } catch (UnsatisfiedLinkError ignored) {
            }
            if (in) handler.postDelayed(this::openMap, 1200); // the title card first
            else if (tries < 120) autoOpenMap(tries + 1);
        }, 500);
    }

    /** #36 (TimeFlash): the in-game title's Settings > Open settings (classic menus; engine thread, JNI) */
    public void tfOpenSettings() {
        runOnUiThread(() -> openSettings(null));
    }

    /** TimeFlash's Extras > Classic menus switch (engine thread, JNI): nothing to remember here */
    public void tfSetClassicMenus(boolean on) {}

    private static boolean fromGamepad(KeyEvent e) {
        int s = e.getSource();
        return (s & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD || (s & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (mapOverlay != null) { // the map is open: Back / Select / B close it (or its menu), other keys never reach the game
            if ((k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_BUTTON_SELECT || k == KeyEvent.KEYCODE_BUTTON_B) && e.getAction() == KeyEvent.ACTION_UP) {
                if (mapOverlay.isMenuOpen()) mapOverlay.closeMenu();
                else mapOverlay.close();
            }
            return true;
        }
        if (!settingsOpen && k == KeyEvent.KEYCODE_BUTTON_SELECT) {
            if (e.getAction() == KeyEvent.ACTION_UP) openMap();
            return true;
        }
        if (settingsOpen && k == KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(e);
        if (libPause && (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_BUTTON_START) && lib != null) {
            // the library pause: Back is one page back (Pause: resume); with it closed Back opens it, Start is the game's own
            if (k == KeyEvent.KEYCODE_BACK) {
                if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled() && !lib.back()) pressStart();
                return true;
            }
        }
        if (menuHost != null && menuHost.dispatchKey(e)) return true; // Back opens / closes the pause sheet
        if (menuHost == null && k == KeyEvent.KEYCODE_BACK) { // the classic menus: back in the menus, quit on the title
            if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) {
                try {
                    nativeBackKey(!fromGamepad(e));
                } catch (UnsatisfiedLinkError ex) {
                    finish();
                }
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override
    public void setOrientationBis(int w, int h, boolean resizable, String hint) {
        // the engine asks for landscape (SDL_HINT_ORIENTATIONS); the orientation is ours (the menu's setting)
    }

    /** called by the engine through JNI (InitUserdata): the game folder, with a trailing slash */
    public String getBasePath() {
        return CdFiles.dir(this).getAbsolutePath() + "/";
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(pausePoller);
        handler.removeCallbacks(bossPoller);
        releasePads();
        if (menuHost != null && !isFinishing()) {
            try {
                nativeMenuRequest(4); // leaving the app pauses the game: the pause sheet is there on return
            } catch (UnsatisfiedLinkError ignored) {
            }
        }
        super.onPause();
        if (mHasMultiWindow) pauseNativeThread();
        if (menuHost != null) menuHost.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (padPortrait != null) {
            applyFeaturePrefs();
            applyOrientation();
            applyFullScreen();
        }
        if (mHasMultiWindow || settingsOpen) {
            if (settingsOpen) pauseNativeThread();
            else resumeNativeThread();
        }
        if (menuHost != null) menuHost.onResume();
        handler.removeCallbacks(bossPoller);
        handler.postDelayed(bossPoller, 200); // #116
        if (libPause) {
            handler.removeCallbacks(pausePoller);
            handler.postDelayed(pausePoller, 100);
            if (lib != null) lib.refresh();
        }
    }

    @Override
    protected void onDestroy() {
        // the engine keeps static state, so the ":cd" process ends with the game; the next start is a fresh one
        boolean end = isFinishing() && !SDLActivity.mBrokenLibraries;
        if (end) {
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
}

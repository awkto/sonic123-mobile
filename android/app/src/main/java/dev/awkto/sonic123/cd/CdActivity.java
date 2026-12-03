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
import dev.awkto.sonic123.menu.Art;
import dev.awkto.sonic123.menu.GameDef;
import dev.awkto.sonic123.menu.GameMenuHost;
import dev.awkto.sonic123.menu.MenuPrefs;
import dev.awkto.sonic123.ui.FullScreen;
import dev.awkto.sonic123.ui.GamePadView;

/**
 * Sonic CD on TimeFlash's RSDKv3 (libRetroEngineV3.so: instant time travel, its four modes, the level map, zoom, fast-forward),
 * in the ":cd" process, with the app's own controls, pause sheet and settings instead of TimeFlash's.
 *
 * What to start comes from the menu as TimeFlash's NativeStart ("continue N", "new N <mode>", "newlevel N <mode> <folder>",
 * "level N <folder>", "nosave <mode> [folder]", "intro", or empty = the classic menus), written into settings.ini with the app's
 * settings before the engine starts (CdFiles). With the menu (AppMenu=true) the engine parks its loop when the game pauses and
 * where it would go back to its title (engines/rsdkv3/RSDKv3/S123Cd.cpp); GameMenuHost shows the pause sheet and returns to the
 * slots. Portrait: the game in a 4:3 (320 x 240) band on top, the controls below; landscape: full screen with the controls
 * over it. Follows the device rotation unless the setting locks it (the engine's screen width follows the surface's shape).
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
    public static native void nativeSetFastForwardSpeed(int speed);
    public static native void nativeSetSkipActEnd(int on);
    public static native void nativeSetZoom(int level);
    public static native void nativeBackKey(boolean mayQuit);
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
    private GamePadView padPortrait, padLandscape;
    private GameMenuHost menuHost;
    private MapOverlayView mapOverlay;
    private GameRoot root;
    private boolean portraitLayout, layoutKnown, restored, settingsOpen;
    private int padMask;
    private volatile boolean ffHeld;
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
        boolean appMenu = !classic && in.getStringExtra(GameMenuHost.EXTRA_GAME) != null;
        int o = Prefs.orientation(this);
        boolean portraitStart = o == 1 || (o == 0 && getResources().getConfiguration().orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE);
        CdFiles.prepare(this, start, in.getIntExtra(EXTRA_PLAYER, 0), appMenu, classic, portraitStart ? PORTRAIT_GAME_WIDTH : 424);
        rememberApplied();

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

    /** the settings changed in a settings sheet (or in the menu while the game was in the background), applied live */
    private void applyFeaturePrefs() {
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
            int jv = MenuPrefs.get(this, MenuPrefs.CD_JUMP_VOLUME);
            if (jv != appliedJumpVol) nativeSetJumpVolume(MenuPrefs.CD_JUMP_VOLUMES[jv]);
        } catch (UnsatisfiedLinkError e) {
            Log.e(TAG, "cd: engine bridge missing", e);
        }
        rememberApplied();
        applyPadStyle();
    }

    private void applyPadStyle() {
        float size = Prefs.SIZES[Prefs.controlSize(this)], opacity = Prefs.OPACITIES[Prefs.controlOpacity(this)];
        boolean haptics = Prefs.haptics(this), second = Prefs.secondJump(this);
        if (padPortrait != null) padPortrait.setStyle(size, opacity, haptics, second);
        if (padLandscape != null) padLandscape.setStyle(size, opacity, haptics, second);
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
            for (int i = 3; i < getChildCount(); i++) getChildAt(i).dispatchApplyWindowInsets(in);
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
            for (int i = 3; i < getChildCount(); i++) getChildAt(i).measure(full, fullH);
            if (portrait != portraitLayout || !layoutKnown) setPortrait(portrait);
            screenWidthFor(portrait, gw, gh);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            View game = getChildAt(0), pad = getChildAt(1), over = getChildAt(2);
            int x = safe.left, y = safe.top;
            if (portraitLayout) {
                game.layout(x, y, x + game.getMeasuredWidth(), y + game.getMeasuredHeight());
                int py = y + game.getMeasuredHeight();
                pad.layout(x, py, x + pad.getMeasuredWidth(), py + pad.getMeasuredHeight());
                over.layout(0, 0, 0, 0);
            } else {
                game.layout(x, y, x + game.getMeasuredWidth(), y + game.getMeasuredHeight());
                pad.layout(0, 0, 0, 0);
                over.layout(x, y, x + over.getMeasuredWidth(), y + over.getMeasuredHeight());
            }
            for (int i = 3; i < getChildCount(); i++) getChildAt(i).layout(0, 0, r - l, b - t);
        }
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
            padPortrait.setVisibility(portrait ? View.VISIBLE : View.GONE);
        }
        if (padLandscape != null) {
            padLandscape.release();
            padLandscape.setVisibility(portrait ? View.GONE : View.VISIBLE);
        }
    }

    private void buildLayout() {
        ViewGroup sdl = mLayout;
        root = new GameRoot(this);
        root.setBackgroundColor(0xFF000000);
        setContentView(root);
        root.addView(sdl);
        padPortrait = new GamePadView(this, padHost, false);
        root.addView(padPortrait);
        padLandscape = new GamePadView(this, padHost, true);
        root.addView(padLandscape);
        padPortrait.setOpenMap(this::openMap);
        padLandscape.setOpenMap(this::openMap);
        applyPadStyle();
        if (mSurface != null) mSurface.requestFocus();
        menuHost = GameMenuHost.attach(this, mSurface, new MenuEngine());
    }

    // ---------------------------------------------------------------- the controls
    private final GamePadView.Host padHost = new GamePadView.Host() {
        @Override public void setButtons(int m) {
            padMask = m;
            sendPad();
        }
        @Override public void setFastForwardHeld(boolean held) {
            ffHeld = held; // #34: fast only while held (TimeFlash's >> is a held touch bit)
            sendPad();
        }
        @Override public void toggleFastForward() {}
        @Override public void cycleZoom() {
            int z = (MenuPrefs.get(CdActivity.this, MenuPrefs.ZOOM) + 1) % 3;
            MenuPrefs.set(CdActivity.this, MenuPrefs.ZOOM, z);
            try {
                nativeSetZoom(z);
            } catch (UnsatisfiedLinkError ignored) {
            }
            appliedZoom = z;
        }
        @Override public int zoomLevels() { return 3; }
        @Override public void openSettings() { CdActivity.this.openSettings(null); }
        @Override public void requestSkip() {}
        @Override public boolean hasSuper() { return false; }
        @Override public int state() {
            return (ffHeld ? GamePadView.STATE_FF_ACTIVE : 0) | (MenuPrefs.get(CdActivity.this, MenuPrefs.ZOOM) << 8)
                    | (MenuPrefs.ffSpeed(CdActivity.this) << 12);
        }
        @Override public int timeButtons() {
            int m = nativeControlMode();
            if ((m & 16) != 0) return GamePadView.TIME_MENU;
            switch (m & 15) {
                case 3: return GamePadView.TIME_FREE;
                case 4: return GamePadView.TIME_RINGS;
                case 2: return GamePadView.TIME_MODERN;
                default: return GamePadView.TIME_NONE; // classic: the time posts travel
            }
        }
        @Override public Bitmap timeIcon(int button) {
            return art == null ? null : art.get(button == GamePadView.PAST ? "cd/post-past" : "cd/post-future");
        }
    };

    private void sendPad() {
        int m = padMask, t = 0;
        if ((m & GamePadView.UP) != 0) t |= TF_UP;
        if ((m & GamePadView.DOWN) != 0) t |= TF_DOWN;
        if ((m & GamePadView.LEFT) != 0) t |= TF_LEFT;
        if ((m & GamePadView.RIGHT) != 0) t |= TF_RIGHT;
        if ((m & (GamePadView.A | GamePadView.B)) != 0) t |= TF_JUMP; // the second jump button jumps too
        if ((m & GamePadView.START) != 0) t |= TF_START;
        if ((m & GamePadView.PAST) != 0) t |= TF_PAST;
        if ((m & GamePadView.PRESENT) != 0) t |= TF_PRESENT;
        if ((m & GamePadView.FUTURE) != 0) t |= TF_FUTURE;
        if (ffHeld) t |= TF_FF;
        try {
            nativeSetTouchPad(t);
        } catch (UnsatisfiedLinkError ignored) {
        }
    }

    private void releasePads() {
        if (padPortrait != null) padPortrait.release();
        if (padLandscape != null) padLandscape.release();
        ffHeld = false;
        padMask = 0;
        sendPad();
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
        @Override public void leaving() { nativeMenuRequest(5); }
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

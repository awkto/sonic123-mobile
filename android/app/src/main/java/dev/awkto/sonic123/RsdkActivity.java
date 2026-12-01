// SPDX-License-Identifier: MIT
package dev.awkto.sonic123;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.view.DisplayCutout;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;

import org.libsdl.app.SDLActivity;

import dev.awkto.sonic123.menu.GameMenuHost;

/**
 * An RSDKv4 game (Sonic 1 or Sonic 2) on SDL2 + RSDKv4 (libRetroEngine.so), in the ":rsdk" process.
 * The engine reads Data.rsdk, settings.ini and the saves from getBasePath() (Userdata.cpp / RetroEngine.cpp, RETRO_ANDROID),
 * which is the picked game's folder.
 * Landscape: full screen with the engine's own touch controls. Portrait (#5): the game in a 400 x 240 band at the top, the
 * app's TouchControlsView below it (the engine hides its own pad, S123Android.cpp). Follows the device rotation unless the
 * launcher's setting locks it; the layout switches without recreating anything (the game surface is only resized).
 */
public class RsdkActivity extends SDLActivity {
    public static final String EXTRA_GAME = "game";
    /** quick start (#19): regular stage list index and player id, passed to the engine as s123stage= / s123player= */
    public static final String EXTRA_STAGE = "stage";
    public static final String EXTRA_PLAYER = "player";
    private String gameId;

    // engine bridge (engines/rsdkv4/RSDKv4/S123Android.cpp)
    public static native void nativeSetTouchPad(int mask);
    public static native void nativeSetPortrait(int portrait);
    // gameplay features (#6 #7 #8, engines/rsdkv4/RSDKv4/S123Features.cpp); callable from any thread
    public static native void nativeSetFastForwardHeld(boolean held);
    public static native void nativeSetFastForwardToggle(int on); // 1 on, 0 off, -1 flip
    public static native void nativeSetFastForwardSpeed(int speed); // 2..8
    public static native void nativeSetSkipMode(int mode); // 0 off, 1 on press, 2 automatic
    public static native void nativeRequestSkip(); // as Start during an act end
    public static native void nativeSetZoom(int level); // 0..2
    public static native void nativeCycleZoom(int dir);
    public static native int nativeGetState(); // S123StateBits | zoom << 8 | speed << 12
    // the app's menu (#9, engines/rsdkv4/RSDKv4/S123Menu.cpp)
    public static native int nativeMenuState(); // S123MenuStateBits
    public static native void nativeMenuRequest(int request); // 1 resume, 2 restart the act, 3 hand the parked loop to the map
    public static native int nativeMenuInfo(int what); // 0 stage list position, 2 lives, 5 stage list
    private GameMenuHost menuHost; // started from the menu: its pause sheet, saves, end of the game

    /** engine picture in portrait: 400 x 240 (S1/S2 run 400 to 520 wide; 400 keeps the menus wide and the band tall) */
    static final int PORTRAIT_GAME_WIDTH = 400;
    private TouchControlsView controls;
    private FeatureButtonsView features; // #6 #7 #10: fast-forward, zoom and map buttons
    private MapOverlayView mapOverlay;   // #10: the level map while it is open
    private boolean portraitLayout;

    @Override
    protected String[] getLibraries() {
        // the last one is the library with SDL_main
        return new String[] { "c++_shared", "SDL2", "RetroEngine" };
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        restored = savedInstanceState != null;
        gameId = getIntent().getStringExtra(EXTRA_GAME);
        if (gameId == null && savedInstanceState != null) gameId = savedInstanceState.getString(EXTRA_GAME);
        if (gameId == null || Games.index(gameId) < 0 || !Games.hasData(this, gameId)) {
            // no game picked or no data (e.g. restored after "clear data"): back to the launcher
            super.onCreate(savedInstanceState);
            startActivity(new Intent(this, LauncherActivity.class));
            finish();
            return;
        }
        if (Build.VERSION.SDK_INT >= 28) {
            // the engine sizes its screen from the whole display (SDL_GetDesktopDisplayMode), so the window must cover
            // the camera cut-out too, or the right edge of the picture is cut off
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        applyOrientation();
        super.onCreate(savedInstanceState);
        if (SDLActivity.mBrokenLibraries) return;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        buildLayout();
    }

    /**
     * The game surface (SDL's layout) and the controls in one frame that places them by its own shape: portrait = game band
     * on top (below the camera cut-out) and the controls under it, landscape = game full screen, no app controls.
     */
    private class GameRoot extends FrameLayout {
        int cutoutTop;

        GameRoot(Context c) { super(c); }

        @Override
        public WindowInsets onApplyWindowInsets(WindowInsets in) {
            cutoutTop = 0;
            if (Build.VERSION.SDK_INT >= 28) {
                DisplayCutout dc = in.getDisplayCutout();
                if (dc != null) cutoutTop = dc.getSafeInsetTop();
            }
            requestLayout();
            return super.onApplyWindowInsets(in);
        }

        @Override
        protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws), h = MeasureSpec.getSize(hs);
            setMeasuredDimension(w, h);
            boolean portrait = h > w;
            View game = getChildAt(0), pad = getChildAt(1), feat = getChildAt(2);
            if (portrait) {
                int top = cutoutTop;
                int band = Math.min(w * 240 / PORTRAIT_GAME_WIDTH, (h - top) * 62 / 100);
                game.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(band, MeasureSpec.EXACTLY));
                pad.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h - top - band, MeasureSpec.EXACTLY));
            } else {
                game.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
                pad.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY));
            }
            // #6 #7 #10: a row of three buttons; portrait: as big as the pause button's row, landscape: small at the top
            int fh = portrait ? Math.min(w, h) * 13 / 100 : h * 11 / 100;
            if (feat != null)
                feat.measure(MeasureSpec.makeMeasureSpec(fh * 31 / 10, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(fh, MeasureSpec.EXACTLY));
            if (portrait != portraitLayout) setPortrait(portrait);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            View game = getChildAt(0), pad = getChildAt(1), feat = getChildAt(2);
            int fw = feat != null ? feat.getMeasuredWidth() : 0, fh = feat != null ? feat.getMeasuredHeight() : 0;
            if (portraitLayout) {
                int top = cutoutTop;
                game.layout(0, top, game.getMeasuredWidth(), top + game.getMeasuredHeight());
                pad.layout(0, top + game.getMeasuredHeight(), pad.getMeasuredWidth(), top + game.getMeasuredHeight() + pad.getMeasuredHeight());
                // top left of the control area (pause is top right)
                int y = top + game.getMeasuredHeight() + fh / 4;
                if (feat != null) feat.layout(fh / 4, y, fh / 4 + fw, y + fh);
            } else {
                game.layout(0, 0, game.getMeasuredWidth(), game.getMeasuredHeight());
                pad.layout(0, 0, 0, 0);
                // top of the picture, right of centre: clear of the HUD (top left) and the engine's pause button (top right)
                int x = (r - l) * 62 / 100 - fw / 2;
                if (feat != null) feat.layout(x, fh / 5, x + fw, fh / 5 + fh);
            }
        }
    }

    /** the launcher's setting; USER_PORTRAIT / USER_LANDSCAPE rather than PORTRAIT / LANDSCAPE: SDLSurface.surfaceChanged()
     *  drops a surface whose shape does not match a PORTRAIT / LANDSCAPE request, and the portrait game band is wide */
    private void applyOrientation() {
        int o = Prefs.orientation(this);
        setRequestedOrientation(o == 1 ? ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
                : o == 2 ? ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR);
    }

    private void buildLayout() {
        ViewGroup sdl = mLayout; // SDL's RelativeLayout with the SDLSurface
        GameRoot root = new GameRoot(this);
        root.setBackgroundColor(0xFF000000);
        setContentView(root); // detaches mLayout from the content frame SDL put it in
        root.addView(sdl);
        controls = new TouchControlsView(this);
        root.addView(controls);
        features = new FeatureButtonsView(this);
        features.setOpenMap(this::openMap);
        root.addView(features);
        applyFeaturePrefs();
        if (mSurface != null) mSurface.requestFocus();
        menuHost = GameMenuHost.attach(this, mSurface, new MenuEngine());
    }

    /** #9: the menu's pause sheet and slots on this engine */
    private class MenuEngine implements GameMenuHost.Engine {
        @Override public int state() { return nativeMenuState(); }
        @Override public void request(int r) { nativeMenuRequest(r); }
        @Override public void pauseNow() { nativeMenuRequest(4); }
        @Override public String where() {
            int list = nativeMenuInfo(5), pos = nativeMenuInfo(0);
            String[] acts = "s1".equals(gameId) ? dev.awkto.sonic123.menu.GameDef.S1_ACTS : dev.awkto.sonic123.menu.GameDef.S2_ACTS;
            if (list == 1 && pos >= 0 && pos < acts.length) return acts[pos];
            return list == 3 ? "Special Stage" : null;
        }
        @Override public int zoneKey() { return nativeMenuInfo(5) == 1 ? nativeMenuInfo(0) : -1; }
        @Override public boolean canRestart() { return nativeMenuInfo(2) > 1 && nativeMenuInfo(5) == 1; }
        @Override public boolean hasMap() {
            try { return MapNative.nativeInStage(); } catch (UnsatisfiedLinkError e) { return false; }
        }
        @Override public void openMap() {
            nativeMenuRequest(3); // the loop stays parked; the map resumes it when it closes
            new android.os.Handler(getMainLooper()).postDelayed(RsdkActivity.this::openMap, 50);
        }
        @Override public void openSettings(Runnable onClosed) { GameMenuHost.settingsSheet(RsdkActivity.this, onClosed); }
        @Override public void applySettings() {
            applyFeaturePrefs();
            applyOrientation();
            if (controls != null) controls.reloadPrefs();
        }
    }

    /**
     * #10: the level map over everything (game and controls); the engine loop parks while it is open. Does nothing outside a
     * zone (menus, special stages, a stage load).
     */
    void openMap() {
        if (mapOverlay != null) return;
        try {
            if (!MapNative.nativeInStage()) return;
        } catch (UnsatisfiedLinkError e) {
            return;
        }
        if (controls != null) controls.release();
        if (features != null) features.release();
        mapOverlay = new MapOverlayView(this, () -> {
            mapOverlay = null;
            if (mSurface != null) mSurface.requestFocus();
        });
        ((ViewGroup) getWindow().getDecorView()).addView(mapOverlay,
                new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        mapOverlay.requestFocus();
        mapOverlay.requestApplyInsets();
    }

    /** #10: while the map is open keys and gamepad buttons go to it, never to the game; a gamepad's Select opens it */
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (mapOverlay != null) return mapOverlay.handleKey(e);
        if (menuHost != null && menuHost.dispatchKey(e)) return true; // #9: Back opens / closes the pause sheet
        if (e.getKeyCode() == KeyEvent.KEYCODE_BUTTON_SELECT) {
            if (e.getAction() == KeyEvent.ACTION_UP) openMap();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent e) {
        if (mapOverlay != null) return mapOverlay.handleMotion(e);
        return super.dispatchGenericMotionEvent(e);
    }

    /** #6 #7 #8: the launcher's settings to the engine (applied at its next frame) */
    private void applyFeaturePrefs() {
        try {
            nativeSetFastForwardSpeed(Prefs.FF_SPEEDS[Prefs.ffSpeed(this)]);
            nativeSetSkipMode(Prefs.skipActEnd(this));
            nativeSetZoom(Prefs.zoom(this));
        } catch (UnsatisfiedLinkError ignored) {
        }
        if (features != null) features.setOpacity(Math.max(0.6f, Prefs.OPACITIES[Prefs.controlOpacity(this)]));
    }

    private void setPortrait(boolean portrait) {
        portraitLayout = portrait;
        if (features != null) features.release();
        if (controls != null) {
            controls.release();
            controls.setVisibility(portrait ? View.VISIBLE : View.GONE);
        }
        try {
            nativeSetPortrait(portrait ? 1 : 0);
        } catch (UnsatisfiedLinkError ignored) {
        }
    }

    /** the engine asks SDL for landscape (SDL_HINT_ORIENTATIONS); the orientation is ours (onCreate, launcher setting) */
    @Override
    public void setOrientationBis(int w, int h, boolean resizable, String hint) {
    }

    /** engine arguments (main argv): the quick start, if one was picked; only for this start, not after a restore */
    @Override
    protected String[] getArguments() {
        if (restored) return new String[0];
        String[] menu = GameMenuHost.arguments(this); // #9: the menu's slot / new game / intro
        int stage = getIntent().getIntExtra(EXTRA_STAGE, -1);
        if (stage < 0) return menu;
        String[] a = java.util.Arrays.copyOf(menu, menu.length + 2);
        a[menu.length] = "s123stage=" + stage;
        a[menu.length + 1] = "s123player=" + getIntent().getIntExtra(EXTRA_PLAYER, 0);
        return a;
    }
    private boolean restored; // recreated by the system (savedInstanceState): start normally

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString(EXTRA_GAME, gameId);
    }

    /** called by the engine through JNI (InitUserdata): the game's folder, with a trailing slash */
    public String getBasePath() {
        return Games.dir(this, gameId).getAbsolutePath() + "/";
    }

    // as upstream RSDKv4.java: pause / resume the engine thread also in multi-window mode
    @Override
    protected void onPause() {
        super.onPause();
        if (controls != null) controls.release();
        if (features != null) features.release();
        if (mHasMultiWindow) pauseNativeThread();
        if (menuHost != null) menuHost.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (controls != null) {
            controls.reloadPrefs();
            applyFeaturePrefs();
            applyOrientation(); // the setting may have changed in the launcher while the game was in the background
        }
        if (mHasMultiWindow) resumeNativeThread();
        if (menuHost != null) menuHost.onResume();
    }

    @Override
    protected void onDestroy() {
        // the engine keeps static state, so the ":rsdk" process ends with the game; the next Play starts a fresh one.
        // SDL's onDestroy waits for the engine thread, which can hang, so a watchdog ends the process shortly after.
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

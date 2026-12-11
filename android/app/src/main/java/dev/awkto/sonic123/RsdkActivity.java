// SPDX-License-Identifier: MIT
package dev.awkto.sonic123;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.util.Log;
import android.view.DisplayCutout;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import dev.awkto.sonic123.menu.MenuPrefs;
import dev.awkto.sonic123.ui.FullScreen;
import dev.awkto.sonic123.ui.GamePadView;
import dev.awkto.sonic123.ui.SettingsPanel;
import dev.awkto.sonic123.ui.Ui;

import org.libsdl.app.SDLActivity;

import dev.awkto.sonic123.menu.GameMenuHost;

/**
 * An RSDKv4 game (Sonic 1 or Sonic 2) on SDL2 + RSDKv4 (libRetroEngine.so), in the ":rsdk" process.
 * The engine reads Data.rsdk, settings.ini and the saves from getBasePath() (Userdata.cpp / RetroEngine.cpp, RETRO_ANDROID),
 * which is the picked game's folder.
 * Portrait (#5, #23): the game in a 4:3 (320 x 240) band at the top, the app's controls (GamePadView, #24) below it.
 * Landscape: the game full screen with the same controls as an overlay. The engine hides its own pad (S123Android.cpp).
 * The gear opens the in-game settings over the paused game. Follows the device rotation unless the setting locks it; the
 * layout switches without recreating anything (the game surface is only resized).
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
    // sidekick switch (#12, engines/rsdkv4/RSDKv4/S123Sidekick.cpp): Sonic & Tails, swap who the player controls
    public static native void nativeSwapCharacter(); // ignored while a swap is not possible (see STATE_SWAP_READY)
    public static native void nativeSetSidekickMode(int mode); // what Sonic does while you play Tails: 0 follows (AI), 1 stands still
    public static native void nativeSetMusicVolume(int percent); // #60: engine music volume 0..100 (saved in settings.ini)
    public static native void nativeSetSfxVolume(int percent); // #60: engine sound effect volume 0..100 (the jump volume scales on top)
    public static native int nativeGetEmeralds(); // #66: the live emerald bitmask (bit i = emerald i)
    public static native void nativeSetSpindash(boolean on); // #67: Sonic 1's spin dash option (the game's own, saved)
    public static native void nativeSetJumpVolume(int percent); // #46: volume of the jump sound only, 0..100 (applies to the next jump)
    public static native void nativeSetNoFlightAssist(int on); // #47: 1 = the CPU Tails does not fly / carry
    /** nativeGetState() bits for a swap button: show it while STATE_SWAP_AVAILABLE, dim it without STATE_SWAP_READY */
    public static final int STATE_SWAP_AVAILABLE = 1 << 5; // playing Sonic & Tails in a zone
    public static final int STATE_SWAP_READY = 1 << 6;     // a swap would happen now (not: title card, act end, tubes, ...)
    public static final int STATE_SWAPPED = 1 << 7;        // the player controls Tails

    /** engine picture in portrait (#23): 4:3, 320 x 240 (the Mega Drive's width; zoom out keeps the shape, 400 x 300, 480 x 360) */
    static final int PORTRAIT_GAME_WIDTH = 320;
    private GamePadView padPortrait, padLandscape; // #24: the panel under the game / the overlay over it
    private volatile boolean swapShown; // #12: the swap button is in the pads' top row

    /** #12: the swap button shows while the engine reports Sonic & Tails in a zone (a press when a swap is not possible is ignored) */
    private void showSwap(boolean show) {
        if (show == swapShown) return;
        swapShown = show;
        Runnable swap = show ? RsdkActivity::nativeSwapCharacter : null;
        runOnUiThread(() -> {
            if (padPortrait != null) padPortrait.setSwap(swap);
            if (padLandscape != null) padLandscape.setSwap(swap);
        });
    }
    private SettingsPanel settings; // #24: the gear's in-game settings, while open
    private boolean portraitLayout, layoutKnown;
    private int savedZoom = -1;
    private MapOverlayView mapOverlay; // #10: the level map while it is open

    /** what the on-screen controls do: the engine's natives (S123Android.cpp, S123Features.cpp) */
    private final GamePadView.Host padHost = new GamePadView.Host() {
        @Override public void setButtons(int mask) { nativeSetTouchPad(mask); }
        @Override public void setFastForwardHeld(boolean held) { nativeSetFastForwardHeld(held); }
        @Override public void toggleFastForward() { nativeSetFastForwardToggle(-1); }
        @Override public void cycleZoom() { nativeCycleZoom(1); }
        @Override public int zoomLevels() { return Prefs.ZOOM_TITLES.length; }
        @Override public void openSettings() { RsdkActivity.this.openSettings(); }
        @Override public void requestSkip() { nativeRequestSkip(); }
        @Override public boolean hasSuper() { return false; } // S1/S2: every face button jumps
        @Override public int state() {
            // S123_GetState: FF active / toggled bits 0 and 1, zoom << 8, speed << 12, as GamePadView reads it
            int s = nativeGetState();
            showSwap((s & STATE_SWAP_AVAILABLE) != 0); // #12
            int zoom = (s >> 8) & 15;
            if (zoom != savedZoom) { // the in-game choice (button, V, L1) is the setting for the next start too
                if (savedZoom >= 0) Prefs.set(RsdkActivity.this, "zoom", zoom);
                savedZoom = zoom;
            }
            return (s & 3) | ((s & 8) != 0 ? GamePadView.STATE_SKIPPABLE : 0) | (s & 0xFF00); // S123_STATE_SKIPPABLE = 8
        }
    };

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
        SDLActivity.sonic123SetFullscreenAllowed(FullScreen.on(this)); // #29, before SDL sets the window style
        // edge to edge (#23): the game and the controls lay out under the hidden navigation bar too; without it the window
        // stopped above the bar (2400 x 1017 on a 20:9 phone) while the engine sized its picture for the whole display, and
        // the picture was stretched sideways by 6 %
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        super.onCreate(savedInstanceState);
        if (SDLActivity.mBrokenLibraries) return;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        buildLayout();
    }

    /**
     * The game surface (SDL's layout), the controls and the settings panel in one frame that places them by its own shape:
     * portrait = 4:3 game band on top (below the camera cut-out) and the control panel under it, landscape = game full
     * screen with the control overlay over it. Anything added after the three (the settings panel) covers everything.
     */
    private class GameRoot extends FrameLayout {
        /** the edges to keep clear (#29): the camera cut-out, and the system bars when full screen is off */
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

        /** full screen (as before #29): only the cut-out above the portrait band; else everything FullScreen.safe keeps clear */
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
            if (portrait) {
                int band = Math.min(iw * 240 / PORTRAIT_GAME_WIDTH, ih * 55 / 100);
                game.measure(inner, MeasureSpec.makeMeasureSpec(band, MeasureSpec.EXACTLY));
                pad.measure(inner, MeasureSpec.makeMeasureSpec(ih - band, MeasureSpec.EXACTLY));
                over.measure(none, none);
            } else {
                game.measure(inner, innerH);
                pad.measure(none, none);
                over.measure(inner, innerH);
            }
            for (int i = 3; i < getChildCount(); i++) getChildAt(i).measure(full, fullH);
            if (portrait != portraitLayout || !layoutKnown) setPortrait(portrait);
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

    /** the launcher's setting; USER_PORTRAIT / USER_LANDSCAPE rather than PORTRAIT / LANDSCAPE: SDLSurface.surfaceChanged()
     *  drops a surface whose shape does not match a PORTRAIT / LANDSCAPE request, and the portrait game band is wide */
    private void applyOrientation() {
        int o = Prefs.orientation(this);
        setRequestedOrientation(o == 1 ? ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
                : o == 2 ? ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR);
    }

    private GameRoot root;

    private void buildLayout() {
        ViewGroup sdl = mLayout; // SDL's RelativeLayout with the SDLSurface
        root = new GameRoot(this);
        root.setBackgroundColor(0xFF000000);
        setContentView(root); // detaches mLayout from the content frame SDL put it in
        root.addView(sdl);
        padPortrait = new GamePadView(this, padHost, false);
        root.addView(padPortrait);
        padLandscape = new GamePadView(this, padHost, true);
        root.addView(padLandscape);
        padPortrait.setOpenMap(this::openMap); // #10
        padLandscape.setOpenMap(this::openMap);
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
        @Override public void openSettings(Runnable onClosed) { RsdkActivity.this.openSettings(onClosed); }
        @Override public boolean liveRule(String key) { return key.equals("jumpVol") || key.equals("flightAssist") || key.equals("spinDash"); }
        @Override public int emeralds() { return dev.awkto.sonic123.menu.Native.getInt("dev.awkto.sonic123.RsdkActivity", "nativeGetEmeralds"); }
        @Override public void applyRule(String key, String id) {
            try {
                if (key.equals("jumpVol")) nativeSetJumpVolume(Integer.parseInt(id));
                else if (key.equals("flightAssist")) nativeSetNoFlightAssist("0".equals(id) ? 1 : 0);
                else if (key.equals("spinDash")) dev.awkto.sonic123.menu.Native.setFlag("dev.awkto.sonic123.RsdkActivity", "nativeSetSpindash", "1".equals(id)); // #67
            } catch (UnsatisfiedLinkError | NumberFormatException e) {
                Log.w("sonic123", "rule " + key, e);
            }
        }
        @Override public void applyVolume(String key, int pct) {
            try {
                if (key.equals(MenuPrefs.MUSIC_VOLUME)) nativeSetMusicVolume(pct);
                else if (key.equals(MenuPrefs.SFX_VOLUME)) nativeSetSfxVolume(pct);
            } catch (UnsatisfiedLinkError e) {
                Log.w("sonic123", "volume " + key, e);
            }
        }
        @Override public void applySettings() {
            applyFeaturePrefs();
            applyOrientation();
            applyFullScreen();
        }
    }

    /**
     * #10: the level map over everything (game and controls); the engine loop parks while it is open. Does nothing outside a
     * zone (menus, special stages, a stage load).
     */
    void openMap() {
        if (mapOverlay != null || settings != null) return;
        try {
            if (!MapNative.nativeInStage()) return;
        } catch (UnsatisfiedLinkError e) {
            return;
        }
        if (padPortrait != null) padPortrait.release();
        if (padLandscape != null) padLandscape.release();
        mapOverlay = new MapOverlayView(this, () -> {
            mapOverlay = null;
            if (mSurface != null) mSurface.requestFocus();
        });
        ((ViewGroup) getWindow().getDecorView()).addView(mapOverlay,
                new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        mapOverlay.requestFocus();
        mapOverlay.requestApplyInsets();
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent e) {
        if (mapOverlay != null) return mapOverlay.handleMotion(e);
        return super.dispatchGenericMotionEvent(e);
    }

    /** #6 #7 #8: the settings to the engine (applied at its next frame), #24 the controls' look */
    private void applyFeaturePrefs() {
        try {
            nativeSetFastForwardSpeed(Prefs.FF_SPEEDS[Prefs.ffSpeed(this)]);
            nativeSetSkipMode(Prefs.skipActEnd(this));
            nativeSetZoom(Prefs.zoom(this));
            nativeSetSidekickMode(Prefs.sidekickMode(this)); // #12
            if (dev.awkto.sonic123.menu.MenuPrefs.volumeSet(this, MenuPrefs.MUSIC_VOLUME)) nativeSetMusicVolume(MenuPrefs.volume(this, MenuPrefs.MUSIC_VOLUME));
            if (dev.awkto.sonic123.menu.MenuPrefs.volumeSet(this, MenuPrefs.SFX_VOLUME)) nativeSetSfxVolume(MenuPrefs.volume(this, MenuPrefs.SFX_VOLUME));
        } catch (UnsatisfiedLinkError ignored) {
        }
        applyPadStyle();
    }

    private void applyPadStyle() {
        float size = Prefs.SIZES[Prefs.controlSize(this)], opacity = Prefs.OPACITIES[Prefs.controlOpacity(this)];
        boolean haptics = Prefs.haptics(this), second = Prefs.secondJump(this);
        if (padPortrait != null) padPortrait.setStyle(size, opacity, haptics, second);
        if (padLandscape != null) padLandscape.setStyle(size, opacity, haptics, second);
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
        try {
            // the app's pad is shown in both orientations: the engine hides its own and ignores touches on the picture
            // during play (S123Android.cpp)
            nativeSetPortrait(1);
        } catch (UnsatisfiedLinkError ignored) {
        }
    }

    /** #29: the "Full screen" setting to the window and the layout (it may have changed in the menu or a settings sheet) */
    private void applyFullScreen() {
        FullScreen.apply(this);
        if (root != null) root.requestLayout();
    }

    // ---- in-game settings (#24): the gear opens them over the paused game

    private void openSettings() {
        openSettings(null);
    }

    /** onClosed: after the panel closes (#9: back to the menu's pause sheet) */
    private void openSettings(Runnable onClosed) {
        if (settings != null || root == null) return;
        if (padPortrait != null) padPortrait.release();
        if (padLandscape != null) padLandscape.release();
        pauseNativeThread();
        settings = new SettingsPanel(this, Games.TITLES[Games.index(gameId)], this::buildSettings, () -> {
            settings = null;
            applyFeaturePrefs();
            applyOrientation();
            resumeNativeThread();
            if (mSurface != null) mSurface.requestFocus();
            if (onClosed != null) onClosed.run();
        });
        root.addView(settings);
    }

    private void buildSettings(SettingsPanel panel, LinearLayout body, Ui ui) {
        LinearLayout play = ui.section(body, "Gameplay");
        ui.addRow(play, ui.segmentRow("Fast-forward speed", "The >> button: fast while you hold it", Prefs.FF_SPEED_TITLES,
                Prefs.ffSpeed(this), i -> Prefs.set(this, "ffSpeed", i)));
        ui.addRow(play, ui.segmentRow("Zoom out", "In zones: see more of the level, same picture shape", Prefs.ZOOM_TITLES,
                Prefs.zoom(this), i -> Prefs.set(this, "zoom", i)));
        ui.addRow(play, ui.segmentRow("Skip the act end", "Sign post, capsule and score tally run at once; score and bonuses count as usual. On press: the SKIP button, Start or jump",
                Prefs.SKIP_SHORT_TITLES, Prefs.skipActEnd(this), i -> Prefs.set(this, "skipActEnd", i)));
        ui.addRow(play, ui.segmentRow("Sonic when you play Tails", "Sonic & Tails: the swap button gives you Tails; Sonic follows you or stands still (he comes back when left far behind)",
                Prefs.SIDEKICK_TITLES, Prefs.sidekickMode(this), i -> { Prefs.set(this, "sidekickMode", i); nativeSetSidekickMode(i); })); // #12

        LinearLayout screen = ui.section(body, "Screen");
        ui.addRow(screen, ui.segmentRow("Orientation", "Portrait: 4:3 picture with the controls below. Landscape: full screen",
                Prefs.ORIENTATION_SHORT_TITLES, Prefs.orientation(this), i -> Prefs.set(this, "orientation", i)));
        ui.addRow(screen, ui.switchRow("Full screen", "Off: the status bar and the navigation buttons stay visible", FullScreen.on(this), on -> {
            dev.awkto.sonic123.menu.MenuPrefs.set(this, dev.awkto.sonic123.menu.MenuPrefs.FULLSCREEN, on ? 1 : 0);
            applyFullScreen(); // #29: at once
        }));

        LinearLayout pad = ui.section(body, "Controls");
        ui.addRow(pad, ui.segmentRow("Size", null, Prefs.SIZE_TITLES, Prefs.controlSize(this), i -> {
            Prefs.set(this, "controlSize", i);
            applyPadStyle();
        }));
        ui.addRow(pad, ui.segmentRow("Opacity in landscape", "The controls over the picture", Prefs.OPACITY_TITLES,
                Prefs.controlOpacity(this), i -> {
                    Prefs.set(this, "controlOpacity", i);
                    applyPadStyle();
                }));
        ui.addRow(pad, ui.switchRow("Second jump button", "A B button left of JUMP, for playing with two thumbs", Prefs.secondJump(this), on -> {
            Prefs.set(this, "secondJump", on ? 1 : 0);
            applyPadStyle();
        }));
        ui.addRow(pad, ui.switchRow("Vibration", "A short tick when a button is pressed", Prefs.haptics(this), on -> {
            Prefs.set(this, "haptics", on ? 1 : 0);
            applyPadStyle();
        }));

        LinearLayout game = ui.section(body, "Game");
        ui.addRow(game, SettingsPanel.actionRow(ui, "Quit to the game list", "Unsaved progress in the act is lost", v -> {
            panel.close();
            finish();
        }));
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        // #10: while the map is open keys and gamepad buttons go to it, never to the game; a gamepad's Select opens it
        if (mapOverlay != null) return mapOverlay.handleKey(e);
        if (settings == null && e.getKeyCode() == KeyEvent.KEYCODE_BUTTON_SELECT) {
            if (e.getAction() == KeyEvent.ACTION_UP) openMap();
            return true;
        }
        if (settings != null && e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) settings.close();
            return true;
        }
        if (menuHost != null && menuHost.dispatchKey(e)) return true; // #9: Back opens / closes the menu's pause sheet
        return super.dispatchKeyEvent(e);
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
        java.util.ArrayList<String> args = new java.util.ArrayList<>(java.util.Arrays.asList(menu));
        if (stage >= 0) {
            args.add("s123stage=" + stage);
            args.add("s123player=" + getIntent().getIntExtra(EXTRA_PLAYER, 0));
        }
        // test aid: extra engine arguments, e.g. adb shell am start ... --es s123args "s123warp=SignPost:16:0"
        String extra = getIntent().getStringExtra("s123args");
        if (extra != null)
            for (String a : extra.trim().split("\\s+"))
                if (a.startsWith("s123")) args.add(a);
        return args.toArray(new String[0]);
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
        if (padPortrait != null) padPortrait.release();
        if (padLandscape != null) padLandscape.release();
        if (mHasMultiWindow) pauseNativeThread();
        if (menuHost != null) menuHost.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (padPortrait != null) {
            applyFeaturePrefs();
            applyOrientation(); // the setting may have changed in the launcher while the game was in the background
            applyFullScreen();
        }
        if (mHasMultiWindow || settings != null) {
            if (settings != null) pauseNativeThread(); // the settings stay open over the paused game
            else resumeNativeThread();
        }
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

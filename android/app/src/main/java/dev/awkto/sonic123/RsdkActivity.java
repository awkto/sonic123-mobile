// SPDX-License-Identifier: MIT
package dev.awkto.sonic123;

import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.view.WindowManager;

import org.libsdl.app.SDLActivity;

/**
 * An RSDKv4 game (Sonic 1 or Sonic 2) on SDL2 + RSDKv4 (libRetroEngine.so), in the ":rsdk" process.
 * The engine reads Data.rsdk, settings.ini and the saves from getBasePath() (Userdata.cpp / RetroEngine.cpp, RETRO_ANDROID),
 * which is the picked game's folder. Touch controls are the engine's own (upstream). Landscape only.
 */
public class RsdkActivity extends SDLActivity {
    public static final String EXTRA_GAME = "game";
    /** quick start (#19): regular stage list index and player id, passed to the engine as s123stage= / s123player= */
    public static final String EXTRA_STAGE = "stage";
    public static final String EXTRA_PLAYER = "player";
    private String gameId;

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
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    /** engine arguments (main argv): the quick start, if one was picked; only for this start, not after a restore */
    @Override
    protected String[] getArguments() {
        int stage = getIntent().getIntExtra(EXTRA_STAGE, -1);
        if (stage < 0 || restored) return new String[0];
        return new String[] { "s123stage=" + stage, "s123player=" + getIntent().getIntExtra(EXTRA_PLAYER, 0) };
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
        if (mHasMultiWindow) pauseNativeThread();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mHasMultiWindow) resumeNativeThread();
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

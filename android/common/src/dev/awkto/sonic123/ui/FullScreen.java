// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.ui;

import android.app.Activity;
import android.content.Context;
import android.graphics.Rect;
import android.os.Build;
import android.view.DisplayCutout;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;

import org.libsdl.app.SDLActivity;

import dev.awkto.sonic123.menu.MenuPrefs;

/**
 * The "Full screen" setting (#29), shared by the menu and both engines. On: the status bar and the navigation bar are hidden
 * (immersive; a swipe from the edge shows them for a moment, over the picture). Off (the default since #34): both bars stay
 * visible and the menu, the game picture and the controls lay out in the space between them. The window is edge to edge either way
 * (targetSdk 35 makes it so on Android 15); the layouts keep clear of what {@link #safe} returns.
 */
public final class FullScreen {
    private FullScreen() {}

    public static boolean on(Context c) {
        return MenuPrefs.get(c, MenuPrefs.FULLSCREEN) != 0;
    }

    /** the setting to this activity's window now (the SDL games: through SDL's window style, which follows the setting) */
    public static void apply(Activity a) {
        boolean full = on(a);
        if (a instanceof SDLActivity) SDLActivity.sonic123SetFullscreenAllowed(full);
        else setWindow(a.getWindow(), full);
        a.getWindow().getDecorView().requestApplyInsets();
    }

    /** whether this activity's window is full screen (the SDL games: the setting their window follows) */
    public static boolean active(Context c) {
        return c instanceof SDLActivity ? SDLActivity.sonic123IsFullscreenAllowed() : on(c);
    }

    @SuppressWarnings("deprecation")
    public static void setWindow(Window w, boolean full) {
        int layout = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
        if (full) {
            w.getDecorView().setSystemUiVisibility(layout | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
            w.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        } else {
            w.getDecorView().setSystemUiVisibility(layout);
            w.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        }
    }

    /**
     * For panels over a game (settings, map): the shown bars and the cut-out, and in full screen also the bars' space while
     * they are hidden (the stable insets, as these panels did before #29), so a swipe that shows the bars covers nothing.
     */
    @SuppressWarnings("deprecation")
    public static Rect panel(WindowInsets in, Context c) {
        Rect s = safe(in, false);
        if (in != null && active(c)) {
            s.left = Math.max(s.left, in.getSystemWindowInsetLeft());
            s.top = Math.max(s.top, in.getSystemWindowInsetTop());
            s.right = Math.max(s.right, in.getSystemWindowInsetRight());
            s.bottom = Math.max(s.bottom, in.getSystemWindowInsetBottom());
        }
        return s;
    }

    /**
     * The edges to keep clear: the camera cut-out always, the system bars too when they are shown (full screen off). In full
     * screen the bars are ignored: they only show for a moment over the picture after a swipe.
     */
    @SuppressWarnings("deprecation")
    public static Rect safe(WindowInsets in, boolean full) {
        Rect r = new Rect();
        if (in == null) return r;
        if (!full) {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets b = in.getInsets(WindowInsets.Type.systemBars());
                r.set(b.left, b.top, b.right, b.bottom);
            } else {
                r.set(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(), in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
            }
        }
        if (Build.VERSION.SDK_INT >= 28) {
            DisplayCutout dc = in.getDisplayCutout();
            if (dc != null) {
                r.left = Math.max(r.left, dc.getSafeInsetLeft());
                r.top = Math.max(r.top, dc.getSafeInsetTop());
                r.right = Math.max(r.right, dc.getSafeInsetRight());
                r.bottom = Math.max(r.bottom, dc.getSafeInsetBottom());
            }
        }
        return r;
    }
}

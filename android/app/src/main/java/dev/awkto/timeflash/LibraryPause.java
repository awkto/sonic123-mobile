// SPDX-License-Identifier: MIT
package dev.awkto.timeflash;

import android.app.Activity;
import android.view.View;

/**
 * Public handle on TimeFlash's three-page pause (Pause / Options / Sound, the library's package-private PauseOverlay), for the
 * Sonic CD launcher's CdActivity. It lives in the library's package only to reach PauseOverlay; it adds nothing to it.
 */
public final class LibraryPause {
    /** what the pause screen asks of the host (PauseOverlay.Actions) */
    public interface Actions {
        /** 0 continue, 1 restart, 2 exit */
        void pick(int button);

        boolean hasMap();

        void map();

        /** a setting changed (the library's Prefs): apply it to the running game now */
        void apply();
    }

    private final PauseOverlay overlay;

    public LibraryPause(Activity a, Actions h) {
        overlay = new PauseOverlay(a, new PauseOverlay.Actions() {
            @Override public void pick(int button) { h.pick(button); }
            @Override public boolean hasMap() { return h.hasMap(); }
            @Override public void map() { h.map(); }
            @Override public void apply() { h.apply(); }
        });
    }

    public View view() { return overlay; }

    /** the engine's nativePauseInfo array, polled */
    public void update(int[] info) { overlay.update(info); }

    /** Back: one page back, on Pause it resumes; false when the pause screen is not up */
    public boolean back() { return overlay.back(); }

    public void refresh() { overlay.refresh(); }

    public boolean visible() { return overlay.getVisibility() == View.VISIBLE; }
}

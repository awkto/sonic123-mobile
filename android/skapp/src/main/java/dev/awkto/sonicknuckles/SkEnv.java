// SPDX-License-Identifier: MIT
package dev.awkto.sonicknuckles;

import android.content.ComponentName;
import android.content.Context;

import org.json.JSONObject;

import java.io.File;

import dev.awkto.sonic123.sk.MenuEnv;

/** What the shared Sonic &amp; Knuckles menu needs from this standalone app. */
final class SkEnv implements MenuEnv {
    @Override public File rom(Context c) {
        File ext = c.getExternalFilesDir(null);
        return new File(ext != null ? ext : c.getFilesDir(), "Sonic_Knuckles_wSonic3.bin");
    }

    @Override public File artDir(Context c) { return new File(c.getFilesDir(), "skart"); }

    @Override public String prefsName() { return "sonic123"; }

    @Override public ComponentName launcher(Context c) { return new ComponentName(c, MainActivity.class); }

    @Override public SlotAdapter slotAdapter() { return IDENTITY; }

    @Override public String appLabel() { return "Sonic & Knuckles"; }

    @Override public String sourceUrl() { return BuildConfig.SOURCE_URL; }

    @Override public boolean canShortcut(Context c) { return Shortcuts.supported(c); }

    @Override public boolean pinShortcut(Context c) { return Shortcuts.pin(c); }

    @Override public void publishShortcuts(Context c, boolean hasSave) { Shortcuts.publishDynamic(c, hasSave); }

    @Override public JSONObject soundtrackState(Context c) throws Exception {
        Soundtrack.Status st = Soundtrack.status(c);
        return new JSONObject().put("have", st.state == Soundtrack.DONE).put("state", st.state == Soundtrack.RUNNING ? "downloading" : "none").put("pct", st.percent());
    }

    @Override public void soundtrack(Context c, boolean start) {
        if (start) Soundtrack.start(c); else Soundtrack.delete(c);
    }
}

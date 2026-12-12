// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games;

import android.app.ActivityManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Bundle;

import dev.awkto.sonic123.menu.Art;

/**
 * The Sonic &amp; Knuckles menu inside Sonic Classics: its own task ("Sonic &amp; Knuckles" in Recents), main process, not exported
 * (a debug build exports it for adb). All of it is the shared games/sk menu; the host environment is {@link ClassicsSkEnv}.
 */
public class SkMenuActivity extends dev.awkto.sonic123.sk.SkMenuActivity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setTaskDescription(new ActivityManager.TaskDescription("Sonic & Knuckles", taskIcon()));
    }

    /** the S&amp;K title logo when Classics has already cut it from the ROM (air/logo-sk), else the app's icon */
    private Bitmap taskIcon() {
        try {
            Bitmap b = new Art(this).get("air/logo-sk");
            if (b != null) return b;
        } catch (RuntimeException ignored) {
        }
        Drawable d = getApplicationInfo().loadIcon(getPackageManager());
        int w = Math.max(1, d.getIntrinsicWidth()), h = Math.max(1, d.getIntrinsicHeight());
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, w, h);
        d.draw(new Canvas(b));
        return b;
    }
}

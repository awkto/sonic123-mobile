// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Bundle;

import dev.awkto.sonic123.Launchers;
import dev.awkto.sonic123.menu.Scope;

/**
 * The Sonic 3 &amp; Knuckles menu inside Sonic Classics: its own task ("Sonic 3 &amp; Knuckles" in Recents), main process, not exported (a debug build exports it
 * for adb). All of it is the shared games/s3k menu; the host environment is {@link ClassicsS3kEnv}.
 */
public class S3kMenuActivity extends dev.awkto.sonic123.games.s3k.MenuHostActivity {
    /** the saves of this launcher are its own: files/launchers/s3k (menu.Scope), not the Classics card's */
    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Scope.wrap(base, "s3k"));
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setTaskDescription(new ActivityManager.TaskDescription("Sonic 3 & Knuckles", taskIcon()));
    }

    /** the composed shortcut icon (the S3&amp;K logo on its sky and hill) when Classics has already cut the logo from the ROM, else the app's icon */
    private Bitmap taskIcon() {
        try {
            for (Launchers.Game g : Launchers.ALL) {
                Bitmap b = g.id.equals("s3k") ? Launchers.icon(this, g) : null;
                if (b != null) return b;
            }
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

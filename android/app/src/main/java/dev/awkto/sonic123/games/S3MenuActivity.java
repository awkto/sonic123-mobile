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
 * The Sonic 3 menu inside Sonic Classics: its own task ("Sonic 3" in Recents), main process, not exported (a debug build exports it
 * for adb). All of it is the shared games/s3 menu; the host environment is {@link ClassicsS3Env}.
 */
public class S3MenuActivity extends dev.awkto.sonic123.games.s3.MenuHostActivity {
    /** the saves of this launcher are its own: files/launchers/s3 (menu.Scope), not the Classics card's */
    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Scope.wrap(base, "s3"));
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setTaskDescription(new ActivityManager.TaskDescription("Sonic 3", taskIcon()));
    }

    /** the composed shortcut icon (S3 logo on its sky and hill) when Classics has already cut the logo from the ROM, else the app's icon */
    private Bitmap taskIcon() {
        try {
            for (Launchers.Game g : Launchers.ALL) {
                Bitmap b = g.id.equals("s3") ? Launchers.icon(this, g) : null;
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

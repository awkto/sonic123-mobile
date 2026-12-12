// SPDX-License-Identifier: MIT
package dev.awkto.sonic123;

import android.app.Application;
import android.os.Build;
import android.webkit.WebView;

/**
 * Sonic Classics' Application. A WebView (the embedded games' pause pages) can only be used by one process per data directory,
 * so every process other than the main one gets its own suffix (":air" -> "air"). It also installs the shared game menus'
 * environments (main process) and registers their pause skins (":air").
 */
public class S123App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        String proc = Build.VERSION.SDK_INT >= 28 ? getProcessName() : null;
        // the TimeFlash menus' host (Sonic CD): the menu is in the main process, its on-screen controls in ":cd"
        dev.awkto.timeflash.FrontHost.install(new dev.awkto.sonic123.games.ClassicsCdHost());
        if (proc == null || proc.equals(getPackageName())) {
            // the shared game menus' environments (games/<id>): they run in the main process
            dev.awkto.sonic123.sk.SkPaths.install(new dev.awkto.sonic123.games.ClassicsSkEnv());
            dev.awkto.sonic123.games.s3.MenuEnv.install(new dev.awkto.sonic123.games.ClassicsS3Env(this));
            dev.awkto.sonic123.games.s3k.MenuEnv.install(new dev.awkto.sonic123.games.ClassicsS3kEnv(this)); // its games pause on the S3 / S&K skins below
            dev.awkto.sonic123.games.s1.MenuEnv.install(new dev.awkto.sonic123.games.ClassicsS1Env());
            dev.awkto.sonic123.games.s2.MenuEnv.install(new dev.awkto.sonic123.games.ClassicsS2Env());
        }
        if (proc != null && proc.endsWith(":air")) {
            // the pause skins a menu names in its launch intent (GameMenuHost.EXTRA_SKIN); without one the native sheet shows
            dev.awkto.sonic123.menu.GameMenuHost.registerSkin(dev.awkto.sonic123.games.ClassicsSkEnv.SKIN, dev.awkto.sonic123.sk.SkPause.factory());
            dev.awkto.sonic123.sk.SkPaths.install(new dev.awkto.sonic123.games.ClassicsSkEnv()); // the pause page reads the env too (art dir, soundtrack)
            final dev.awkto.sonic123.games.s3.PauseSkin s3Pause = new dev.awkto.sonic123.games.s3.PauseSkin(); // one page for every pause; Sonic 3 pad rules (SUPER button shown, as in the standalone app)
            dev.awkto.sonic123.menu.GameMenuHost.registerSkin(dev.awkto.sonic123.games.ClassicsS3Env.SKIN, () -> s3Pause);
            // an S3&K game: Sonic 3's page in Sonic 3's zones, the S&K page (zone names and pictures, Knuckles) in the rest, chosen at each pause
            final dev.awkto.sonic123.menu.GameMenuHost.PauseSkin skPause = dev.awkto.sonic123.sk.SkPause.factory().create();
            dev.awkto.sonic123.menu.GameMenuHost.registerSkin(dev.awkto.sonic123.games.ClassicsS3kEnv.SKIN, () -> (act, ctl) -> {
                int z = ctl.zoneKey() >> 8;
                boolean s3Zone = ctl.zoneKey() >= 0 && (z <= 3 || z == 5 || z == 6);
                return (s3Zone ? s3Pause : skPause).show(act, ctl);
            });
            dev.awkto.sonic123.games.s3.MenuEnv.install(new dev.awkto.sonic123.games.ClassicsS3Env(this));
        }
        if (Build.VERSION.SDK_INT >= 28) {
            String p = getProcessName();
            int c = p != null ? p.indexOf(':') : -1;
            if (c >= 0 && c + 1 < p.length()) {
                try {
                    WebView.setDataDirectorySuffix(p.substring(c + 1));
                } catch (RuntimeException ignored) {
                    // a WebView was already created in this process
                }
            }
        }
    }
}

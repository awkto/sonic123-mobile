// SPDX-License-Identifier: MIT
package dev.awkto.sonicknuckles;

import android.app.Application;

import dev.awkto.sonic123.menu.GameMenuHost;
import dev.awkto.sonic123.sk.SkPause;
import dev.awkto.sonic123.sk.SkPaths;

/** Runs in every process of the app (the menu and ":air"): the pause screen of the game is this app's own, and "quit" returns here. */
public class SkApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        SkPaths.install(new SkEnv());
        // the game runs in its own process (:air): a WebView there (the pause page) needs its own data directory
        String proc = Application.getProcessName();
        if (proc != null && proc.endsWith(":air")) android.webkit.WebView.setDataDirectorySuffix("air");
        GameMenuHost.launcherClass = SkPaths.env().launcher(this).getClassName();
        GameMenuHost.customPause = new SkPause();
        GameMenuHost.noSuperButton = true;
        GameMenuHost.superWithEmeralds = true;
    }
}

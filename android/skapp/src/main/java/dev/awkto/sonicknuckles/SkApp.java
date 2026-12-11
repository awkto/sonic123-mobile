// SPDX-License-Identifier: MIT
package dev.awkto.sonicknuckles;

import android.app.Application;

import dev.awkto.sonic123.menu.GameMenuHost;

/** Runs in every process of the app (the menu and ":air"): the pause screen of the game is this app's own, and "quit" returns here. */
public class SkApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        GameMenuHost.launcherClass = "dev.awkto.sonicknuckles.MainActivity";
        GameMenuHost.customPause = new SkPause();
    }
}

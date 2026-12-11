// SPDX-License-Identifier: MIT
package dev.awkto.sonic3;

import android.app.Application;

import dev.awkto.sonic123.menu.GameMenuHost;

/** In the game process (":air") the pause screen is this app's own page instead of Sonic Classics' sheet. */
public class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        String name = null;
        if (android.os.Build.VERSION.SDK_INT >= 28) name = Application.getProcessName();
        if (name != null && name.endsWith(":air")) {
            // a WebView data directory belongs to one process: the game process takes its own before the page is created
            try {
                android.webkit.WebView.setDataDirectorySuffix("air");
            } catch (RuntimeException ignored) {
            }
            GameMenuHost.skin = new PauseSkin();
        }
    }
}

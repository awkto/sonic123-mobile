// SPDX-License-Identifier: MIT
package dev.awkto.sonic123;

import android.app.Application;
import android.os.Build;
import android.webkit.WebView;

/**
 * Sonic Classics' Application. A WebView (the embedded games' pause pages) can only be used by one process per data directory,
 * so every process other than the main one gets its own suffix (":air" -> "air").
 */
public class S123App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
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

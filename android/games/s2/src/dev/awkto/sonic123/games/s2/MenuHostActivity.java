// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games.s2;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.WindowManager;
import android.webkit.WebView;
import android.widget.FrameLayout;

import org.json.JSONObject;

import dev.awkto.sonic123.menu.GameMenuHost;

/**
 * The app's Sonic 2 menu: the page in assets/menu/s2 (title, main menu, save select, new game, stage select, options, extras) in a WebView.
 * The pictures are cut from the player's Data.rsdk on a worker thread the first time (the page shows a progress bar). A game runs in the
 * RSDKv4 process (":rsdk") and comes back here when it ends.
 */
public abstract class MenuHostActivity extends Activity implements Bridge.Host {
    public static final String EXTRA_SHORTCUT = "s2shortcut", EXTRA_GO = "go";

    private WebView web;
    private boolean loaded;
    private String pendingGo; // a screen to open once the page is up (a game that ended, a shortcut, a test)

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dev.awkto.sonic123.ui.FullScreen.apply(this);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0020E0);
        web = PageView.create(this, new Bridge(this), () -> loaded = true);
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            android.graphics.Rect s = dev.awkto.sonic123.ui.FullScreen.safe(in, dev.awkto.sonic123.ui.FullScreen.active(this));
            v.setPadding(s.left, s.top, s.right, s.bottom);
            return in;
        });
        handleIntent(getIntent());
        if (ArtStore.data(this).isFile() && !ArtStore.ready(this)) extractThenLoad();
        else loadPage();
        if (b == null && Model.introDue(this, getIntent(), true)) Model.playIntro(this); // the page loads underneath
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        handleIntent(i);
        if (loaded) openPending();
    }

    private void handleIntent(Intent i) {
        String s = i.getStringExtra(EXTRA_SHORTCUT), go = i.getStringExtra(EXTRA_GO), slots = i.getStringExtra("openSlots");
        if ("continue".equals(s)) pendingGo = "continue";
        else if ("new".equals(s)) pendingGo = "new";
        else if (slots != null) pendingGo = "saves"; // back from a game
        else if (i.getBooleanExtra(GameMenuHost.EXTRA_INTRO_DONE, false)) pendingGo = "main"; // the game's title was the title
        else if (go != null && go.matches("[a-z]+")) pendingGo = go;
    }

    private void openPending() {
        if (pendingGo == null) return;
        String g = pendingGo;
        pendingGo = null;
        PageView.js(web, "window.__open&&window.__open('" + g + "')");
    }

    private void loadPage() {
        loaded = false;
        web.loadUrl(PageView.BASE);
    }

    /** the page first (it polls "progress"), the pictures behind it, the page again when they are there */
    private void extractThenLoad() {
        loadPage();
        new Thread(() -> {
            boolean ok = ArtStore.extract(this);
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (ok) loadPage();
                else PageView.js(web, "window.__ev&&window.__ev('art',{error:'The menu pictures could not be made from that file.'})");
            });
        }).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (loaded) PageView.js(web, "window.__resume&&window.__resume()");
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.__back?window.__back():false", v -> {
            if (!"true".equals(v)) finish();
        });
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            ((FrameLayout) web.getParent()).removeView(web);
            web.destroy();
        }
        super.onDestroy();
    }

    // ---------------------------------------------------------------- Bridge.Host
    @Override
    public Activity activity() { return this; }

    @Override
    public JSONObject command(String cmd, JSONObject a) throws Exception {
        switch (cmd) {
            case "ready": { // the page is up: what to open first
                String g = pendingGo;
                pendingGo = null;
                return new JSONObject().put("go", g == null ? "" : g);
            }
            case "import": // no Sonic 2 data yet: the app's own import screen
                runOnUiThread(() -> MenuEnv.get().openImport(this));
                return new JSONObject();
            case "exit":
                runOnUiThread(this::finish);
                return new JSONObject();
            default:
                return null;
        }
    }
}

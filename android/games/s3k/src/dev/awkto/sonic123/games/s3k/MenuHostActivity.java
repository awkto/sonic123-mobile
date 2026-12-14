// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games.s3k;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebView;
import android.widget.FrameLayout;

import dev.awkto.sonic123.menu.GameMenuHost;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

import dev.awkto.sonic123.menu.MenuPrefs;
import dev.awkto.sonic123.menu.Slots;
import dev.awkto.sonic123.games.s3.art.S3Art;

/**
 * The app's menu: the page in assets/menu (title, main menu, Data Select, new game, level select, options, extras) in a WebView, with the
 * ROM import and the art extraction behind it. A game runs in its own process (org.eukaryot.sonic3air.GameActivity, ":air") and comes back
 * here when it ends.
 */
public abstract class MenuHostActivity extends Activity implements Bridge.Host {
    public static final String EXTRA_SHORTCUT = "s3kshortcut", EXTRA_GO = "go";
    private static final int REQ_ROM = 11;

    private WebView web;
    private boolean loaded;
    private String pendingGo; // a screen to open once the page is up (a game that ended, a shortcut, a test)

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (redirected()) return;
        dev.awkto.sonic123.ui.FullScreen.apply(this);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF00002A);
        web = PageView.create(this, new Bridge(this), () -> loaded = true);
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            android.graphics.Rect s = dev.awkto.sonic123.ui.FullScreen.safe(in, dev.awkto.sonic123.ui.FullScreen.active(this));
            v.setPadding(s.left, s.top, s.right, s.bottom);
            return in;
        });
        handleIntent(getIntent());
        if (ArtStore.rom(this).isFile() && !ArtStore.ready(this)) extractThenLoad();
        else loadPage();
        if (b == null && Model.introDue(this, getIntent(), true)) Model.playIntro(this); // #108: the page loads underneath
        if (ArtStore.rom(this).isFile()) { // the S3 and S&K pause pages read their own menus' art: cut it now if those menus never opened
            final android.content.Context app = getApplicationContext();
            new Thread(() -> MenuEnv.get().prepareSkins(app)).start();
        }
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        if (redirected()) return;
        handleIntent(i);
        if (loaded) openPending();
    }

    /** the add-on was switched (or a shortcut / the game's return named the other menu): hand over to the menu that is on now */
    private boolean redirected() {
        Intent r = MenuEnv.get().redirect(this);
        if (r == null) return false;
        startActivity(r);
        finish();
        overridePendingTransition(0, 0);
        return true;
    }

    private void handleIntent(Intent i) {
        String s = i.getStringExtra(EXTRA_SHORTCUT), go = i.getStringExtra(EXTRA_GO), slots = i.getStringExtra("openSlots");
        if ("continue".equals(s)) pendingGo = "continue";
        else if ("new".equals(s)) pendingGo = "new";
        else if (slots != null) pendingGo = "saves"; // back from a game
        else if (i.getBooleanExtra(GameMenuHost.EXTRA_INTRO_DONE, false)) pendingGo = "main"; // #108: the game's title was the title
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

    private void extractThenLoad() {
        loadPage();
        new Thread(() -> {
            boolean ok = ArtStore.extract(this);
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (ok) loadPage();
                else PageView.js(web, "window.__ev&&window.__ev('import',{error:'The menu pictures could not be made from that file.'})");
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
            case "import":
                runOnUiThread(this::pickRom);
                return new JSONObject();
            case "addon": { // Options: the "& Knuckles" add-on on or off; progress and errors come back as events
                final boolean on = a.optBoolean("on");
                final MenuEnv env = MenuEnv.get();
                if (!env.addonSupported(this)) return new JSONObject().put("error", "no add-on");
                runOnUiThread(() -> env.addonSet(this, on, ev -> runOnUiThread(() -> {
                    if (web != null && !isDestroyed()) PageView.js(web, "window.__ev&&window.__ev('addon'," + ev + ")");
                })));
                return new JSONObject();
            }
            case "exit":
                runOnUiThread(this::finish);
                return new JSONObject();
            case "shortcuts": // refresh the long-press shortcuts
                MenuEnv.get().updateShortcuts(this, a.optBoolean("save"));
                return new JSONObject();
            default:
                return null;
        }
    }

    // ---------------------------------------------------------------- ROM import
    private void pickRom() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try {
            startActivityForResult(i, REQ_ROM);
        } catch (Exception e) {
            PageView.js(web, "window.__ev('import',{error:'No file picker found.'})");
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_ROM) return;
        if (res != RESULT_OK || data == null || data.getData() == null) {
            PageView.js(web, "window.__ev('import',{cancel:true})");
            return;
        }
        final Uri uri = data.getData();
        PageView.js(web, "window.__ev('import',{busy:'Checking the file'})");
        new Thread(() -> {
            String err = copyRom(uri);
            boolean ok = err == null && ArtStore.extract(this);
            if (err == null && !ok) err = "The menu pictures could not be made from that file.";
            final String fe = err;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (fe != null) PageView.js(web, "window.__ev('import',{error:" + JSONObject.quote(fe) + "})");
                else {
                    loadPage();
                    pendingGo = "imported";
                }
            });
        }).start();
    }

    /** the picked file into where A.I.R. keeps its copy; null when it is the Sonic 3 &amp; Knuckles ROM, else what is wrong */
    private String copyRom(Uri uri) {
        File dest = ArtStore.rom(this), tmp = new File(dest.getPath() + ".part");
        try {
            try (InputStream in = getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(tmp)) {
                if (in == null) return "Could not open the file.";
                byte[] buf = new byte[1 << 20];
                int n;
                long done = 0;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    done += n;
                    if (done > 5L * 1024 * 1024) {
                        tmp.delete();
                        return "That is not the Sonic 3 & Knuckles ROM (Sonic_Knuckles_wSonic3.bin, 4 MB).";
                    }
                }
            }
            byte[] all = ArtStore.readAll(new java.io.FileInputStream(tmp));
            if (!S3Art.isRom(all)) {
                tmp.delete();
                return "That is not the Sonic 3 & Knuckles ROM (Sonic_Knuckles_wSonic3.bin, 4 MB).";
            }
            if (dest.exists() && !dest.delete()) return "Could not replace the old ROM.";
            if (!tmp.renameTo(dest)) return "Could not move the copied file into place.";
            ArtStore.forget(this);
            return null;
        } catch (Exception e) {
            tmp.delete();
            return e.getMessage() != null ? e.getMessage() : e.toString();
        }
    }
}

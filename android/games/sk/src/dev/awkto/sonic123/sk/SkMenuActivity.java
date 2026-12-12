// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.sk;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.FrameLayout;

import org.eukaryot.sonic3air.GameActivity;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Arrays;

import dev.awkto.sonic123.menu.EngineStart;
import dev.awkto.sonic123.menu.Scope;
import dev.awkto.sonic123.menu.GameDef;
import dev.awkto.sonic123.menu.GameMenuHost;
import dev.awkto.sonic123.menu.IntroStart;
import dev.awkto.sonic123.menu.Slots;

/**
 * The menu of Sonic &amp; Knuckles: one WebView page (assets/menu, the approved mockup) with the pictures cut from the player's ROM.
 * The page talks to this class through Android.call(name, json): state, actions (import, play, new game, level select, delete, options).
 */
public abstract class SkMenuActivity extends Activity {
    private MenuEnv env() { return SkPaths.env(); }

    private static final int REQ_ROM = 8601;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private WebView web;
    private volatile JSONObject setup = new JSONObject();
    private boolean loaded, working;
    private String pendingAction;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF140000);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            android.graphics.Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(i.left, i.top, i.right, i.bottom);
            return in;
        });
        web = WebHost.create(this, new Bridge(), () -> { loaded = true; if (pendingAction != null) runPending(); });
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        pendingAction = actionOf(getIntent());
        startUp();
        web.loadUrl(WebHost.START);
        if (b == null && introDue(getIntent())) playIntro(); // #108: the page loads underneath
    }

    /** #108: a fresh start from the app drawer plays the game's own intro first (IntroStart.shouldPlay) */
    private boolean introDue(Intent i) {
        boolean drawer = i != null && Intent.ACTION_MAIN.equals(i.getAction()) && i.hasCategory(Intent.CATEGORY_LAUNCHER);
        boolean running = false;
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        if (am != null && am.getRunningAppProcesses() != null)
            for (ActivityManager.RunningAppProcessInfo p : am.getRunningAppProcesses())
                if (p.processName.equals(getPackageName() + ":air")) running = true;
        return IntroStart.shouldPlay(drawer, true, SkState.introOn(this), SkPaths.rom(this).isFile() && SkPaths.artReady(this), running);
    }

    /** A.I.R.'s SEGA logo and title with its music over this menu (same task); GameMenuHost hands back with EXTRA_INTRO_DONE */
    private void playIntro() {
        Intent i = new Intent(this, GameActivity.class)
                .putExtra(GameMenuHost.EXTRA_GAME, SkPaths.GAME).putExtra(GameMenuHost.EXTRA_SLOT, -1)
                .putExtra(GameMenuHost.EXTRA_ARGS, SkState.introArgs(this))
                .putExtra(GameMenuHost.EXTRA_RETURN, env().launcher(this).getClassName())
                .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
        startActivity(i);
        overridePendingTransition(0, 0);
    }

    /** debug builds only: run a script from an intent extra (screenshot loops) */
    private void dbg(Intent i) {
        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) == 0 || i == null) return;
        String c = i.getStringExtra("dbgjs");
        if (c != null) js(c);
    }

    private String actionOf(Intent i) {
        String a = i != null ? i.getAction() : null;
        if (i != null && i.getBooleanExtra(GameMenuHost.EXTRA_INTRO_DONE, false)) return "intro"; // #108: the game's title was the title
        return env().actionContinue(this).equals(a) || env().actionNew(this).equals(a) ? a : null;
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        pendingAction = actionOf(i);
        dbg(i);
        if (loaded) { js("window.__returned&&window.__returned()"); runPending(); }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (loaded) js("window.__returned&&window.__returned()");
        if (SkPaths.artReady(this)) env().publishShortcuts(this, SkState.last(this) >= 0);
    }

    /** the ROM is in place but the pictures are missing or out of date (an update, a new ROM): cut them again */
    private void startUp() {
        if (SkPaths.rom(this).isFile() && !SkPaths.artReady(this)) extract();
    }

    private void runPending() {
        String a = pendingAction;
        pendingAction = null;
        if (a == null || !SkPaths.artReady(this)) return;
        if (a.equals("intro")) js("window.__go&&window.__go('main')");
        else if (env().actionContinue(this).equals(a)) {
            int s = SkState.last(this);
            int pl = SkState.place(this, s);
            if (s >= 0 && pl >= 0) play(SkState.continueLaunch(this, pl), pl, who(s));
        } else js("window.__go&&window.__go('saves')");
    }

    private String who(int slot) {
        try {
            JSONObject o = SkState.slots(this).optJSONObject(slot);
            return o != null && o.optString("ch").equals("knuckles") ? "Knuckles" : "Sonic";
        } catch (Exception e) {
            return "Sonic";
        }
    }

    private void js(String code) { ui.post(() -> web.evaluateJavascript(code, null)); }

    // ---------------------------------------------------------------- Back
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP)
                web.evaluateJavascript("(window.__back&&window.__back())?'1':'0'", r -> { if (!"\"1\"".equals(r)) finish(); });
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    // ---------------------------------------------------------------- the ROM
    private void pickRom() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        startActivityForResult(i, REQ_ROM);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_ROM) return;
        if (res != RESULT_OK || data == null || data.getData() == null) { report("", 0, ""); return; }
        importRom(data.getData());
    }

    private void report(String phase, int pct, String err) {
        try { setup = new JSONObject().put("phase", phase).put("pct", pct).put("err", err); } catch (Exception ignored) {}
        js("window.__setup&&window.__setup(" + setup + ")");
    }

    private void importRom(Uri uri) {
        if (working) return;
        working = true;
        report("copy", 0, "");
        new Thread(() -> {
            File dest = SkPaths.rom(this), tmp = new File(dest.getPath() + ".part");
            String err = null;
            try {
                long total = 4L * 1024 * 1024, done = 0;
                try (InputStream in = getContentResolver().openInputStream(uri); FileOutputStream out = new FileOutputStream(tmp)) {
                    if (in == null) throw new Exception("Could not open the file.");
                    byte[] buf = new byte[1 << 20];
                    int n, last = -1;
                    while ((n = in.read(buf)) > 0) {
                        done += n;
                        if (done > total) throw new Exception("That is not the Sonic 3 & Knuckles ROM (Sonic_Knuckles_wSonic3.bin, 4 MB).");
                        out.write(buf, 0, n);
                        int pct = (int) (done * 100 / total);
                        if (pct != last) { last = pct; report("copy", pct, ""); }
                    }
                }
                if (done != total) throw new Exception("That is not the Sonic 3 & Knuckles ROM (Sonic_Knuckles_wSonic3.bin, 4 MB).");
                byte[] head = new byte[0x200140];
                try (java.io.FileInputStream f = new java.io.FileInputStream(tmp)) { new java.io.DataInputStream(f).readFully(head); }
                tmp.renameTo(dest);
                new File(SkPaths.art(this), "stamp").delete();
            } catch (Exception e) {
                err = e.getMessage() != null ? e.getMessage() : "Could not read the file.";
                tmp.delete();
            }
            working = false;
            if (err != null) { report("", 0, err); return; }
            extract();
        }).start();
    }

    private void extract() {
        if (working && !"extract".equals(setup.optString("phase"))) { /* the import thread calls on */ }
        working = true;
        report("extract", 0, "");
        new Thread(() -> {
            String err = ArtBuilder.build(this);
            working = false;
            if (err != null) {
                android.util.Log.w("sk", "art failed: " + err);
                SkPaths.rom(this).delete();
                report("", 0, err);
            } else {
                env().publishShortcuts(this, SkState.last(this) >= 0);
                report("done", 100, "");
            }
        }).start();
    }

    // ---------------------------------------------------------------- starting the game
    /** slot: the engine place (-1 No save) */
    private void play(EngineStart.Launch l, int slot, String who) {
        SkState.volumes(this, l);
        killGame();
        String scope = Scope.of(this);
        String[] argv = l.argv();
        if (scope != null) { // a hosted launcher: its own slot file, not the card's (the engine reads -s123slots=)
            Slots.airDir(this).mkdirs();
            argv = Arrays.copyOf(argv, argv.length + 1);
            argv[argv.length - 1] = "-s123slots=" + Slots.airDir(this).getAbsolutePath();
        }
        Intent i = new Intent(this, GameActivity.class)
                .putExtra(GameMenuHost.EXTRA_GAME, SkPaths.GAME).putExtra(GameMenuHost.EXTRA_SLOT, slot)
                .putExtra(GameMenuHost.EXTRA_ARGS, argv).putExtra(GameMenuHost.EXTRA_WHO, who)
                .putExtra(GameMenuHost.EXTRA_RETURN, env().launcher(this).getClassName())
                .putExtra(GameMenuHost.EXTRA_NO_SUPER_BUTTON, true).putExtra(GameMenuHost.EXTRA_SUPER_EMERALDS, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        if (env().skinId() != null) i.putExtra(GameMenuHost.EXTRA_SKIN, env().skinId());
        if (scope != null) i.putExtra(GameMenuHost.EXTRA_SCOPE, scope);
        if (slot >= 0) Slots.setLast(this, SkPaths.GAME, slot);
        startActivity(i);
    }

    private void killGame() {
        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null || am.getRunningAppProcesses() == null) return;
        boolean killed = false;
        for (ActivityManager.RunningAppProcessInfo p : am.getRunningAppProcesses())
            if (p.processName.equals(getPackageName() + ":air")) { Process.killProcess(p.pid); killed = true; }
        if (killed) try { Thread.sleep(300); } catch (InterruptedException ignored) {}
    }

    private static int engineChar(String id) { return "knuckles".equals(id) ? 3 : 1; }

    // ---------------------------------------------------------------- the page's bridge
    private final class Bridge {
        @JavascriptInterface
        public String call(String name, String json) {
            try {
                JSONObject a = json == null || json.isEmpty() ? new JSONObject() : new JSONObject(json);
                Object r = handle(name, a);
                return r == null ? "" : r.toString();
            } catch (Throwable t) {
                android.util.Log.w("sk", "bridge " + name, t);
                return "";
            }
        }
    }

    private Object handle(String name, JSONObject a) throws Exception {
        switch (name) {
            case "state": {
                boolean ready = SkPaths.artReady(this);
                JSONObject o = new JSONObject();
                o.put("ready", ready);
                o.put("setup", setup);
                o.put("mode", "menu");
                o.put("slots", ready ? SkState.slots(this) : new JSONArray());
                o.put("last", ready ? SkState.last(this) : -1);
                o.put("o", SkState.options(this, -2));
                o.put("canShortcut", env().canShortcut(this));
                o.put("sound", SkState.sound(this));
                return o;
            }
            case "import": ui.post(this::pickRom); return null;
            case "exit": ui.post(this::finish); return null;
            case "continue": {
                int s = a.getInt("slot"), pl = SkState.place(this, s);
                if (pl >= 0) ui.post(() -> play(SkState.continueLaunch(this, pl), pl, who(s)));
                return null;
            }
            case "newgame": {
                int s = SkState.place(this, a.getInt("slot")), ch = engineChar(a.optString("ch"));
                if (s < 0) return null; // no place for this menu slot: never start it as No save
                ui.post(() -> play(SkState.newLaunch(this, s, ch), s, ch == 3 ? "Knuckles" : "Sonic"));
                return null;
            }
            case "nosave": {
                int ch = engineChar(a.optString("ch"));
                ui.post(() -> play(SkState.newLaunch(this, -1, ch), -1, ch == 3 ? "Knuckles" : "Sonic"));
                return null;
            }
            case "level": {
                int ch = engineChar(a.optString("ch"));
                String z = a.optString("zone");
                int act = a.optInt("act", 1);
                ui.post(() -> play(SkState.levelLaunch(this, z, act, ch), -1, ch == 3 ? "Knuckles" : "Sonic"));
                return null;
            }
            case "delete": {
                int s = SkState.place(this, a.getInt("slot"));
                if (s >= 0) Slots.delete(this, SkState.game(), s);
                return null;
            }
            case "opt": SkState.setOption(this, a.getString("k"), a.get("v").toString(), SkState.place(this, a.optInt("slot", -2))); return null;
            case "optslot": return null;
            case "shortcut": ui.post(() -> { if (!env().pinShortcut(this)) js("window.toast&&0"); }); return null;
            case "soundtrack": {
                String op = a.optString("op");
                env().soundtrack(this, op.equals("start"));
                return null;
            }
            case "airmenus": ui.post(() -> {
                killGame();
                startActivity(new Intent(this, GameActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            }); return null;
            case "licences": ui.post(this::showLicences); return null;
            default: return null;
        }
    }

    private void showLicences() {
        String text = env().appLabel() + " (this app) is MIT licensed. It runs on Sonic 3 A.I.R. (GPL-3.0) and SDL2 (zlib), with libogg and libvorbis (BSD). "
                + "No game data is in the app: the pictures are cut from your own ROM.\n\nComplete source and the full licence texts:\n" + env().sourceUrl();
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Licences and source").setMessage(text)
                .setPositiveButton("Open source", (d, w) -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(env().sourceUrl()))))
                .setNegativeButton("Close", null).show();
    }
}

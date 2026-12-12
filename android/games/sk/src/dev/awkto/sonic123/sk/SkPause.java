// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.sk;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.FrameLayout;

import org.eukaryot.sonic3air.Sonic123Menu;
import org.eukaryot.sonic3air.Sonic123Native;
import org.json.JSONObject;

import dev.awkto.sonic123.menu.GameMenuHost;
import dev.awkto.sonic123.menu.MenuPrefs;

/**
 * The pause screen of the game (mockup 9, "Pause"): the same page as the menu in a WebView over the game, in the game's process. Start and
 * Back open it (GameMenuHost's custom pause hook), never A.I.R.'s own pause menu. Options change live.
 */
public final class SkPause implements GameMenuHost.CustomPause {
    private WebView web;
    private FrameLayout holder;
    private GameMenuHost host;
    /** what the page needs from the running game: the host (custom pause) or a pause skin's Control */
    private Ctl host2;

    private interface Ctl {
        GameMenuHost.Engine engine();
        int slot();
        String who();
        void resume();
        void restart();
        void map();
        void quit();
    }

    private static Ctl of(GameMenuHost h) {
        return new Ctl() {
            public GameMenuHost.Engine engine() { return h.engine(); }
            public int slot() { return h.slot(); }
            public String who() { return h.who(); }
            public void resume() { h.customResume(); }
            public void restart() { h.customRestart(); }
            public void map() { h.customMap(); }
            public void quit() { h.customQuit(); }
        };
    }

    private static Ctl of(GameMenuHost.Control c) {
        return new Ctl() {
            public GameMenuHost.Engine engine() { return c.engine(); }
            public int slot() { return c.slot(); }
            public String who() { return c.who(); }
            public void resume() { c.resume(); }
            public void restart() { c.restart(); }
            public void map() { c.openMap(); }
            public void quit() { c.quit(); }
        };
    }

    /** the skin to register in the game process (GameMenuHost.registerSkin): one page shared by every pause; the S&amp;K pad rules */
    public static GameMenuHost.Factory factory() {
        final SkPause one = new SkPause();
        return new GameMenuHost.Factory() {
            @Override public GameMenuHost.PauseSkin create() { return one.skin(); }
            @Override public boolean noSuperButton() { return true; }
            @Override public boolean superWithEmeralds() { return true; }
        };
    }

    /** the pause skin registered for a launch (GameMenuHost.EXTRA_SKIN): the same page, driven through the skin's Control */
    public GameMenuHost.PauseSkin skin() {
        return (act, ctl) -> {
            host2 = of(ctl);
            if (!showPage(act)) return null;
            return new GameMenuHost.Handle() {
                @Override public void close() { SkPause.this.close(); }
                @Override public boolean back() { return SkPause.this.back(); }
            };
        };
    }
    private boolean loaded, shown;
    private String queued;

    @Override
    public boolean show(Activity act, GameMenuHost h) {
        host = h;
        host2 = of(h);
        return showPage(act);
    }

    private boolean showPage(Activity act) {
        if (!SkPaths.artReady(act)) return false;
        try {
            if (web == null) {
                holder = new FrameLayout(act);
                holder.setBackgroundColor(0xFF000000);
                holder.setClickable(true);
                holder.setOnApplyWindowInsetsListener((v, in) -> {
                    android.graphics.Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    v.setPadding(i.left, i.top, i.right, i.bottom);
                    return in;
                });
                web = WebHost.create(act, new Bridge(act), () -> {
                    loaded = true;
                    if (queued != null) { web.evaluateJavascript(queued, null); queued = null; }
                });
                holder.addView(web, new FrameLayout.LayoutParams(-1, -1));
                web.loadUrl(WebHost.START + "#pause");
            }
            ViewGroup root = (ViewGroup) act.getWindow().getDecorView();
            if (holder.getParent() != null) ((ViewGroup) holder.getParent()).removeView(holder);
            root.addView(holder, new FrameLayout.LayoutParams(-1, -1));
            holder.requestApplyInsets();
            shown = true;
            String code = "window.__pause&&window.__pause(" + pauseState(act) + ")";
            if (loaded) web.evaluateJavascript(code, null); else queued = code;
            web.requestFocus();
            return true;
        } catch (Throwable t) {
            android.util.Log.w("sk", "pause", t);
            return false;
        }
    }

    private String pauseState(Activity act) throws Exception {
        int key = host2.engine().zoneKey(), lives = 3;
        try { lives = Sonic123Menu.nativeInfo(2); } catch (Throwable ignored) {}
        int em = Math.max(0, host2.engine().emeralds());
        String zone = SkState.zoneId(key);
        int act1 = (key & 0xFF) + 1;
        if (!zone.equals("hpz") && (key >> 8) < 0x16 && act1 > 2) act1 = 1;
        if (zone.equals("hpz") || zone.equals("ssz") || zone.equals("ddz")) act1 = 1;
        String who = host2.who() != null ? host2.who() : "Sonic";
        JSONObject p = new JSONObject().put("zone", zone).put("act", act1).put("ch", who.startsWith("Knuckles") ? "knuckles" : "sonic")
                .put("lives", lives).put("em", em & 0x7F);
        JSONObject s = new JSONObject().put("pause", p).put("zone", zone).put("slot", host2.slot()).put("o", SkState.options(act, host2.slot())).put("sound", SkState.sound(act));
        return s.toString();
    }

    @Override
    public boolean back() {
        if (web == null) return false;
        // the page decides: options / map go back to the pause page, the pause page itself resumes the game
        final boolean[] r = { false };
        final Object lock = new Object();
        web.post(() -> web.evaluateJavascript("(window.__back&&window.__back())?'1':'0'", v -> {
            if (!"\"1\"".equals(v) && host2 != null) host2.resume();
        }));
        return true;
    }

    @Override
    public void close() {
        shown = false;
        if (holder != null && holder.getParent() != null) ((ViewGroup) holder.getParent()).removeView(holder);
    }

    private final class Bridge {
        private final Activity act;

        Bridge(Activity a) { act = a; }

        @JavascriptInterface
        public String call(String name, String json) {
            try {
                JSONObject a = json == null || json.isEmpty() ? new JSONObject() : new JSONObject(json);
                switch (name) {
                    case "state": {
                        JSONObject o = new JSONObject().put("ready", true).put("mode", "pause").put("slots", new org.json.JSONArray()).put("last", -1);
                        o.put("o", SkState.options(act, host2 != null ? host2.slot() : -1));
                        return o.toString();
                    }
                    case "resume": act.runOnUiThread(() -> host2.resume()); return "";
                    case "restart": act.runOnUiThread(() -> host2.restart()); return "";
                    case "map": act.runOnUiThread(() -> host2.map()); return "";
                    case "quit": act.runOnUiThread(() -> host2.quit()); return "";
                    case "opt": {
                        final String k = a.getString("k"), v = a.get("v").toString();
                        final int slot = a.optInt("slot", host2.slot());
                        SkState.setOption(act, k, v, slot);
                        act.runOnUiThread(() -> live(k, v));
                        return "";
                    }
                    case "soundtrack": {
                        SkPaths.env().soundtrack(act, a.optString("op").equals("start"));
                        return "";
                    }
                    default: return "";
                }
            } catch (Throwable t) {
                android.util.Log.w("sk", "pause bridge " + name, t);
                return "";
            }
        }
    }

    /** a changed option reaches the running game at once */
    private void live(String k, String v) {
        try {
            int n = Integer.parseInt(v);
            switch (k) {
                case "zoom": Sonic123Native.setZoom(n >= 2 ? 125 : 100); break;
                case "ff": Sonic123Native.setFastForwardSpeed(n); break;
                case "skipEnd": case "skipCut": break;
                case "music": host2.engine().applyVolume(MenuPrefs.MUSIC_VOLUME, n * 10); break;
                case "sfx": host2.engine().applyVolume(MenuPrefs.SFX_VOLUME, n * 10); break;
                case "jump": host2.engine().applyRule("jumpVol", n >= 10 ? "100" : n >= 5 ? "50" : "20"); break;
                default:
            }
        } catch (NumberFormatException e) {
            if (k.startsWith("skip")) Sonic123Native.setSkipWaiting(v.equals("off") ? 0 : v.equals("on") ? 1 : 2);
        } catch (Throwable t) {
            android.util.Log.w("sk", "live " + k, t);
        }
    }
}

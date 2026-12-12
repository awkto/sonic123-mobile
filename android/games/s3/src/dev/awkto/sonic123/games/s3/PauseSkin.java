// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games.s3;

import android.app.Activity;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.FrameLayout;

import org.eukaryot.sonic3air.Sonic123Menu;
import org.eukaryot.sonic3air.Sonic123Native;
import org.json.JSONObject;

import dev.awkto.sonic123.menu.GameDef;
import dev.awkto.sonic123.menu.GameMenuHost;
import dev.awkto.sonic123.menu.MenuPrefs;
import dev.awkto.sonic123.menu.PlayModes;
import dev.awkto.sonic123.menu.SlotConfig;
import dev.awkto.sonic123.ui.FullScreen;

/**
 * The pause screen over the game (game process): the page's "pause" screen in a WebView in the game's window. Start and Back (and the
 * pad's START) reach it through GameMenuHost, which pauses the engine first and never lets A.I.R.'s own pause menu show. Options changes
 * apply to the running game at once.
 */
public final class PauseSkin implements GameMenuHost.PauseSkin {
    private WebView web;          // kept between pauses: the page is loaded once
    private boolean loaded;

    @Override
    public GameMenuHost.Handle show(Activity act, GameMenuHost.Control ctl) {
        final FrameLayout root = new FrameLayout(act);
        root.setBackgroundColor(0xFF000000);
        root.setClickable(true);
        Bridge.Host host = new Bridge.Host() {
            @Override public Activity activity() { return act; }

            @Override
            public JSONObject command(String cmd, JSONObject a) throws Exception { return PauseSkin.this.command(act, ctl, cmd, a); }
        };
        if (web == null) {
            web = PageView.create(act, new Bridge(new Bridge.Host() { // the Bridge is bound to the first Host: route through the current one
                @Override public Activity activity() { return current.activity(); }

                @Override
                public JSONObject command(String cmd, JSONObject a) throws Exception { return current.command(cmd, a); }
            }), () -> loaded = true);
            current = host;
            web.loadUrl(PageView.BASE + "?pause=1");
        } else {
            current = host;
            if (loaded) PageView.js(web, "window.__showPause&&window.__showPause()");
        }
        if (web.getParent() != null) ((ViewGroup) web.getParent()).removeView(web);
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));
        root.setOnApplyWindowInsetsListener((v, in) -> {
            Rect s = FullScreen.safe(in, FullScreen.active(v.getContext()));
            v.setPadding(s.left, s.top, s.right, s.bottom);
            return in;
        });
        ViewGroup decor = (ViewGroup) act.getWindow().getDecorView();
        decor.addView(root, new FrameLayout.LayoutParams(-1, -1));
        root.requestApplyInsets();
        web.requestFocus();
        final WebView w = web;
        return new GameMenuHost.Handle() {
            @Override
            public void close() {
                root.removeView(w);
                decor.removeView(root);
            }

            @Override
            public boolean back() {
                PageView.js(w, "window.__back&&window.__back(true)"); // one page back, or resume
                return true;
            }
        };
    }

    private Bridge.Host current;

    /** an S3&K game played as Knuckles (the engine's lead 3 / 4, or the run's who) */
    private static boolean knuckles(GameMenuHost.Control ctl, int ch) {
        String w = ctl.who();
        return ch == 3 || ch == 4 || (w != null && w.startsWith("Knuckles"));
    }

    private JSONObject command(Activity act, GameMenuHost.Control ctl, String cmd, JSONObject a) throws Exception {
        GameMenuHost.Engine eng = ctl.engine();
        switch (cmd) {
            case "ps": {
                SlotConfig sc = ctl.config();
                int ch = sc.character >= 0 ? sc.character : MenuPrefs.getInt(act, "s3NoSaveChar", 0);
                int key = ctl.zoneKey(), zi = key >= 0 ? key >> 8 : 0, z = 0;
                for (int i = 0; i < Model.ZONE_NO.length; i++) if (Model.ZONE_NO[i] == zi) z = i;
                int lives = -1;
                try {
                    lives = Sonic123Menu.nativeInfo(2);
                } catch (Throwable ignored) {
                }
                return new JSONObject().put("zone", Model.ZONES[z]).put("act", key >= 0 ? (key & 0xFF) + 1 : 1).put("ch", knuckles(ctl, ch) ? "knuckles" : Model.charId(ch))
                        .put("lives", Math.max(0, lives)).put("em", Math.max(0, eng.emeralds()) & 0x7F).put("slot", MenuEnv.get().menuSlot(ctl.slot()))
                        .put("tails", PlayModes.hasTailsSidekick("s3k", "s3", ch, -1)).put("assist", sc.on(PlayModes.FLIGHT_ASSIST))
                        .put("map", eng.hasMap()).put("restart", eng.canRestart());
            }
            case "p.resume": act.runOnUiThread(ctl::resume); return new JSONObject();
            case "p.restart": act.runOnUiThread(ctl::restart); return new JSONObject();
            case "p.map": act.runOnUiThread(ctl::openMap); return new JSONObject();
            case "p.quit": act.runOnUiThread(ctl::quit); return new JSONObject();
            case "optionApplied": { // a changed option reaches the running game
                String k = a.getString("k"), v = a.getString("v");
                int n = Integer.parseInt(v);
                try {
                    switch (k) {
                        case "zoom": Sonic123Native.setZoom(n >= 1 ? 125 : 100); break;
                        case "ff": Sonic123Native.setFastForwardSpeed(2 + n); break;
                        case "skip": Sonic123Native.setSkipWaiting(n); break;
                        case "side": Sonic123Native.setSidekickMode(n); break;
                        case "music": eng.applyVolume(MenuPrefs.MUSIC_VOLUME, n * 10); break;
                        case "sfx": eng.applyVolume(MenuPrefs.SFX_VOLUME, n * 10); break;
                        case "jump": eng.applyRule(PlayModes.JUMP_VOL, v); break;
                        case "assist": eng.applyRule(PlayModes.FLIGHT_ASSIST, v); break;
                        default: break;
                    }
                } catch (Throwable t) {
                    android.util.Log.w("sonic3", "live " + k, t);
                }
                return new JSONObject();
            }
            default:
                return null;
        }
    }
}

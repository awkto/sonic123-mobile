// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games.s3k;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;

import org.json.JSONObject;

/**
 * The page's door to the app: one call, a command name and a JSON argument, answering with JSON. The menu activity and the pause screen
 * each give it a Host for what only they can do (the file picker, the game's pause, quitting).
 */
public final class Bridge {
    /** the screen the page is on */
    interface Host {
        Activity activity();
        /** the page's own extras, see the commands; return null when the host does not know the command */
        JSONObject command(String cmd, JSONObject args) throws Exception;
    }

    private final Host host;
    private final Handler ui = new Handler(Looper.getMainLooper());

    Bridge(Host host) { this.host = host; }

    @JavascriptInterface
    public String call(String cmd, String json) {
        try {
            JSONObject a = json == null || json.isEmpty() ? new JSONObject() : new JSONObject(json);
            final Activity act = host.activity();
            switch (cmd) {
                case "state":
                    return Model.state(act, a.optInt("slot", -1)).toString();
                case "option": {
                    boolean ok = Model.setOption(act, a.getString("k"), a.getString("v"), a.optInt("slot", -1));
                    if (ok) host.command("optionApplied", a); // the pause screen applies it to the running game
                    return new JSONObject().put("ok", ok).toString();
                }
                case "newgame":
                    ui.post(() -> Model.startNew(act, a.optInt("slot", -1), a.optString("mode", "s3k"), a.optString("lead", "sonic")));
                    return "{}";
                case "continue":
                    ui.post(() -> Model.continueSlot(act, a.optInt("slot", 0)));
                    return "{}";
                case "level":
                    ui.post(() -> Model.level(act, a.optString("zone", "aiz"), a.optInt("act", 1), a.optString("mode", "s3k"), a.optString("lead", "sonic")));
                    return "{}";
                case "delete":
                    Model.delete(act, a.optInt("slot", -1));
                    return "{}";
                case "airmenus":
                    ui.post(() -> Model.airMenus(act));
                    return "{}";
                case "soundtrack":
                    MenuEnv.get().soundtrackAction(act, "delete".equals(a.optString("op")));
                    return "{}";
                case "shortcut":
                    return new JSONObject().put("ok", MenuEnv.get().pinShortcut(act)).toString();
                default: {
                    JSONObject r = host.command(cmd, a);
                    return r != null ? r.toString() : "{\"error\":\"unknown\"}";
                }
            }
        } catch (Exception e) {
            android.util.Log.w("s3k", "bridge " + cmd, e);
            return "{\"error\":" + JSONObject.quote(String.valueOf(e.getMessage())) + "}";
        }
    }
}

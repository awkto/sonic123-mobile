// SPDX-License-Identifier: MIT
package dev.awkto.sonic123;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Picks the game: one row per game with Play and "Import Data.rsdk" (Storage Access Framework picker, copied into the
 * game's own folder in app storage). Each game runs in RsdkActivity on the same engine library.
 */
public class LauncherActivity extends Activity {
    private static final String PREFS = "launcher";
    private final TextView[] status = new TextView[Games.IDS.length];
    private final Button[] play = new Button[Games.IDS.length];
    private final Button[] pick = new Button[Games.IDS.length];
    private final Button[] quick = new Button[Games.IDS.length];
    private Button settingsButton;
    private final ProgressBar[] progress = new ProgressBar[Games.IDS.length];

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(24), dp(24), dp(24), dp(24));

        TextView title = text(getString(R.string.app_name), 26, true);
        page.addView(title);
        TextView hint = text("Import the Data.rsdk of your own copy of each game (Sonic 1 / Sonic 2, 2013 mobile versions). "
                + "No game data comes with this app.", 14, false);
        hint.setAlpha(0.75f);
        page.addView(hint, lp(dp(6)));

        for (int i = 0; i < Games.IDS.length; i++) page.addView(gameRow(i), lp(dp(18)));

        // #5: screen orientation and the portrait controls (shared by both games)
        settingsButton = new Button(this);
        settingsButton.setOnClickListener(v -> openSettings());
        page.addView(settingsButton, lp(dp(22)));
        refreshSettings();

        ScrollView sv = new ScrollView(this);
        sv.addView(page);
        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        for (int i = 0; i < Games.IDS.length; i++) refresh(i);
    }

    private View gameRow(int i) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackgroundColor(0xFF1D2B45);
        card.addView(text(Games.TITLES[i], 20, true));
        status[i] = text("", 14, false);
        card.addView(status[i], lp(dp(4)));
        progress[i] = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress[i].setMax(100);
        progress[i].setVisibility(View.GONE);
        card.addView(progress[i], lp(dp(6)));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        play[i] = new Button(this);
        play[i].setText("Play");
        play[i].setOnClickListener(v -> startGame(Games.IDS[i]));
        pick[i] = new Button(this);
        pick[i].setText("Import Data.rsdk");
        pick[i].setOnClickListener(v -> {
            Intent pi = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            pi.addCategory(Intent.CATEGORY_OPENABLE);
            pi.setType("*/*");
            startActivityForResult(pi, i);
        });
        quick[i] = new Button(this);
        quick[i].setText("Start at…");
        quick[i].setOnClickListener(v -> pickStage(i));
        buttons.addView(play[i], new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        buttons.addView(quick[i], new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        buttons.addView(pick[i], new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        card.addView(buttons, lp(dp(8)));
        return card;
    }

    private void refresh(int i) {
        boolean has = Games.hasData(this, Games.IDS[i]);
        long mb = has ? Games.dataFile(this, Games.IDS[i]).length() / (1024 * 1024) : 0;
        status[i].setText(has ? "Data.rsdk imported (" + mb + " MB)" : "No Data.rsdk yet");
        play[i].setEnabled(has);
        quick[i].setEnabled(has);
        pick[i].setText(has ? "Replace Data.rsdk" : "Import Data.rsdk");
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req < 0 || req >= Games.IDS.length || res != RESULT_OK || data == null || data.getData() == null) return;
        final int i = req;
        Uri uri = data.getData();
        pick[i].setEnabled(false);
        play[i].setEnabled(false);
        quick[i].setEnabled(false);
        progress[i].setVisibility(View.VISIBLE);
        progress[i].setProgress(0);
        status[i].setText("Copying Data.rsdk…");
        DataImporter.importAsync(this, Games.IDS[i], uri, new DataImporter.Listener() {
            @Override
            public void onProgress(int percent) {
                progress[i].setProgress(percent);
            }

            @Override
            public void onDone(String error) {
                progress[i].setVisibility(View.GONE);
                pick[i].setEnabled(true);
                refresh(i);
                if (error != null) status[i].setText("Import failed: " + error);
            }
        });
    }

    private void refreshSettings() {
        settingsButton.setText("Settings: " + Prefs.ORIENTATION_TITLES[Prefs.orientation(this)] + ", controls "
                + Prefs.SIZE_TITLES[Prefs.controlSize(this)].toLowerCase() + " / " + Prefs.OPACITY_TITLES[Prefs.controlOpacity(this)].toLowerCase()
                + "; fast-forward " + Prefs.FF_SPEED_TITLES[Prefs.ffSpeed(this)] + ", zoom " + Prefs.ZOOM_TITLES[Prefs.zoom(this)].toLowerCase()
                + ", skip act end " + Prefs.SKIP_TITLES[Prefs.skipActEnd(this)].toLowerCase());
    }

    private void openSettings() {
        String[] items = { "Screen orientation: " + Prefs.ORIENTATION_TITLES[Prefs.orientation(this)],
                "Portrait controls size: " + Prefs.SIZE_TITLES[Prefs.controlSize(this)],
                "Portrait controls opacity: " + Prefs.OPACITY_TITLES[Prefs.controlOpacity(this)],
                "Fast-forward speed: " + Prefs.FF_SPEED_TITLES[Prefs.ffSpeed(this)], // #6
                "Zoom out (zones): " + Prefs.ZOOM_TITLES[Prefs.zoom(this)], // #7
                "Skip act end: " + Prefs.SKIP_TITLES[Prefs.skipActEnd(this)] }; // #8
        String[][] choices = { Prefs.ORIENTATION_TITLES, Prefs.SIZE_TITLES, Prefs.OPACITY_TITLES, Prefs.FF_SPEED_TITLES,
                Prefs.ZOOM_TITLES, Prefs.SKIP_TITLES };
        String[] keys = { "orientation", "controlSize", "controlOpacity", "ffSpeed", "zoom", "skipActEnd" };
        new AlertDialog.Builder(this).setTitle("Settings").setItems(items, (d, which) -> {
            String[] titles = choices[which];
            String key = keys[which];
            int[] current = { Prefs.orientation(this), Prefs.controlSize(this), Prefs.controlOpacity(this), Prefs.ffSpeed(this),
                    Prefs.zoom(this), Prefs.skipActEnd(this) };
            int cur = current[which];
            new AlertDialog.Builder(this).setTitle(items[which].substring(0, items[which].indexOf(':')))
                    .setSingleChoiceItems(titles, cur, (d2, v) -> {
                        Prefs.set(this, key, v);
                        refreshSettings();
                        d2.dismiss();
                    }).show();
        }).show();
    }

    /** quick start (#19): pick a zone / act, then a character; the game starts there (pause > Exit leads to its menu) */
    private void pickStage(int i) {
        new AlertDialog.Builder(this).setTitle(Games.TITLES[i] + ": start at")
                .setItems(Games.STAGES[i], (d, stage) -> new AlertDialog.Builder(this).setTitle(Games.STAGES[i][stage] + " as")
                        .setItems(Games.PLAYERS, (d2, player) -> startGame(Games.IDS[i], stage, player)).show())
                .show();
    }

    private void startGame(String id) {
        startGame(id, -1, 0);
    }

    private void startGame(String id, int stage, int player) {
        // one engine per process: a different game than the one still running in ":rsdk" needs a fresh process
        // The game has its own task (taskAffinity), so the app icon always opens this launcher; Play on the same game
        // brings it back, another game clears that task and starts over in a new process.
        Intent i = new Intent(this, RsdkActivity.class).putExtra(RsdkActivity.EXTRA_GAME, id)
                .putExtra(RsdkActivity.EXTRA_STAGE, stage).putExtra(RsdkActivity.EXTRA_PLAYER, player)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        String running = getSharedPreferences(PREFS, MODE_PRIVATE).getString("running", "");
        if (!id.equals(running) || stage >= 0) { // a quick start always needs a fresh engine
            killGameProcess();
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("running", id).commit();
            i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK);
        }
        startActivity(i);
    }

    private void killGameProcess() {
        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null || am.getRunningAppProcesses() == null) return;
        for (ActivityManager.RunningAppProcessInfo p : am.getRunningAppProcesses()) {
            if (p.processName.equals(getPackageName() + ":rsdk")) {
                Process.killProcess(p.pid);
                try { Thread.sleep(300); } catch (InterruptedException ignored) {}
            }
        }
    }

    private TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.START);
        return t;
    }

    private LinearLayout.LayoutParams lp(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = top;
        return p;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}

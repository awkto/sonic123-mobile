// SPDX-License-Identifier: MIT
package dev.awkto.sonic123;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.eukaryot.sonic3air.GameActivity;

import java.util.ArrayList;
import java.util.List;

import dev.awkto.sonic123.cd.CdActivity;
import dev.awkto.sonic123.cd.CdFiles;
import dev.awkto.sonic123.mania.ManiaActivity;
import dev.awkto.sonic123.mania.ManiaFiles;
import dev.awkto.sonic123.ui.FullScreen;
import dev.awkto.sonic123.menu.CdArt;
import dev.awkto.sonic123.menu.CdPadIcon;
import dev.awkto.sonic123.menu.EngineStart;
import dev.awkto.sonic123.menu.OptionsPage;
import dev.awkto.sonic123.menu.PlayModes;
import dev.awkto.sonic123.menu.Scope;
import dev.awkto.sonic123.menu.ScopePaths;
import dev.awkto.sonic123.menu.S3kSlots;
import dev.awkto.sonic123.menu.SlotConfig;
import dev.awkto.sonic123.menu.AirArt;
import dev.awkto.sonic123.menu.Art;
import dev.awkto.sonic123.menu.ArtView;
import dev.awkto.sonic123.menu.BmText;
import dev.awkto.sonic123.menu.GameDef;
import dev.awkto.sonic123.menu.GameMenuHost;
import dev.awkto.sonic123.menu.MenuPrefs;
import dev.awkto.sonic123.menu.MenuUi;
import dev.awkto.sonic123.menu.SettingsList;
import dev.awkto.sonic123.menu.Sheet;
import dev.awkto.sonic123.menu.Widgets;
import dev.awkto.sonic123.menu.Slots;

/**
 * Sonic Classics' menu (#9, the approved game-styled mockup): Games (card list or big carousel, a Continue card), each game's
 * save select (4 slots + No save; an empty slot asks "Who's playing?" and goes straight into the first act), Extras (intro
 * movies, start at any act) and Settings (shared by all games, plus importing the game data). Pictures and fonts come from the
 * player's own game data at runtime (Art, AirArt, CdArt); the games run in their own processes (RsdkActivity ":rsdk",
 * GameActivity ":air", CdActivity ":cd"). Sonic CD (TimeFlash) has its own slot screen with 4 or 8 slots, a time travel mode per slot,
 * and its own new game sheet (the approved mockup 3). Sonic Mania (RSDKv5, ManiaActivity ":mania") has the shared slot screen
 * on its own Mania Mode save file; a slot starts at once through Mania Mobile's direct start (ManiaFiles.request). Every game
 * shows 4 or 8 slots (Settings > Save slots per game).
 */
public class LauncherActivity extends Activity {
    private static final int REQ_IMPORT = 100; // + 0 s1, 1 s2, 2 s3 (ROM), 3 cd, 4 mania
    private static final int REQ_CD_VIDEOS = 120; // Sonic CD's videos from the Steam copy (several files)
    private String cdVideosCopying; // the progress line while they are copied, else null
    private static final String[] DATA = { "s1", "s2", "s3", "cd", "mania" };

    private MenuUi ui;
    private Art art;
    private FrameLayout root, screen;
    private String current = "home";
    private GameDef slotsGame;
    private int carousel = 0;
    private int insetTop, insetBottom;
    private Sheet sheet;
    private final String[] importing = new String[DATA.length];
    private String bundling; // a personal build installing its bundled game data: the progress line, else null

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        art = new Art(this);
        ui = new MenuUi(this, art);
        root = new FrameLayout(this);
        root.setBackgroundColor(MenuUi.BG);
        screen = new FrameLayout(this);
        root.addView(screen, new FrameLayout.LayoutParams(MenuUi.MATCH, MenuUi.MATCH));
        root.setOnApplyWindowInsetsListener((v, in) -> {
            // #29: full screen keeps clear of the cut-out only, else of the shown status and navigation bars too
            android.graphics.Rect safe = FullScreen.safe(in, FullScreen.on(this));
            int t = safe.top, b = safe.bottom;
            if (t != insetTop || b != insetBottom) {
                insetTop = t;
                insetBottom = b;
                render();
            }
            return in.consumeSystemWindowInsets();
        });
        getWindow().setStatusBarColor(0x00000000);
        FullScreen.apply(this); // #29: the bars hidden or shown, edge to edge either way
        setContentView(root);
        Slots.migrate(this); // the one Sonic 3 & Knuckles card: slot map of the three old cards' saves (nothing is deleted)
        handleIntent(getIntent());
        if (DataImporter.bundledPending(this)) installBundled();
        else extractMissingArt();
        Launchers.sync(this);
        render();
    }

    /** a personal build: the game data in the APK goes into place on the first start (and after an update that changed it) */
    private void installBundled() {
        killGames();
        bundling = "Preparing the game data…";
        DataImporter.installBundled(this, new DataImporter.Listener() {
            @Override
            public void onProgress(int percent) {
                bundling = "Preparing the game data… " + percent + "%";
                render();
            }

            @Override
            public void onDone(String error) {
                bundling = null;
                if (error != null) toast(error);
                extractMissingArt();
                render();
                if (ManiaFiles.hasData(LauncherActivity.this) && !MenuPrefs.has(LauncherActivity.this, MANIA_PLUS_ASKED)) maniaImported();
            }
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
        render();
    }

    private void handleIntent(Intent i) {
        String tab = i != null ? i.getStringExtra("openTab") : null;
        if (tab != null) {
            current = tab;
            closeSheet();
            i.removeExtra("openTab");
        }
        String g = i != null ? i.getStringExtra("openSlots") : null;
        if (g != null && GameDef.byId(g) != null) {
            slotsGame = GameDef.cardOf(GameDef.byId(g));
            current = "slots";
            closeSheet();
            i.removeExtra("openSlots");
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        restoreBanksWhenDone(0);
        art.forget(); // a game may have captured new pictures
        Launchers.sync(this);
        FullScreen.apply(this); // #29: the setting may have changed in a game
        render();
    }

    @Override
    protected void onPause() {
        stHandler.removeCallbacks(stPoll); // #37: polled again from onResume's render
        super.onPause();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) FullScreen.apply(this); // #29: again after a dialog or the file picker
    }

    @Override
    public void onBackPressed() {
        if (sheet != null && sheet.isOpen()) {
            closeSheet();
            return;
        }
        if (!current.equals("home")) {
            current = "home";
            render();
            return;
        }
        super.onBackPressed();
    }

    // ---------------------------------------------------------------- data and art
    private boolean hasData(GameDef g) {
        return hasData(g.data);
    }

    private boolean hasData(String data) {
        if (data.equals("cd")) return CdFiles.hasData(this);
        if (data.equals("mania")) return ManiaFiles.hasData(this);
        return data.equals("s3") ? DataImporter.romFile(this).isFile() : Games.hasData(this, data);
    }

    private void extractMissingArt() {
        for (String d : new String[] { "s1", "s2" }) {
            if (Games.hasData(this, d) && !art.extracted(d)) extractArt(d);
        }
        boolean rom = DataImporter.romFile(this).isFile();
        if (!AirArt.dataExtracted(art) || (rom && !AirArt.romExtracted(art))) extractAirArt();
        if (CdFiles.hasData(this) && !CdArt.extracted(art)) extractCdArt();
        if (ManiaFiles.hasData(this) && !dev.awkto.sonic123.menu.ManiaArt.extracted(art)) extractManiaArt();
    }

    /** Sonic Mania's menu art out of its Data.rsdk (ManiaArt) */
    private void extractManiaArt() {
        new Thread(() -> {
            dev.awkto.sonic123.menu.ManiaArt.extract(art, ManiaFiles.dataFile(this));
            runOnUiThread(this::render);
        }).start();
    }

    /** Sonic CD's menu art out of its Data.rsdk (CdArt) */
    private void extractCdArt() {
        new Thread(() -> {
            CdArt.extract(art, CdFiles.dataFile(this));
            Launchers.syncShortcuts(this);
            runOnUiThread(this::render);
        }).start();
    }

    /** #33: A.I.R.'s sprites from its data package, the title logos from the ROM (AirArt) */
    private void extractAirArt() {
        new Thread(() -> {
            AirArt.extract(this, art, DataImporter.romFile(this));
            Launchers.syncShortcuts(this);
            runOnUiThread(this::render);
        }).start();
    }

    private void extractArt(String d) {
        new Thread(() -> {
            art.extractRsdk(d, Games.dataFile(this, d));
            runOnUiThread(this::render);
        }).start();
    }

    private void pickData(int which) {
        Intent pi = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pi.addCategory(Intent.CATEGORY_OPENABLE);
        pi.setType("*/*");
        try {
            startActivityForResult(pi, REQ_IMPORT + which);
        } catch (Exception e) {
            toast("No file picker on this device");
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_CD_VIDEOS) {
            if (res == RESULT_OK && data != null) importCdVideos(data);
            return;
        }
        int which = req - REQ_IMPORT;
        if (which < 0 || which >= DATA.length || res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        killGames();
        importing[which] = "Copying…";
        render();
        DataImporter.importAsync(this, DATA[which], uri, new DataImporter.Listener() {
            @Override
            public void onProgress(int percent) {
                importing[which] = "Copying… " + percent + "%";
                render();
            }

            @Override
            public void onDone(String error) {
                importing[which] = null;
                if (error != null) toast(error);
                else if (which < 2) extractArt(DATA[which]);
                else if (which == 4) {
                    dev.awkto.sonic123.menu.ManiaArt.forget(art);
                    extractManiaArt();
                    maniaImported();
                }
                else if (which == 3) {
                    new java.io.File(art.dir("cd"), ".v1").delete();
                    extractCdArt();
                } else {
                    AirArt.forgetRom(art); // #33: the title logos of the new ROM
                    extractAirArt();
                }
                Launchers.sync(LauncherActivity.this);
                render();
            }
        });
    }

    // ---------------------------------------------------------------- Sonic Mania: Plus content
    private static final String MANIA_PLUS_ASKED = "maniaPlusAsked";

    /** a Sonic Mania Data.rsdk was imported: a pack with Plus content asks once whether to turn it on (off by default) */
    private void maniaImported() {
        boolean plus = ManiaFiles.isPlusPack(ManiaFiles.dataFile(this));
        MenuPrefs.putInt(this, MANIA_PLUS_ASKED, 1);
        if (!plus) {
            MenuPrefs.putInt(this, MenuPrefs.MANIA_PLUS_KEY, 0);
            toast("Sonic Mania is ready");
            return;
        }
        maniaPlusSheet(false);
    }

    /** Plus content Off / On for a Data.rsdk that has it; from Settings also Replace the file */
    private void maniaPlusSheet(boolean fromSettings) {
        Sheet s = newSheet(true);
        s.body.addView(ui.kicker("Sonic Mania · Data.rsdk", MenuUi.MUTE));
        s.body.addView(ui.bm("Plus content", "label", 26));
        TextView t = ui.text("This Data.rsdk includes Sonic Mania Plus content (Mighty, Ray, Encore Mode). Turn it on only if you own Plus.",
                15, MenuUi.MUTE, false);
        t.setPadding(0, ui.dp(10), 0, ui.dp(10));
        s.body.addView(t);
        LinearLayout seg = ui.row();
        seg.setBackground(ui.roundDp(MenuUi.PANEL2, 12));
        seg.setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4));
        TextView off = ui.text("Off", 16, 0xFFFFFFFF, true), on = ui.text("On", 16, 0xFFFFFFFF, true);
        Runnable paint = () -> {
            boolean v = MenuPrefs.getInt(this, MenuPrefs.MANIA_PLUS_KEY, 0) == 1;
            segOn(off, !v);
            segOn(on, v);
        };
        for (TextView b : new TextView[] { off, on }) {
            b.setGravity(Gravity.CENTER);
            b.setPadding(0, ui.dp(10), 0, ui.dp(10));
            b.setContentDescription("Plus content " + b.getText());
            final int v = b == on ? 1 : 0;
            MenuUi.pressable(b, x -> {
                MenuPrefs.putInt(this, MenuPrefs.MANIA_PLUS_KEY, v);
                paint.run();
                render();
            });
            seg.addView(b, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        }
        paint.run();
        s.body.addView(seg, gap(4));
        if (fromSettings) s.body.addView(menuButton("Replace Data.rsdk…", v -> {
            closeSheet();
            pickData(java.util.Arrays.asList(DATA).indexOf("mania"));
        }), gap(12));
        s.body.addView(goldButton("Done", v -> closeSheet()), gap(12));
        s.show();
    }

    // ---------------------------------------------------------------- Sonic CD: the videos (bring your own)
    /** "Add videos (Steam copy)…", or what is installed */
    private String cdVideosLine() {
        java.util.List<String> v = dev.awkto.sonic123.cd.CdFiles.installedVideos(this);
        if (v.isEmpty()) return "Add videos (Steam copy)…";
        boolean endings = v.contains("Good_Ending") && v.contains("Bad_Ending");
        if (endings) return "Ending videos: installed" + (v.contains("Opening") ? " + opening" : "");
        return v.size() + " video" + (v.size() > 1 ? "s" : "") + " installed";
    }

    private void pickCdVideos() {
        Intent pi = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pi.addCategory(Intent.CATEGORY_OPENABLE);
        pi.setType("*/*");
        pi.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(pi, REQ_CD_VIDEOS);
        } catch (Exception e) {
            toast("No file picker on this device");
        }
    }

    private void importCdVideos(Intent data) {
        List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null)
            for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
        else if (data.getData() != null) uris.add(data.getData());
        if (uris.isEmpty()) return;
        killGames();
        cdVideosCopying = "Copying…";
        render();
        DataImporter.importCdVideosAsync(this, uris, new DataImporter.Listener() {
            @Override
            public void onProgress(int percent) {
                cdVideosCopying = "Copying… " + percent + "%";
                render();
            }

            @Override
            public void onDone(String error) {
                cdVideosCopying = null;
                toast(error != null ? error : cdVideosLine());
                render();
            }
        });
    }

    /** the installed videos: which, their size; add more or remove them (they are big) */
    private void cdVideosSheet() {
        java.util.List<String> v = dev.awkto.sonic123.cd.CdFiles.installedVideos(this);
        Sheet s = newSheet(true);
        s.body.addView(ui.kicker("Sonic CD · videos", MenuUi.MUTE));
        s.body.addView(ui.bm(cdVideosLine(), "label", 22).maxWidth(ui.dp(340)));
        TextView t = ui.text("From your own Steam copy of Sonic CD (its videos folder): " + String.join(", ", v).replace('_', ' ') + " · "
                + mb(dev.awkto.sonic123.cd.CdFiles.videosSize(this)) + " MB. The game plays the endings after the final boss and the "
                + "opening on the title.", 15, MenuUi.MUTE, false);
        t.setPadding(0, ui.dp(10), 0, ui.dp(6));
        s.body.addView(t);
        s.body.addView(menuButton("Add videos…", x -> {
            closeSheet();
            pickCdVideos();
        }), gap(10));
        s.body.addView(menuButton("Remove the videos", x -> {
            closeSheet();
            killGames();
            dev.awkto.sonic123.cd.CdFiles.removeVideos(this);
            toast("Sonic CD videos removed");
            render();
        }), gap(10));
        s.body.addView(goldButton("Done", x -> closeSheet()), gap(12));
        s.show();
    }

    private static String dataName(String d) {
        if (d.equals("cd")) return "Sonic CD Data.rsdk";
        if (d.equals("mania")) return "Sonic Mania Data.rsdk";
        return d.equals("s3") ? "Sonic 3 & Knuckles ROM" : (d.equals("s1") ? "Sonic 1" : "Sonic 2") + " Data.rsdk";
    }

    // ---------------------------------------------------------------- render
    private void render() {
        if (screen == null) return;
        screen.removeAllViews();
        stLines.clear(); // #37: the soundtrack progress views of the new screen register again
        stCardSub = stCardPill = null;
        View v;
        switch (current) {
            case "slots": v = slotsScreen(slotsGame); break;
            case "extras": v = tabbed(extrasScreen(), "extras"); break;
            case "settings": v = tabbed(settingsScreen(), "settings"); break;
            default: v = tabbed(homeScreen(), "home"); break;
        }
        screen.addView(v, new FrameLayout.LayoutParams(MenuUi.MATCH, MenuUi.MATCH));
        if (bundling != null) { // a personal build installing its bundled data: a note over the menu until it is done
            LinearLayout note = ui.column();
            note.setGravity(Gravity.CENTER);
            note.setBackgroundColor(0xE60B1228);
            note.setClickable(true);
            note.addView(ui.bm("Sonic Classics", "label", 30));
            TextView t = ui.text(bundling, 16, MenuUi.GOLD, true);
            t.setPadding(0, ui.dp(12), 0, 0);
            note.addView(t);
            TextView t2 = ui.text("Your games are copied into place once. It takes a few seconds.", 13, MenuUi.MUTE, false);
            t2.setPadding(ui.dp(24), ui.dp(8), ui.dp(24), 0);
            t2.setGravity(Gravity.CENTER);
            note.addView(t2);
            screen.addView(note, new FrameLayout.LayoutParams(MenuUi.MATCH, MenuUi.MATCH));
        }
        stPoll.run(); // #37: soundtrack state on the new screen (keeps polling while a download runs)
    }

    private View tabbed(View content, String active) {
        LinearLayout col = ui.column();
        col.addView(content, new LinearLayout.LayoutParams(MenuUi.MATCH, 0, 1f));
        LinearLayout tabs = ui.row();
        tabs.setBackgroundColor(MenuUi.TAB_BG);
        tabs.setPadding(ui.dp(8), ui.dp(6), ui.dp(8), ui.dp(10) + insetBottom);
        String[][] t = { { "home", "Games", "monitor-e" }, { "extras", "Extras", "monitor-d" }, { "settings", "Settings", "monitor-c" } };
        for (String[] tab : t) {
            boolean on = tab[0].equals(active);
            LinearLayout b = ui.column();
            b.setGravity(Gravity.CENTER_HORIZONTAL);
            b.setMinimumHeight(ui.dp(52));
            ArtView icon = ui.art("s1/" + tab[2], true).mode(ArtView.CONTAIN);
            if (!icon.has()) icon.set(art.get("s2/" + tab[2]), true);
            icon.setAlpha(on ? 1f : 0.55f);
            b.addView(icon, new LinearLayout.LayoutParams(ui.dp(28), ui.dp(28)));
            TextView label = ui.text(tab[1], 13, on ? 0xFFFFFFFF : 0xFF8A94B8, true);
            label.setPadding(0, ui.dp(3), 0, ui.dp(3));
            label.setGravity(Gravity.CENTER);
            b.addView(label, new LinearLayout.LayoutParams(MenuUi.WRAP, MenuUi.WRAP));
            View bar = new View(this);
            bar.setBackground(ui.roundDp(on ? MenuUi.GOLD : 0, 2));
            b.addView(bar, new LinearLayout.LayoutParams(ui.dp(26), ui.dp(3)));
            b.setContentDescription(tab[1]);
            b.setClickable(true);
            b.setOnClickListener(v -> {
                current = tab[0];
                render();
            });
            tabs.addView(b, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        }
        View line = new View(this);
        line.setBackgroundColor(0xFF1E2852);
        col.addView(line, new LinearLayout.LayoutParams(MenuUi.MATCH, Math.max(1, ui.dp(1))));
        col.addView(tabs, new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP));
        return col;
    }

    /** the header with a zone picture fading into the background (.top-art) */
    private View topArt(String bgArt, String kicker, String title, String sub) {
        FrameLayout f = ui.frame();
        ArtView bg = ui.art(bgArt, true);
        f.addView(bg, new FrameLayout.LayoutParams(MenuUi.MATCH, MenuUi.MATCH));
        View grad = new View(this);
        grad.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] { 0x260B1228, 0x8C0B1228, MenuUi.BG }));
        f.addView(grad, new FrameLayout.LayoutParams(MenuUi.MATCH, MenuUi.MATCH));
        LinearLayout col = ui.column();
        col.setPadding(ui.dp(20), ui.dp(30) + insetTop, ui.dp(20), ui.dp(16));
        if (kicker != null) col.addView(ui.kicker(kicker, 0xFFDDE3F6));
        BmText t = ui.bm(title, "label", 42);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(MenuUi.WRAP, MenuUi.WRAP);
        tp.topMargin = ui.dp(4);
        col.addView(t, tp);
        if (sub != null) {
            TextView s = ui.text(sub, 13, 0xFFDDE3F6, false);
            s.setPadding(0, ui.dp(4), 0, 0);
            col.addView(s);
        }
        f.addView(col, new FrameLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP));
        return f;
    }

    private ScrollView scroll(View content) {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(content);
        return sv;
    }

    // ---------------------------------------------------------------- Games
    private String cardBack(GameDef g) {
        if (g.isMania()) { // the last slot's picture (captured in the game), else its zone's save select picture
            Slots.Slot s = lastSlot(g);
            if (s != null && art.get("thumb/mania-" + s.index) != null) return "thumb/mania-" + s.index;
            return g.zoneArt(s != null && s.zoneKey >= 0 ? s.zoneKey : 0);
        }
        if (g.isCd()) { // the last slot's picture (captured in the game), else the Time Attack picture of its zone
            Slots.Slot s = lastSlot(g);
            if (s != null && art.get("thumb/cd-" + s.index) != null) return "thumb/cd-" + s.index;
            return s != null && s.cdZone >= 0 ? g.zoneArt(s.cdZone) : "cd/ta-pp";
        }
        if (g.isAir()) { // #33: A.I.R.'s act-select preview of the last slot's zone, else of the game's first zone
            Slots.Slot s = lastSlot(g);
            String z = AirArt.zoneName(s != null && s.zoneKey >= 0 && !s.complete ? s.zoneKey : g.airStartZone());
            if (art.get(z) != null) return z;
        }
        switch (g.id) {
            case "s1": return "s1/zone-0";
            case "s2": return "s2/zone-0";
            case "s3": return firstArt("s3/zone-0600", "s3/zone-0000");
            case "sk": return firstArt("s3/zone-0700", "s3/zone-0400");
            default: return firstArt("s3/zone-0000", "s3/zone-0100");
        }
    }

    private String firstArt(String... names) {
        for (String n : names)
            if (art.get(n) != null) return n;
        return names[0];
    }

    private String hero(GameDef g) {
        if (g.isCd()) return "cd/sonic-amy"; // the 2011 menu art (the mockup's choice)
        if (g.isMania()) return "mania/title-sonic"; // the title screen's Sonic (the mockup's choice)
        if (g.isAir()) { // #33: A.I.R.'s data-select sprite of the last slot's character
            Slots.Slot s = lastSlot(g);
            int c = s != null ? s.character : g.airDefaultChar();
            return "air/char-" + AirArt.CHARS[Math.max(0, Math.min(AirArt.CHARS.length - 1, c))];
        }
        return g.id.equals("s1") ? "s1/char-sonic" : g.id.equals("s2") ? "s2/char-tails" : null;
    }

    /** the card's logo, from the game's own data (A.I.R. games: read from the ROM, AirArt) */
    private String logo(GameDef g) {
        if (g.isCd()) return "cd/logo";
        if (g.isMania()) return "mania/logo";
        return g.isAir() ? g.airLogo() : g.data + "/logo";
    }

    /** the A.I.R. art is pixel art at its own size: drawn without smoothing */
    private static boolean pixelArt(String name) {
        return name != null && (name.startsWith("air/") || name.startsWith("cd/") || name.startsWith("mania/"));
    }

    /** the slot played last, or null */
    private Slots.Slot lastSlot(GameDef g) {
        if (!hasData(g)) return null;
        Slots.Slot best = null;
        for (Slots.Slot s : Slots.read(this, g))
            if (!s.empty && (best == null || s.lastPlayed > best.lastPlayed)) best = s;
        return best;
    }

    /** "Slot 2 · Chemical Plant Zone 1", "No saves yet", or what to import */
    private String lastLine(GameDef g) {
        if (!hasData(g)) return "Import " + dataName(g.data) + " in Settings";
        Slots.Slot best = null;
        int saves = 0;
        for (Slots.Slot s : Slots.read(this, g)) {
            if (s.empty) continue;
            saves++;
            if (best == null || s.lastPlayed > best.lastPlayed) best = s;
        }
        if (best == null) return "No saves yet";
        return "Slot " + (best.index + 1) + " · " + slotZone(g, best)
                + (best.encoreSave ? " · Encore" : "") + " · " + saves + (saves == 1 ? " save" : " saves");
    }

    private String slotZone(GameDef g, Slots.Slot s) {
        if (g.isCd()) return s.zone;
        if (s.complete) return g.isAir() ? "Clear!" : "Complete";
        return s.zone;
    }

    private View homeScreen() {
        LinearLayout col = ui.column();
        col.addView(topArt("s2/zone-6", "Pick a game", "Sonic Classics", null));
        LinearLayout list = ui.column();
        list.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(18));
        View cont = MenuPrefs.get(this, MenuPrefs.CONTINUE_CARD) == 1 ? continueCard() : null;
        if (cont != null) list.addView(cont, gap(0));
        if (MenuPrefs.get(this, MenuPrefs.HOME) == 1) {
            list.addView(carouselView(), gap(cont != null ? 12 : 0));
        } else {
            for (GameDef g : GameDef.CARDS) list.addView(gameCard(g), gap(8));
        }
        col.addView(list);
        return scroll(col);
    }

    private LinearLayout.LayoutParams gap(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP);
        p.topMargin = ui.dp(top);
        return p;
    }

    private View continueCard() {
        String[] last = Slots.last(this);
        if (last == null) return null;
        GameDef g = GameDef.byId(last[0]);
        int slot;
        try {
            slot = Integer.parseInt(last[1]);
        } catch (Exception e) {
            return null;
        }
        if (g == null || slot < 0 || slot >= g.slotCount(this) || !hasData(g)) return null;
        Slots.Slot s = Slots.read(this, GameDef.cardOf(g))[slot];
        if (s.empty) return null;
        g = Slots.gameOf(GameDef.cardOf(g), s); // Sonic 3 & Knuckles: the cartridge that plays this place now
        final GameDef cg = g;
        // the hero: zone picture, logo, zone and act with the mode badge, character and buddy, gems with their count, time played
        LinearLayout c = ui.row();
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setBackground(ui.goldFace(16));
        c.setPadding(ui.dp(10), ui.dp(10), ui.dp(12), ui.dp(13));
        ArtView thumb = ui.art(slotThumb(g, s), true).radius(8).border(2, MenuUi.INK);
        c.addView(thumb, new LinearLayout.LayoutParams(ui.dp(104), ui.dp(86)));
        LinearLayout txt = ui.column();
        txt.setPadding(ui.dp(12), 0, ui.dp(6), 0);
        LinearLayout top = ui.row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        String lgName = logo(g);
        if (lgName != null && art.get(lgName) != null)
            top.addView(ui.art(lgName, pixelArt(lgName)).mode(ArtView.CONTAIN).align(0f, 0.5f), new LinearLayout.LayoutParams(ui.dp(96), ui.dp(24)));
        else top.addView(ui.text(g.shortName, 13, MenuUi.INK, true));
        TextView sn = ui.text("  SLOT " + (slot + 1), 12, MenuUi.INK, true);
        top.addView(sn);
        txt.addView(top);
        TextView zn = ui.text(slotZone(g, s), 17, MenuUi.INK, true);
        zn.setSingleLine(true);
        zn.setPadding(0, ui.dp(2), 0, 0);
        txt.addView(zn);
        LinearLayout meta = ui.row();
        meta.setGravity(Gravity.CENTER_VERTICAL);
        String badge = g.isCd() && s.mode != null ? MenuPrefs.CD_MODE.values[MenuPrefs.cdModeIndex(s.mode)]
                : g.isAir() ? PlayModes.mode("s3k", g.id).label : s.encoreSave ? "Encore" : null;
        if (badge != null) {
            TextView bp = Widgets.pill(ui, badge, MenuUi.INK, true);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(MenuUi.WRAP, MenuUi.WRAP);
            bl.rightMargin = ui.dp(8);
            meta.addView(bp, bl);
        }
        meta.addView(ui.text(g.charName(s.character) + " \u00d7 " + s.lives + (s.playedMs > 0 ? " \u00b7 " + Slots.played(s.playedMs).replace(" played", "") : ""), 12.5f, MenuUi.INK, true));
        txt.addView(meta);
        LinearLayout gl = ui.row();
        gl.setGravity(Gravity.CENTER_VERTICAL);
        gl.setPadding(0, ui.dp(3), 0, 0);
        gl.addView(gems(g, s));
        gl.addView(ui.text("  " + s.emeralds + "/" + g.emeralds, 12.5f, MenuUi.INK, true));
        txt.addView(gl);
        c.addView(txt, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        c.addView(ui.playIcon(MenuUi.INK, MenuUi.GOLD), new LinearLayout.LayoutParams(ui.dp(46), ui.dp(46)));
        c.setContentDescription("Continue " + g.shortName + " slot " + (slot + 1));
        MenuUi.pressable(c, v -> continueGame(cg, slot, s));
        return c;
    }

    private View gameCard(GameDef g) {
        FrameLayout f = ui.frame();
        f.setBackground(ui.roundDp(MenuUi.PANEL, 16));
        ui.clipRound(f, 16);
        ArtView bg = ui.art(cardBack(g), true).align(0f, 0.5f); // A.I.R.'s zone strips: their left part
        if (!bg.has()) bg.set(null, true);
        f.addView(bg, new FrameLayout.LayoutParams(MenuUi.MATCH, MenuUi.MATCH));
        View shade = new View(this);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[] { 0xEB080C1E, 0xB8080C1E, 0x0D080C1E }));
        f.addView(shade, new FrameLayout.LayoutParams(MenuUi.MATCH, MenuUi.MATCH));
        View stripe = new View(this);
        stripe.setBackgroundColor(g.color);
        f.addView(stripe, new FrameLayout.LayoutParams(ui.dp(6), MenuUi.MATCH));
        String h = hero(g);
        if (h != null && art.get(h) != null) {
            ArtView hero = ui.art(h, pixelArt(h)).mode(ArtView.CONTAIN).align(1f, 1f);
            FrameLayout.LayoutParams hp;
            if (g.isMania()) { // the title screen's Sonic (110 x 120 px)
                hp = new FrameLayout.LayoutParams(ui.dp(92), ui.dp(100), Gravity.END | Gravity.BOTTOM);
                hp.rightMargin = ui.dp(12);
                hp.bottomMargin = -ui.dp(2);
            } else if (g.isCd()) { // Sonic & Amy, the 2011 menu art (256 px)
                hp = new FrameLayout.LayoutParams(ui.dp(104), ui.dp(104), Gravity.END | Gravity.BOTTOM);
                hp.rightMargin = -ui.dp(4);
                hp.bottomMargin = -ui.dp(8);
            } else if (pixelArt(h)) { // A.I.R.'s 40 px sprites at a whole multiple, about 120 dp tall
                int px = 40 * Math.max(1, Math.round(ui.dp(90) / 40f));
                hp = new FrameLayout.LayoutParams(px * 56 / 40, px, Gravity.END | Gravity.BOTTOM);
                hp.rightMargin = ui.dp(8);
                hp.bottomMargin = ui.dp(6);
            } else {
                hp = new FrameLayout.LayoutParams(ui.dp(112), ui.dp(98), Gravity.END | Gravity.BOTTOM);
                hp.rightMargin = -ui.dp(2);
                hp.bottomMargin = -ui.dp(12);
            }
            f.addView(hero, hp);
        }
        String lg = logo(g);
        if (lg != null && art.get(lg) != null) {
            boolean px = pixelArt(lg) && !g.isCd() && !g.isMania(); // A.I.R. games: the ROM's logos, top-left aligned, a little larger
            ArtView logo = ui.art(lg, pixelArt(lg)).mode(ArtView.CONTAIN).align(0f, px || g.isMania() ? 0f : 0.5f);
            FrameLayout.LayoutParams lp = g.isMania() // the Mania emblem is tall: a bit more height, it sits above the title
                    ? new FrameLayout.LayoutParams(ui.dp(190), ui.dp(48), Gravity.TOP | Gravity.START)
                    : new FrameLayout.LayoutParams(ui.dp(px ? 150 : 134), ui.dp(px ? 46 : 44), Gravity.TOP | Gravity.START);
            lp.leftMargin = ui.dp(18);
            lp.topMargin = ui.dp(8);
            f.addView(logo, lp);
        }
        LinearLayout info = ui.column(); // the logo names the game: no title and subtitle lines on the card
        TextView sub = ui.shadowText(g.sub, 12.5f, 0xFFD5DCF2, false); // kept for the soundtrack download line, not shown
        sub.setPadding(0, ui.dp(2), 0, ui.dp(2));
        info.addView(ui.shadowText(lastLine(g), 13, MenuUi.GOLD, true));
        TextView stLine = soundtrackLine(g, 12); // #37: in place of the subtitle while a download runs (the card is short)
        stLine.setTag(sub);
        info.addView(stLine);
        FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP, Gravity.BOTTOM | Gravity.START);
        ip.leftMargin = ui.dp(18);
        ip.bottomMargin = ui.dp(9);
        ip.rightMargin = ui.dp(100);
        f.addView(info, ip);
        f.setContentDescription(g.title);
        f.setMinimumHeight(ui.dp(96));
        MenuUi.pressable(f, v -> openGame(g));
        LinearLayout wrap = ui.column();
        wrap.addView(f, new LinearLayout.LayoutParams(MenuUi.MATCH, ui.dp(96)));
        return wrap;
    }

    private View carouselView() {
        int n = GameDef.CARDS.length, i = ((carousel % n) + n) % n;
        GameDef g = GameDef.CARDS[i];
        LinearLayout col = ui.column();
        FrameLayout card = ui.frame();
        card.setBackground(ui.roundDp(MenuUi.PANEL, 20));
        ui.clipRound(card, 20);
        card.addView(ui.art(cardBack(g), true), new FrameLayout.LayoutParams(MenuUi.MATCH, MenuUi.MATCH));
        View shade = new View(this);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] { 0x00080C1E, 0x00080C1E, 0xEB080C1E }));
        card.addView(shade, new FrameLayout.LayoutParams(MenuUi.MATCH, MenuUi.MATCH));
        String lg = logo(g);
        if (lg != null && art.get(lg) != null) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ui.dp(270), ui.dp(120), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            lp.topMargin = ui.dp(22);
            card.addView(ui.art(lg, pixelArt(lg)).mode(ArtView.CONTAIN), lp);
        } else {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(MenuUi.WRAP, MenuUi.WRAP, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            lp.topMargin = ui.dp(40);
            card.addView(ui.bm(g.shortName, "label", 44).maxWidth(ui.dp(300)), lp);
        }
        String h = hero(g);
        if (h != null && art.get(h) != null) {
            FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(ui.dp(240), ui.dp(210), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            hp.bottomMargin = ui.dp(96);
            card.addView(ui.art(h, pixelArt(h)).mode(ArtView.CONTAIN).align(0.5f, 1f), hp);
        }
        LinearLayout info = ui.column();
        info.addView(ui.bm(g.title, "label", 26).maxWidth(ui.dp(320)));
        info.addView(ui.shadowText(g.sub, 14, 0xFFD5DCF2, false));
        info.addView(ui.shadowText(lastLine(g), 14, MenuUi.GOLD, true));
        info.addView(soundtrackLine(g, 13)); // #37
        FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP, Gravity.BOTTOM);
        ip.setMargins(ui.dp(18), 0, ui.dp(18), ui.dp(16));
        card.addView(info, ip);
        card.setContentDescription(g.title);
        final float[] down = { -1 };
        card.setOnTouchListener((v, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) down[0] = e.getX();
            if (e.getAction() == MotionEvent.ACTION_UP && down[0] >= 0 && Math.abs(e.getX() - down[0]) > ui.dp(40)) {
                carousel += e.getX() < down[0] ? 1 : -1;
                down[0] = -1;
                render();
                return true;
            }
            return false;
        });
        card.setClickable(true);
        card.setOnClickListener(v -> openGame(g));
        col.addView(card, new LinearLayout.LayoutParams(MenuUi.MATCH, ui.dp(440)));
        LinearLayout nav = ui.row();
        nav.setPadding(0, ui.dp(14), 0, 0);
        nav.addView(roundButton('<', "Previous game", v -> { carousel--; render(); }));
        LinearLayout dots = ui.row();
        dots.setGravity(Gravity.CENTER);
        for (int k = 0; k < n; k++) {
            View d = new View(this);
            d.setBackground(ui.roundDp(k == i ? MenuUi.GOLD : MenuUi.LINE2, 5));
            LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(ui.dp(k == i ? 22 : 9), ui.dp(9));
            dp.leftMargin = dp.rightMargin = ui.dp(4);
            dots.addView(d, dp);
        }
        nav.addView(dots, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        nav.addView(roundButton('>', "Next game", v -> { carousel++; render(); }));
        col.addView(nav);
        TextView hint = ui.text("Swipe or tap the arrows to change game", 13, MenuUi.MUTE, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, ui.dp(12), 0, 0);
        col.addView(hint, new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP));
        return col;
    }

    private View roundButton(char glyph, String desc, View.OnClickListener l) {
        FrameLayout b = ui.frame();
        b.setBackground(ui.roundDp(MenuUi.PANEL, 24));
        b.addView(ui.glyph(glyph, 0xFFFFFFFF, 2.6f), new FrameLayout.LayoutParams(ui.dp(24), ui.dp(24), Gravity.CENTER));
        b.setContentDescription(desc);
        MenuUi.pressable(b, l);
        b.setLayoutParams(new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        return b;
    }

    private void openGame(GameDef g) {
        if (!hasData(g)) {
            askImport(g.data);
            return;
        }
        if (MenuPrefs.get(this, MenuPrefs.CLASSIC) == 1) {
            launchClassic(g);
            return;
        }
        slotsGame = g;
        current = "slots";
        render();
    }

    private void askImport(String data) {
        int which = java.util.Arrays.asList(DATA).indexOf(data);
        Sheet s = newSheet(true);
        s.body.addView(ui.kicker("Game data", MenuUi.MUTE));
        s.body.addView(ui.bm("Import your game", "label", 26));
        String text = data.equals("mania")
                ? "Sonic Mania runs on RSDKv5 (the Mania Mobile build of the decompilation) from your own copy of the game: pick its "
                  + "Data.rsdk (e.g. from the Steam release, about 200 MB). It is copied into the app. Plus content stays off unless you turn it on."
                : data.equals("cd")
                ? "Sonic CD runs on TimeFlash (RSDKv3) from your own copy of the 2011 release: pick its Data.rsdk. It is copied into the "
                  + "app; the menu's pictures are read from it."
                : data.equals("s3")
                ? "Sonic 3 & Knuckles runs on Sonic 3 A.I.R. from your own copy of the game: pick the ROM file Sonic_Knuckles_wSonic3.bin "
                  + "(4 MB, e.g. from the Steam release). It is copied into the app; nothing is downloaded."
                : "Sonic 1 and Sonic 2 run on RSDKv4 from your own copy of the 2013 remaster: pick its Data.rsdk. It is copied into the "
                  + "app; the menu's pictures and fonts are read from it.";
        TextView t = ui.text(text, 15, MenuUi.MUTE, false);
        t.setPadding(0, ui.dp(10), 0, ui.dp(6));
        s.body.addView(t);
        s.body.addView(goldButton("Pick " + dataName(data), v -> {
            closeSheet();
            pickData(which);
        }), gap(10));
        s.show();
    }

    // ---------------------------------------------------------------- save select
    private String slotThumb(GameDef g, Slots.Slot s) {
        String t = "thumb/" + g.id + "-" + s.index;
        if (art.get(t) != null) return t;
        return s.zoneKey >= 0 ? g.zoneArt(s.zoneKey) : cardBack(g);
    }

    /** Sonic Mania: the save select's life icon of a character (0 Sonic & Tails / 1 Sonic: Sonic, 2 Tails, 3 Knuckles,
     *  4 Mighty, 5 Ray) */
    private static String maniaLife(int character) {
        int[] life = { 0, 0, 1, 2, 3, 4 };
        return "mania/life-" + life[Math.max(0, Math.min(5, character))];
    }

    private String iconFamily(GameDef g) {
        if (!g.isAir() && !g.isCd() && art.extracted(g.data)) return g.data;
        return art.extracted("s2") ? "s2" : "s1";
    }

    private View slotsScreen(GameDef g) {
        if (g == null) g = GameDef.CARDS[0];
        if (g.isCd()) return cdSlotsScreen(g);
        final GameDef game = g;
        LinearLayout col = ui.column();
        // header band
        FrameLayout band = ui.frame();
        band.addView(ui.art(cardBack(g), true).align(0f, 0.5f), new FrameLayout.LayoutParams(MenuUi.MATCH, MenuUi.MATCH));
        View grad = new View(this);
        grad.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] { 0x40080C1E, 0x59080C1E, MenuUi.BG }));
        band.addView(grad, new FrameLayout.LayoutParams(MenuUi.MATCH, MenuUi.MATCH));
        FrameLayout back = ui.frame();
        back.setBackground(ui.roundDp(0x8C080C1E, 22));
        back.addView(ui.glyph('<', 0xFFFFFFFF, 2.6f), new FrameLayout.LayoutParams(ui.dp(24), ui.dp(24), Gravity.CENTER));
        back.setContentDescription("Back to games");
        MenuUi.pressable(back, v -> { current = "home"; render(); });
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(ui.dp(44), ui.dp(44));
        bp.leftMargin = ui.dp(8);
        bp.topMargin = ui.dp(22) + insetTop;
        band.addView(back, bp);
        String lg = logo(g);
        if (lg != null && art.get(lg) != null) {
            boolean px = pixelArt(lg), both = lg.endsWith("logo-s3k"); // S3&K: the ending's logo, 104 x 44, a little taller
            FrameLayout.LayoutParams lp = px ? new FrameLayout.LayoutParams(ui.dp(220), ui.dp(both ? 88 : 74), Gravity.END | Gravity.TOP)
                    : new FrameLayout.LayoutParams(ui.dp(170), ui.dp(62), Gravity.END | Gravity.TOP);
            lp.rightMargin = ui.dp(16);
            lp.topMargin = ui.dp(px ? 28 : 34) + insetTop;
            band.addView(ui.art(lg, px).mode(ArtView.CONTAIN).align(1f, 0.5f), lp);
        }
        LinearLayout ttl = ui.column();
        ttl.addView(ui.kicker("Save select", 0xFFE6EBFA));
        ttl.addView(ui.bm(g.title, "label", 30).maxWidth(ui.dp(350)));
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(MenuUi.WRAP, MenuUi.WRAP, Gravity.BOTTOM | Gravity.START);
        tp.leftMargin = ui.dp(18);
        tp.bottomMargin = ui.dp(14);
        band.addView(ttl, tp);
        View stripe = new View(this);
        stripe.setBackgroundColor(g.color);
        band.addView(stripe, new FrameLayout.LayoutParams(MenuUi.MATCH, ui.dp(4), Gravity.BOTTOM));
        col.addView(band, new LinearLayout.LayoutParams(MenuUi.MATCH, ui.dp(168) + insetTop));

        LinearLayout list = ui.column();
        list.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(18) + insetBottom);
        Slots.Slot[] slots = Slots.read(this, g);
        for (Slots.Slot s : slots) list.addView(s.empty ? emptySlot(g, s) : usedSlot(Slots.gameOf(g, s), s, slots), gap(s.index == 0 ? 0 : 10));
        // Sonic 3 & Knuckles: saves of the three old cards that have no place of their own (more than 8)
        List<Slots.Slot> earlier = Slots.earlierSaves(this, g);
        if (!earlier.isEmpty()) {
            TextView ek = ui.kicker("Earlier saves", MenuUi.MUTE);
            ek.setPadding(0, ui.dp(6), 0, 0);
            list.addView(ek, gap(16));
            TextView eh = ui.text("These did not fit the " + slots.length + " slots. Play one from here, or hold it to put it in a slot or delete it.",
                    13, MenuUi.MUTE, false);
            eh.setPadding(0, ui.dp(2), 0, ui.dp(2));
            list.addView(eh, gap(2));
            for (Slots.Slot e : earlier) list.addView(usedSlot(GameDef.byId(e.variant), e, slots), gap(10));
        }
        // No save
        LinearLayout ns = ui.row();
        ns.setBackground(ui.roundDp(MenuUi.PANEL2, 14));
        ns.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
        LinearLayout nt = ui.column();
        nt.addView(ui.bm("No save", "label", 20));
        TextView nsub = ui.text("Play from " + g.firstAct().replace(" Zone", "") + ", nothing is saved", 13, MenuUi.MUTE, false);
        nsub.setPadding(0, ui.dp(3), 0, 0);
        nt.addView(nsub);
        ns.addView(nt, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        ns.addView(ui.glyph('>', MenuUi.DIM, 2.4f), new LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)));
        ns.setContentDescription("No save");
        MenuUi.pressable(ns, v -> whoIsPlaying(game, -1));
        list.addView(ns, gap(10));
        TextView hint = ui.text("Hold a slot to copy or delete it", 13, MenuUi.MUTE, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, ui.dp(10), 0, 0);
        list.addView(hint, gap(0));
        col.addView(list);
        return scroll(col);
    }

    /** the play mode of a Sonic 3 & Knuckles place, short: S3&K, S3 or S&K */
    private static String variantTag(GameDef g) {
        return g.id.equals("s3") ? "SONIC 3" : g.id.equals("sk") ? "S&K" : "S3&K";
    }

    private View usedSlot(GameDef g, Slots.Slot s, Slots.Slot[] all) {
        LinearLayout row = ui.row();
        row.setBackground(ui.roundDp(MenuUi.PANEL, 14));
        row.setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10));
        row.setGravity(Gravity.TOP);
        ArtView thumb = ui.art(slotThumb(g, s), true).radius(8).border(2, g.color);
        if (!thumb.has()) thumb.placeholder(g.isAir() ? variantTag(g) : g.shortName.toUpperCase());
        row.addView(thumb, new LinearLayout.LayoutParams(ui.dp(104), ui.dp(78)));
        LinearLayout body = ui.column();
        body.setPadding(ui.dp(12), 0, 0, 0);
        LinearLayout top = ui.row();
        String slotTag = (s.earlier ? "EARLIER SAVE" : "SLOT " + (s.index + 1))
                + (g.isAir() ? " · " + variantTag(g) : "") + (s.encoreSave ? " · ★ ENCORE" : "");
        top.addView(ui.text(slotTag, 12, MenuUi.MUTE, true), new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        top.addView(ui.text(s.playedMs > 0 ? Slots.played(s.playedMs) : "", 12, MenuUi.MUTE, true));
        body.addView(top);
        BmText zone = ui.bm(slotZone(g, s), "label", 18).maxWidth(ui.dp(220));
        LinearLayout.LayoutParams zp = new LinearLayout.LayoutParams(MenuUi.WRAP, MenuUi.WRAP);
        zp.topMargin = ui.dp(4);
        body.addView(zone, zp);
        LinearLayout mid = ui.row();
        mid.setPadding(0, ui.dp(4), 0, ui.dp(4));
        String fam = iconFamily(g);
        String sprite = g.isMania() ? maniaLife(s.character) : fam + "/px-" + g.charSprite(s.character);
        if (art.get(sprite) != null) {
            ArtView px = ui.art(sprite, true).mode(ArtView.CONTAIN);
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(ui.dp(18), ui.dp(26));
            pp.rightMargin = ui.dp(5);
            mid.addView(px, pp);
        }
        mid.addView(ui.text(g.charName(s.character), 13, MenuUi.GOLD, true), new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        if (art.get(fam + "/monitor-e") != null) {
            ArtView mon = ui.art(fam + "/monitor-e", true).mode(ArtView.CONTAIN);
            mid.addView(mon, new LinearLayout.LayoutParams(ui.dp(22), ui.dp(22)));
        }
        mid.addView(ui.text(" × " + s.lives, 13, 0xFFFFFFFF, true));
        body.addView(mid);
        body.addView(gems(g, s));
        row.addView(body, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        row.setContentDescription((s.earlier ? "Earlier save, " + g.shortName + " slot " : "Slot ") + (s.index + 1) + ", " + slotZone(g, s));
        MenuUi.pressable(row, v -> playSlot(g, s));
        row.setOnLongClickListener(v -> {
            if (s.earlier) earlierActions(g, s, all);
            else slotActions(g, s, all);
            return true;
        });
        return row;
    }

    private View gems(GameDef g, Slots.Slot s) {
        LinearLayout r = ui.row();
        String fam = iconFamily(g);
        for (int k = 0; k < g.emeralds; k++) {
            boolean got = k < s.emeralds;
            boolean sup = false;
            if (g.isAir()) { // A.I.R.: which gems, from the save: Chaos, or Super (Sonic 3 & Knuckles only)
                sup = g.id.equals("s3k") && (s.emMask >> (8 + k) & 1) != 0;
                got = (s.emMask >> k & 1) != 0 || sup;
            }
            String name = g.isMania() ? "mania/em-" + (got ? k : 7) // Sonic Mania: its own save select emeralds (7 = not yet)
                    : g.isAir() ? (sup ? "air/super-" + k : "air/emerald-" + k)
                    : got ? (art.get(fam + "/emerald-" + k) != null ? fam + "/emerald-" + k : fam + "/gem-white") : fam + "/gem-off";
            if (g.isAir() && art.get(name) == null) name = got ? fam + "/gem-white" : fam + "/gem-off";
            ArtView a = ui.art(name, true).mode(ArtView.CONTAIN);
            if (!a.has()) {
                View dot = new View(this);
                dot.setBackground(ui.roundDp(got ? MenuUi.GOLD : MenuUi.LINE2, 8));
                LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(ui.dp(13), ui.dp(13));
                dp.rightMargin = ui.dp(4);
                r.addView(dot, dp);
                continue;
            }
            if (!got) a.setAlpha(0.35f);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ui.dp(17), ui.dp(17));
            p.rightMargin = ui.dp(2);
            r.addView(a, p);
        }
        r.setContentDescription(s.emeralds + " of " + g.emeralds + " emeralds");
        return r;
    }

    private View emptySlot(GameDef g, Slots.Slot s) {
        LinearLayout row = ui.row();
        row.setBackground(ui.dashed(MenuUi.LINE2, 14));
        row.setPadding(ui.dp(12), ui.dp(12), ui.dp(16), ui.dp(12));
        row.setMinimumHeight(ui.dp(72));
        String fam = iconFamily(g);
        ArtView ico = ui.art(fam + "/monitor-a", true).mode(ArtView.CONTAIN);
        row.addView(ico, new LinearLayout.LayoutParams(ui.dp(52), ui.dp(52)));
        LinearLayout body = ui.column();
        body.setPadding(ui.dp(12), 0, 0, 0);
        body.addView(ui.text("SLOT " + (s.index + 1), 12, MenuUi.MUTE, true));
        body.addView(ui.bm("New game", "label", 22));
        row.addView(body, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        row.addView(ui.glyph('+', MenuUi.GOLD, 2.6f), new LinearLayout.LayoutParams(ui.dp(26), ui.dp(26)));
        row.setContentDescription("Slot " + (s.index + 1) + ", new game");
        MenuUi.pressable(row, v -> {
            if (g.isCd()) cdNewGame(g, s.index);
            else whoIsPlaying(g, s.index);
        });
        return row;
    }

    private void slotActions(GameDef g, Slots.Slot s, Slots.Slot[] all) {
        Sheet sh = newSheet(true);
        sh.body.addView(ui.kicker("Slot " + (s.index + 1), MenuUi.MUTE));
        sh.body.addView(menuButton("Options", v -> slotOptions(g, s)), gap(10));
        sh.body.addView(menuButton("Copy to another slot", v -> {
            closeSheet();
            Sheet t = newSheet(true);
            t.body.addView(ui.kicker("Copy slot " + (s.index + 1) + " to", MenuUi.MUTE));
            for (Slots.Slot o : all) {
                if (o.index == s.index) continue;
                // Sonic 3 & Knuckles: not over another save of this cartridge that has no place (an earlier save)
                if (g.isAir() && !S3kSlots.canPlace(Slots.airDir(this), Slots.metaDir(this), g.id, -1, o.index)) continue;
                t.body.addView(menuButton("Slot " + (o.index + 1) + (o.empty ? " · empty" : " · " + slotZone(g, o) + " (replaced)"), v2 -> {
                    closeSheet();
                    killGames();
                    Slots.copy(this, g, s.index, o.index);
                    toast("Copied to slot " + (o.index + 1));
                    render();
                }), gap(10));
            }
            t.show();
        }), gap(10));
        sh.body.addView(menuButton("Delete", v -> {
            closeSheet();
            Sheet c = newSheet(true);
            c.body.addView(ui.bm("Delete slot " + (s.index + 1) + "?", "label", 24));
            TextView t = ui.text(slotZone(g, s) + " · " + g.charName(s.character) + ". This cannot be undone.", 15, MenuUi.MUTE, false);
            t.setPadding(0, ui.dp(8), 0, 0);
            c.body.addView(t);
            c.body.addView(buttons("Cancel", v2 -> closeSheet(), "Delete", v2 -> {
                closeSheet();
                killGames();
                Slots.delete(this, g, s.index);
                toast("Slot " + (s.index + 1) + " deleted");
                render();
            }), gap(14));
            c.show();
        }), gap(10));
        sh.show();
    }

    /** the Options of a New game, before it exists: the rules of the draft (kept as the starting values of the next new slot) */
    /** the global Sound settings (Music and SFX volume), reached from an Options page */
    private void soundSheet(Runnable back) {
        Sheet sh = newSheet(true);
        sh.body.addView(ui.kicker("All games", MenuUi.MUTE));
        sh.body.addView(ui.bm("Sound", "label", 30));
        sh.body.addView(OptionsPage.soundGroup(ui, null));
        sh.body.addView(menuButton("Back", v -> { closeSheet(); back.run(); }), gap(16));
        sh.show();
    }

    private void newGameOptions(GameDef card, GameDef g, int slot, SlotConfig sc) {
        Sheet sh = newSheet(true);
        sh.body.addView(ui.kicker((slot >= 0 ? "New game · Slot " + (slot + 1) : "No save") + " · " + g.shortName + " · Options", MenuUi.MUTE));
        sh.body.addView(ui.bm("Options", "label", 30));
        sh.body.addView(OptionsPage.build(ui, g, sc, null, Slots.metaDir(this), null, new OptionsPage.Listener() {
            @Override
            public void rule(PlayModes.Rule r, String id) {}

            @Override
            public void volume(String key, int pct) {}

            @Override
            public void openSound() { soundSheet(() -> newGameOptions(card, g, slot, sc)); }
        }, false));
        sh.body.addView(menuButton("Done", v -> {
            closeSheet();
            sc.remember(Slots.metaDir(this));
            ngRender();
        }), gap(16));
        sh.show();
    }

    /** an earlier save of the Sonic 3 & Knuckles card: put it in a slot (replacing what is there) or delete it */
    private void earlierActions(GameDef g, Slots.Slot s, Slots.Slot[] places) {
        Sheet sh = newSheet(true);
        sh.body.addView(ui.kicker("Earlier save · " + g.shortName, MenuUi.MUTE));
        sh.body.addView(menuButton("Put in a slot", v -> {
            closeSheet();
            Sheet t = newSheet(true);
            t.body.addView(ui.kicker("Put this save in", MenuUi.MUTE));
            for (Slots.Slot o : places) {
                if (!S3kSlots.canPlace(Slots.airDir(this), Slots.metaDir(this), g.id, s.index, o.index)) continue;
                t.body.addView(menuButton("Slot " + (o.index + 1) + (o.empty ? " · empty" : " · " + slotZone(Slots.gameOf(GameDef.cardOf(g), o), o) + " (replaced)"), v2 -> {
                    closeSheet();
                    killGames();
                    S3kSlots.adopt(Slots.airDir(this), Slots.metaDir(this), Slots.thumbDir(this), g.id, s.index, o.index);
                    toast("Put in slot " + (o.index + 1));
                    render();
                }), gap(10));
            }
            t.show();
        }), gap(10));
        sh.body.addView(menuButton("Delete", v -> {
            closeSheet();
            killGames();
            S3kSlots.clearPlace(Slots.airDir(this), Slots.metaDir(this), Slots.thumbDir(this), g.id, s.index);
            toast("Deleted");
            render();
        }), gap(10));
        sh.show();
    }

    /** a slot's Options page: the rules of its card, kept in the slot's own record (SlotConfig). A game running in the background
     *  is ended first: rules apply when the run starts. */
    private void slotOptions(GameDef g, Slots.Slot s) {
        final SlotConfig sc = Slots.config(this, g, s.index);
        Sheet sh = newSheet(true);
        sh.body.addView(ui.kicker("Slot " + (s.index + 1) + " · " + g.shortName + " · Options", MenuUi.MUTE));
        sh.body.addView(ui.bm("Options", "label", 30));
        TextView note = ui.text("These apply to this slot only. A new slot starts with the values you chose last.", 12.5f, MenuUi.MUTE, false);
        note.setPadding(0, ui.dp(4), 0, ui.dp(4));
        sh.body.addView(note);
        if (sc.character < 0) sc.character = s.character;
        sh.body.addView(OptionsPage.build(ui, g, sc, Slots.metaDir(this), null, new OptionsPage.Listener() {
            @Override
            public void openSound() { soundSheet(() -> slotOptions(g, s)); }

            @Override
            public void rule(PlayModes.Rule r, String id) {
                if (g.isCd() && r.key.equals(PlayModes.NO_BOSS)) Slots.setCdNoBoss(LauncherActivity.this, s.index, "1".equals(id));
                if ((g.id + ":" + s.index).equals(running())) { killGames(); setRunning(""); } // the next run has the new rule
            }

            @Override
            public void volume(String key, int pct) {}
        }, false));
        sh.body.addView(menuButton("Done", v -> closeSheet()), gap(16));
        sh.show();
    }

    // ---------------------------------------------------------------- New game (the same three steps on every card)
    /** the sheet's state: what is picked so far (the character as a logical face, the buddy, the play mode lives in sc) */
    private static final class Ng {
        GameDef card;
        int slot;
        SlotConfig sc;
        String face = "sonic";
        boolean buddyTab;       // the Buddy tile is the one a tapped face fills
        boolean tails = true;   // Sonic 2 / S3K: Tails as the buddy
        boolean periodKind;     // Sonic CD: One period instead of Time travel
        int zone;               // Sonic CD Free mode: the zone to start in
    }

    private Ng ng;
    private Sheet ngSheet; // the New game sheet while it is open (rebuilt in place by ngRender)

    private void whoIsPlaying(GameDef card, int slot) {
        ngOpen(card, slot);
    }

    private void cdNewGame(GameDef g, int slot) {
        ngOpen(g, slot);
    }

    private void ngOpen(GameDef card, int slot) {
        Ng n = new Ng();
        n.card = GameDef.cardOf(card);
        n.slot = slot;
        n.sc = SlotConfig.defaults(n.card.card(), Slots.metaDir(this), slot);
        if (n.card.isCd()) {
            n.sc.mode = MenuPrefs.CD_MODE_IDS[0];
            n.periodKind = false;
            if (!n.sc.isSet(PlayModes.SOUNDTRACK)) n.sc.set(PlayModes.SOUNDTRACK, MenuPrefs.get(this, MenuPrefs.CD_SOUNDTRACK) == 1 ? "us" : "jp");
        }
        if (n.card.isMania()) {
            if (n.sc.mode.equals("encore") && (!ManiaFiles.plusOn(this) || (slot >= 0 && Slots.freeEncoreBank(this, slot) < 0))) n.sc.mode = "mania";
            n.sc.buddy = 2;
        }
        ng = n;
        ngRender();
    }

    /** logical faces of a card, in order; id, name, art, whether it can be picked, why not */
    private List<String[]> ngFaces(Ng n) {
        List<String[]> l = new ArrayList<>();
        GameDef c = n.card;
        String mode = n.sc.mode;
        if (c.isMania()) {
            String[] ids = { "sonic", "tails", "knuckles", "mighty", "ray" };
            for (int i = 0; i < ids.length; i++) {
                boolean plus = i >= 3;
                l.add(new String[] { ids[i], Character.toUpperCase(ids[i].charAt(0)) + ids[i].substring(1), maniaLife(i + 1), plus && !ManiaFiles.plusOn(this) ? "Plus only" : "" });
            }
            return l;
        }
        String[] ids = { "sonic", "tails", "knuckles", "metal" };
        for (String id : ids) {
            if (c.isCd() && id.equals("knuckles")) continue;
            String art, off = "";
            switch (c.id) {
                case "s1": art = id.equals("metal") ? "cd/ig-metal" : "s1/char-" + id; break;
                case "s2": art = id.equals("metal") ? "cd/ig-metal" : "s2/char-" + id; break;
                case "cd": art = id.equals("metal") ? "cd/ig-metal" : "cd/face-" + id; break;
                default: art = id.equals("metal") ? "cd/ig-metal" : "air/char-" + id;
            }
            if (id.equals("metal")) off = "Coming later";
            else if (c.isCd() && id.equals("tails") && !cdTailsUnlocked()) off = "Finish the game";
            else if (c.hasVariants() && mode.equals("s3") && id.equals("knuckles")) off = "Not in Sonic 3";
            l.add(new String[] { id, id.equals("metal") ? "Metal Sonic" : Character.toUpperCase(id.charAt(0)) + id.substring(1), art, off });
        }
        return l;
    }

    /** the engine's character id of a pick */
    private int ngEngineChar(Ng n) {
        String f = n.face;
        switch (n.card.id) {
            case "s1": return f.equals("tails") ? 1 : f.equals("knuckles") ? 2 : 0;
            case "s2": return f.equals("tails") ? 1 : f.equals("knuckles") ? 2 : n.tails ? 3 : 0;
            case "cd": return f.equals("tails") ? 1 : 0;
            case "mania": return f.equals("tails") ? 2 : f.equals("knuckles") ? 3 : f.equals("mighty") ? 4 : f.equals("ray") ? 5 : 1;
            default: return f.equals("tails") ? 2 : f.equals("knuckles") ? (n.tails ? 4 : 3) : n.tails ? 0 : 1;
        }
    }

    /** who can have Tails following: Sonic everywhere; Knuckles too in Sonic 3 & Knuckles (A.I.R.'s Knuckles & Tails) */
    private boolean ngCanBuddy(Ng n, String face) {
        if (n.card.isMania()) return true;
        return face.equals("sonic") || (n.card.id.equals("s3k") && face.equals("knuckles"));
    }

    private boolean ngHasBuddy(Ng n) { return n.card.id.equals("s2") || n.card.id.equals("s3k") || n.card.isMania(); }

    private int ngManiaId(String face) {
        return face.equals("tails") ? 2 : face.equals("knuckles") ? 3 : face.equals("mighty") ? 4 : face.equals("ray") ? 5 : 1;
    }

    private void ngRender() {
        final Ng n = ng;
        final GameDef card = n.card;
        final SlotConfig sc = n.sc;
        final GameDef g = card.hasVariants() && GameDef.byId(sc.mode) != null ? GameDef.byId(sc.mode) : card;
        // every pick updates the open sheet's contents in place: no dismiss, no new sheet, no entry animation
        final boolean reuse = ngSheet != null && sheet == ngSheet;
        Sheet s;
        if (reuse) {
            s = ngSheet;
            s.clear();
        } else {
            s = newSheet(true);
            ngSheet = s;
        }
        s.body.addView(ui.kicker(n.slot >= 0 ? "New game · Slot " + (n.slot + 1) : "New game · No save", MenuUi.MUTE));
        s.body.addView(ui.bm("New game", "label", 34));

        // ---- play mode
        if (card.hasVariants()) {
            s.body.addView(secKicker("Play mode"));
            LinearLayout row = ui.row();
            PlayModes.Mode[] modes = PlayModes.modes("s3k");
            String[] hints = { "The whole adventure", "Ends after Launch Base", "From Mushroom Hill" };
            String[] logos = { "air/logo-s3k", "air/logo-s3", "air/logo-sk" };
            for (int i = 0; i < modes.length; i++) {
                final PlayModes.Mode pm = modes[i];
                row.addView(modeTile(modes[i].label, hints[i], logos[i], modes[i].color, pm.id.equals(sc.mode), true, null, v -> {
                    sc.mode = pm.id;
                    ngFixFace(n);
                    ngRender();
                }), tileW(i));
            }
            s.body.addView(row);
        } else if (card.isCd()) {
            s.body.addView(secKicker("Play mode"));
            s.body.addView(Widgets.seg(ui, new String[] { "Time travel", "One period" }, n.periodKind ? 1 : 0, null, "Play mode kind", i -> {
                n.periodKind = i == 1;
                sc.mode = n.periodKind ? PlayModes.CD_PERIOD_MODES[0] : MenuPrefs.CD_MODE_IDS[0];
                ngRender();
            }));
            LinearLayout row = ui.row();
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP);
            rp.topMargin = ui.dp(8);
            String[] ids = n.periodKind ? PlayModes.CD_PERIOD_MODES : new String[] { "rings", "free", "modern", "classic" };
            for (int i = 0; i < ids.length; i++) {
                final String id = ids[i];
                int mi = MenuPrefs.cdModeIndex(id);
                String lab = MenuPrefs.CD_MODE.values[mi];
                String hint = n.periodKind ? "No travel" : new String[] { "10 rings", "Any time", "Posts first", "Original" }[i];
                // a picture on each: Palmtree Panic 1 in the period (drawn from the game's stage data), or the pad of the mode
                final String pic = n.periodKind ? "cd/pp-" + new String[] { "past", "present", "good", "bad" }[i] : null;
                View artView = n.periodKind ? (art.get(pic) != null ? ui.art(pic, true).mode(ArtView.COVER) : null) : new CdPadIcon(this, id);
                row.addView(pictureTile(lab, hint, artView, MenuPrefs.CD_MODE_COLORS[mi], sc.mode.equals(id), v -> {
                    sc.mode = id;
                    ngRender();
                }), tileW(i, ids.length));
            }
            s.body.addView(row, rp);
            // Free mode picks the zone to start in; shown dimmed otherwise (nothing moves)
            boolean free = sc.mode.equals("free");
            LinearLayout zr = ui.row();
            zr.setGravity(Gravity.CENTER_VERTICAL);
            zr.setBackground(ui.roundDp(MenuUi.PANEL2, 12));
            zr.setPadding(ui.dp(8), ui.dp(8), ui.dp(12), ui.dp(8));
            ArtView zi = ui.art(g.zoneArt(free ? n.zone : 0), true).radius(6);
            zr.addView(zi, new LinearLayout.LayoutParams(ui.dp(44), ui.dp(50)));
            LinearLayout zt = ui.column();
            zt.setPadding(ui.dp(10), 0, 0, 0);
            zt.addView(ui.kicker(free ? "Start at" : "Free mode only", MenuUi.MUTE));
            zt.addView(ui.text(free ? GameDef.CD_ZONES[n.zone] + " 1" : "Start at any zone", 15, 0xFFFFFFFF, true));
            zr.addView(zt, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
            zr.setContentDescription("Start at");
            if (free) MenuUi.pressable(zr, v -> { n.zone = (n.zone + 1) % 7; ngRender(); });
            else zr.setAlpha(0.45f);
            LinearLayout.LayoutParams zp = new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP);
            zp.topMargin = ui.dp(8);
            s.body.addView(zr, zp);
        } else if (card.isMania()) {
            s.body.addView(secKicker("Play mode"));
            LinearLayout row = ui.row();
            boolean plus = ManiaFiles.plusOn(this), encoreOk = plus && (n.slot < 0 || Slots.freeEncoreBank(this, n.slot) >= 0);
            row.addView(modeTile("Mania", "The main game", "mania/ghz", 0xFF1D6FE5, sc.mode.equals("mania"), true, null, v -> {
                sc.mode = "mania";
                ngRender();
            }), tileW(0));
            row.addView(modeTile("Encore", !plus ? "Needs Plus" : !encoreOk ? "All 8 Encore saves in use" : "Two characters, Encore levels",
                    art.get("mania/ghz-encore") != null ? "mania/ghz-encore" : null, 0xFFE5484D,
                    sc.mode.equals("encore"), encoreOk, !encoreOk ? "lock" : null, v -> {
                        sc.mode = "encore";
                        ngRender();
                    }), tileW(1));
            s.body.addView(row);
        }

        // ---- who is playing
        s.body.addView(secKicker("Who's playing"));
        List<String[]> faces = ngFaces(n);
        boolean buddy = ngHasBuddy(n);
        String buddyName = null;
        if (buddy) {
            if (card.isMania()) {
                if (sc.buddy >= 0) for (String[] f : faces) if (ngManiaId(f[0]) == sc.buddy) buddyName = f[0];
            } else if (n.tails && ngCanBuddy(n, n.face)) buddyName = "tails";
            if (!card.isMania() && !ngCanBuddy(n, n.face)) buddyName = null;
            LinearLayout two = ui.row();
            boolean canBuddy = ngCanBuddy(n, n.face);
            final String bn = buddyName;
            two.addView(slotTile("Player", n.face, ngFaceArt(faces, n.face), !n.buddyTab || !canBuddy, true, v -> { n.buddyTab = false; ngRender(); }, null), tileW(0));
            View bt = slotTile("Buddy", buddyName != null ? buddyName : canBuddy ? null : card.id.equals("s3k") ? "Sonic or Knuckles" : "Sonic only", buddyName != null ? ngFaceArt(faces, buddyName) : null,
                    n.buddyTab && canBuddy, canBuddy, v -> { n.buddyTab = true; ngRender(); }, buddyName != null ? v2 -> {
                        if (card.isMania()) sc.buddy = -1; else n.tails = false;
                        if (sc.buddy < 0) sc.set(PlayModes.SWAP, "none");
                        ngRender();
                    } : null);
            two.addView(bt, tileW(1));
            s.body.addView(two);
        }
        LinearLayout fr = ui.row();
        fr.setPadding(0, ui.dp(10), 0, 0);
        for (int i = 0; i < faces.size(); i++) {
            final String[] f = faces.get(i);
            boolean off = !f[3].isEmpty();
            boolean isPlayer = n.face.equals(f[0]);
            boolean isBuddy = f[0].equals(buddyName);
            final boolean targetBuddy = buddy && n.buddyTab && ngCanBuddy(n, n.face);
            if (targetBuddy) off = off || (card.isMania() ? isPlayer : !f[0].equals("tails"));
            boolean on = targetBuddy ? isBuddy : isPlayer;
            fr.addView(faceView(f[1], f[2], on, off, f[3], (buddy ? (isPlayer ? "1" : isBuddy ? "2" : "") : ""), v -> {
                if (targetBuddy) {
                    if (card.isMania()) sc.buddy = ngManiaId(f[0]); else n.tails = true;
                } else {
                    n.face = f[0];
                    if (!buddy) return2(n);
                    if (card.isMania() && sc.buddy == ngManiaId(f[0])) sc.buddy = -1;
                    if (!card.isMania() && !ngCanBuddy(n, f[0])) n.buddyTab = false;
                    if (!card.isMania() && f[0].equals("sonic") && buddy) n.tails = true;
                    if (card.id.equals("s3k") && f[0].equals("knuckles")) n.tails = false; // Knuckles alone unless a buddy is added
                }
                ngRender();
            }), new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        }
        s.body.addView(fr);
        if (card.isMania()) { // Swap: always there, dimmed until there is a buddy
            boolean has = sc.buddy >= 0;
            String[] ids = PlayModes.swapChoices(sc.mode);
            String[] labs = { "None", "Free", "Encore" };
            boolean[] en = new boolean[3];
            for (int i = 0; i < 3; i++) en[i] = has && (i == 0 || (i == 1) || sc.mode.equals("encore"));
            en[0] = has;
            String cur = sc.get(PlayModes.SWAP);
            if (!has || (cur.equals("encore") && !sc.mode.equals("encore"))) { cur = "none"; sc.set(PlayModes.SWAP, "none"); }
            int sel = cur.equals("free") ? 1 : cur.equals("encore") ? 2 : 0;
            LinearLayout sr = ui.row();
            sr.setGravity(Gravity.CENTER_VERTICAL);
            sr.setPadding(0, ui.dp(10), 0, 0);
            sr.addView(ui.kicker("Swap", MenuUi.MUTE), new LinearLayout.LayoutParams(ui.dp(60), MenuUi.WRAP));
            sr.addView(Widgets.seg(ui, labs, sel, en, "Swap style", i -> {
                sc.set(PlayModes.SWAP, i == 1 ? "free" : i == 2 ? "encore" : "none");
                ngRender();
            }), new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
            s.body.addView(sr);
            TextView note = ui.text(has ? " " : "Pick a buddy to swap", 12, MenuUi.DIM, false);
            note.setPadding(0, ui.dp(2), 0, 0);
            s.body.addView(note);
        }

        // ---- options strip: only what differs from the defaults
        sc.character = ngEngineChar(n);
        LinearLayout strip = ui.row();
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setBackground(ui.roundDp(MenuUi.PANEL2, 12));
        strip.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10));
        strip.addView(ui.kicker("Options", MenuUi.MUTE), new LinearLayout.LayoutParams(ui.dp(76), MenuUi.WRAP));
        LinearLayout pills = ui.row();
        List<String> pl = ngPills(n);
        for (int i = 0; i < Math.min(2, pl.size()); i++) {
            TextView p = Widgets.pill(ui, pl.get(i), 0xFFDDE3F6, true);
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(MenuUi.WRAP, MenuUi.WRAP);
            pp.rightMargin = ui.dp(6);
            pills.addView(p, pp);
        }
        if (pl.size() > 2) pills.addView(Widgets.pill(ui, "+" + (pl.size() - 2), MenuUi.GOLD, true));
        strip.addView(pills, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        strip.addView(ui.glyph('>', MenuUi.DIM, 2.2f), new LinearLayout.LayoutParams(ui.dp(18), ui.dp(18)));
        strip.setContentDescription("Options");
        MenuUi.pressable(strip, v -> {
            closeSheet();
            newGameOptions(card, g, n.slot, sc);
        });
        LinearLayout.LayoutParams sp2 = new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP);
        sp2.topMargin = ui.dp(14);
        s.body.addView(strip, sp2);

        // ---- the start button shows where you land
        String zoneName, tag = null, zoneArt;
        if (card.isCd()) {
            int per = PlayModes.periodOf(sc.mode);
            zoneName = sc.mode.equals("free") ? GameDef.CD_ZONES[n.zone] + " 1" : "Palmtree Panic 1";
            zoneArt = g.zoneArt(sc.mode.equals("free") ? n.zone : 0);
            tag = per >= 0 ? new String[] { "Present", "Past", "Good Future", "Bad Future" }[per] : "Present";
        } else if (card.hasVariants()) {
            zoneName = (g.startZone >= 0 ? g.acts[0] : g.firstAct());
            zoneArt = g.zoneArt(g.airStartZone());
        } else {
            zoneName = g.firstAct();
            zoneArt = g.zoneArt(0);
        }
        LinearLayout foot = ui.row();
        foot.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout cancel = ui.row();
        cancel.setGravity(Gravity.CENTER);
        cancel.setMinimumHeight(ui.dp(56));
        cancel.setBackground(ui.roundDp(MenuUi.PANEL2, 12));
        cancel.addView(ui.text("Cancel", 16, 0xFFFFFFFF, true));
        cancel.setContentDescription("Cancel");
        MenuUi.pressable(cancel, v -> closeSheet());
        foot.addView(cancel, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        LinearLayout go = ui.row();
        go.setGravity(Gravity.CENTER_VERTICAL);
        go.setBackground(ui.goldFace(12));
        go.setPadding(ui.dp(8), ui.dp(8), ui.dp(14), ui.dp(11));
        go.addView(ui.art(zoneArt, true).radius(6), new LinearLayout.LayoutParams(ui.dp(52), ui.dp(40)));
        LinearLayout gt = ui.column();
        gt.setPadding(ui.dp(10), 0, 0, 0);
        gt.addView(ui.text("Start", 17, MenuUi.INK, true));
        gt.addView(ui.text(zoneName.replace(" Zone", "") + (tag != null ? " · " + tag : ""), 12.5f, MenuUi.INK, false));
        go.addView(gt);
        go.setContentDescription("Start " + zoneName);
        MenuUi.pressable(go, v -> ngStart(n, g));
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(0, MenuUi.WRAP, 2.2f);
        gp.leftMargin = ui.dp(10);
        foot.addView(go, gp);
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP);
        fp.topMargin = ui.dp(14);
        s.body.addView(foot, fp);
        if (!reuse) s.show();
    }

    private void return2(Ng n) { n.buddyTab = false; }

    /** keep the pick valid after the play mode changed (no Knuckles in Sonic 3) */
    private void ngFixFace(Ng n) {
        String m = n.sc.mode;
        if (n.card.hasVariants()) {
            if (m.equals("s3") && n.face.equals("knuckles")) n.face = "sonic";
        }
    }

    private String ngFaceArt(List<String[]> faces, String id) {
        for (String[] f : faces) if (f[0].equals(id)) return f[2];
        return null;
    }

    /** the options that differ from the defaults, as short pills ("Defaults" when none) */
    private List<String> ngPills(Ng n) {
        SlotConfig sc = n.sc;
        List<String> p = new ArrayList<>();
        if (sc.isSet(PlayModes.JUMP_VOL) && !sc.get(PlayModes.JUMP_VOL).equals("100")) p.add("Jump " + sc.get(PlayModes.JUMP_VOL) + "%");
        if (n.card.isCd()) {
            if (sc.isSet(PlayModes.SOUNDTRACK) && sc.get(PlayModes.SOUNDTRACK).equals("us")) p.add("US music");
            if (sc.isSet(PlayModes.JUMP_SOUND) && !sc.get(PlayModes.JUMP_SOUND).equals("cd")) p.add(sc.get(PlayModes.JUMP_SOUND).equals("hybrid") ? "Jump: Hybrid" : "Jump: Sonic 3");
            if (sc.on(PlayModes.NO_BOSS)) p.add("No act 3");
            if (sc.isSet(PlayModes.SPIN_STYLE) && sc.get(PlayModes.SPIN_STYLE).equals("modern")) p.add("Modern spin dash");
        }
        if (n.card.id.equals("s1") && sc.isSet(PlayModes.SPIN_DASH) && sc.get(PlayModes.SPIN_DASH).equals("0")) p.add("No spin dash");
        boolean tailsBuddy = n.card.isMania() ? sc.buddy == 2 : n.tails && ngCanBuddy(n, n.face);
        if (tailsBuddy && sc.isSet(PlayModes.FLIGHT_ASSIST) && sc.get(PlayModes.FLIGHT_ASSIST).equals("0")) p.add("Assist off");
        if (n.card.isMania() && sc.buddy >= 0 && !sc.get(PlayModes.SWAP).equals("none")) p.add("Swap: " + (sc.get(PlayModes.SWAP).equals("free") ? "Free" : "Encore"));
        if (!n.card.id.equals("s3k") && sc.on(PlayModes.FLIGHT_CANCEL)) p.add("Flight cancel");
        if (n.card.id.equals("s3k") && !sc.on(PlayModes.FLIGHT_CANCEL)) p.add("No flight cancel");
        if (p.isEmpty()) p.add("Defaults");
        return p;
    }

    private void ngStart(Ng n, GameDef g) {
        closeSheet();
        SlotConfig sc = n.sc;
        sc.character = ngEngineChar(n);
        if (n.card.isCd()) {
            boolean free = sc.mode.equals("free") && n.zone > 0;
            int player = sc.character;
            EngineStart.Launch l = EngineStart.newGame(sc, n.slot, -1, free ? GameDef.cdFolder(n.zone, 1, 0) : null);
            if (n.slot >= 0) {
                sc.writeNew(Slots.metaDir(this));
                new java.io.File(art.dir("thumb"), g.id + "-" + n.slot + ".png").delete();
            }
            sc.remember(Slots.metaDir(this));
            run(g, n.slot, l, player, player == 1 ? "Tails" : "Sonic", null);
            return;
        }
        GameDef.Char ch = null;
        for (GameDef.Char c : charsFor(g)) if (c.id == sc.character) ch = c;
        if (ch == null) ch = charsFor(g)[0];
        startNew(g, n.slot, ch, sc);
    }

    private TextView secKicker(String s) {
        TextView k = ui.kicker(s, MenuUi.MUTE);
        k.setPadding(0, ui.dp(14), 0, ui.dp(6));
        return k;
    }

    private LinearLayout.LayoutParams tileW(int i) { return tileW(i, 3); }

    private LinearLayout.LayoutParams tileW(int i, int count) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f);
        if (i > 0) p.leftMargin = ui.dp(count > 3 ? 5 : 8);
        return p;
    }

    /** a mode tile: picture (a logo / a zone picture, or none), name, a short hint; dimmed with a lock when it cannot be picked */
    private View modeTile(String label, String hint, String artName, int accent, boolean on, boolean enabled, String lock, View.OnClickListener l) {
        LinearLayout t = ui.column();
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setMinimumHeight(ui.dp(140)); // one height for every mode tile (a hint of two lines fits)
        t.setPadding(ui.dp(4), ui.dp(8), ui.dp(4), ui.dp(8));
        GradientDrawable d = ui.roundDp(on ? 0xFF1D2650 : MenuUi.PANEL2, 12);
        d.setStroke(ui.dp(on ? 2.5f : 1), on ? accent : MenuUi.LINE2);
        t.setBackground(d);
        if (artName != null) {
            boolean pic = artName.startsWith("mania/ghz");
            ArtView a = ui.art(artName, pixelArt(artName)).mode(ArtView.CONTAIN);
            t.addView(a, new LinearLayout.LayoutParams(ui.dp(pic ? 112 : 84), ui.dp(pic ? 66 : 34)));
        } else {
            View dot = new View(this);
            dot.setBackground(ui.roundDp(accent, 6));
            t.addView(dot, new LinearLayout.LayoutParams(ui.dp(34), ui.dp(12)));
        }
        TextView nm = ui.text(label, 13.5f, on ? accent : 0xFFFFFFFF, true);
        nm.setGravity(Gravity.CENTER);
        nm.setPadding(0, ui.dp(5), 0, 0);
        t.addView(nm);
        TextView h = ui.text(hint, 11.5f, MenuUi.MUTE, false);
        h.setGravity(Gravity.CENTER);
        t.addView(h);
        t.setContentDescription("Play mode " + label + (on ? ", selected" : "") + (lock != null ? ", locked: " + hint : ""));
        if (!enabled) t.setAlpha(0.45f);
        else MenuUi.pressable(t, l);
        return t;
    }

    /** a mode tile with a wide picture on top (the mockup's tiles): the picture, the name and a hint; gold outline when picked */
    private View pictureTile(String label, String hint, View pic, int accent, boolean on, View.OnClickListener l) {
        LinearLayout t = ui.column();
        t.setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(6));
        GradientDrawable d = ui.roundDp(on ? 0xFF2B2A1C : MenuUi.PANEL2, 14);
        d.setStroke(ui.dp(2), on ? MenuUi.GOLD : MenuUi.LINE2);
        t.setBackground(d);
        FrameLayout box = ui.frame();
        box.setBackground(ui.roundDp(0xFF0A1030, 9));
        ui.clipRound(box, 9);
        if (pic != null) box.addView(pic, new FrameLayout.LayoutParams(MenuUi.MATCH, MenuUi.MATCH));
        else {
            View dot = new View(this);
            dot.setBackground(ui.roundDp(accent, 6));
            FrameLayout.LayoutParams dp = new FrameLayout.LayoutParams(ui.dp(34), ui.dp(12), Gravity.CENTER);
            box.addView(dot, dp);
        }
        t.addView(box, new LinearLayout.LayoutParams(MenuUi.MATCH, ui.dp(54)));
        TextView nm = ui.text(label, 12.5f, on ? MenuUi.GOLD : 0xFFFFFFFF, true);
        nm.setPadding(ui.dp(3), ui.dp(5), ui.dp(3), 0);
        nm.setSingleLine(true);
        nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.addView(nm);
        TextView h = ui.text(hint, 11, MenuUi.MUTE, false);
        h.setPadding(ui.dp(3), 0, ui.dp(3), 0);
        h.setSingleLine(true); // a hint never wraps: one height for every tile of every set
        h.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.addView(h);
        t.setMinimumHeight(ui.dp(112));
        t.setContentDescription("Play mode " + label + (on ? ", selected" : ""));
        MenuUi.pressable(t, l);
        return t;
    }

    /** the Player / Buddy tile: the face picked so far, lit when the next tapped face goes into it; the buddy tile has a clear button */
    private View slotTile(String title, String face, String artName, boolean lit, boolean enabled, View.OnClickListener l, View.OnClickListener clear) {
        LinearLayout t = ui.row();
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setMinimumHeight(ui.dp(64));
        t.setPadding(ui.dp(8), ui.dp(6), ui.dp(8), ui.dp(6));
        GradientDrawable d = ui.roundDp(lit ? 0xFF1D2650 : MenuUi.PANEL2, 14);
        d.setStroke(ui.dp(lit ? 2.5f : 1), lit ? MenuUi.GOLD : MenuUi.LINE2);
        t.setBackground(d);
        if (artName != null) t.addView(ui.art(artName, true).mode(ArtView.CONTAIN), new LinearLayout.LayoutParams(ui.dp(40), ui.dp(44)));
        LinearLayout tx = ui.column();
        tx.setPadding(ui.dp(8), 0, 0, 0);
        tx.addView(ui.kicker(title, MenuUi.MUTE));
        tx.addView(ui.text(face == null ? "No buddy" : Character.toUpperCase(face.charAt(0)) + face.substring(1), 14.5f, 0xFFFFFFFF, true));
        t.addView(tx, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        if (clear != null) {
            TextView x = ui.text("×", 22, MenuUi.MUTE, true);
            x.setGravity(Gravity.CENTER);
            x.setPadding(ui.dp(10), 0, ui.dp(10), 0);
            x.setContentDescription("Clear buddy");
            MenuUi.pressable(x, clear);
            t.addView(x);
        }
        t.setContentDescription(title + (face != null ? ", " + face : ", none") + (lit ? ", selected" : ""));
        if (!enabled) t.setAlpha(0.45f);
        else MenuUi.pressable(t, l);
        return t;
    }

    /** a round character face with its name; dimmed when it cannot be picked (the reason is its description) */
    private View faceView(String name, String artName, boolean on, boolean off, String why, String badge, View.OnClickListener l) {
        LinearLayout c = ui.column();
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout ring = ui.frame();
        GradientDrawable d = ui.roundDp(MenuUi.PANEL2, 40);
        d.setStroke(ui.dp(on ? 3 : 1), on ? MenuUi.GOLD : MenuUi.LINE2);
        ring.setBackground(d);
        ArtView a = ui.art(artName, true).mode(ArtView.CONTAIN);
        ring.addView(a, new FrameLayout.LayoutParams(ui.dp(46), ui.dp(46), Gravity.CENTER));
        if (badge != null && !badge.isEmpty()) {
            TextView b = ui.text(badge, 11, MenuUi.INK, true);
            b.setGravity(Gravity.CENTER);
            b.setBackground(ui.roundDp(MenuUi.GOLD, 8));
            ring.addView(b, new FrameLayout.LayoutParams(ui.dp(16), ui.dp(16), Gravity.TOP | Gravity.END));
        }
        c.addView(ring, new LinearLayout.LayoutParams(ui.dp(58), ui.dp(58)));
        TextView t = ui.text(name.equals("Metal Sonic") ? "Metal" : name, 11.5f, on ? MenuUi.GOLD : MenuUi.MUTE, true);
        t.setSingleLine(true);
        t.setPadding(0, ui.dp(3), 0, 0);
        c.addView(t);
        c.setContentDescription((off && !why.isEmpty() ? name + ", " + why : "Play as " + name) + (on ? ", selected" : ""));
        if (off) c.setAlpha(0.4f);
        else MenuUi.pressable(c, l);
        return c;
    }

    /** a row of chips with a kicker: labels, the selected one, content descriptions "<prefix> <label>" */
    private View chipRow(String kicker, String[] labels, int sel, int[] colors, String prefix, java.util.function.IntConsumer onPick) {
        LinearLayout box = ui.column();
        TextView k = ui.kicker(kicker, MenuUi.MUTE);
        k.setPadding(0, ui.dp(12), 0, ui.dp(6));
        box.addView(k);
        LinearLayout row = ui.row();
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            boolean on = i == sel;
            int col = colors != null ? colors[i] : MenuUi.GOLD;
            LinearLayout chip = ui.column();
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(ui.dp(4), ui.dp(10), ui.dp(4), ui.dp(10));
            GradientDrawable d = ui.roundDp(on ? 0xFF1D2650 : MenuUi.PANEL2, 12);
            d.setStroke(ui.dp(on ? 2.5f : 1), on ? col : MenuUi.LINE2);
            chip.setBackground(d);
            chip.addView(ui.text(labels[i], 13, on ? col : 0xFFFFFFFF, true));
            chip.setContentDescription(prefix + " " + labels[i] + (on ? ", selected" : ""));
            MenuUi.pressable(chip, v -> onPick.accept(idx));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f);
            if (i > 0) cp.leftMargin = ui.dp(6);
            row.addView(chip, cp);
        }
        box.addView(row);
        return box;
    }

    /** the characters of a new game: Sonic Mania adds Mighty and Ray with Plus content on */
    private GameDef.Char[] charsFor(GameDef g) {
        if (!g.isMania()) return g.chars;
        // Mania: single characters (the combined "Sonic & Tails" is a lead Sonic with Tails as the buddy, which is the default);
        // Mighty and Ray with Plus content on
        java.util.ArrayList<GameDef.Char> l = new java.util.ArrayList<>();
        for (GameDef.Char c : g.chars) if (c.id != 0) l.add(c);
        if (ManiaFiles.plusOn(this)) l.addAll(java.util.Arrays.asList(GameDef.MANIA_PLUS_CHARS));
        return l.toArray(new GameDef.Char[0]);
    }

    private FrameLayout charTile(String label, String note, String[] arts, boolean locked) {
        FrameLayout t = ui.frame();
        ui.clipRound(t, 14);
        t.setContentDescription(locked ? label + ", coming later" : "Play as " + label);
        List<String> have = new ArrayList<>();
        for (String a : arts)
            if (art.get(a) != null) have.add(a);
        if (have.isEmpty()) {
            ArtView ph = ui.art(null, false).placeholder(locked ? "METAL SONIC\nNO ART" : label.toUpperCase() + "\nNO ART YET");
            FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(MenuUi.MATCH, ui.dp(76), Gravity.TOP);
            pp.setMargins(ui.dp(30), ui.dp(10), ui.dp(30), 0);
            t.addView(ph, pp);
        } else {
            LinearLayout pics = ui.row();
            pics.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            for (int k = 0; k < have.size(); k++) {
                ArtView a = ui.art(have.get(k), pixelArt(have.get(k))).mode(ArtView.CONTAIN).align(0.5f, 1f);
                LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(ui.dp(have.size() > 1 ? 70 : 90), ui.dp(92));
                if (k > 0) ap.leftMargin = -ui.dp(20);
                pics.addView(a, ap);
            }
            FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(MenuUi.MATCH, ui.dp(92), Gravity.TOP);
            pp.topMargin = 0;
            t.addView(pics, pp);
        }
        LinearLayout cap = ui.column();
        cap.addView(ui.bm(label, "label", 17).maxWidth(ui.dp(150)));
        TextView nt = ui.text(note, 11.5f, MenuUi.MUTE, true);
        nt.setTag("note");
        cap.addView(nt);
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP, Gravity.BOTTOM);
        cp.setMargins(ui.dp(10), 0, ui.dp(10), ui.dp(8));
        t.addView(cap, cp);
        t.setContentDescription(label);
        if (locked) {
            t.setBackground(tileBg(false));
            t.setAlpha(0.55f);
        } else {
            t.setClickable(true);
            markTile(t, false);
        }
        return t;
    }

    private GradientDrawable tileBg(boolean on) {
        GradientDrawable d = ui.roundDp(on ? 0xFF3A3210 : MenuUi.PANEL2, 14);
        d.setStroke(ui.dp(on ? 3 : 2), on ? MenuUi.GOLD : MenuUi.LINE2);
        return d;
    }

    private void markTile(FrameLayout t, boolean on) {
        t.setBackground(tileBg(on));
        View note = t.findViewWithTag("note");
        if (note instanceof TextView) ((TextView) note).setTextColor(on ? 0xFFF8E08A : MenuUi.MUTE);
        t.setSelected(on);
    }

    // ---------------------------------------------------------------- Sonic CD (TimeFlash): slots, new game, slot actions
    private static final String[] CD_PERIODS = { "Present", "Past", "Good Future", "Bad Future" };

    /** the slots (4 or 8) (each: zone in its time period, Past / Future badge, mode, time stones, Good Futures, finished), No save */
    private View cdSlotsScreen(GameDef g) {
        LinearLayout col = ui.column();
        FrameLayout band = ui.frame();
        band.addView(ui.art("cd/ta-x7", true).align(0.5f, 0.3f), new FrameLayout.LayoutParams(MenuUi.MATCH, MenuUi.MATCH));
        View grad = new View(this);
        grad.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] { 0x40080C1E, 0x80080C1E, MenuUi.BG }));
        band.addView(grad, new FrameLayout.LayoutParams(MenuUi.MATCH, MenuUi.MATCH));
        FrameLayout back = ui.frame();
        back.setBackground(ui.roundDp(0x8C080C1E, 22));
        back.addView(ui.glyph('<', 0xFFFFFFFF, 2.6f), new FrameLayout.LayoutParams(ui.dp(24), ui.dp(24), Gravity.CENTER));
        back.setContentDescription("Back to games");
        MenuUi.pressable(back, v -> { current = "home"; render(); });
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(ui.dp(44), ui.dp(44));
        bp.leftMargin = ui.dp(8);
        bp.topMargin = ui.dp(22) + insetTop;
        band.addView(back, bp);
        if (art.get("cd/logo") != null) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ui.dp(200), ui.dp(70), Gravity.END | Gravity.TOP);
            lp.rightMargin = ui.dp(16);
            lp.topMargin = ui.dp(30) + insetTop;
            band.addView(ui.art("cd/logo", true).mode(ArtView.CONTAIN).align(1f, 0.5f), lp);
        }
        LinearLayout ttl = ui.column();
        ttl.addView(ui.kicker("Save select · " + g.slotCount(this) + " slots", 0xFFE6EBFA));
        ttl.addView(ui.bm(g.title, "label", 30).maxWidth(ui.dp(350)));
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(MenuUi.WRAP, MenuUi.WRAP, Gravity.BOTTOM | Gravity.START);
        tp.leftMargin = ui.dp(18);
        tp.bottomMargin = ui.dp(14);
        band.addView(ttl, tp);
        View stripe = new View(this);
        stripe.setBackgroundColor(g.color);
        band.addView(stripe, new FrameLayout.LayoutParams(MenuUi.MATCH, ui.dp(4), Gravity.BOTTOM));
        col.addView(band, new LinearLayout.LayoutParams(MenuUi.MATCH, ui.dp(168) + insetTop));

        LinearLayout list = ui.column();
        list.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(18) + insetBottom);
        Slots.Slot[] slots = Slots.read(this, g);
        for (Slots.Slot sl : slots) list.addView(sl.empty ? emptySlot(g, sl) : cdUsedSlot(g, sl, slots), gap(sl.index == 0 ? 0 : 10));
        int mi = MenuPrefs.get(this, MenuPrefs.CD_MODE);
        LinearLayout ns = ui.row();
        ns.setBackground(ui.roundDp(MenuUi.PANEL2, 14));
        ns.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
        LinearLayout nt = ui.column();
        nt.addView(ui.bm("No save", "label", 20));
        TextView nsub = ui.text("Palmtree Panic 1 in " + MenuPrefs.CD_MODE.values[mi] + " mode (Settings), nothing is saved", 13, MenuUi.MUTE, false);
        nsub.setPadding(0, ui.dp(3), 0, 0);
        nt.addView(nsub);
        ns.addView(nt, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        ns.addView(ui.glyph('>', MenuUi.DIM, 2.4f), new LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)));
        ns.setContentDescription("No save");
        MenuUi.pressable(ns, v -> cdLaunch(g, -1, "nosave " + MenuPrefs.CD_MODE_IDS[mi], 0, "Sonic", null));
        list.addView(ns, gap(10));
        TextView hint = ui.text("Tap a slot to play · hold it for level select, mode, copy, delete. Slots 1-4 are the 2011 game's own, "
                + "so an old save shows up there.", 13, MenuUi.MUTE, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(ui.dp(8), ui.dp(10), ui.dp(8), 0);
        list.addView(hint, gap(0));
        col.addView(list);
        return scroll(col);
    }

    /** the period badge: PRESENT, or the HUD's Past / Future label (+ GOOD / BAD) */
    private View cdPeriodBadge(int period, float textSp) {
        LinearLayout b = ui.row();
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setBackground(ui.roundDp(0xD1050814, 5));
        b.setPadding(ui.dp(4), ui.dp(2), ui.dp(4), ui.dp(2));
        if (period <= 0) {
            b.addView(ui.text("PRESENT", textSp, 0xFFFFFFFF, true));
        } else {
            String hud = period == 1 ? "cd/hud-past" : "cd/hud-future";
            if (art.get(hud) != null) {
                ArtView a = ui.art(hud, true).mode(ArtView.CONTAIN);
                b.addView(a, new LinearLayout.LayoutParams(ui.dp(28), ui.dp(14)));
            } else b.addView(ui.text(period == 1 ? "PAST" : "FUTURE", textSp, 0xFFFFFFFF, true));
            if (period >= 2) {
                TextView t = ui.text(period == 2 ? " GOOD" : " BAD", textSp, period == 2 ? 0xFF6BE29A : 0xFFFF7B7B, true);
                b.addView(t);
            }
        }
        return b;
    }

    private View cdModeChip(String mode) {
        int i = MenuPrefs.cdModeIndex(mode), c = MenuPrefs.CD_MODE_COLORS[i];
        TextView t = ui.text(MenuPrefs.CD_MODE.values[i].toUpperCase(java.util.Locale.ROOT), 9.5f, c, true);
        GradientDrawable d = ui.roundDp(0, 6);
        d.setStroke(Math.max(1, ui.dp(1)), c);
        t.setBackground(d);
        t.setPadding(ui.dp(5), 0, ui.dp(5), 0);
        return t;
    }

    private View cdStones(int bits, int sizeDp) {
        LinearLayout r = ui.row();
        for (int k = 0; k < 7; k++) {
            ArtView a = ui.art("cd/stone-" + k, true).mode(ArtView.CONTAIN);
            if (((bits >> k) & 1) == 0) a.setAlpha(0.22f);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ui.dp(sizeDp), ui.dp(sizeDp));
            p.rightMargin = ui.dp(1);
            r.addView(a, p);
        }
        r.setContentDescription(Integer.bitCount(bits & 0x7F) + " of 7 time stones");
        return r;
    }

    private View cdUsedSlot(GameDef g, Slots.Slot s, Slots.Slot[] all) {
        LinearLayout row = ui.row();
        row.setBackground(ui.roundDp(MenuUi.PANEL, 14));
        row.setPadding(ui.dp(9), ui.dp(9), ui.dp(9), ui.dp(9));
        FrameLayout tw = ui.frame();
        ArtView thumb = ui.art(slotThumb(g, s), true).radius(8).border(2, g.color);
        if (!thumb.has()) thumb.placeholder("SONIC CD");
        tw.addView(thumb, new FrameLayout.LayoutParams(MenuUi.MATCH, MenuUi.MATCH));
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(MenuUi.WRAP, MenuUi.WRAP, Gravity.BOTTOM | Gravity.START);
        bp.setMargins(ui.dp(4), 0, 0, ui.dp(4));
        tw.addView(cdPeriodBadge(s.period, 10), bp);
        LinearLayout.LayoutParams twp = new LinearLayout.LayoutParams(ui.dp(104), ui.dp(78));
        twp.gravity = Gravity.CENTER_VERTICAL;
        row.addView(tw, twp);
        LinearLayout body = ui.column();
        body.setPadding(ui.dp(10), 0, 0, 0);
        LinearLayout top = ui.row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(ui.text("SLOT " + (s.index + 1), 12, MenuUi.MUTE, true));
        if (s.mode != null) {
            LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(MenuUi.WRAP, MenuUi.WRAP);
            mp.leftMargin = ui.dp(6);
            top.addView(cdModeChip(s.mode), mp);
        }
        if (s.noBoss) { // the slot's rule, as a chip beside its mode
            TextView nb = ui.text("NO ACT 3", 9.5f, 0xFFFF7B7B, true);
            GradientDrawable nd = ui.roundDp(0, 6);
            nd.setStroke(Math.max(1, ui.dp(1)), 0xFFFF7B7B);
            nb.setBackground(nd);
            nb.setPadding(ui.dp(5), 0, ui.dp(5), 0);
            LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(MenuUi.WRAP, MenuUi.WRAP);
            np.leftMargin = ui.dp(4);
            top.addView(nb, np);
        }
        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        String played = s.playedMs > 0 ? Slots.played(s.playedMs).replace(" played", "") : "";
        top.addView(ui.text(played + (s.complete ? (played.isEmpty() ? "✓" : " · ✓") : ""), 12, MenuUi.MUTE, true));
        body.addView(top);
        BmText zone = ui.bm(s.zone, "label", 18).maxWidth(ui.dp(200));
        LinearLayout.LayoutParams zp = new LinearLayout.LayoutParams(MenuUi.WRAP, MenuUi.WRAP);
        zp.topMargin = ui.dp(3);
        body.addView(zone, zp);
        LinearLayout mid = ui.row();
        mid.setGravity(Gravity.CENTER_VERTICAL);
        mid.setPadding(0, ui.dp(3), 0, ui.dp(3));
        String face = s.character == 1 ? "cd/face-tails" : "cd/face-sonic";
        if (art.get(face) != null) {
            LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(ui.dp(20), ui.dp(18));
            fp.rightMargin = ui.dp(4);
            mid.addView(ui.art(face, true).mode(ArtView.CONTAIN), fp);
        }
        mid.addView(ui.text(g.charName(s.character) + " × " + s.lives, 13, MenuUi.GOLD, true), new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        mid.addView(ui.text(String.format(java.util.Locale.US, "%,d", s.score), 12, MenuUi.MUTE, true));
        body.addView(mid);
        LinearLayout bot = ui.row();
        bot.setGravity(Gravity.CENTER_VERTICAL);
        bot.addView(cdStones(s.stoneBits, 15), new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        if (art.get("cd/post-future") != null) {
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(ui.dp(9), ui.dp(18));
            pp.rightMargin = ui.dp(3);
            bot.addView(ui.art("cd/post-future", true).mode(ArtView.CONTAIN), pp);
        }
        bot.addView(ui.text(s.goodCount + " Good", 12, 0xFF6BE29A, true));
        body.addView(bot);
        row.addView(body, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        row.setContentDescription("Slot " + (s.index + 1) + ", " + s.zone + (s.period > 0 ? ", " + CD_PERIODS[s.period] : ""));
        MenuUi.pressable(row, v -> playSlot(g, s));
        row.setOnLongClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            cdSlotActions(g, s, all);
            return true;
        });
        return row;
    }

    /** a finished game in any slot unlocks Tails (as the 2011 game does) */
    private boolean cdTailsUnlocked() {
        return dev.awkto.sonic123.menu.CdSlots.read(Slots.cdDir(this)).anyCompleted();
    }

    /** a character tile: the in-game standing frame at a whole 2x (one sprite pixel = 2 dp, rounded to whole device pixels),
     *  bottoms aligned, and the caption block at the same height in all three tiles */
    private FrameLayout cdCharTile(String label, String note, String sprite, boolean locked, float nameSp) {
        FrameLayout t = ui.frame();
        ui.clipRound(t, 14);
        android.graphics.Bitmap b = art.get(sprite);
        if (b != null) {
            int k = Math.max(1, Math.round(2 * getResources().getDisplayMetrics().density));
            ArtView a = ui.art(sprite, true).mode(ArtView.CONTAIN);
            FrameLayout.LayoutParams ap = new FrameLayout.LayoutParams(b.getWidth() * k, b.getHeight() * k, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            ap.bottomMargin = ui.dp(46);
            t.addView(a, ap);
        }
        LinearLayout cap = ui.column();
        cap.addView(ui.bm(label, "label", nameSp));
        TextView nt = ui.text(note, 10.5f, MenuUi.MUTE, true);
        nt.setTag("note");
        nt.setSingleLine(true);
        cap.addView(nt);
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(MenuUi.MATCH, ui.dp(38), Gravity.BOTTOM);
        cp.setMargins(ui.dp(8), 0, ui.dp(6), ui.dp(6));
        cap.setGravity(Gravity.BOTTOM);
        t.addView(cap, cp);
        t.setContentDescription(label);
        if (locked) {
            t.setBackground(tileBg(false));
            t.setAlpha(0.55f);
            t.setClickable(true);
        } else {
            t.setClickable(true);
            markTile(t, false);
        }
        return t;
    }

    /** hold a slot: Level select, Change mode, Copy, New game here, Delete */
    private void cdSlotActions(GameDef g, Slots.Slot s, Slots.Slot[] all) {
        Sheet sh = newSheet(true);
        String modeName = s.mode != null ? MenuPrefs.CD_MODE.values[MenuPrefs.cdModeIndex(s.mode)] : "not set";
        sh.body.addView(ui.kicker("Slot " + (s.index + 1) + " · " + s.zone + " · " + modeName, MenuUi.MUTE));
        boolean levels = "free".equals(s.mode) || s.complete;
        View lv = cdActionButton("Level select", levels ? "Any act and period, with this slot's lives, stones and Good Futures"
                : "Unlocked once this game is finished (Free mode: always)", false, v -> {
            closeSheet();
            cdLevelSelect(g, s);
        });
        if (!levels) {
            lv.setAlpha(0.45f);
            lv.setOnClickListener(v -> toast("Finish this game first (Free mode: always)"));
        }
        sh.body.addView(lv, gap(10));
        sh.body.addView(cdActionButton("Options", "Jump volume and sound, spin dash, music, boss acts", false, v -> slotOptions(g, s)), gap(8));
        sh.body.addView(cdActionButton("Change mode", "Now " + modeName + "; the slot plays in its own mode", false, v -> {
            closeSheet();
            cdChangeMode(g, s);
        }), gap(8));
        sh.body.addView(cdActionButton("Copy to another slot", "Pick a slot", false, v -> {
            closeSheet();
            Sheet t = newSheet(true);
            t.body.addView(ui.kicker("Copy slot " + (s.index + 1) + " to", MenuUi.MUTE));
            for (Slots.Slot o : all) {
                if (o.index == s.index) continue;
                t.body.addView(menuButton("Slot " + (o.index + 1) + (o.empty ? " · empty" : " · " + o.zone + " (replaced)"), v2 -> {
                    closeSheet();
                    killGames();
                    Slots.copy(this, g, s.index, o.index);
                    toast("Copied to slot " + (o.index + 1));
                    render();
                }), gap(8));
            }
            t.show();
        }), gap(8));
        sh.body.addView(cdActionButton("New game here", "Start over in this slot", false, v -> {
            closeSheet();
            Sheet c = newSheet(true);
            c.body.addView(ui.bm("Start over in slot " + (s.index + 1) + "?", "label", 24));
            TextView t = ui.text(s.zone + " · " + Integer.bitCount(s.stoneBits) + " time stones · " + s.goodCount
                    + " Good Futures. This cannot be undone.", 15, MenuUi.MUTE, false);
            t.setPadding(0, ui.dp(8), 0, 0);
            c.body.addView(t);
            c.body.addView(buttons("Cancel", v2 -> closeSheet(), "New game", v2 -> cdNewGame(g, s.index)), gap(14));
            c.show();
        }), gap(8));
        sh.body.addView(cdActionButton("Delete", s.stoneBits != 0 ? Integer.bitCount(s.stoneBits) + " time stones and " + s.goodCount
                + " Good Futures will be lost" : "Remove this save", true, v -> {
            closeSheet();
            Sheet c = newSheet(true);
            c.body.addView(ui.bm("Delete slot " + (s.index + 1) + "?", "label", 24));
            TextView t = ui.text(s.zone + " · " + g.charName(s.character) + ". This cannot be undone.", 15, MenuUi.MUTE, false);
            t.setPadding(0, ui.dp(8), 0, 0);
            c.body.addView(t);
            c.body.addView(buttons("Cancel", v2 -> closeSheet(), "Delete", v2 -> {
                closeSheet();
                killGames();
                Slots.delete(this, g, s.index);
                toast("Slot " + (s.index + 1) + " deleted");
                render();
            }), gap(14));
            c.show();
        }), gap(8));
        sh.body.addView(menuButton("Cancel", v -> closeSheet()), gap(12));
        sh.show();
    }

    private View cdActionButton(String title, String sub, boolean danger, View.OnClickListener l) {
        LinearLayout b = ui.column();
        b.setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10));
        b.setMinimumHeight(ui.dp(52));
        b.setBackground(ui.roundDp(danger ? 0xFF3A1820 : MenuUi.PANEL2, 12));
        b.addView(ui.bm(title, "label", 18).maxWidth(ui.dp(300)).fallbackColor(danger ? 0xFFFF8A8A : 0xFFFFFFFF));
        TextView t = ui.text(sub, 12, danger ? 0xFFFFB0B0 : MenuUi.MUTE, false);
        t.setPadding(0, ui.dp(2), 0, 0);
        b.addView(t);
        b.setContentDescription(title);
        MenuUi.pressable(b, l);
        return b;
    }

    /** Level select: a zone, an act and a time period (acts 1-2: any of the four, act 3: the Good or the Bad Future) */
    private void cdLevelSelect(GameDef g, Slots.Slot s) {
        Sheet sh = newSheet(true);
        sh.body.addView(ui.kicker("Level select · slot " + (s.index + 1), MenuUi.MUTE));
        sh.body.addView(ui.bm("Pick a zone", "label", 26));
        // a one-period mode stays in its period; in Past and Present act 3 has none of its own: the Good or the Bad Future
        final int lock = PlayModes.periodOf(s.mode);
        final int[] sel = { Math.max(0, s.cdZone), 0, lock >= 0 ? lock : 0 }; // zone, act index, period
        List<View> zoneViews = new ArrayList<>();
        LinearLayout grid = ui.column();
        LinearLayout row = null;
        for (int z = 0; z < 7; z++) {
            if (z % 4 == 0) {
                row = ui.row();
                grid.addView(row, gap(z == 0 ? 8 : 8));
            }
            final int zi = z;
            LinearLayout c = ui.column();
            c.setGravity(Gravity.CENTER_HORIZONTAL);
            c.setPadding(ui.dp(3), ui.dp(3), ui.dp(3), ui.dp(5));
            ArtView a = ui.art(g.zoneArt(z), true).radius(6);
            c.addView(a, new LinearLayout.LayoutParams(ui.dp(64), ui.dp(72)));
            TextView n = ui.text(GameDef.CD_ZONES[z], 10.5f, 0xFFFFFFFF, true);
            n.setGravity(Gravity.CENTER);
            n.setMaxLines(2);
            c.addView(n);
            c.setContentDescription(GameDef.CD_ZONES[z]);
            zoneViews.add(c);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f);
            p.rightMargin = ui.dp(6);
            row.addView(c, p);
            c.setTag(zi);
        }
        row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        sh.body.addView(grid);
        LinearLayout acts = ui.row(), periods = ui.row();
        List<TextView> actViews = new ArrayList<>(), periodViews = new ArrayList<>();
        Runnable[] paint = new Runnable[1];
        for (int a = 0; a < 3; a++) {
            final int ai = a;
            TextView t = segment("Act " + (a + 1), v -> {
                if (ai == 2 && s.noBoss) { toast("Boss acts are off: act 3 is skipped in this slot"); return; }
                sel[1] = ai;
                if (ai == 2 && sel[2] < 2) sel[2] = 2;
                if (ai < 2 && lock >= 0) sel[2] = lock;
                paint[0].run();
            });
            actViews.add(t);
            acts.addView(t, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        }
        for (int p = 0; p < 4; p++) {
            final int pi = p;
            TextView t = segment(CD_PERIODS[p], v -> {
                if (sel[1] == 2 && pi < 2) {
                    toast("Act 3: only the Good and the Bad Future");
                    return;
                }
                if (lock >= 0 && pi != lock && !(sel[1] == 2 && lock < 2 && pi >= 2)) {
                    toast("This slot plays the " + CD_PERIODS[lock] + " only");
                    return;
                }
                sel[2] = pi;
                paint[0].run();
            });
            periodViews.add(t);
            periods.addView(t, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        }
        acts.setBackground(ui.roundDp(MenuUi.PANEL2, 12));
        periods.setBackground(ui.roundDp(MenuUi.PANEL2, 12));
        sh.body.addView(acts, gap(12));
        sh.body.addView(periods, gap(8));
        TextView go = ui.text("", 16, MenuUi.INK, true);
        paint[0] = () -> {
            for (View zv : zoneViews) zv.setBackground(ui.roundDp((int) zv.getTag() == sel[0] ? 0xFF3A3210 : 0, 10));
            for (int i = 0; i < 3; i++) segOn(actViews.get(i), i == sel[1]);
            for (int i = 0; i < 4; i++) {
                segOn(periodViews.get(i), i == sel[2]);
                boolean allowed = lock < 0 ? !(sel[1] == 2 && i < 2) : (sel[1] == 2 && lock < 2 ? i >= 2 : i == lock);
                periodViews.get(i).setAlpha(allowed ? 1f : 0.35f);
            }
            go.setText("Play " + GameDef.CD_ZONES[sel[0]] + " " + (sel[1] + 1));
        };
        for (View zv : zoneViews) MenuUi.pressable(zv, v -> { sel[0] = (int) v.getTag(); paint[0].run(); });
        paint[0].run();
        LinearLayout gb = ui.row();
        gb.setGravity(Gravity.CENTER);
        gb.setMinimumHeight(ui.dp(50));
        gb.setBackground(ui.goldFace(12));
        gb.addView(go);
        gb.setContentDescription("Play");
        MenuUi.pressable(gb, v -> {
            closeSheet();
            String folder = GameDef.cdFolder(sel[0], sel[1] + 1, sel[2]);
            cdLaunch(g, s.index, "level " + (s.index + 1) + " " + folder, s.character, g.charName(s.character), null);
        });
        sh.body.addView(gb, gap(14));
        sh.body.addView(menuButton("Cancel", v -> closeSheet()), gap(8));
        sh.show();
    }

    private TextView segment(String label, View.OnClickListener l) {
        TextView t = ui.text(label, 12.5f, 0xFFFFFFFF, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(ui.dp(4), ui.dp(9), ui.dp(4), ui.dp(9));
        t.setContentDescription(label);
        MenuUi.pressable(t, l);
        return t;
    }

    private void segOn(TextView t, boolean on) {
        t.setBackground(on ? ui.roundDp(MenuUi.GOLD, 10) : null);
        t.setTextColor(on ? MenuUi.INK : 0xFFDDE3F6);
    }

    /** Change mode: the slot plays in the mode picked here from now on */
    private void cdChangeMode(GameDef g, Slots.Slot s) {
        Sheet sh = newSheet(true);
        sh.body.addView(ui.kicker("Change mode · slot " + (s.index + 1), MenuUi.MUTE));
        sh.body.addView(ui.bm("Time travel", "label", 26));
        int cur = s.mode != null ? MenuPrefs.cdModeIndex(s.mode) : -1;
        for (int i = 0; i < MenuPrefs.CD_MODE_IDS.length; i++) {
            final int mi = i;
            LinearLayout m = ui.column();
            m.setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10));
            GradientDrawable d = ui.roundDp(i == cur ? 0xFF1D2650 : MenuUi.PANEL2, 12);
            d.setStroke(ui.dp(i == cur ? 2.5f : 1), i == cur ? MenuPrefs.CD_MODE_COLORS[i] : MenuUi.LINE2);
            m.setBackground(d);
            m.addView(ui.text(MenuPrefs.CD_MODE.values[i] + (i == cur ? " · now" : ""), 17, MenuPrefs.CD_MODE_COLORS[i], true));
            m.addView(ui.text(MenuPrefs.CD_MODE_HINTS[i], 12, MenuUi.MUTE, false));
            m.setContentDescription("Mode " + MenuPrefs.CD_MODE.values[i]);
            MenuUi.pressable(m, v -> {
                closeSheet();
                killGames();
                dev.awkto.sonic123.menu.CdSlots.read(Slots.cdDir(this)).setMode(s.index + 1, MenuPrefs.CD_MODE_IDS[mi]);
                toast("Slot " + (s.index + 1) + " now plays as " + MenuPrefs.CD_MODE.values[mi]);
                render();
            });
            sh.body.addView(m, gap(8));
        }
        sh.body.addView(menuButton("Cancel", v -> closeSheet()), gap(12));
        sh.show();
    }

    /** Extras > Sonic CD level maps: pick an act; it starts (Free mode, no save) and its map opens at once */
    private void cdLevelMaps(GameDef g) {
        if (!hasData(g)) {
            askImport("cd");
            return;
        }
        Sheet sh = newSheet(true);
        sh.body.addView(ui.kicker("Sonic CD level maps", MenuUi.MUTE));
        sh.body.addView(ui.bm("Pick an act", "label", 26));
        for (int z = 0; z < 7; z++) {
            LinearLayout r = ui.row();
            r.setGravity(Gravity.CENTER_VERTICAL);
            ArtView a = ui.art(g.zoneArt(z), true).radius(6);
            r.addView(a, new LinearLayout.LayoutParams(ui.dp(40), ui.dp(45)));
            TextView n = ui.text(GameDef.CD_ZONES[z], 14, 0xFFFFFFFF, true);
            n.setPadding(ui.dp(10), 0, ui.dp(6), 0);
            r.addView(n, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
            for (int act = 1; act <= 3; act++) {
                final String folder = GameDef.cdFolder(z, act, act == 3 ? 2 : 0);
                TextView b = segment(String.valueOf(act), v -> {
                    closeSheet();
                    cdLaunch(g, -1, "nosave free " + folder, 0, "Sonic", new Intent().putExtra(CdActivity.EXTRA_OPEN_MAP, true));
                });
                b.setBackground(ui.roundDp(MenuUi.PANEL2, 10));
                b.setContentDescription(GameDef.CD_ZONES[z] + " " + act + " map");
                LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(ui.dp(44), MenuUi.WRAP);
                bp.leftMargin = ui.dp(6);
                r.addView(b, bp);
            }
            sh.body.addView(r, gap(8));
        }
        sh.show();
    }

    /** starts Sonic CD: TimeFlash's NativeStart, the character (0 Sonic, 1 Tails) and the app's menu around it */
    private void cdLaunch(GameDef g, int slot, String nativeStart, int player, String who, Intent extra) {
        Intent x = extra != null ? extra : new Intent();
        x.putExtra(CdActivity.EXTRA_START, nativeStart).putExtra(CdActivity.EXTRA_PLAYER, player);
        launch(g, slot, new String[0], who, x);
    }

    // ---------------------------------------------------------------- Extras
    private View extrasScreen() {
        LinearLayout col = ui.column();
        col.addView(topArt("s1/zone-12", null, "Extras", null));
        LinearLayout list = ui.column();
        list.setPadding(ui.dp(16), ui.dp(6), ui.dp(16), ui.dp(18));
        list.addView(ui.kicker("Intro movies", MenuUi.MUTE));
        LinearLayout row = null;
        for (int i = 0; i < GameDef.CARDS.length; i++) {
            GameDef g = GameDef.CARDS[i];
            if (i % 2 == 0) {
                row = ui.row();
                list.addView(row, gap(i == 0 ? 8 : 10));
            }
            FrameLayout m = ui.frame();
            m.setBackground(ui.roundDp(MenuUi.PANEL, 12));
            ui.clipRound(m, 12);
            m.addView(ui.art(cardBack(g), true), new FrameLayout.LayoutParams(MenuUi.MATCH, MenuUi.MATCH));
            View shade = new View(this);
            shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] { 0x1A080C1E, 0xD9080C1E }));
            m.addView(shade, new FrameLayout.LayoutParams(MenuUi.MATCH, MenuUi.MATCH));
            String lg = logo(g);
            if (lg != null && art.get(lg) != null) {
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ui.dp(120), ui.dp(34), Gravity.TOP | Gravity.START);
                lp.setMargins(ui.dp(8), ui.dp(8), 0, 0);
                m.addView(ui.art(lg, pixelArt(lg)).mode(ArtView.CONTAIN).align(0f, 0f), lp);
            }
            TextView cap = ui.shadowText(g.shortName, 13, 0xFFFFFFFF, true);
            FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(MenuUi.WRAP, MenuUi.WRAP, Gravity.BOTTOM | Gravity.START);
            cp.setMargins(ui.dp(10), 0, 0, ui.dp(7));
            m.addView(cap, cp);
            FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(ui.dp(24), ui.dp(24), Gravity.BOTTOM | Gravity.END);
            pp.setMargins(0, 0, ui.dp(8), ui.dp(8));
            m.addView(ui.playIcon(MenuUi.GOLD, MenuUi.INK), pp);
            m.setContentDescription("Intro " + g.shortName);
            MenuUi.pressable(m, v -> playIntro(g));
            LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(0, ui.dp(96), 1f);
            if (i % 2 == 0) mp.rightMargin = ui.dp(5);
            else mp.leftMargin = ui.dp(5);
            row.addView(m, mp);
            if (i == GameDef.CARDS.length - 1 && i % 2 == 0) row.addView(new View(this), new LinearLayout.LayoutParams(0, ui.dp(96), 1f));
        }
        TextView sound = ui.kicker("Sound", MenuUi.MUTE);
        sound.setPadding(0, ui.dp(18), 0, 0);
        list.addView(sound);
        list.addView(soundtrackCard(), gap(8));
        TextView stNote = ui.text("Sonic 3 A.I.R.'s remastered music (" + Soundtrack.SIZE_TEXT + "), for Sonic 3 & Knuckles, "
                + "Sonic 3 and Sonic & Knuckles. It downloads in the background and plays from the game's next start; without it the "
                + "games play the original music.", 12, MenuUi.DIM, false);
        stNote.setPadding(ui.dp(2), ui.dp(6), ui.dp(2), 0);
        list.addView(stNote);
        TextView play = ui.kicker("Play", MenuUi.MUTE);
        play.setPadding(0, ui.dp(18), 0, 0);
        list.addView(play);
        list.addView(extraCard("Start at any act", "Pick game, zone, act and character", "Ready", true,
                new String[] { "s1/zone-3", "s2/zone-6", "s2/zone-10", "s3/zone-0500" }, null, v -> startAtAct()), gap(8));
        GameDef cdg = GameDef.byId("cd");
        list.addView(extraCard("Sonic CD level maps", "Every act in all four time periods (TimeFlash's map): opens in the act, Free mode, no save",
                "Ready", true, null, "cd/ta-x3", v -> cdLevelMaps(cdg)), gap(10));
        list.addView(extraCard("Sonic CD classic menus", "The 2011 title and menus: Time Attack, D.A. Garden, Visual Mode, Sound Test (slots 1-4)",
                "Ready", true, null, "cd/ta-x6", v -> {
                    if (!hasData(cdg)) askImport("cd");
                    else launchClassic(cdg);
                }), gap(10));
        list.addView(extraCard("Sonic Mania menus", "The game's own title and menus: Time Attack, Competition, Extras (Blue Spheres, D.A. Garden)",
                "Ready", true, null, "thumb/mania-0", v -> launchMania(GameDef.byId("mania"))), gap(10));
        list.addView(extraCard("Sonic Mania level maps", "Every act's map, objects drawn by the game's own code (Mania Mobile's map)",
                "Ready", true, null, "mania/zone-2", v -> launchMania(GameDef.byId("mania"), true)), gap(10));
        list.addView(extraCard("Speedrun mode", "Timer, splits, personal bests, quick reset", "Later", false, null, "monitor-c",
                v -> toast("Speedrun mode comes later")), gap(10));
        list.addView(extraCard("Ghost races", "Race your best run", "Later", false, null, null, v -> toast("Ghost races come later")), gap(10));
        list.addView(extraCard("Act maps", "Browse every act map", "Soon", false, null, "s2/zone-14", v -> toast("Act maps: open the map from the pause sheet in a game for now")),
                gap(10));
        col.addView(list);
        return scroll(col);
    }

    private View extraCard(String title, String sub, String tag, boolean gold, String[] strip, String icon, View.OnClickListener l) {
        LinearLayout c = ui.row();
        c.setBackground(ui.roundDp(MenuUi.PANEL, 14));
        c.setPadding(ui.dp(10), ui.dp(10), ui.dp(14), ui.dp(10));
        c.setMinimumHeight(ui.dp(64));
        if (strip == null) {
            ArtView a;
            if (icon != null && icon.contains("/")) a = ui.art(icon, true).radius(8);
            else if (icon != null) a = ui.art(art.anyName(icon), true).mode(ArtView.CONTAIN);
            else a = ui.art(null, false).placeholder("NO ART");
            if (!a.has()) a.placeholder("NO ART");
            c.addView(a, new LinearLayout.LayoutParams(ui.dp(64), ui.dp(48)));
        }
        LinearLayout txt = ui.column();
        txt.setPadding(ui.dp(strip == null ? 12 : 4), 0, ui.dp(8), 0);
        txt.addView(ui.bm(title, "label", 19).maxWidth(ui.dp(220)));
        TextView s = ui.text(sub, 13, MenuUi.MUTE, false);
        s.setPadding(0, ui.dp(3), 0, 0);
        txt.addView(s);
        if (strip != null) {
            LinearLayout st = ui.row();
            st.setPadding(0, ui.dp(6), 0, 0);
            for (String a : strip) {
                ArtView av = ui.art(a, true).radius(4);
                if (!av.has()) continue;
                LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(ui.dp(56), ui.dp(42));
                ap.rightMargin = ui.dp(4);
                st.addView(av, ap);
            }
            txt.addView(st);
        }
        c.addView(txt, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        TextView pill = ui.text(tag, 12, gold ? MenuUi.INK : MenuUi.MUTE, true);
        pill.setBackground(ui.roundDp(gold ? MenuUi.GOLD : MenuUi.LINE, 8));
        pill.setPadding(ui.dp(9), ui.dp(5), ui.dp(9), ui.dp(5));
        c.addView(pill);
        c.setContentDescription(title);
        MenuUi.pressable(c, l);
        return c;
    }

    private void startAtAct() {
        Sheet s = newSheet(true);
        s.body.addView(ui.kicker("Start at any act", MenuUi.MUTE));
        s.body.addView(ui.bm("Pick a game", "label", 26));
        for (GameDef g : GameDef.ALL) {
            if (g.isMania()) continue; // starts at its own menus for now (its level select: Mania's own)
            s.body.addView(menuButton(g.title + (hasData(g) ? "" : " · no data"), v -> {
                closeSheet();
                if (!hasData(g)) {
                    askImport(g.data);
                    return;
                }
                Sheet a = newSheet(true);
                a.body.addView(ui.kicker(g.title, MenuUi.MUTE));
                a.body.addView(ui.bm("Pick an act", "label", 26));
                for (int i = 0; i < g.acts.length; i++) {
                    final int act = i;
                    a.body.addView(menuButton(g.acts[i], v2 -> {
                        closeSheet();
                        Sheet c = newSheet(true);
                        c.body.addView(ui.kicker(g.acts[act], MenuUi.MUTE));
                        c.body.addView(ui.bm("Who's playing?", "label", 26));
                        for (GameDef.Char ch : g.chars)
                            c.body.addView(menuButton(ch.label, v3 -> {
                                closeSheet();
                                quickStart(g, act, ch);
                            }), gap(10));
                        c.show();
                    }), gap(8));
                }
                a.show();
            }), gap(10));
        }
        s.show();
    }

    // ---------------------------------------------------------------- Settings
    private View settingsScreen() {
        LinearLayout col = ui.column();
        col.addView(topArt("s2/zone-10", null, "Settings", "Shared by all games"));
        LinearLayout list = ui.column();
        list.setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(18));
        list.addView(SettingsList.build(ui, false, key -> {
            if (key.equals("home")) carousel = 0;
        }));
        TextView k = ui.kicker("Game data", MenuUi.MUTE);
        k.setPadding(ui.dp(2), ui.dp(14), 0, ui.dp(8));
        list.addView(k);
        LinearLayout group = ui.column();
        group.setBackground(ui.roundDp(MenuUi.PANEL2, 14));
        ui.clipRound(group, 14);
        for (int i = 0; i < DATA.length; i++) {
            final int which = i;
            String d = DATA[i];
            if (i > 0) {
                View line = new View(this);
                line.setBackgroundColor(MenuUi.LINE);
                group.addView(line, new LinearLayout.LayoutParams(MenuUi.MATCH, Math.max(1, ui.dp(1))));
            }
            LinearLayout r = ui.row();
            r.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
            r.setMinimumHeight(ui.dp(50));
            String rowLogo = d.equals("s3") ? "air/logo-s3k" : d + "/logo";
            if (d.equals("cd")) rowLogo = "cd/logo";
            if (art.get(rowLogo) != null) {
                ArtView lg = ui.art(rowLogo, pixelArt(rowLogo)).mode(ArtView.CONTAIN).align(0f, 0.5f);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ui.dp(56), ui.dp(22));
                lp.rightMargin = ui.dp(10);
                r.addView(lg, lp);
            }
            r.addView(ui.text(dataName(d), 15, 0xFFFFFFFF, false), new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
            String val = importing[i] != null ? importing[i] : hasData(d) ? (BuildConfig.PERSONAL_DATA ? "Built in · Replace…" : "Imported · Replace…") : "Import…";
            boolean maniaPlusRow = d.equals("mania") && importing[i] == null && hasData(d) && ManiaFiles.isPlusPack(ManiaFiles.dataFile(this));
            if (maniaPlusRow) val = (BuildConfig.PERSONAL_DATA ? "Built in" : "Imported") + " · Plus " + (ManiaFiles.plusOn(this) ? "on" : "off");
            r.addView(Widgets.pill(ui, val.startsWith("Import") && !hasData(d) ? "Import" : val.replace(" · Replace…", ""), hasData(d) ? 0xFF6BE29A : MenuUi.GOLD, true));
            r.setContentDescription(dataName(d));
            MenuUi.pressable(r, v -> {
                if (importing[which] != null) return;
                if (maniaPlusRow) maniaPlusSheet(true); // the Plus question again (and Replace)
                else pickData(which);
            });
            group.addView(r);
            if (d.equals("cd") && hasData(d)) { // the optional videos, bring your own (the Steam copy's videos/ folder)
                View line2 = new View(this);
                line2.setBackgroundColor(MenuUi.LINE);
                group.addView(line2, new LinearLayout.LayoutParams(MenuUi.MATCH, Math.max(1, ui.dp(1))));
                LinearLayout vr = ui.row();
                vr.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
                vr.setMinimumHeight(ui.dp(50));
                vr.addView(ui.text("Sonic CD videos", 15, 0xFFFFFFFF, false), new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
                vr.addView(ui.text(cdVideosCopying != null ? cdVideosCopying : cdVideosLine(), 15, MenuUi.GOLD, true));
                vr.setContentDescription("Sonic CD videos");
                MenuUi.pressable(vr, v -> {
                    if (cdVideosCopying != null) return;
                    if (dev.awkto.sonic123.cd.CdFiles.installedVideos(this).isEmpty()) pickCdVideos();
                    else cdVideosSheet();
                });
                group.addView(vr);
            }
        }
        list.addView(group);
        addLauncherRows(list);
        // #15: licences and where the source is (GPL-3.0 for the A.I.R. part)
        TextView ak = ui.kicker("About", MenuUi.MUTE);
        ak.setPadding(ui.dp(2), ui.dp(14), 0, ui.dp(8));
        list.addView(ak);
        if (hasData("s1") && ShortcutIcon.supported(this)) { // the logo comes from the player's own Sonic 1 data
            list.addView(menuButton("Add home-screen shortcut", v -> toast(ShortcutIcon.pin(this, art) ? "Confirm the shortcut in your launcher" : "Could not make the shortcut")), gap(8));
        }
        list.addView(menuButton("Licences & source", v -> licencesSheet()));
        TextView about = ui.text("Sonic Classics " + versionName() + ". Sonic 1 and 2 run on the RSDKv4 decompilation, Sonic 3 & Knuckles on "
                + "Sonic 3 A.I.R. (GPL-3.0, source: " + Licences.SOURCE_URL.replaceFirst("^https?://", "") + "), Sonic CD on TimeFlash "
                + "(the RSDKv3 decompilation with instant time travel), Sonic Mania on Mania Mobile (the RSDKv5 and Sonic Mania "
                + "decompilations). "
                + (BuildConfig.PERSONAL_DATA ? "Private build: your own game data is built in; never share this APK."
                : "No game data comes with this app: everything you see from the games is read from your own files."), 12, MenuUi.DIM, false);
        about.setPadding(ui.dp(2), ui.dp(16), ui.dp(2), 0);
        about.setLineSpacing(ui.dp(2), 1f);
        list.addView(about);
        col.addView(list);
        return scroll(col);
    }

    // ---------------------------------------------------------------- Game launchers (#93)
    /** one "Show in app drawer" switch per game with its own launcher; greyed out until that game's data is imported */
    private void addLauncherRows(LinearLayout list) {
        TextView k = ui.kicker("Game launchers", MenuUi.MUTE);
        k.setPadding(ui.dp(2), ui.dp(14), 0, ui.dp(8));
        list.addView(k);
        LinearLayout group = ui.column();
        group.setBackground(ui.roundDp(MenuUi.PANEL2, 14));
        ui.clipRound(group, 14);
        for (int i = 0; i < Launchers.ALL.length; i++) {
            final Launchers.Game g = Launchers.ALL[i];
            boolean imp = Launchers.imported(this, g);
            if (i > 0) {
                View line = new View(this);
                line.setBackgroundColor(MenuUi.LINE);
                group.addView(line, new LinearLayout.LayoutParams(MenuUi.MATCH, Math.max(1, ui.dp(1))));
            }
            String hint = imp ? "Show in app drawer" : "Import " + g.dataName + " first";
            View sw = Widgets.sw(ui, imp && !Launchers.hidden(this, g), imp, g.title + " in the app drawer", on -> Launchers.setHidden(this, g, !on));
            LinearLayout r = Widgets.row(ui, g.title, hint, sw, true, !imp);
            r.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
            r.setContentDescription(g.title + " launcher");
            group.addView(r);
            if (imp && Launchers.canPin(this, g)) {
                TextView add = ui.text("Add to home screen", 14, MenuUi.GOLD, true);
                add.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
                add.setContentDescription("Add " + g.title + " to home screen");
                add.setOnClickListener(v -> toast(Launchers.pin(this, g) ? "Confirm the shortcut in your launcher" : "Could not make the shortcut"));
                group.addView(add);
            }
        }
        list.addView(group);
        TextView note = ui.text("Hiding closes that game if it's open.", 12, MenuUi.DIM, false);
        note.setPadding(ui.dp(2), ui.dp(8), ui.dp(2), 0);
        list.addView(note);
    }

    // ---------------------------------------------------------------- remastered soundtrack (#37)
    // The Extras card downloads / stops / deletes it; while a download runs the card and a line on the three A.I.R. cards of
    // the Games tab show its progress (with the system's download notification), and "Soundtrack ready" pops up when it ends.
    private TextView stCardSub, stCardPill;
    private final java.util.List<TextView> stLines = new java.util.ArrayList<>();
    private int stLastState = -1;
    private final android.os.Handler stHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable stPoll = new Runnable() {
        @Override
        public void run() {
            stHandler.removeCallbacks(this);
            Soundtrack.Status st = Soundtrack.status(LauncherActivity.this);
            if (stLastState == Soundtrack.RUNNING && st.state == Soundtrack.DONE) toast("Soundtrack ready – plays from the next start");
            if (stLastState == Soundtrack.RUNNING && st.state == Soundtrack.FAILED) toast("Soundtrack download failed");
            stLastState = st.state;
            showSoundtrack(st);
            if (st.state == Soundtrack.RUNNING) stHandler.postDelayed(this, 1000);
        }
    };

    private static String mb(long bytes) {
        return String.valueOf((bytes + 500000) / 1000000);
    }

    private void showSoundtrack(Soundtrack.Status st) {
        if (stCardSub != null) {
            String state, tag;
            switch (st.state) {
                case Soundtrack.RUNNING:
                    state = "Downloading " + st.percent() + "% (" + mb(st.bytes) + " of " + mb(st.total) + " MB)";
                    tag = "Stop";
                    break;
                case Soundtrack.DONE: state = "Downloaded (" + mb(st.bytes) + " MB)"; tag = "Delete"; break;
                case Soundtrack.FAILED: state = "Download failed"; tag = "Download"; break;
                default: state = "Not downloaded"; tag = "Download"; break;
            }
            stCardSub.setText("Sonic 3 & Knuckles · " + state);
            stCardPill.setText(tag);
            boolean gold = tag.equals("Download");
            stCardPill.setTextColor(gold ? MenuUi.INK : MenuUi.MUTE);
            stCardPill.setBackground(ui.roundDp(gold ? MenuUi.GOLD : MenuUi.LINE, 8));
        }
        for (java.util.Iterator<TextView> it = stLines.iterator(); it.hasNext();) {
            TextView t = it.next();
            if (!t.isAttachedToWindow() && t.getParent() == null) {
                it.remove();
                continue;
            }
            t.setVisibility(st.state == Soundtrack.RUNNING ? View.VISIBLE : View.GONE);
            if (t.getTag() instanceof View) ((View) t.getTag()).setVisibility(st.state == Soundtrack.RUNNING ? View.GONE : View.VISIBLE);
            t.setText("Soundtrack downloading " + st.percent() + "%");
        }
    }

    /** the progress line on an A.I.R. game's card (hidden unless a download runs) */
    private TextView soundtrackLine(GameDef g, float size) {
        TextView t = ui.shadowText("", size, 0xFFD5DCF2, true);
        t.setVisibility(View.GONE);
        if (g.isAir()) stLines.add(t);
        return t;
    }

    private View soundtrackCard() {
        View c = extraCard("Remastered soundtrack", "Sonic 3 & Knuckles", "Download", true, null, cardBack(GameDef.byId("s3k")), v -> {
            Soundtrack.Status now = Soundtrack.status(this);
            if (now.state == Soundtrack.DONE) {
                Sheet sh = newSheet(true);
                sh.body.addView(ui.kicker("Remastered soundtrack", MenuUi.MUTE));
                sh.body.addView(ui.bm("Delete the soundtrack?", "label", 26));
                TextView t = ui.text("Sonic 3 & Knuckles then plays its original music. You can download the remastered soundtrack ("
                        + Soundtrack.SIZE_TEXT + ") again here.", 15, MenuUi.MUTE, false);
                t.setPadding(0, ui.dp(10), 0, ui.dp(6));
                sh.body.addView(t);
                sh.body.addView(goldButton("Delete", b -> {
                    closeSheet();
                    Soundtrack.delete(this);
                    stPoll.run();
                }), gap(10));
                sh.body.addView(menuButton("Keep it", b -> closeSheet()), gap(8));
                sh.show();
                return;
            }
            if (now.state == Soundtrack.RUNNING) {
                Soundtrack.delete(this);
                stLastState = Soundtrack.NONE;
            } else {
                // the progress notification (Android 13+ asks once; without it the download runs all the same)
                if (android.os.Build.VERSION.SDK_INT >= 33
                        && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    requestPermissions(new String[] { android.Manifest.permission.POST_NOTIFICATIONS }, 37);
                Soundtrack.start(this);
                stLastState = Soundtrack.RUNNING;
            }
            stHandler.postDelayed(stPoll, 300);
        });
        LinearLayout row = (LinearLayout) c;
        stCardSub = (TextView) ((LinearLayout) row.getChildAt(1)).getChildAt(1);
        stCardPill = (TextView) row.getChildAt(row.getChildCount() - 1);
        c.setContentDescription("Remastered soundtrack");
        return c;
    }

    // ---------------------------------------------------------------- licences & source (#15)
    private void licencesSheet() {
        Sheet sh = newSheet(true);
        sh.body.addView(ui.kicker("Licences & source", MenuUi.MUTE));
        sh.body.addView(ui.bm("Open source", "label", 26));
        TextView t = ui.text(Licences.SUMMARY, 14, MenuUi.MUTE, false);
        t.setPadding(0, ui.dp(10), 0, ui.dp(6));
        t.setLineSpacing(ui.dp(2), 1f);
        sh.body.addView(t);
        TextView src = ui.text("Complete source code, with our changes to both engines:\n" + Licences.SOURCE_URL, 14, 0xFFFFFFFF, false);
        src.setTextIsSelectable(true);
        src.setPadding(0, ui.dp(4), 0, ui.dp(8));
        sh.body.addView(src);
        sh.body.addView(goldButton("Open the source page", v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Licences.SOURCE_URL)));
            } catch (Exception e) {
                toast("No browser: " + Licences.SOURCE_URL);
            }
        }), gap(8));
        TextView lk = ui.kicker("Licence texts", MenuUi.MUTE);
        lk.setPadding(0, ui.dp(16), 0, 0);
        sh.body.addView(lk);
        for (String[] l : Licences.TEXTS) {
            // in the system font: the titles have characters the games' menu fonts lack
            LinearLayout b = ui.column();
            b.setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10));
            b.setMinimumHeight(ui.dp(48));
            b.setBackground(ui.roundDp(MenuUi.PANEL2, 12));
            b.addView(ui.text(l[1], 15, 0xFFFFFFFF, true));
            if (l[2] != null) b.addView(ui.text(l[2], 12, MenuUi.DIM, false));
            b.setContentDescription(l[1]);
            MenuUi.pressable(b, v -> licenceText(l[0], l[1]));
            sh.body.addView(b, gap(8));
        }
        sh.show();
    }

    private void licenceText(String file, String title) {
        String text = Licences.read(this, file);
        Sheet sh = newSheet(true);
        sh.body.addView(ui.kicker("Licences & source", MenuUi.MUTE));
        sh.body.addView(ui.text(title, 18, 0xFFFFFFFF, true));
        TextView t = ui.text(text != null ? text : "This build has no copy of " + file + ": see " + Licences.SOURCE_URL, 11,
                MenuUi.MUTE, false);
        t.setTypeface(android.graphics.Typeface.MONOSPACE);
        t.setTextIsSelectable(true);
        t.setPadding(0, ui.dp(10), 0, ui.dp(10));
        sh.body.addView(t);
        sh.body.addView(menuButton("Back", v -> licencesSheet()), gap(8));
        sh.show();
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    // ---------------------------------------------------------------- sheets and buttons
    private Sheet pendingClose; // a sheet closeSheet() released: a page that follows at once takes it over (no exit, no entry)

    private Sheet newSheet(boolean dismissOnScrim) {
        Sheet keep = pendingClose != null && pendingClose.isOpen() ? pendingClose : sheet != null && sheet.isOpen() ? sheet : null;
        pendingClose = null;
        if (keep != null && keep.dismissOnScrim() == dismissOnScrim) { // page to page: the same sheet, new content
            keep.reset();
            sheet = keep;
            return sheet;
        }
        if (keep != null) keep.close();
        sheet = new Sheet(ui, root, dismissOnScrim);
        sheet.body.setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(22) + insetBottom);
        return sheet;
    }

    private void closeSheet() {
        final Sheet s = sheet;
        sheet = null;
        if (s == null) return;
        if (pendingClose != null && pendingClose != s) pendingClose.close();
        pendingClose = s;
        // closed after this tap unless the next page takes the sheet over
        new android.os.Handler(getMainLooper()).post(() -> {
            if (pendingClose == s) {
                pendingClose = null;
                s.close();
            }
        });
    }

    private View menuButton(String label, View.OnClickListener l) {
        LinearLayout b = ui.row();
        b.setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10));
        b.setMinimumHeight(ui.dp(52));
        b.setBackground(ui.roundDp(MenuUi.PANEL2, 12));
        b.addView(ui.bm(label, "label", 18).maxWidth(ui.dp(300)));
        b.setContentDescription(label);
        MenuUi.pressable(b, l);
        return b;
    }

    private View goldButton(String label, View.OnClickListener l) {
        LinearLayout b = ui.row();
        b.setGravity(Gravity.CENTER);
        b.setMinimumHeight(ui.dp(50));
        b.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(13));
        b.setBackground(ui.goldFace(12));
        b.addView(ui.text(label, 16, MenuUi.INK, true));
        b.setContentDescription(label);
        MenuUi.pressable(b, l);
        return b;
    }

    private View buttons(String cancel, View.OnClickListener c, String ok, View.OnClickListener o) {
        LinearLayout r = ui.row();
        LinearLayout cb = ui.row();
        cb.setGravity(Gravity.CENTER);
        cb.setMinimumHeight(ui.dp(50));
        cb.setBackground(ui.roundDp(MenuUi.PANEL2, 12));
        cb.addView(ui.text(cancel, 16, 0xFFFFFFFF, true));
        cb.setContentDescription(cancel);
        MenuUi.pressable(cb, c);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f);
        cp.rightMargin = ui.dp(10);
        r.addView(cb, cp);
        r.addView(goldButton(ok, o), new LinearLayout.LayoutParams(0, MenuUi.WRAP, 2f));
        return r;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    // ---------------------------------------------------------------- starting games
    private void playSlot(GameDef g, Slots.Slot s) {
        if (g.isCd()) {
            continueGame(g, s.index, s);
            return;
        }
        if (g.isMania() && s.complete) { // a finished save: pick the zone, as Mania's save select does
            Sheet sh = newSheet(true);
            sh.body.addView(ui.kicker("Slot " + (s.index + 1) + " · Clear!", MenuUi.MUTE));
            sh.body.addView(ui.bm("Pick a zone", "label", 26));
            for (int z = 0; z < GameDef.MANIA_ZONES.length; z++) {
                final int zone = z;
                sh.body.addView(menuButton(GameDef.MANIA_ZONES[z] + " Zone", v -> {
                    closeSheet();
                    ManiaFiles.request(this, new int[] { s.index, 0, 0, zone });
                    launch(g, s.index, new String[0], g.charName(s.character));
                }), gap(8));
            }
            sh.show();
            return;
        }
        if (g.isAir() && s.complete) {
            // a finished game: pick the zone to play, as A.I.R.'s data select offers
            int from = g.id.equals("sk") ? 6 : 0, to = g.id.equals("s3") ? 5 : 13;
            Sheet sh = newSheet(true);
            sh.body.addView(ui.kicker("Slot " + (s.index + 1) + " · Clear!", MenuUi.MUTE));
            sh.body.addView(ui.bm("Pick a zone", "label", 26));
            for (int z = from; z <= to; z++) {
                final int zone = z;
                sh.body.addView(menuButton(GameDef.airIndexName(z), v -> {
                    closeSheet();
                    launch(g, s.index, EngineStart.airZone(Slots.config(this, g, s.index), s.index, zone).argv(), g.charName(s.character));
                }), gap(8));
            }
            sh.show();
            return;
        }
        continueGame(g, s.index, s);
    }

    private void continueGame(GameDef g, int slot, Slots.Slot s) {
        String key = g.id + ":" + slot;
        if (ScopePaths.cardMayResume(key, running(), processAlive(g.isMania() ? ":mania" : g.isCd() ? ":cd" : g.isAir() ? ":air" : ":rsdk"),
                Scope.runMarker(this))) {
            // this card's game still running in the background: back to it (never a launcher's run, #110)
            Intent i = new Intent(this, activityFor(g)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return;
        }
        EngineStart.Launch l = EngineStart.continueSlot(Slots.config(this, g, slot), slot);
        run(g, slot, l, s.character, g.charName(s.character), null);
    }

    /** start what EngineStart worked out (the one place that turns a slot's setup into a launch) */
    private void run(GameDef g, int slot, EngineStart.Launch l, int character, String who, Intent extra) {
        EngineStart.volumes(l, g.card(), MenuPrefs.volumeSet(this, MenuPrefs.MUSIC_VOLUME) ? MenuPrefs.volume(this, MenuPrefs.MUSIC_VOLUME) : null,
                MenuPrefs.volumeSet(this, MenuPrefs.SFX_VOLUME) ? MenuPrefs.volume(this, MenuPrefs.SFX_VOLUME) : null);
        if (g.isCd()) {
            ArrayList<String> a = new ArrayList<>();
            for (java.util.Map.Entry<String, String> e : l.cdSettings.entrySet()) a.add("cdset:" + e.getKey() + "=" + e.getValue());
            Intent x = extra != null ? extra : new Intent();
            x.putExtra(CdActivity.EXTRA_START, l.nativeStart).putExtra(CdActivity.EXTRA_PLAYER, character);
            launch(g, slot, a.toArray(new String[0]), who, x);
        } else if (g.isMania()) { // Mania Mobile's direct start (version 1: slot, new game, character, zone)
            // version 2 (mode, Encore bank, setup word) once the pinned Mania Mobile reads it (ManiaFiles.DIRECTSTART_V2)
            ManiaFiles.requestFull(this, l.mania);
            ManiaFiles.setJumpVolume(this, jumpVolFor(g, slot));
            launch(g, slot, new String[0], who, extra);
        } else {
            launch(g, slot, l.argv(), who, extra);
        }
    }

    /** the slot's jump volume for Mania's next run (100 when the slot has none) */
    private int jumpVolFor(GameDef g, int slot) {
        try {
            return Integer.parseInt(Slots.config(this, g, slot).get(PlayModes.JUMP_VOL));
        } catch (NumberFormatException e) {
            return 100;
        }
    }

    /** a new game from the New game sheet: the slot's setup is written first (the old record and picture go), then the engine starts */
    private void startNew(GameDef g, int slot, GameDef.Char ch, SlotConfig sc) {
        sc.character = ch.id;
        if (g.isAir()) sc.mode = g.id; // the cartridge
        if (g.isMania()) { // Encore: one of the game's 8 Encore banks, the first free (or this slot's own), kept in the slot's setup
            if (slot >= 0 && !sc.mode.equals("encore")) Slots.clearEncoreBank(this, slot);
            sc.bank = -1;
            if (sc.mode.equals("encore") && slot >= 0) {
                int b = Slots.claimEncoreBank(this, slot);
                if (b < 0) sc.mode = "mania"; // all 3 in use (the sheet does not offer this)
                else sc.bank = b;
            }
        }
        EngineStart.Launch l = EngineStart.newGame(sc, slot, g.startZone, null);
        if (slot >= 0) {
            sc.writeNew(Slots.metaDir(this));
            new java.io.File(art.dir("thumb"), g.id + "-" + slot + ".png").delete();
            if (g.isAir()) S3kSlots.setOwner(Slots.metaDir(this), slot, g.id);
        }
        sc.remember(Slots.metaDir(this));
        run(g, slot, l, ch.id, ch.label, null);
    }

    private void quickStart(GameDef g, int act, GameDef.Char ch) {
        if (g.isCd()) { // no save, from that act, in the No save mode of Settings
            String mode = MenuPrefs.CD_MODE_IDS[MenuPrefs.get(this, MenuPrefs.CD_MODE)];
            cdLaunch(g, -1, "nosave " + mode + " " + g.actKeys[act], ch.id, ch.label, null);
            return;
        }
        Intent extra = new Intent();
        SlotConfig sc = Slots.config(this, g, -1);
        if (g.isAir()) sc.mode = g.id;
        String[] args = EngineStart.quick(sc, g.actKeys[act], act, GameDef.airCharArg(ch.id)).argv();
        if (!g.isAir()) extra.putExtra(RsdkActivity.EXTRA_STAGE, act).putExtra(RsdkActivity.EXTRA_PLAYER, ch.id);
        launch(g, -1, args, ch.label, extra);
    }

    private void playIntro(GameDef g) {
        if (!hasData(g)) {
            askImport(g.data);
            return;
        }
        if (g.isMania()) { // the game's own title and intro
            launchMania(g);
            return;
        }
        if (g.isCd()) { // the Sega logo and the title (no movies in the 2011 data); ends where the menu would open, or with Back
            Intent x = new Intent().putExtra(CdActivity.EXTRA_START, "intro");
            launch(g, -1, new String[] { "intro=1" }, null, x);
            return;
        }
        String[] args = g.isAir() ? new String[] { "-s123game=" + g.id, "-s123intro=1" } : new String[] { "s123intro=1" };
        launch(g, -1, args, null);
    }

    private void launchClassic(GameDef g) {
        if (g.isMania()) {
            launchMania(g);
            return;
        }
        killGames();
        if (g.isCd()) { // the 2011 title and menus (Time Attack, D.A. Garden, Visual Mode, Sound Test), no pause sheet
            setRunning("");
            startActivity(new Intent(this, CdActivity.class).putExtra(CdActivity.EXTRA_START, "").putExtra(CdActivity.EXTRA_CLASSIC, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            return;
        }
        Intent i = new Intent(this, g.isAir() ? GameActivity.class : RsdkActivity.class).putExtra(RsdkActivity.EXTRA_GAME, g.data)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        setRunning("");
        startActivity(i);
    }

    private void launch(GameDef g, int slot, String[] args, String who) {
        launch(g, slot, args, who, null);
    }

    private void launch(GameDef g, int slot, String[] args, String who, Intent extras) {
        killGames();
        if (g.engine == GameDef.RSDK && slot >= 4) {
            // Sonic 1 / 2 slots 5-8: their records go into SData.bin for this run, the engine plays them as its slots 1-4
            Slots.swapBank(this, g.data);
            args = args.clone();
            for (int k = 0; k < args.length; k++)
                if (args[k].startsWith("s123slot=")) args[k] = "s123slot=" + (slot - 4);
        }
        Intent i = new Intent(this, activityFor(g))
                .putExtra(RsdkActivity.EXTRA_GAME, g.data)
                .putExtra(GameMenuHost.EXTRA_GAME, g.id).putExtra(GameMenuHost.EXTRA_SLOT, slot)
                .putExtra(GameMenuHost.EXTRA_ARGS, args).putExtra(GameMenuHost.EXTRA_WHO, who)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        if (extras != null) i.putExtras(extras);
        if (slot >= 0) Slots.setLast(this, g.id, slot);
        setRunning(slot >= 0 ? g.id + ":" + slot : "");
        startActivity(i);
    }

    /** Sonic Mania's own title and menus (Extras, the intro, Original title and menus): Time Attack, Competition, Encore */
    private void launchMania(GameDef g) {
        launchMania(g, false);
    }

    /** maps: Extras > Sonic Mania level maps (the menus start with every act's map open; closing it ends the run) */
    private void launchMania(GameDef g, boolean maps) {
        if (!hasData(g)) {
            askImport(g.data);
            return;
        }
        killGames();
        ManiaFiles.request(this, null);
        launch(g, -1, new String[] { "menus=1" }, null, maps ? new Intent().putExtra(ManiaActivity.EXTRA_MAPS, true) : null);
    }

    private Class<?> activityFor(GameDef g) {
        if (g.isMania()) return ManiaActivity.class;
        return g.isCd() ? CdActivity.class : g.isAir() ? GameActivity.class : RsdkActivity.class;
    }

    private String running() {
        return getSharedPreferences("launcher", MODE_PRIVATE).getString("running", "");
    }

    private void setRunning(String s) {
        getSharedPreferences("launcher", MODE_PRIVATE).edit().putString("running", s).commit();
    }

    private boolean processAlive(String suffix) {
        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null || am.getRunningAppProcesses() == null) return false;
        for (ActivityManager.RunningAppProcessInfo p : am.getRunningAppProcesses())
            if (p.processName.equals(getPackageName() + suffix)) return true;
        return false;
    }

    /** one engine per process, and never both engines at once: end any game still running */
    private void killGames() {
        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null || am.getRunningAppProcesses() == null) return;
        boolean killed = false;
        for (ActivityManager.RunningAppProcessInfo p : am.getRunningAppProcesses()) {
            if (p.processName.equals(getPackageName() + ":rsdk") || p.processName.equals(getPackageName() + ":air")
                    || p.processName.equals(getPackageName() + ":cd") || p.processName.equals(getPackageName() + ":mania")) {
                Process.killProcess(p.pid);
                killed = true;
            }
        }
        if (killed) {
            try { Thread.sleep(300); } catch (InterruptedException ignored) {}
        }
        Slots.restoreBanks(this); // Sonic 1 / 2: slots 1-4 back into SData.bin after a run of slots 5-8
    }

    /** after a game: Sonic 1 / 2 slots 1-4 back in place once its process has ended (then the slot screen again) */
    private void restoreBanksWhenDone(int tries) {
        if (processAlive(":rsdk")) {
            if (tries < 20) stHandler.postDelayed(() -> restoreBanksWhenDone(tries + 1), 300);
            return;
        }
        Slots.restoreBanks(this);
        render();
    }
}

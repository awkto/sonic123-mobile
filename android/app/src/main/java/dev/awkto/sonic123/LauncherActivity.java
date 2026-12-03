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

import dev.awkto.sonic123.ui.FullScreen;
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
import dev.awkto.sonic123.menu.Slots;

/**
 * Sonic Classics' menu (#9, the approved game-styled mockup): Games (card list or big carousel, a Continue card), each game's
 * save select (4 slots + No save; an empty slot asks "Who's playing?" and goes straight into the first act), Extras (intro
 * movies, start at any act) and Settings (shared by all games, plus importing the game data). Pictures and fonts come from the
 * player's own game data at runtime (Art); the games run in their own processes (RsdkActivity ":rsdk", GameActivity ":air").
 */
public class LauncherActivity extends Activity {
    private static final int REQ_IMPORT = 100; // + 0 s1, 1 s2, 2 s3 (ROM)
    private static final String[] DATA = { "s1", "s2", "s3" };

    private MenuUi ui;
    private Art art;
    private FrameLayout root, screen;
    private String current = "home";
    private GameDef slotsGame;
    private int carousel = 0;
    private int insetTop, insetBottom;
    private Sheet sheet;
    private final String[] importing = new String[3];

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
        handleIntent(getIntent());
        extractMissingArt();
        render();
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
            slotsGame = GameDef.byId(g);
            current = "slots";
            closeSheet();
            i.removeExtra("openSlots");
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        art.forget(); // a game may have captured new pictures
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
        return data.equals("s3") ? DataImporter.romFile(this).isFile() : Games.hasData(this, data);
    }

    private void extractMissingArt() {
        for (String d : new String[] { "s1", "s2" }) {
            if (Games.hasData(this, d) && !art.extracted(d)) extractArt(d);
        }
        boolean rom = DataImporter.romFile(this).isFile();
        if (!AirArt.dataExtracted(art) || (rom && !AirArt.romExtracted(art))) extractAirArt();
    }

    /** #33: A.I.R.'s sprites from its data package, the title logos from the ROM (AirArt) */
    private void extractAirArt() {
        new Thread(() -> {
            AirArt.extract(this, art, DataImporter.romFile(this));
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
        int which = req - REQ_IMPORT;
        if (which < 0 || which > 2 || res != RESULT_OK || data == null || data.getData() == null) return;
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
                else {
                    AirArt.forgetRom(art); // #33: the title logos of the new ROM
                    extractAirArt();
                }
                render();
            }
        });
    }

    private static String dataName(String d) {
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
        if (g.isAir()) { // #33: A.I.R.'s data-select sprite of the last slot's character
            Slots.Slot s = lastSlot(g);
            int c = s != null ? s.character : g.airDefaultChar();
            return "air/char-" + AirArt.CHARS[Math.max(0, Math.min(AirArt.CHARS.length - 1, c))];
        }
        return g.id.equals("s1") ? "s1/char-sonic" : g.id.equals("s2") ? "s2/char-tails" : null;
    }

    /** the card's logo, from the game's own data (A.I.R. games: read from the ROM, AirArt) */
    private String logo(GameDef g) {
        return g.isAir() ? g.airLogo() : g.data + "/logo";
    }

    /** the A.I.R. art is pixel art at its own size: drawn without smoothing */
    private static boolean pixelArt(String name) {
        return name != null && name.startsWith("air/");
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
        for (Slots.Slot s : Slots.read(this, g))
            if (!s.empty && (best == null || s.lastPlayed > best.lastPlayed)) best = s;
        if (best == null) return "No saves yet";
        return "Slot " + (best.index + 1) + " · " + slotZone(g, best);
    }

    private String slotZone(GameDef g, Slots.Slot s) {
        if (s.complete) return g.isAir() ? "Clear!" : "Complete";
        return s.zone;
    }

    private View homeScreen() {
        LinearLayout col = ui.column();
        col.addView(topArt("s2/zone-6", "Pick a game", "Sonic Classics", null));
        LinearLayout list = ui.column();
        list.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(18));
        View cont = continueCard();
        if (cont != null) list.addView(cont, gap(0));
        if (MenuPrefs.get(this, MenuPrefs.HOME) == 1) {
            list.addView(carouselView(), gap(cont != null ? 12 : 0));
        } else {
            for (GameDef g : GameDef.ALL) list.addView(gameCard(g), gap(12));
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
        if (g == null || slot < 0 || slot >= Slots.COUNT || !hasData(g)) return null;
        Slots.Slot s = Slots.read(this, g)[slot];
        if (s.empty) return null;
        LinearLayout c = ui.row();
        c.setBackground(ui.goldFace(16));
        c.setPadding(ui.dp(10), ui.dp(10), ui.dp(14), ui.dp(13));
        ArtView thumb = ui.art(slotThumb(g, s), true).radius(8).border(2, MenuUi.INK);
        c.addView(thumb, new LinearLayout.LayoutParams(ui.dp(92), ui.dp(69)));
        LinearLayout txt = ui.column();
        txt.setPadding(ui.dp(12), 0, ui.dp(8), 0);
        txt.addView(ui.bm("Continue", "heading", 26).fallbackColor(MenuUi.INK));
        TextView sub = ui.text(g.shortName + " · Slot " + (slot + 1) + " · " + slotZone(g, s), 13, MenuUi.INK, true);
        sub.setPadding(0, ui.dp(3), 0, 0);
        txt.addView(sub);
        c.addView(txt, new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        c.addView(ui.playIcon(MenuUi.INK, MenuUi.GOLD), new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)));
        c.setContentDescription("Continue " + g.shortName + " slot " + (slot + 1));
        MenuUi.pressable(c, v -> continueGame(g, slot, s));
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
            if (pixelArt(h)) { // A.I.R.'s 40 px sprites at a whole multiple, about 120 dp tall
                int px = 40 * Math.max(1, Math.round(ui.dp(120) / 40f));
                hp = new FrameLayout.LayoutParams(px * 56 / 40, px, Gravity.END | Gravity.BOTTOM);
                hp.rightMargin = ui.dp(8);
                hp.bottomMargin = ui.dp(6);
            } else {
                hp = new FrameLayout.LayoutParams(ui.dp(150), ui.dp(128), Gravity.END | Gravity.BOTTOM);
                hp.rightMargin = -ui.dp(4);
                hp.bottomMargin = -ui.dp(14);
            }
            f.addView(hero, hp);
        }
        String lg = logo(g);
        if (lg != null && art.get(lg) != null) {
            boolean px = pixelArt(lg); // A.I.R. games: the ROM's logos, top-left aligned, a little larger
            ArtView logo = ui.art(lg, px).mode(ArtView.CONTAIN).align(0f, px ? 0f : 0.5f);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ui.dp(px ? 170 : 150), ui.dp(px ? 52 : 50), Gravity.TOP | Gravity.START);
            lp.leftMargin = ui.dp(18);
            lp.topMargin = ui.dp(px ? 10 : 12);
            f.addView(logo, lp);
        }
        LinearLayout info = ui.column();
        info.addView(ui.bm(g.title, "label", 19).maxWidth(ui.dp(230)));
        TextView sub = ui.shadowText(g.sub, 12.5f, 0xFFD5DCF2, false);
        sub.setPadding(0, ui.dp(2), 0, ui.dp(2));
        info.addView(sub);
        info.addView(ui.shadowText(lastLine(g), 13, MenuUi.GOLD, true));
        TextView stLine = soundtrackLine(g, 12); // #37: in place of the subtitle while a download runs (the card is short)
        stLine.setTag(sub);
        info.addView(stLine);
        FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(MenuUi.MATCH, MenuUi.WRAP, Gravity.BOTTOM | Gravity.START);
        ip.leftMargin = ui.dp(18);
        ip.bottomMargin = ui.dp(12);
        ip.rightMargin = ui.dp(100);
        f.addView(info, ip);
        f.setContentDescription(g.title);
        f.setMinimumHeight(ui.dp(132));
        MenuUi.pressable(f, v -> openGame(g));
        LinearLayout wrap = ui.column();
        wrap.addView(f, new LinearLayout.LayoutParams(MenuUi.MATCH, ui.dp(132)));
        return wrap;
    }

    private View carouselView() {
        int n = GameDef.ALL.length, i = ((carousel % n) + n) % n;
        GameDef g = GameDef.ALL[i];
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
        String text = data.equals("s3")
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

    private String iconFamily(GameDef g) {
        if (!g.isAir() && art.extracted(g.data)) return g.data;
        return art.extracted("s2") ? "s2" : "s1";
    }

    private View slotsScreen(GameDef g) {
        if (g == null) g = GameDef.ALL[0];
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
        for (Slots.Slot s : slots) list.addView(s.empty ? emptySlot(g, s) : usedSlot(g, s, slots), gap(s.index == 0 ? 0 : 10));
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

    private View usedSlot(GameDef g, Slots.Slot s, Slots.Slot[] all) {
        LinearLayout row = ui.row();
        row.setBackground(ui.roundDp(MenuUi.PANEL, 14));
        row.setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10));
        row.setGravity(Gravity.TOP);
        ArtView thumb = ui.art(slotThumb(g, s), true).radius(8).border(2, g.color);
        if (!thumb.has()) thumb.placeholder(g.shortName.toUpperCase());
        row.addView(thumb, new LinearLayout.LayoutParams(ui.dp(104), ui.dp(78)));
        LinearLayout body = ui.column();
        body.setPadding(ui.dp(12), 0, 0, 0);
        LinearLayout top = ui.row();
        top.addView(ui.text("SLOT " + (s.index + 1), 12, MenuUi.MUTE, true), new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
        top.addView(ui.text(s.playedMs > 0 ? Slots.played(s.playedMs) : "", 12, MenuUi.MUTE, true));
        body.addView(top);
        BmText zone = ui.bm(slotZone(g, s), "label", 18).maxWidth(ui.dp(220));
        LinearLayout.LayoutParams zp = new LinearLayout.LayoutParams(MenuUi.WRAP, MenuUi.WRAP);
        zp.topMargin = ui.dp(4);
        body.addView(zone, zp);
        LinearLayout mid = ui.row();
        mid.setPadding(0, ui.dp(4), 0, ui.dp(4));
        String fam = iconFamily(g);
        String sprite = fam + "/px-" + g.charSprite(s.character);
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
        row.setContentDescription("Slot " + (s.index + 1) + ", " + slotZone(g, s));
        MenuUi.pressable(row, v -> playSlot(g, s));
        row.setOnLongClickListener(v -> {
            slotActions(g, s, all);
            return true;
        });
        return row;
    }

    private View gems(GameDef g, Slots.Slot s) {
        LinearLayout r = ui.row();
        String fam = iconFamily(g);
        for (int k = 0; k < g.emeralds; k++) {
            boolean got = k < s.emeralds;
            String name = got ? (k < 6 ? fam + "/emerald-" + k : fam + "/gem-white") : fam + "/gem-off";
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
        MenuUi.pressable(row, v -> whoIsPlaying(g, s.index));
        return row;
    }

    private void slotActions(GameDef g, Slots.Slot s, Slots.Slot[] all) {
        Sheet sh = newSheet(true);
        sh.body.addView(ui.kicker("Slot " + (s.index + 1), MenuUi.MUTE));
        sh.body.addView(menuButton("Copy to another slot", v -> {
            closeSheet();
            Sheet t = newSheet(true);
            t.body.addView(ui.kicker("Copy slot " + (s.index + 1) + " to", MenuUi.MUTE));
            for (Slots.Slot o : all) {
                if (o.index == s.index) continue;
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

    // ---------------------------------------------------------------- Who's playing?
    private void whoIsPlaying(GameDef g, int slot) {
        Sheet s = newSheet(true);
        s.body.addView(ui.kicker(slot >= 0 ? "New game · Slot " + (slot + 1) : "No save · " + g.shortName, MenuUi.MUTE));
        s.body.addView(ui.bm("Who's playing?", "label", 30).maxWidth(ui.dp(340)));
        final int[] pick = { 0 };
        LinearLayout grid = ui.column();
        List<FrameLayout> tiles = new ArrayList<>();
        int n = g.chars.length + 1;
        LinearLayout row = null;
        for (int i = 0; i < n; i++) {
            if (i % 2 == 0) {
                row = ui.row();
                grid.addView(row, gap(i == 0 ? 12 : 10));
            }
            FrameLayout tile;
            if (i < g.chars.length) {
                final int idx = i;
                tile = charTile(g.chars[i].label, g.chars[i].note, g.chars[i].art, false);
                tile.setOnClickListener(v -> {
                    pick[0] = idx;
                    for (int k = 0; k < tiles.size(); k++) markTile(tiles.get(k), k == idx);
                });
                tiles.add(tile);
            } else {
                tile = charTile("Metal Sonic", "Coming later", new String[0], true);
            }
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, ui.dp(132), 1f);
            if (i % 2 == 0) tp.rightMargin = ui.dp(5);
            else tp.leftMargin = ui.dp(5);
            row.addView(tile, tp);
            if (i == n - 1 && i % 2 == 0) row.addView(new View(this), new LinearLayout.LayoutParams(0, ui.dp(132), 1f));
        }
        markTile(tiles.get(0), true);
        s.body.addView(grid);
        String start = (g.startZone >= 0 ? g.acts[0] : g.firstAct()).replace(" Zone", "");
        s.body.addView(buttons("Cancel", v -> closeSheet(), "Start " + start, v -> {
            closeSheet();
            GameDef.Char ch = g.chars[pick[0]];
            startNew(g, slot, ch);
        }), gap(14));
        s.show();
    }

    private FrameLayout charTile(String label, String note, String[] arts, boolean locked) {
        FrameLayout t = ui.frame();
        ui.clipRound(t, 14);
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

    // ---------------------------------------------------------------- Extras
    private View extrasScreen() {
        LinearLayout col = ui.column();
        col.addView(topArt("s1/zone-12", null, "Extras", null));
        LinearLayout list = ui.column();
        list.setPadding(ui.dp(16), ui.dp(6), ui.dp(16), ui.dp(18));
        list.addView(ui.kicker("Intro movies", MenuUi.MUTE));
        LinearLayout row = null;
        for (int i = 0; i < GameDef.ALL.length; i++) {
            GameDef g = GameDef.ALL[i];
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
            if (i == GameDef.ALL.length - 1 && i % 2 == 0) row.addView(new View(this), new LinearLayout.LayoutParams(0, ui.dp(96), 1f));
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
        col.addView(topArt("s2/zone-10", null, "Settings", "Shared by all games. Tap a row to change it."));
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
        for (int i = 0; i < 3; i++) {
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
            if (art.get(rowLogo) != null) {
                ArtView lg = ui.art(rowLogo, pixelArt(rowLogo)).mode(ArtView.CONTAIN).align(0f, 0.5f);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ui.dp(56), ui.dp(22));
                lp.rightMargin = ui.dp(10);
                r.addView(lg, lp);
            }
            r.addView(ui.text(dataName(d), 15, 0xFFFFFFFF, false), new LinearLayout.LayoutParams(0, MenuUi.WRAP, 1f));
            String val = importing[i] != null ? importing[i] : hasData(d) ? "Imported · Replace…" : "Import…";
            r.addView(ui.text(val, 15, MenuUi.GOLD, true));
            r.setContentDescription(dataName(d));
            MenuUi.pressable(r, v -> {
                if (importing[which] == null) pickData(which);
            });
            group.addView(r);
        }
        list.addView(group);
        // #15: licences and where the source is (GPL-3.0 for the A.I.R. part)
        TextView ak = ui.kicker("About", MenuUi.MUTE);
        ak.setPadding(ui.dp(2), ui.dp(14), 0, ui.dp(8));
        list.addView(ak);
        list.addView(menuButton("Licences & source", v -> licencesSheet()));
        TextView about = ui.text("Sonic Classics " + versionName() + ". Sonic 1 and 2 run on the RSDKv4 decompilation, Sonic 3 & Knuckles on "
                + "Sonic 3 A.I.R. (GPL-3.0, source: " + Licences.SOURCE_URL.replaceFirst("^https?://", "") + "). No game data comes with "
                + "this app: everything you see from the games is read from your own files.", 12, MenuUi.DIM, false);
        about.setPadding(ui.dp(2), ui.dp(16), ui.dp(2), 0);
        about.setLineSpacing(ui.dp(2), 1f);
        list.addView(about);
        col.addView(list);
        return scroll(col);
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
    private Sheet newSheet(boolean dismissOnScrim) {
        closeSheet();
        sheet = new Sheet(ui, root, dismissOnScrim);
        sheet.body.setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(22) + insetBottom);
        return sheet;
    }

    private void closeSheet() {
        if (sheet != null) sheet.close();
        sheet = null;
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
                    launch(g, s.index, new String[] { "-s123game=" + g.id, "-s123slot=" + s.index, "-s123zone=" + zone }, g.charName(s.character));
                }), gap(8));
            }
            sh.show();
            return;
        }
        continueGame(g, s.index, s);
    }

    private void continueGame(GameDef g, int slot, Slots.Slot s) {
        String key = g.id + ":" + slot;
        if (key.equals(running()) && processAlive(g.isAir() ? ":air" : ":rsdk")) {
            // still running in the background: back to it
            Intent i = new Intent(this, g.isAir() ? GameActivity.class : RsdkActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return;
        }
        String[] args = g.isAir() ? new String[] { "-s123game=" + g.id, "-s123slot=" + slot } : new String[] { "s123slot=" + slot };
        launch(g, slot, args, g.charName(s.character));
    }

    private void startNew(GameDef g, int slot, GameDef.Char ch) {
        String[] args;
        if (g.isAir()) {
            List<String> a = new ArrayList<>();
            a.add("-s123game=" + g.id);
            a.add("-s123slot=" + slot);
            a.add("-s123chars=" + ch.id);
            if (g.startZone >= 0) a.add("-s123zone=" + g.startZone);
            args = a.toArray(new String[0]);
        } else {
            args = slot >= 0 ? new String[] { "s123slot=" + slot, "s123new=" + ch.id } : new String[] { "s123nosave=" + ch.id };
        }
        if (slot >= 0) {
            // a new game: the old slot's record and picture go
            Slots.writeMeta(this, g.id, slot, new org.json.JSONObject());
            new java.io.File(art.dir("thumb"), g.id + "-" + slot + ".png").delete();
        }
        launch(g, slot, args, ch.label);
    }

    private void quickStart(GameDef g, int act, GameDef.Char ch) {
        Intent extra = new Intent();
        String[] args;
        if (g.isAir()) {
            args = new String[] { "-s123game=" + g.id, "-s123slot=-1", "-stage=" + g.actKeys[act], "-char=" + GameDef.airCharArg(ch.id) };
        } else {
            args = new String[] { "s123menu=1" };
            extra.putExtra(RsdkActivity.EXTRA_STAGE, act).putExtra(RsdkActivity.EXTRA_PLAYER, ch.id);
        }
        launch(g, -1, args, ch.label, extra);
    }

    private void playIntro(GameDef g) {
        if (!hasData(g)) {
            askImport(g.data);
            return;
        }
        String[] args = g.isAir() ? new String[] { "-s123game=" + g.id, "-s123intro=1" } : new String[] { "s123intro=1" };
        launch(g, -1, args, null);
    }

    private void launchClassic(GameDef g) {
        killGames();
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
        Intent i = new Intent(this, g.isAir() ? GameActivity.class : RsdkActivity.class)
                .putExtra(RsdkActivity.EXTRA_GAME, g.data)
                .putExtra(GameMenuHost.EXTRA_GAME, g.id).putExtra(GameMenuHost.EXTRA_SLOT, slot)
                .putExtra(GameMenuHost.EXTRA_ARGS, args).putExtra(GameMenuHost.EXTRA_WHO, who)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        if (extras != null) i.putExtras(extras);
        if (slot >= 0) Slots.setLast(this, g.id, slot);
        setRunning(slot >= 0 ? g.id + ":" + slot : "");
        startActivity(i);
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
            if (p.processName.equals(getPackageName() + ":rsdk") || p.processName.equals(getPackageName() + ":air")) {
                Process.killProcess(p.pid);
                killed = true;
            }
        }
        if (killed) {
            try { Thread.sleep(300); } catch (InterruptedException ignored) {}
        }
    }
}

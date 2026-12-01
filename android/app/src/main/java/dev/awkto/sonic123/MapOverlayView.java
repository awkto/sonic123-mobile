// SPDX-License-Identifier: MIT
package dev.awkto.sonic123;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Level map overlay (#10), opened by the map button (GamePadView toolbar) or a gamepad's Select. The game is paused (the engine
 * loop parks) and the act being played is drawn from the game's own data by the engine (S123Map.cpp via MapNative): the
 * foreground in 256 px chunks with mip levels, objects drawn by their own scripts, a still backdrop and the player (and Tails
 * following him) as the game draws them. Checkpoints, giant rings and the act's goal are circled. Pan, pinch, fling, double tap;
 * the burger menu toggles object groups; X, Back or a gamepad's B / Select returns to the game exactly where it was
 * (gamepad: d-pad / stick pan, L1 / R1 zoom, Y find me). A port of the Sonic CD app's map view. All native calls run on one
 * worker thread.
 */
public class MapOverlayView extends FrameLayout {
    private static final int CHUNK = 256, MAX_BITMAPS = 120, BACK_W = 424, BACK_H = 240, BATCH = 48;
    private static final String[][] GROUPS = {
        { "rings", "Rings" }, { "monitors", "Item boxes" }, { "enemies", "Enemies" }, { "springs", "Springs" },
        { "checkpoints", "Checkpoints" }, { "goals", "Giant rings / goal" }, { "hazards", "Hazards" }, { "breakable", "Breakables" },
        { "gimmicks", "Gimmicks" },
    };
    private static final int COL_CHECKPOINT = Color.rgb(124, 196, 255), COL_GOAL = Color.rgb(255, 216, 74);

    public interface Listener { void onClosed(); }

    static class Obj { String name, group; int x, y; int stamp = -2; }
    static class Stamp { int ox, oy, w, h; Bitmap bmp; }
    static class Player { int x, y, dir; boolean main; Stamp stamp; }

    // ---- scene (UI thread)
    private final List<Obj> objects = new ArrayList<>();
    private final Map<Integer, Stamp> stamps = new HashMap<>();
    private final Map<String, Set<String>> groups = new HashMap<>();
    private final Map<String, Boolean> show = new LinkedHashMap<>();
    private final List<Player> players = new ArrayList<>();
    private int fgW = 1, fgH = 1, water = -1;
    private Bitmap backdrop;
    private int playerX, playerY;
    private boolean playerOk;

    // ---- view (world px at the viewport top-left, zoom = screen px per world px)
    private float camX, camY, zoom = 1.5f;
    private float flingVX, flingVY, padX, padY, padZoom;
    private long flingLast, padLast;
    private boolean ready = false, closed = false;
    private long frames, drawNs; // map view frame count and time spent in onDraw (logged at close)
    private long openedAt;

    // ---- chunk cache (LRU by access order); rendering happens on the worker thread
    private final LinkedHashMap<String, Bitmap> cache = new LinkedHashMap<>(64, 0.75f, true);
    private final Set<String> emptyChunks = new HashSet<>();
    private final Set<String> pending = new HashSet<>();
    private final HandlerThread worker = new HandlerThread("s123map");
    private final Handler bg, ui = new Handler(Looper.getMainLooper());
    private final int[] chunkBuf = new int[CHUNK * CHUNK];

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), bmpPaint = new Paint(), sprPaint = new Paint();
    private final MapCanvas canvasView;
    private final TextView status, title;
    private final LinearLayout topBar;
    private final ScrollView menu;
    private final Listener listener;
    private final ScaleGestureDetector scaler;
    private final GestureDetector gestures;

    private int dp(float v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }

    public MapOverlayView(Context ctx, Listener listener) {
        super(ctx);
        this.listener = listener;
        openedAt = SystemClock.uptimeMillis();
        setBackgroundColor(Color.rgb(5, 7, 15));
        setClickable(true); // touches never reach the game below
        for (String[] g : GROUPS) show.put(g[0], true);
        show.put("logic", false);
        show.put("backdrop", true);
        show.put("water", true);
        loadGroups(ctx);

        canvasView = new MapCanvas(ctx);
        addView(canvasView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        status = new TextView(ctx);
        status.setTextColor(Color.rgb(176, 184, 210));
        status.setTextSize(12);
        status.setBackground(rounded(Color.argb(225, 21, 28, 51), 8));
        status.setPadding(dp(9), dp(5), dp(9), dp(5));
        status.setText("Opening map…");
        LayoutParams sl = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        sl.setMargins(dp(8), 0, dp(8), dp(8));
        addView(status, sl);

        // top bar: burger, title, find me, close
        topBar = new LinearLayout(ctx);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(Color.argb(235, 21, 28, 51));
        TextView burger = iconButton(ctx, "☰");
        burger.setContentDescription("Object groups");
        topBar.addView(burger, new LinearLayout.LayoutParams(dp(48), dp(44)));
        title = new TextView(ctx);
        title.setText("Map");
        title.setTextColor(Color.rgb(232, 236, 248));
        title.setTextSize(16);
        title.setSingleLine(true);
        title.setGravity(Gravity.CENTER_VERTICAL);
        topBar.addView(title, new LinearLayout.LayoutParams(0, dp(44), 1f));
        TextView me = iconButton(ctx, "◎");
        me.setContentDescription("Find me");
        me.setOnClickListener(v -> centerOnPlayer());
        topBar.addView(me, new LinearLayout.LayoutParams(dp(48), dp(44)));
        TextView close = iconButton(ctx, "✕");
        close.setContentDescription("Back to the game");
        close.setOnClickListener(v -> close());
        topBar.addView(close, new LinearLayout.LayoutParams(dp(48), dp(44)));
        addView(topBar, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP));

        menu = new ScrollView(ctx);
        menu.addView(buildMenu(ctx));
        menu.setVisibility(GONE);
        addView(menu, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START));
        burger.setOnClickListener(v -> menu.setVisibility(menu.getVisibility() == VISIBLE ? GONE : VISIBLE));

        setOnApplyWindowInsetsListener((v, insets) -> {
            int top, bottom, left, right;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets in = insets.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                top = in.top;
                bottom = in.bottom;
                left = in.left;
                right = in.right;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
                left = insets.getSystemWindowInsetLeft();
                right = insets.getSystemWindowInsetRight();
            }
            topBar.setPadding(left + dp(4), top + dp(2), right + dp(4), dp(2));
            LayoutParams st = (LayoutParams) status.getLayoutParams();
            st.bottomMargin = bottom + dp(8);
            st.leftMargin = left + dp(8);
            status.requestLayout();
            topBar.post(() -> {
                LayoutParams ml = (LayoutParams) menu.getLayoutParams();
                ml.topMargin = topBar.getHeight() + dp(4);
                ml.leftMargin = left + dp(4);
                menu.requestLayout();
            });
            return insets;
        });
        setFocusable(true);
        setFocusableInTouchMode(true);

        scaler = new ScaleGestureDetector(ctx, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                zoomAt(d.getFocusX(), d.getFocusY(), d.getScaleFactor());
                return true;
            }
        });
        gestures = new GestureDetector(ctx, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                camX += dx / zoom;
                camY += dy / zoom;
                canvasView.invalidate();
                return true;
            }

            @Override
            public boolean onDown(MotionEvent e) {
                flingVX = flingVY = 0; // a touch stops a glide
                if (menu.getVisibility() == VISIBLE) menu.setVisibility(GONE);
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                flingVX = -vx / zoom;
                flingVY = -vy / zoom;
                flingLast = SystemClock.uptimeMillis();
                canvasView.invalidate();
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                zoomAt(e.getX(), e.getY(), 2f);
                return true;
            }
        });

        worker.start();
        bg = new Handler(worker.getLooper());
        open();
    }

    // ------------------------------------------------------------------------------------------------- UI pieces

    private GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private TextView iconButton(Context ctx, String glyph) {
        TextView t = new TextView(ctx);
        t.setText(glyph);
        t.setTextSize(22);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private LinearLayout buildMenu(Context ctx) {
        LinearLayout m = new LinearLayout(ctx);
        m.setOrientation(LinearLayout.VERTICAL);
        m.setBackground(rounded(Color.argb(245, 21, 28, 51), 8));
        m.setPadding(dp(8), dp(8), dp(8), dp(8));
        for (String[] g : GROUPS) m.addView(chip(ctx, g[1], g[0]));
        m.addView(chip(ctx, "Logic (invisible)", "logic"));
        m.addView(chip(ctx, "Backdrop", "backdrop"));
        m.addView(chip(ctx, "Water level", "water"));
        TextView me = chip(ctx, "Find me", null);
        me.setOnClickListener(v -> { menu.setVisibility(GONE); centerOnPlayer(); });
        m.addView(me);
        return m;
    }

    private TextView chip(Context ctx, String text, String key) {
        TextView t = new TextView(ctx);
        t.setText(text);
        t.setTextSize(14);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(190), LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(6);
        t.setPadding(dp(12), dp(10), dp(12), dp(10));
        t.setLayoutParams(lp);
        Runnable style = () -> {
            boolean on = key == null || Boolean.TRUE.equals(show.get(key));
            t.setBackground(rounded(on ? Color.rgb(59, 130, 246) : Color.rgb(34, 40, 64), 6));
            t.setTextColor(Color.WHITE);
        };
        style.run();
        if (key != null) {
            t.setOnClickListener(v -> {
                show.put(key, !Boolean.TRUE.equals(show.get(key)));
                style.run();
                canvasView.invalidate();
            });
        }
        return t;
    }

    private void loadGroups(Context ctx) {
        try (InputStream in = ctx.getAssets().open("object-groups.json")) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            JSONObject j = new JSONObject(new String(bo.toByteArray(), StandardCharsets.UTF_8));
            for (Iterator<String> it = j.keys(); it.hasNext();) {
                String k = it.next();
                JSONArray a = j.optJSONArray(k);
                if (a == null) continue;
                Set<String> set = new HashSet<>();
                for (int i = 0; i < a.length(); i++) set.add(a.getString(i));
                groups.put(k, set);
            }
        } catch (Exception ignored) {}
    }

    private boolean in(String g, String name) {
        Set<String> s = groups.get(g);
        return s != null && s.contains(name);
    }

    /** same rules as web/s123map.js */
    private String groupOf(String name) {
        if (in("hidden", name)) return "hidden";
        for (String g : new String[] { "rings", "monitors", "checkpoints", "goals", "springs", "enemies", "hazards", "breakable", "logic" })
            if (in(g, name)) return g;
        String n = name.toLowerCase();
        if (n.contains("spring")) return "springs";
        if (n.contains("spike")) return "hazards";
        if (n.contains("break") || n.contains("crumbl") || n.contains("collaps") || n.contains("smash")) return "breakable";
        if (n.startsWith("boss") || n.startsWith("eggman") || n.startsWith("robotnik")) return "enemies";
        return "gimmicks";
    }

    private static String titleCase(String s) {
        StringBuilder b = new StringBuilder();
        boolean up = true;
        for (char c : s.trim().toLowerCase().toCharArray()) {
            b.append(up ? Character.toUpperCase(c) : c);
            up = !Character.isLetterOrDigit(c);
        }
        return b.toString();
    }

    private static Stamp readPlayerStamp(JSONObject p, int k) throws Exception {
        if (!p.has("stamp")) return null;
        JSONArray s = p.getJSONArray("stamp");
        Stamp st = new Stamp();
        st.ox = s.getInt(0);
        st.oy = s.getInt(1);
        st.w = s.getInt(2);
        st.h = s.getInt(3);
        int[] px = new int[st.w * st.h];
        MapNative.nativePlayerStamp(k, px);
        st.bmp = Bitmap.createBitmap(px, st.w, st.h, Bitmap.Config.ARGB_8888);
        return st;
    }

    // ------------------------------------------------------------------------------------------------- engine side (worker)

    /** park the engine loop, then read the act, the player, the backdrop, and the objects' sprites in batches */
    private void open() {
        bg.post(() -> {
            long t0 = SystemClock.uptimeMillis();
            while (!MapNative.nativePause(true)) {
                if (SystemClock.uptimeMillis() - t0 > 2000) {
                    ui.post(() -> status.setText("Could not pause the game."));
                    return;
                }
                SystemClock.sleep(2);
            }
            long tParked = SystemClock.uptimeMillis() - t0;
            try {
                JSONObject info = new JSONObject(MapNative.nativeOpen());
                int act = info.getInt("act");
                String name = titleCase(info.getString("zone")) + (act > 0 ? " " + act : "");
                List<Player> ps = new ArrayList<>();
                JSONObject side = info.optJSONObject("sidekick");
                if (side != null && side.getBoolean("ok")) {
                    Player q = new Player();
                    q.x = side.getInt("x");
                    q.y = side.getInt("y");
                    q.dir = side.getInt("dir");
                    q.stamp = readPlayerStamp(side, 1);
                    ps.add(q);
                }
                JSONObject p = info.getJSONObject("player");
                boolean pok = p.getBoolean("ok");
                final int px = p.getInt("x"), py = p.getInt("y");
                if (pok) {
                    Player q = new Player();
                    q.x = px;
                    q.y = py;
                    q.dir = p.getInt("dir");
                    q.main = true;
                    q.stamp = readPlayerStamp(p, 0);
                    ps.add(q); // drawn last, on top of the sidekick
                }
                int w = 1, h = 1;
                JSONArray ls = info.getJSONArray("layers");
                for (int i = 0; i < ls.length(); i++) {
                    JSONObject l = ls.getJSONObject(i);
                    if (l.getInt("index") == 0) { w = l.getInt("w"); h = l.getInt("h"); }
                }
                List<Obj> objs = new ArrayList<>();
                JSONArray os = info.getJSONArray("objects");
                Obj[] byIndex = new Obj[os.length()];
                for (int i = 0; i < os.length(); i++) {
                    JSONArray a = os.getJSONArray(i);
                    Obj o = new Obj();
                    o.name = a.getString(0);
                    o.x = a.getInt(1);
                    o.y = a.getInt(2);
                    o.group = groupOf(o.name);
                    if (o.group.equals("hidden")) continue;
                    byIndex[i] = o;
                    objs.add(o);
                }
                int[] back = new int[BACK_W * BACK_H];
                MapNative.nativeBackdrop(px - BACK_W / 2, py - BACK_H / 2, BACK_W, BACK_H, back);
                Bitmap bd = Bitmap.createBitmap(back, BACK_W, BACK_H, Bitmap.Config.ARGB_8888);
                long tOpen = SystemClock.uptimeMillis() - t0;
                final int fw = w, fh = h, fWater = info.getInt("water");
                ui.post(() -> {
                    if (closed) { bd.recycle(); return; }
                    title.setText(name);
                    players.clear();
                    players.addAll(ps);
                    playerOk = pok;
                    playerX = px;
                    playerY = py;
                    fgW = fw;
                    fgH = fh;
                    water = fWater;
                    objects.clear();
                    objects.addAll(objs);
                    backdrop = bd;
                    zoom = Math.max(1.5f, getResources().getDisplayMetrics().density); // about the game's own scale
                    centerOnPlayer();
                    ready = true;
                    status.setText("Drawing objects…");
                    canvasView.invalidate();
                });
                // object sprites, drawn by their own scripts in the engine, deduplicated there
                long tc = SystemClock.uptimeMillis();
                int n = os.length(), stampCount = 0;
                for (int first = 0; first < n; first += BATCH) {
                    if (closed) return;
                    JSONObject r = new JSONObject(MapNative.nativeCapture(first, BATCH));
                    JSONArray st = r.getJSONArray("stamps");
                    Map<Integer, Stamp> made = new HashMap<>();
                    for (int i = 0; i < st.length(); i++) {
                        JSONArray a = st.getJSONArray(i);
                        Stamp s = new Stamp();
                        int id = a.getInt(0);
                        s.ox = a.getInt(1);
                        s.oy = a.getInt(2);
                        s.w = a.getInt(3);
                        s.h = a.getInt(4);
                        int[] spx = new int[s.w * s.h];
                        MapNative.nativeStamp(id, spx);
                        s.bmp = Bitmap.createBitmap(spx, s.w, s.h, Bitmap.Config.ARGB_8888);
                        made.put(id, s);
                    }
                    stampCount += made.size();
                    JSONArray oa = r.getJSONArray("objs");
                    int[][] assign = new int[oa.length()][];
                    for (int i = 0; i < oa.length(); i++) assign[i] = new int[] { oa.getJSONArray(i).getInt(0), oa.getJSONArray(i).getInt(1) };
                    ui.post(() -> {
                        if (closed) { for (Stamp s : made.values()) s.bmp.recycle(); return; }
                        stamps.putAll(made);
                        for (int[] a : assign) {
                            Obj o = byIndex[a[0]];
                            if (o == null) continue;
                            o.stamp = a[1];
                            if (a[1] < 0 && o.group.equals("gimmicks")) o.group = "logic";
                        }
                        canvasView.invalidate();
                    });
                }
                final long tCap = SystemClock.uptimeMillis() - tc;
                android.util.Log.i("sonic123", "map " + name + ": parked " + tParked + " ms, open + backdrop " + tOpen + " ms, " + n
                        + " objects drawn in " + tCap + " ms, " + stampCount + " stamps");
                ui.post(() -> { if (!closed) summary(); });
            } catch (Exception e) {
                android.util.Log.e("sonic123", "map: " + e);
                ui.post(() -> status.setText("Map unavailable here."));
            }
        });
    }

    private void summary() {
        int rings = 0, boxes = 0, enemies = 0, checkpoints = 0, giant = 0;
        for (Obj o : objects) {
            switch (o.group) {
                case "rings": rings++; break;
                case "enemies": enemies++; break;
                case "checkpoints": checkpoints++; break;
                default: break;
            }
            if (o.name.equals("Monitor")) boxes++;
            if (o.name.equals("SpecialRing")) giant++;
        }
        StringBuilder s = new StringBuilder();
        s.append(title.getText()).append(" · ").append(rings).append(" rings · ").append(boxes).append(" item boxes · ")
         .append(enemies).append(" enemies · ").append(checkpoints).append(" checkpoints");
        if (giant > 0) s.append(" · ").append(giant).append(giant > 1 ? " giant rings" : " giant ring");
        if (water >= 0) s.append(" · water");
        status.setText(s.toString());
    }

    private void clearCaches() {
        for (Bitmap b : cache.values()) b.recycle();
        cache.clear();
        emptyChunks.clear();
        pending.clear();
        for (Stamp s : stamps.values()) s.bmp.recycle();
        stamps.clear();
        if (backdrop != null) backdrop.recycle();
        backdrop = null;
        for (Player p : players) if (p.stamp != null) p.stamp.bmp.recycle();
        players.clear();
    }

    public void close() {
        if (closed) return;
        closed = true;
        long open = SystemClock.uptimeMillis() - openedAt;
        if (frames > 0)
            android.util.Log.i("sonic123", String.format(java.util.Locale.ROOT, "map view: %d frames in %d ms (%.1f fps), onDraw %.2f ms on average",
                    frames, open, frames * 1000f / Math.max(1, open), drawNs / 1e6 / frames));
        bg.post(() -> {
            MapNative.nativeClose();
            MapNative.nativePause(false);
            ui.post(() -> {
                clearCaches();
                worker.quitSafely();
                if (getParent() instanceof ViewGroup) ((ViewGroup) getParent()).removeView(this);
                if (listener != null) listener.onClosed();
            });
        });
    }

    public boolean isMenuOpen() { return menu.getVisibility() == VISIBLE; }
    public void closeMenu() { menu.setVisibility(GONE); }

    private void centerOnPlayer() {
        if (!playerOk) return;
        flingVX = flingVY = 0;
        float vw = canvasView.getWidth() > 0 ? canvasView.getWidth() : getResources().getDisplayMetrics().widthPixels;
        float vh = canvasView.getHeight() > 0 ? canvasView.getHeight() : getResources().getDisplayMetrics().heightPixels;
        camX = playerX - vw / 2 / zoom;
        camY = playerY - vh / 2 / zoom;
        canvasView.invalidate();
    }

    private void zoomAt(float sx, float sy, float f) {
        float wx = camX + sx / zoom, wy = camY + sy / zoom;
        zoom = Math.max(0.015f, Math.min(6f, zoom * f));
        camX = wx - sx / zoom;
        camY = wy - sy / zoom;
        canvasView.invalidate();
    }

    /** keys and gamepad buttons while the map is open (RsdkActivity routes them here); never reach the game */
    public boolean handleKey(KeyEvent e) {
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        switch (k) {
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_BUTTON_B:
            case KeyEvent.KEYCODE_BUTTON_SELECT:
            case KeyEvent.KEYCODE_ESCAPE:
                if (!down && e.getRepeatCount() == 0) {
                    if (isMenuOpen()) closeMenu();
                    else close();
                }
                return true;
            case KeyEvent.KEYCODE_BUTTON_Y:
                if (down) centerOnPlayer();
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT: padX = down ? -1 : 0; break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: padX = down ? 1 : 0; break;
            case KeyEvent.KEYCODE_DPAD_UP: padY = down ? -1 : 0; break;
            case KeyEvent.KEYCODE_DPAD_DOWN: padY = down ? 1 : 0; break;
            case KeyEvent.KEYCODE_BUTTON_L1: padZoom = down ? -1 : 0; break;
            case KeyEvent.KEYCODE_BUTTON_R1: padZoom = down ? 1 : 0; break;
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_VOLUME_MUTE:
                return false;
            default: return true;
        }
        padLast = SystemClock.uptimeMillis();
        canvasView.invalidate();
        return true;
    }

    /** left stick of a gamepad pans */
    public boolean handleMotion(MotionEvent e) {
        float x = e.getAxisValue(MotionEvent.AXIS_X), y = e.getAxisValue(MotionEvent.AXIS_Y);
        padX = Math.abs(x) > 0.2f ? x : 0;
        padY = Math.abs(y) > 0.2f ? y : 0;
        padLast = SystemClock.uptimeMillis();
        canvasView.invalidate();
        return true;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) return handleKey(e);
        return super.dispatchKeyEvent(e);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        scaler.onTouchEvent(e);
        if (!scaler.isInProgress()) gestures.onTouchEvent(e);
        return true;
    }

    // ------------------------------------------------------------------------------------------------- rendering

    private void requestChunk(int cx, int cy, int lvl, String key) {
        if (pending.contains(key)) return;
        pending.add(key);
        bg.post(() -> {
            if (closed) return;
            MapNative.nativeRender(0, (cx * CHUNK) << lvl, (cy * CHUNK) << lvl, CHUNK, CHUNK, lvl, chunkBuf);
            boolean any = false;
            for (int p : chunkBuf) if ((p >>> 24) != 0) { any = true; break; }
            Bitmap b = any ? Bitmap.createBitmap(chunkBuf, CHUNK, CHUNK, Bitmap.Config.ARGB_8888) : null;
            ui.post(() -> {
                pending.remove(key);
                if (closed) { if (b != null) b.recycle(); return; }
                if (b == null) emptyChunks.add(key);
                else cache.put(key, b);
                canvasView.invalidate();
            });
        });
    }

    private void evict(Set<String> visible) {
        int cap = Math.max(MAX_BITMAPS, visible.size() * 2);
        Iterator<Map.Entry<String, Bitmap>> it = cache.entrySet().iterator();
        while (cache.size() > cap && it.hasNext()) {
            Map.Entry<String, Bitmap> e = it.next();
            if (visible.contains(e.getKey())) continue; // never a chunk drawn in this frame (zoomed-out flicker)
            e.getValue().recycle();
            it.remove();
        }
    }

    private class MapCanvas extends View {
        private final Path arrow = new Path();
        private final RectF rect = new RectF();
        private final Rect src = new Rect();

        MapCanvas(Context c) { super(c); }

        @Override
        protected void onDraw(Canvas c) {
            if (!ready || closed) return;
            long t0 = System.nanoTime();
            int vw = getWidth(), vh = getHeight();
            long now = SystemClock.uptimeMillis();

            if (flingVX != 0 || flingVY != 0) { // glide after a fling, exponential friction
                float dt = Math.min(0.05f, (now - flingLast) / 1000f);
                flingLast = now;
                camX += flingVX * dt;
                camY += flingVY * dt;
                float decay = (float) Math.exp(-3.2 * dt);
                flingVX *= decay;
                flingVY *= decay;
                if (Math.abs(flingVX) * zoom < 20 && Math.abs(flingVY) * zoom < 20) flingVX = flingVY = 0;
            }
            if (padX != 0 || padY != 0 || padZoom != 0) { // gamepad held
                float dt = Math.min(0.05f, (now - padLast) / 1000f);
                padLast = now;
                camX += padX * 900 * dt * getResources().getDisplayMetrics().density / zoom;
                camY += padY * 900 * dt * getResources().getDisplayMetrics().density / zoom;
                if (padZoom != 0) zoomAt(vw / 2f, vh / 2f, (float) Math.exp(padZoom * 1.6 * dt));
            }

            if (backdrop != null && Boolean.TRUE.equals(show.get("backdrop"))) {
                float k = Math.max(vw / (float) BACK_W, vh / (float) BACK_H);
                float bw = BACK_W * k, bh = BACK_H * k;
                rect.set((vw - bw) / 2, (vh - bh) / 2, (vw + bw) / 2, (vh + bh) / 2);
                bmpPaint.setFilterBitmap(true);
                c.drawBitmap(backdrop, null, rect, bmpPaint);
                c.drawColor(Color.argb(115, 5, 7, 15));
            }

            // foreground: mip level so a chunk texel is about one screen px
            int lvl = Math.max(0, Math.min(6, (int) Math.floor(Math.log(1 / zoom) / Math.log(2) + 1e-6)));
            float size = CHUNK << lvl;
            bmpPaint.setFilterBitmap(zoom * (1 << lvl) < 1f);
            Set<String> visible = new HashSet<>();
            int mx = (int) Math.ceil(fgW / size) - 1, my = (int) Math.ceil(fgH / size) - 1;
            int x0 = Math.max(0, (int) Math.floor(camX / size)), x1 = Math.min(mx, (int) Math.floor((camX + vw / zoom) / size));
            int y0 = Math.max(0, (int) Math.floor(camY / size)), y1 = Math.min(my, (int) Math.floor((camY + vh / zoom) / size));
            for (int cy = y0; cy <= y1; cy++)
                for (int cx = x0; cx <= x1; cx++) {
                    String key = lvl + ":" + cx + ":" + cy;
                    visible.add(key);
                    if (emptyChunks.contains(key)) continue;
                    Bitmap b = cache.get(key);
                    float sx0 = Math.round((cx * size - camX) * zoom), sy0 = Math.round((cy * size - camY) * zoom);
                    float sx1 = Math.round(((cx + 1) * size - camX) * zoom), sy1 = Math.round(((cy + 1) * size - camY) * zoom);
                    if (b == null) {
                        requestChunk(cx, cy, lvl, key);
                        // a coarser level that is already there fills the hole meanwhile
                        for (int up = 1; up <= 3 && lvl + up <= 6; up++) {
                            int fct = 1 << up;
                            String pk = (lvl + up) + ":" + (cx / fct) + ":" + (cy / fct);
                            Bitmap pb = cache.get(pk);
                            if (pb == null) continue;
                            visible.add(pk);
                            int sub = CHUNK / fct;
                            src.set((cx % fct) * sub, (cy % fct) * sub, (cx % fct + 1) * sub, (cy % fct + 1) * sub);
                            rect.set(sx0, sy0, sx1, sy1);
                            c.drawBitmap(pb, src, rect, bmpPaint);
                            break;
                        }
                        continue;
                    }
                    rect.set(sx0, sy0, sx1, sy1);
                    c.drawBitmap(b, null, rect, bmpPaint);
                }
            evict(visible);

            c.save();
            c.scale(zoom, zoom);
            c.translate(-camX, -camY);

            // water level (the scripts move it; this is where it is now)
            if (water >= 0 && Boolean.TRUE.equals(show.get("water"))) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.argb(56, 40, 110, 255));
                c.drawRect(0, water, fgW, fgH, paint);
                paint.setColor(Color.argb(204, 150, 200, 255));
                c.drawRect(0, water - 1 / zoom, fgW, water + 1 / zoom, paint);
            }

            // objects
            float vx0 = camX - 160, vy0 = camY - 160, vx1 = camX + vw / zoom + 160, vy1 = camY + vh / zoom + 160;
            sprPaint.setFilterBitmap(zoom < 1f);
            paint.setTextSize(13 * getResources().getDisplayMetrics().density / zoom);
            for (Obj o : objects) {
                if (!Boolean.TRUE.equals(show.get(o.group))) continue;
                if (o.x < vx0 || o.x > vx1 || o.y < vy0 || o.y > vy1) continue;
                Stamp st = o.stamp >= 0 ? stamps.get(o.stamp) : null;
                if (st != null) c.drawBitmap(st.bmp, o.x + st.ox, o.y + st.oy, sprPaint);
                else if (o.stamp == -2) {
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(Color.HSVToColor(new float[] { (o.name.hashCode() & 0x7FFFFFFF) % 360, 0.7f, 1f }));
                    c.drawCircle(o.x, o.y, 3.5f / zoom, paint);
                }
                if (o.group.equals("breakable")) {
                    float bx = st != null ? o.x + st.ox : o.x - 16, by = st != null ? o.y + st.oy : o.y - 16;
                    float bw = st != null ? st.w : 32, bh = st != null ? st.h : 32;
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(Color.argb(46, 255, 150, 40));
                    c.drawRect(bx, by, bx + bw, by + bh, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(2 / zoom);
                    paint.setPathEffect(new DashPathEffect(new float[] { 6 / zoom, 4 / zoom }, 0));
                    paint.setColor(Color.argb(230, 255, 150, 40));
                    c.drawRect(bx, by, bx + bw, by + bh, paint);
                    paint.setPathEffect(null);
                }
                boolean goal = o.group.equals("goals");
                if (goal || o.group.equals("checkpoints")) { // findable at any zoom
                    int col = goal ? COL_GOAL : COL_CHECKPOINT;
                    float r = Math.max(goal ? 40 : 26, 9 / zoom);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(3 / zoom);
                    paint.setColor(col);
                    c.drawCircle(o.x, o.y - (st != null ? st.h / 4f : 0), r, paint);
                    if (zoom < 0.5f) { paint.setStyle(Paint.Style.FILL); c.drawCircle(o.x, o.y, 5 / zoom, paint); }
                    if (goal || zoom >= 0.3f) {
                        String label = !goal ? "Checkpoint" : o.name.equals("SpecialRing") ? "Giant ring" : o.name.equals("AnimalPrison") ? "Capsule" : "Goal";
                        paint.setStyle(Paint.Style.STROKE);
                        paint.setStrokeWidth(3 / zoom);
                        paint.setColor(Color.argb(220, 0, 0, 0));
                        c.drawText(label, o.x + 16 / zoom, o.y - 18 / zoom, paint);
                        paint.setStyle(Paint.Style.FILL);
                        paint.setColor(col);
                        c.drawText(label, o.x + 16 / zoom, o.y - 18 / zoom, paint);
                    }
                }
            }

            // the players as the game drew them when the map opened; a pulsing ring around the player
            for (Player p : players) {
                if (p.main) {
                    float pulse = (now % 1200) / 1200f;
                    float r = Math.max(22, 18 / zoom) * (1 + pulse * 0.6f);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(3 / zoom);
                    paint.setColor(Color.argb((int) (255 * (1 - pulse)), 255, 220, 80));
                    c.drawCircle(p.x, p.y, r, paint);
                }
                if (p.stamp != null) {
                    float k = Math.max(1f, 0.5f / zoom); // stays visible zoomed far out
                    rect.set(p.x + p.stamp.ox * k, p.y + p.stamp.oy * k, p.x + (p.stamp.ox + p.stamp.w) * k, p.y + (p.stamp.oy + p.stamp.h) * k);
                    c.drawBitmap(p.stamp.bmp, null, rect, sprPaint);
                } else {
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(p.main ? Color.rgb(255, 80, 80) : Color.rgb(255, 176, 80));
                    float a = 12 / zoom, dir = p.dir != 0 ? -1 : 1;
                    arrow.reset();
                    arrow.moveTo(p.x + dir * a, p.y);
                    arrow.lineTo(p.x - dir * a * 0.7f, p.y - a * 0.8f);
                    arrow.lineTo(p.x - dir * a * 0.3f, p.y);
                    arrow.lineTo(p.x - dir * a * 0.7f, p.y + a * 0.8f);
                    arrow.close();
                    c.drawPath(arrow, paint);
                }
            }
            c.restore();
            frames++;
            drawNs += System.nanoTime() - t0;
            postInvalidateOnAnimation(); // keeps the marker pulsing, the fling and the gamepad pan going
        }
    }
}

// SPDX-License-Identifier: MIT
// sonic123: level map overlay (#10), opened by the MAP button (portrait pad top bar, landscape pills) or a gamepad's
// Select button. The game pauses and the engine (sonic3air/sonic123/Map.cpp via Sonic123Native.map*) takes a snapshot of
// the act; this view shows it: the foreground in 256 px chunks with mip levels (cached while the act's layout stays the
// same, also between openings), a still dimmed backdrop, rings, objects in groups (burger menu), and the player as the
// game draws him with a pulsing ring. Pan, pinch, fling, double tap; X, Back or gamepad B / Select return to the game
// exactly where it was. Same look and handling as the Sonic CD and Sonic Mania apps' map; all native calls run on one
// worker thread.
package org.eukaryot.sonic3air;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class Sonic123MapView extends FrameLayout
{
	private static final String TAG = "sonic123";
	private static final int CHUNK = 256, MAX_BITMAPS = 120;
	private static final String[][] GROUPS = {
		{ "rings", "Rings" }, { "monitors", "Item boxes" }, { "giantrings", "Giant rings" }, { "checkpoints", "Starposts" },
		{ "springs", "Springs" }, { "enemies", "Enemies" }, { "bosses", "Bosses / capsules" }, { "hazards", "Hazards" },
		{ "gimmicks", "Gimmicks" }, { "logic", "Logic (invisible)" },
	};
	private static final int[] GROUP_COLORS = {
		Color.rgb(255, 216, 74), Color.rgb(124, 196, 255), Color.rgb(255, 224, 112), Color.rgb(110, 168, 255),
		Color.rgb(255, 107, 107), Color.rgb(255, 138, 61), Color.rgb(224, 92, 255), Color.rgb(200, 200, 216),
		Color.rgb(138, 224, 154), Color.rgb(136, 136, 152),
	};

	public interface Listener { void onClosed(); }

	static class Obj { String name, group; int color, x, y, stamp, state; }
	static class Stamp { int ox, oy, w, h; Bitmap bmp; }

	// ---- chunk cache, kept between openings while the act's layout is the same (engine "key"); UI thread only
	private static final LinkedHashMap<String, Bitmap> sCache = new LinkedHashMap<>(64, 0.75f, true);
	private static final Set<String> sEmpty = new HashSet<>();
	private static String sCacheKey = "";

	// ---- scene (UI thread)
	private final List<Obj> objects = new ArrayList<>();
	private final Map<Integer, Stamp> stamps = new HashMap<>();
	private final Map<String, Boolean> show = new LinkedHashMap<>();
	private int[] rings = new int[0];
	private int ringStamp = -1, playerStamp = -1;
	private int fgW = 1, fgH = 1, generation = 0;
	private Bitmap backdrop;
	private int playerX, playerY, playerDir;
	private boolean playerOk;
	private String title = "Map";

	// ---- view (world px at the viewport top-left, zoom = screen px per world px)
	private float camX, camY, zoom = 2f;
	private float flingVX, flingVY;
	private long flingLast;
	private boolean ready = false, closed = false;

	private final Set<String> pending = new HashSet<>();
	private final HandlerThread worker = new HandlerThread("sonic123map");
	private final Handler bg, ui = new Handler(Looper.getMainLooper());
	private final int[] chunkBuf = new int[CHUNK * CHUNK];

	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), bmpPaint = new Paint(), sprPaint = new Paint();
	private final MapCanvas canvasView;
	private final TextView status, titleView;
	private final LinearLayout topBar;
	private final ScrollView menu;
	private final Listener listener;
	private final ScaleGestureDetector scaler;
	private final GestureDetector gestures;
	private final SharedPreferences prefs;

	private int dp(float v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }

	/** True if the engine can open the map now (a normal level is running). */
	public static boolean isAvailable()
	{
		try { return (Sonic123Native.getState() & 0x04) != 0; } catch (UnsatisfiedLinkError e) { return false; }
	}

	public Sonic123MapView(Context ctx, Listener listener)
	{
		super(ctx);
		this.listener = listener;
		prefs = ctx.getSharedPreferences("sonic123", Context.MODE_PRIVATE);
		setBackgroundColor(Color.rgb(11, 11, 16));
		setClickable(true);		// Touches never reach the game below
		for (String[] g : GROUPS)
			show.put(g[0], prefs.getBoolean("map_" + g[0], !g[0].equals("logic")));
		show.put("backdrop", prefs.getBoolean("map_backdrop", true));

		canvasView = new MapCanvas(ctx);
		addView(canvasView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

		status = new TextView(ctx);
		status.setTextColor(Color.rgb(176, 176, 200));
		status.setTextSize(12);
		status.setBackground(rounded(Color.argb(225, 21, 21, 29), 8));
		status.setPadding(dp(9), dp(5), dp(9), dp(5));
		status.setText("Opening map…");
		LayoutParams sl = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
		sl.setMargins(dp(8), 0, dp(8), dp(8));
		addView(status, sl);

		// Top bar: burger, title, close
		topBar = new LinearLayout(ctx);
		topBar.setGravity(Gravity.CENTER_VERTICAL);
		topBar.setBackgroundColor(Color.argb(230, 21, 21, 29));
		TextView burger = iconButton(ctx, "☰");
		burger.setContentDescription("Object groups");
		topBar.addView(burger, new LinearLayout.LayoutParams(dp(48), dp(44)));
		titleView = new TextView(ctx);
		titleView.setText(title);
		titleView.setTextColor(Color.rgb(220, 220, 235));
		titleView.setTextSize(16);
		titleView.setSingleLine(true);
		titleView.setGravity(Gravity.CENTER_VERTICAL);
		topBar.addView(titleView, new LinearLayout.LayoutParams(0, dp(44), 1f));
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
			int top = insets.getSystemWindowInsetTop(), bottom = insets.getSystemWindowInsetBottom();
			if (android.os.Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null)
				top = Math.max(top, insets.getDisplayCutout().getSafeInsetTop());
			topBar.setPadding(dp(4), top, dp(4), 0);
			((LayoutParams) status.getLayoutParams()).bottomMargin = bottom + dp(8);
			status.requestLayout();
			topBar.post(() -> { ((LayoutParams) menu.getLayoutParams()).topMargin = topBar.getHeight() + dp(4); menu.requestLayout(); });
			return insets;
		});
		setFocusable(true);
		setFocusableInTouchMode(true);

		scaler = new ScaleGestureDetector(ctx, new ScaleGestureDetector.SimpleOnScaleGestureListener()
		{
			@Override public boolean onScale(ScaleGestureDetector d)
			{
				zoomAt(d.getFocusX(), d.getFocusY(), d.getScaleFactor());
				return true;
			}
		});
		gestures = new GestureDetector(ctx, new GestureDetector.SimpleOnGestureListener()
		{
			@Override public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy)
			{
				camX += dx / zoom;
				camY += dy / zoom;
				canvasView.invalidate();
				return true;
			}
			@Override public boolean onDown(MotionEvent e)
			{
				flingVX = flingVY = 0;		// A touch stops a glide
				if (menu.getVisibility() == VISIBLE) menu.setVisibility(GONE);
				return true;
			}
			@Override public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy)
			{
				flingVX = -vx / zoom;
				flingVY = -vy / zoom;
				flingLast = SystemClock.uptimeMillis();
				canvasView.invalidate();
				return true;
			}
			@Override public boolean onDoubleTap(MotionEvent e)
			{
				zoomAt(e.getX(), e.getY(), 2f);
				return true;
			}
		});

		worker.start();
		bg = new Handler(worker.getLooper());
		open();
	}

	// ------------------------------------------------------------------------------------------------- UI pieces

	private static GradientDrawable rounded(int color, float radius)
	{
		GradientDrawable d = new GradientDrawable();
		d.setColor(color);
		d.setCornerRadius(radius * 3);
		return d;
	}

	private TextView iconButton(Context ctx, String glyph)
	{
		TextView t = new TextView(ctx);
		t.setText(glyph);
		t.setTextSize(22);
		t.setTextColor(Color.WHITE);
		t.setGravity(Gravity.CENTER);
		return t;
	}

	private LinearLayout buildMenu(Context ctx)
	{
		LinearLayout m = new LinearLayout(ctx);
		m.setOrientation(LinearLayout.VERTICAL);
		m.setBackground(rounded(Color.argb(245, 21, 21, 29), 8));
		m.setPadding(dp(8), dp(8), dp(8), dp(8));
		for (int i = 0; i < GROUPS.length; i++)
			m.addView(chip(ctx, "●  " + GROUPS[i][1], GROUPS[i][0], GROUP_COLORS[i]));
		m.addView(chip(ctx, "Backdrop", "backdrop", 0));
		TextView me = chip(ctx, "Find me", null, 0);
		me.setOnClickListener(v -> { menu.setVisibility(GONE); flingVX = flingVY = 0; centerOnPlayer(); });
		m.addView(me);
		return m;
	}

	private TextView chip(Context ctx, String text, String key, int dotColor)
	{
		TextView t = new TextView(ctx);
		t.setText(text);
		t.setTextSize(14);
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(200), LinearLayout.LayoutParams.WRAP_CONTENT);
		lp.bottomMargin = dp(6);
		t.setPadding(dp(12), dp(10), dp(12), dp(10));
		t.setLayoutParams(lp);
		Runnable style = () -> {
			boolean on = key == null || Boolean.TRUE.equals(show.get(key));
			t.setBackground(rounded(on ? Color.rgb(140, 150, 230) : Color.rgb(34, 34, 46), 6));
			t.setTextColor(on ? Color.rgb(12, 12, 20) : Color.WHITE);
			if (dotColor != 0)
			{
				android.text.SpannableString s = new android.text.SpannableString(text);
				s.setSpan(new android.text.style.ForegroundColorSpan(dotColor), 0, 1, 0);
				t.setText(s);
			}
		};
		style.run();
		if (key != null)
		{
			t.setOnClickListener(v -> {
				boolean on = !Boolean.TRUE.equals(show.get(key));
				show.put(key, on);
				prefs.edit().putBoolean("map_" + key, on).apply();
				style.run();
				canvasView.invalidate();
			});
		}
		return t;
	}

	private static String groupName(int index)	{ return (index >= 0 && index < GROUPS.length) ? GROUPS[index][0] : "gimmicks"; }

	private static int groupColor(String group)
	{
		for (int i = 0; i < GROUPS.length; i++)
			if (GROUPS[i][0].equals(group))
				return GROUP_COLORS[i];
		return Color.WHITE;
	}

	// ------------------------------------------------------------------------------------------------- engine side (worker)

	/** Ask the engine to pause and take its snapshot (on its next frame), then read the act */
	private void open()
	{
		final int gen = ++generation;
		bg.post(() -> {
			long t0 = SystemClock.uptimeMillis();
			Sonic123Native.mapOpen();
			int state = 1;
			while (state == 1 && SystemClock.uptimeMillis() - t0 < 3000 && !closed)
			{
				SystemClock.sleep(5);
				state = Sonic123Native.mapState();
			}
			if (state != 2)
			{
				final String msg = (state == 3) ? "The map is only available in a level." : "Could not open the map.";
				ui.post(() -> status.setText(msg));
				return;
			}
			try
			{
				long tOpen = SystemClock.uptimeMillis() - t0;
				JSONObject info = new JSONObject(Sonic123Native.mapInfo());
				final String key = info.getString("key");
				final int zone = info.getInt("zoneApparent"), act = info.getInt("actApparent");
				final String name = info.getString("name") + " Zone" + ((zone < 13 || zone == 0x16) ? " " + (act + 1) : "");
				final int w = info.getInt("w"), h = info.getInt("h");
				JSONObject p = info.getJSONObject("player");
				JSONArray names = info.getJSONArray("names");
				JSONArray os = info.getJSONArray("objects");
				List<Obj> objs = new ArrayList<>();
				int boxes = 0, giants = 0, enemies = 0, posts = 0;
				for (int i = 0; i < os.length(); i++)
				{
					JSONArray a = os.getJSONArray(i);
					Obj o = new Obj();
					o.x = a.getInt(0);
					o.y = a.getInt(1);
					o.name = names.getString(a.getInt(2));
					o.group = groupName(a.getInt(3));
					o.state = a.getInt(4);
					o.stamp = a.getInt(5);
					o.color = groupColor(o.group);
					if (o.state == 2)
						continue;		// Destroyed / collected
					objs.add(o);
					switch (o.group)
					{
						case "monitors": boxes++; break;
						case "giantrings": giants++; break;
						case "enemies": enemies++; break;
						case "checkpoints": posts++; break;
						default: break;
					}
				}
				JSONArray rs = info.getJSONArray("rings");
				int[] rp = new int[rs.length() * 2];
				for (int i = 0; i < rs.length(); i++)
				{
					rp[i * 2] = rs.getJSONArray(i).getInt(0);
					rp[i * 2 + 1] = rs.getJSONArray(i).getInt(1);
				}
				Map<Integer, Stamp> made = new HashMap<>();
				JSONArray st = info.getJSONArray("stamps");
				for (int i = 0; i < st.length(); i++)
				{
					JSONArray a = st.getJSONArray(i);
					Stamp s = new Stamp();
					s.ox = a.getInt(1);
					s.oy = a.getInt(2);
					s.w = a.getInt(3);
					s.h = a.getInt(4);
					int[] px = new int[s.w * s.h];
					Sonic123Native.mapStamp(a.getInt(0), s.w, s.h, px);
					s.bmp = Bitmap.createBitmap(px, s.w, s.h, Bitmap.Config.ARGB_8888);
					made.put(a.getInt(0), s);
				}
				// Backdrop: the background layout around the background camera, one still view
				Bitmap bd = null;
				JSONArray bgInfo = info.getJSONArray("bg");
				JSONArray screen = info.getJSONArray("screen");
				if (bgInfo.getInt(0) > 0 && bgInfo.getInt(1) > 0)
				{
					int bw = Math.min(CHUNK, screen.getInt(0) + 16), bh = Math.min(CHUNK, screen.getInt(1) + 16);
					int[] back = new int[bw * bh];
					Sonic123Native.mapRender(1, bgInfo.getInt(2) & ~15, bgInfo.getInt(3) & ~15, bw, bh, 0, back);
					int fill = 0xff000000 | info.getInt("backdrop");
					for (int i = 0; i < back.length; i++)
						if ((back[i] >>> 24) == 0) back[i] = fill;
					bd = Bitmap.createBitmap(back, bw, bh, Bitmap.Config.ARGB_8888);
				}
				final String summary = name + " · rings " + (info.getInt("ringsTotal") - info.getInt("ringsTaken")) + " of " + info.getInt("ringsTotal")
					+ " left · " + boxes + " item boxes · " + giants + " giant rings · " + enemies + " enemies · " + posts + " starposts";
				final boolean pok = p.getInt("ok") != 0;
				final int px = p.getInt("x"), py = p.getInt("y"), pd = p.getInt("dir"), pst = p.getInt("stamp");
				final int rst = info.getInt("ringStamp");
				final Bitmap fbd = bd;
				Log.i(TAG, "map: snapshot " + tOpen + " ms, ready " + (SystemClock.uptimeMillis() - t0) + " ms, " + os.length() + " objects, "
					+ rs.length() + " rings, " + st.length() + " stamps, " + w + "x" + h);
				ui.post(() -> {
					if (closed || gen != generation)
					{
						for (Stamp s : made.values()) s.bmp.recycle();
						if (fbd != null) fbd.recycle();
						return;
					}
					if (!key.equals(sCacheKey))
					{
						clearChunks();
						sCacheKey = key;
					}
					title = name;
					titleView.setText(name);
					fgW = w;
					fgH = h;
					objects.clear();
					objects.addAll(objs);
					rings = rp;
					stamps.putAll(made);
					ringStamp = rst;
					playerStamp = pst;
					backdrop = fbd;
					playerOk = pok;
					playerX = px;
					playerY = py;
					playerDir = pd;
					zoom = Math.max(1.5f, getResources().getDisplayMetrics().density * 0.75f);	// About the game's own scale
					centerOnPlayer();
					ready = true;
					status.setText(summary);
					canvasView.invalidate();
				});
			}
			catch (Exception e)
			{
				Log.w(TAG, "map: " + e);
				ui.post(() -> status.setText("Map unavailable here."));
			}
		});
	}

	private static void clearChunks()
	{
		for (Bitmap b : sCache.values()) b.recycle();
		sCache.clear();
		sEmpty.clear();
	}

	/** Free the cached chunks (activity going away) */
	public static void releaseCache()
	{
		clearChunks();
		sCacheKey = "";
	}

	public boolean isClosed()	{ return closed; }

	public void close()
	{
		if (closed) return;
		closed = true;
		bg.post(() -> {
			Sonic123Native.mapClose();
			ui.post(() -> {
				for (Stamp s : stamps.values()) s.bmp.recycle();
				stamps.clear();
				if (backdrop != null) backdrop.recycle();
				backdrop = null;
				worker.quitSafely();
				if (getParent() instanceof ViewGroup) ((ViewGroup) getParent()).removeView(this);
				if (listener != null) listener.onClosed();
			});
		});
	}

	private void centerOnPlayer()
	{
		float vw = canvasView.getWidth() > 0 ? canvasView.getWidth() : getResources().getDisplayMetrics().widthPixels;
		float vh = canvasView.getHeight() > 0 ? canvasView.getHeight() : getResources().getDisplayMetrics().heightPixels;
		camX = playerX - vw / 2 / zoom;
		camY = playerY - vh / 2 / zoom;
		canvasView.invalidate();
	}

	private void zoomAt(float sx, float sy, float f)
	{
		float wx = camX + sx / zoom, wy = camY + sy / zoom;
		zoom = Math.max(0.015f, Math.min(8f, zoom * f));
		camX = wx - sx / zoom;
		camY = wy - sy / zoom;
		canvasView.invalidate();
	}

	/** Keys and gamepad buttons while the map is open (GameActivity forwards them): Back / B / Select / Escape close */
	public boolean handleKey(KeyEvent e)
	{
		final int code = e.getKeyCode();
		final boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
		switch (code)
		{
			case KeyEvent.KEYCODE_BACK:
			case KeyEvent.KEYCODE_BUTTON_B:
			case KeyEvent.KEYCODE_BUTTON_SELECT:
			case KeyEvent.KEYCODE_ESCAPE:
			case KeyEvent.KEYCODE_M:
				if (!down)
				{
					if (menu.getVisibility() == VISIBLE && code == KeyEvent.KEYCODE_BACK) menu.setVisibility(GONE);
					else close();
				}
				return true;
			case KeyEvent.KEYCODE_DPAD_LEFT:	if (down) { camX -= 120 / zoom; canvasView.invalidate(); } return true;
			case KeyEvent.KEYCODE_DPAD_RIGHT:	if (down) { camX += 120 / zoom; canvasView.invalidate(); } return true;
			case KeyEvent.KEYCODE_DPAD_UP:		if (down) { camY -= 120 / zoom; canvasView.invalidate(); } return true;
			case KeyEvent.KEYCODE_DPAD_DOWN:	if (down) { camY += 120 / zoom; canvasView.invalidate(); } return true;
			case KeyEvent.KEYCODE_BUTTON_L1:
			case KeyEvent.KEYCODE_MINUS:		if (down) zoomAt(getWidth() / 2f, getHeight() / 2f, 0.8f); return true;
			case KeyEvent.KEYCODE_BUTTON_R1:
			case KeyEvent.KEYCODE_PLUS:
			case KeyEvent.KEYCODE_EQUALS:		if (down) zoomAt(getWidth() / 2f, getHeight() / 2f, 1.25f); return true;
			case KeyEvent.KEYCODE_BUTTON_Y:		if (down) centerOnPlayer(); return true;
			default: return true;		// Nothing reaches the game while the map is open
		}
	}

	@Override
	public boolean onTouchEvent(MotionEvent e)
	{
		scaler.onTouchEvent(e);
		if (!scaler.isInProgress()) gestures.onTouchEvent(e);
		return true;
	}

	// ------------------------------------------------------------------------------------------------- rendering

	private void requestChunk(int cx, int cy, int lvl, String key)
	{
		if (pending.contains(key)) return;
		pending.add(key);
		final String forKey = sCacheKey;
		bg.post(() -> {
			if (closed) { ui.post(() -> pending.remove(key)); return; }
			Sonic123Native.mapRender(0, (cx * CHUNK) << lvl, (cy * CHUNK) << lvl, CHUNK, CHUNK, lvl, chunkBuf);
			boolean any = false;
			for (int p : chunkBuf) if ((p >>> 24) != 0) { any = true; break; }
			Bitmap b = any ? Bitmap.createBitmap(chunkBuf, CHUNK, CHUNK, Bitmap.Config.ARGB_8888) : null;
			ui.post(() -> {
				pending.remove(key);
				if (closed || !forKey.equals(sCacheKey)) { if (b != null) b.recycle(); return; }
				if (b == null) sEmpty.add(key);
				else sCache.put(key, b);
				canvasView.invalidate();
			});
		});
	}

	private void evict(Set<String> visible)
	{
		int cap = Math.max(MAX_BITMAPS, visible.size() * 2);
		Iterator<Map.Entry<String, Bitmap>> it = sCache.entrySet().iterator();
		while (sCache.size() > cap && it.hasNext())
		{
			Map.Entry<String, Bitmap> e = it.next();
			if (visible.contains(e.getKey())) continue;		// Never a chunk drawn in this frame (zoomed-out flicker)
			e.getValue().recycle();
			it.remove();
		}
	}

	private class MapCanvas extends View
	{
		private final Path arrow = new Path();
		private final RectF rect = new RectF();
		private final Rect src = new Rect();

		MapCanvas(Context c) { super(c); }

		@Override
		protected void onDraw(Canvas c)
		{
			int vw = getWidth(), vh = getHeight();
			if (!ready || closed) return;

			if (flingVX != 0 || flingVY != 0)
			{
				// Glide after a fling, exponential friction
				long now = SystemClock.uptimeMillis();
				float dt = Math.min(0.05f, (now - flingLast) / 1000f);
				flingLast = now;
				camX += flingVX * dt;
				camY += flingVY * dt;
				float decay = (float) Math.exp(-3.2 * dt);
				flingVX *= decay;
				flingVY *= decay;
				if (Math.abs(flingVX) * zoom < 20 && Math.abs(flingVY) * zoom < 20) flingVX = flingVY = 0;
			}

			if (backdrop != null && Boolean.TRUE.equals(show.get("backdrop")))
			{
				float k = Math.max(vw / (float) backdrop.getWidth(), vh / (float) backdrop.getHeight());
				float bw = backdrop.getWidth() * k, bh = backdrop.getHeight() * k;
				rect.set((vw - bw) / 2, (vh - bh) / 2, (vw + bw) / 2, (vh + bh) / 2);
				bmpPaint.setFilterBitmap(true);
				c.drawBitmap(backdrop, null, rect, bmpPaint);
				c.drawColor(Color.argb(140, 11, 11, 16));
			}

			// Foreground: mip level so that a chunk texel is about one screen pixel
			int lvl = Math.max(0, Math.min(6, (int) Math.floor(Math.log(1 / zoom) / Math.log(2) + 1e-6)));
			float size = CHUNK << lvl;
			bmpPaint.setFilterBitmap(zoom * (1 << lvl) < 1f);
			Set<String> visible = new HashSet<>();
			int mx = (int) Math.ceil(fgW / size) - 1, my = (int) Math.ceil(fgH / size) - 1;
			int x0 = Math.max(0, (int) Math.floor(camX / size)), x1 = Math.min(mx, (int) Math.floor((camX + vw / zoom) / size));
			int y0 = Math.max(0, (int) Math.floor(camY / size)), y1 = Math.min(my, (int) Math.floor((camY + vh / zoom) / size));
			for (int cy = y0; cy <= y1; cy++)
			{
				for (int cx = x0; cx <= x1; cx++)
				{
					String key = lvl + ":" + cx + ":" + cy;
					visible.add(key);
					if (sEmpty.contains(key)) continue;
					Bitmap b = sCache.get(key);
					float sx0 = Math.round((cx * size - camX) * zoom), sy0 = Math.round((cy * size - camY) * zoom);
					float sx1 = Math.round(((cx + 1) * size - camX) * zoom), sy1 = Math.round(((cy + 1) * size - camY) * zoom);
					if (b == null)
					{
						requestChunk(cx, cy, lvl, key);
						// A coarser level that is already there fills the hole meanwhile
						for (int up = 1; up <= 3 && lvl + up <= 6; up++)
						{
							int f = 1 << up;
							String pk = (lvl + up) + ":" + (cx / f) + ":" + (cy / f);
							Bitmap pb = sCache.get(pk);
							if (pb == null) continue;
							visible.add(pk);
							int sub = CHUNK / f;
							src.set((cx % f) * sub, (cy % f) * sub, (cx % f + 1) * sub, (cy % f + 1) * sub);
							rect.set(sx0, sy0, sx1, sy1);
							c.drawBitmap(pb, src, rect, bmpPaint);
							break;
						}
						continue;
					}
					rect.set(sx0, sy0, sx1, sy1);
					c.drawBitmap(b, null, rect, bmpPaint);
				}
			}
			evict(visible);

			// Rings and objects
			c.save();
			c.scale(zoom, zoom);
			c.translate(-camX, -camY);
			float vx0 = camX - 160, vy0 = camY - 160, vx1 = camX + vw / zoom + 160, vy1 = camY + vh / zoom + 160;
			sprPaint.setFilterBitmap(zoom < 1f);
			Stamp ring = stamps.get(ringStamp);
			paint.setTextSize(13 / zoom);
			if (Boolean.TRUE.equals(show.get("rings")))
			{
				paint.setStyle(Paint.Style.FILL);
				paint.setColor(GROUP_COLORS[0]);
				for (int i = 0; i + 1 < rings.length; i += 2)
				{
					int x = rings[i], y = rings[i + 1];
					if (x < vx0 || x > vx1 || y < vy0 || y > vy1) continue;
					if (ring != null && zoom >= 0.12f) c.drawBitmap(ring.bmp, x + ring.ox, y + ring.oy, sprPaint);
					else c.drawRect(x - 3 / zoom, y - 3 / zoom, x + 3 / zoom, y + 3 / zoom, paint);
				}
			}
			for (Obj o : objects)
			{
				if (!Boolean.TRUE.equals(show.get(o.group))) continue;
				if (o.x < vx0 || o.x > vx1 || o.y < vy0 || o.y > vy1) continue;
				if (o.group.equals("giantrings"))
				{
					// The way into the special stages: a big ring that stays findable at any zoom
					float k = Math.max(3f, 0.7f / zoom);
					if (ring != null)
					{
						rect.set(o.x - ring.w * k / 2, o.y - ring.h * k / 2, o.x + ring.w * k / 2, o.y + ring.h * k / 2);
						c.drawBitmap(ring.bmp, null, rect, sprPaint);
					}
					paint.setStyle(Paint.Style.STROKE);
					paint.setStrokeWidth(3 / zoom);
					paint.setColor(o.color);
					c.drawCircle(o.x, o.y, Math.max(30, 14 / zoom), paint);
					if (zoom >= 0.15f) label(c, o, "Giant ring", o.color);
					continue;
				}
				Stamp st = o.stamp >= 0 ? stamps.get(o.stamp) : null;
				if (st != null && zoom >= 0.12f)
					c.drawBitmap(st.bmp, o.x + st.ox, o.y + st.oy, sprPaint);
				else
				{
					paint.setStyle(Paint.Style.FILL);
					paint.setColor(o.color);
					c.drawCircle(o.x, o.y, (o.group.equals("gimmicks") || o.group.equals("logic") ? 3 : 4.5f) / zoom, paint);
				}
				if (o.group.equals("checkpoints"))
				{
					paint.setStyle(Paint.Style.STROKE);
					paint.setStrokeWidth(2.5f / zoom);
					paint.setColor(o.color);
					c.drawCircle(o.x, o.y - 8, Math.max(22, 8 / zoom), paint);
					if (zoom >= 0.3f) label(c, o, "Starpost", o.color);
				}
				else if (o.group.equals("bosses") && zoom >= 0.15f)
					label(c, o, o.name, o.color);
			}

			// Player: pulsing ring, then the player as the game drew him when the map opened
			if (playerOk)
			{
				float pulse = (SystemClock.uptimeMillis() % 1200) / 1200f;
				float r = Math.max(22, 18 / zoom) * (1 + pulse * 0.6f);
				paint.setStyle(Paint.Style.STROKE);
				paint.setStrokeWidth(3 / zoom);
				paint.setColor(Color.argb((int) (255 * (1 - pulse)), 255, 220, 80));
				c.drawCircle(playerX, playerY, r, paint);
				Stamp ps = stamps.get(playerStamp);
				if (ps != null)
				{
					float k = Math.max(1f, 0.5f / zoom);		// Stays visible zoomed far out
					rect.set(playerX + ps.ox * k, playerY + ps.oy * k, playerX + (ps.ox + ps.w) * k, playerY + (ps.oy + ps.h) * k);
					sprPaint.setFilterBitmap(false);
					c.drawBitmap(ps.bmp, null, rect, sprPaint);
				}
				else
				{
					paint.setStyle(Paint.Style.FILL);
					paint.setColor(Color.rgb(255, 80, 80));
					float a = 12 / zoom, dir = playerDir != 0 ? -1 : 1;
					arrow.reset();
					arrow.moveTo(playerX + dir * a, playerY);
					arrow.lineTo(playerX - dir * a * 0.7f, playerY - a * 0.8f);
					arrow.lineTo(playerX - dir * a * 0.3f, playerY);
					arrow.lineTo(playerX - dir * a * 0.7f, playerY + a * 0.8f);
					arrow.close();
					c.drawPath(arrow, paint);
				}
			}
			c.restore();
			postInvalidateOnAnimation();		// Keeps the marker pulsing and the fling going
		}

		private void label(Canvas c, Obj o, String text, int color)
		{
			paint.setStyle(Paint.Style.STROKE);
			paint.setStrokeWidth(3 / zoom);
			paint.setColor(Color.argb(220, 0, 0, 0));
			c.drawText(text, o.x + 16 / zoom, o.y - 18 / zoom, paint);
			paint.setStyle(Paint.Style.FILL);
			paint.setColor(color);
			c.drawText(text, o.x + 16 / zoom, o.y - 18 / zoom, paint);
		}
	}
}

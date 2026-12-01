// SPDX-License-Identifier: MIT
// sonic123: touch controls for the portrait layout, drawn in the area below the game (not on top of it).
// D-pad on the left, A / B on the right, pause (Start) at the top right, screen orientation setting at the
// top left, fast-forward, zoom (Sonic123FeatureButtons) and the level map (#10) between them. Presses are sent to the game as key events (arrows, A, S, Enter), which A.I.R. maps by default.
package org.eukaryot.sonic3air;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import org.libsdl.app.SDLActivity;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class Sonic123TouchControls extends View
{
	public interface Listener
	{
		void onSettingsPressed();
	}

	// Same look as the S1/S2 portrait pad (android/.../TouchControlsView.java): dark background, translucent
	// white controls, blue when pressed
	private static final int BG_COLOR = 0xFF12131C;
	private static final int FILL = 0x2EFFFFFF;
	private static final int FILL_PRESSED = 0xE650A0FF;
	private static final int STROKE = 0x59FFFFFF;
	private static final int TEXT = 0xB3FFFFFF;

	private enum Control { NONE, DPAD, A, B, PAUSE, SETTINGS, FF, ZOOM, MAP }

	private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint mStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint mText = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Listener mListener;

	// Layout (pixels), computed in onSizeChanged
	private float mDpadX, mDpadY, mDpadR;
	private float mAX, mAY, mBX, mBY, mBtnR;
	private float mPauseX, mPauseY, mPauseR;
	private final RectF mSettingsRect = new RectF();
	private final RectF mFfRect = new RectF();		// sonic123 #6: fast-forward (hold; long-press latches)
	private final RectF mZoomRect = new RectF();	// sonic123 #7: next zoom level
	private final RectF mMapRect = new RectF();		// sonic123 #10: level map
	private Runnable mMapListener = null;
	private boolean mMapAvailable = false;
	private final Sonic123FeatureButtons.FastForward mFastForward = new Sonic123FeatureButtons.FastForward(this);

	// Per pointer: which control it started on, and for the d-pad its current direction keys
	private final Map<Integer, Control> mPointerControl = new HashMap<>();
	private final Map<Integer, float[]> mPointerPos = new HashMap<>();
	private final Set<Integer> mPressedKeys = new HashSet<>();

	public Sonic123TouchControls(Context context, Listener listener)
	{
		super(context);
		mListener = listener;
		mStroke.setStyle(Paint.Style.STROKE);
		mText.setTextAlign(Paint.Align.CENTER);
		mText.setFakeBoldText(true);
		setHapticFeedbackEnabled(true);
	}

	public void setMapListener(Runnable listener)	{ mMapListener = listener; }

	// The MAP pill is dimmed outside of levels; check now and then while shown
	private final Runnable mAvailabilityCheck = new Runnable()
	{
		@Override public void run()
		{
			final boolean available = Sonic123MapView.isAvailable();
			if (available != mMapAvailable)
			{
				mMapAvailable = available;
				invalidate();
			}
			postDelayed(this, 500);
		}
	};

	@Override
	protected void onAttachedToWindow()
	{
		super.onAttachedToWindow();
		post(mAvailabilityCheck);
	}

	@Override
	protected void onDetachedFromWindow()
	{
		removeCallbacks(mAvailabilityCheck);
		super.onDetachedFromWindow();
	}

	@Override
	protected void onSizeChanged(int w, int h, int oldw, int oldh)
	{
		final float density = getResources().getDisplayMetrics().density;
		final float topBar = 56 * density;
		final float areaTop = Math.min(topBar, h * 0.18f);
		final float areaH = h - areaTop;
		final float cy = areaTop + areaH * 0.56f;	// A bit below the middle, easier to reach with thumbs

		mDpadR = Math.min(w * 0.20f, areaH * 0.40f);
		mDpadX = w * 0.06f + mDpadR;
		mDpadY = cy;

		mBtnR = mDpadR * 0.55f;
		mAX = w - w * 0.06f - mBtnR;
		mAY = cy - mBtnR * 0.6f;
		// B sits down-left of A, but never closer to the d-pad than a small gap
		mBX = Math.max(mAX - mBtnR * 2.3f, mDpadX + mDpadR + mBtnR * 1.1f);
		mBY = cy + mBtnR * 0.8f;

		final float pillH = Math.min(36 * density, areaTop * 0.7f);
		final float pillW = pillH * 2.6f;
		final float margin = 12 * density;
		mPauseR = pillH * 0.6f;
		mPauseX = w - margin - mPauseR;
		mPauseY = margin + pillH / 2;
		mSettingsRect.set(margin, margin, margin + pillW, margin + pillH);

		// FF, ZOOM and MAP centred in the space between SCREEN and pause
		final float gap = 8 * density;
		final float spaceL = mSettingsRect.right + gap, spaceR = mPauseX - mPauseR - gap;
		final float featW = Math.min(pillW, (spaceR - spaceL - 2 * gap) / 3);
		final float featL = (spaceL + spaceR) / 2 - 1.5f * featW - gap;
		mFfRect.set(featL, margin, featL + featW, margin + pillH);
		mZoomRect.set(featL + featW + gap, margin, featL + 2 * featW + gap, margin + pillH);
		mMapRect.set(featL + 2 * (featW + gap), margin, featL + 3 * featW + 2 * gap, margin + pillH);

		mStroke.setStrokeWidth(Math.max(2f, 1.5f * density));
	}

	@Override
	protected void onDraw(Canvas canvas)
	{
		canvas.drawColor(BG_COLOR);

		// D-pad: base circle, highlighted wedge per pressed direction
		mFill.setColor(FILL);
		canvas.drawCircle(mDpadX, mDpadY, mDpadR, mFill);
		mStroke.setColor(STROKE);
		canvas.drawCircle(mDpadX, mDpadY, mDpadR, mStroke);
		drawDpadArrow(canvas, 0, -1, mPressedKeys.contains(KeyEvent.KEYCODE_DPAD_UP));
		drawDpadArrow(canvas, 0, 1, mPressedKeys.contains(KeyEvent.KEYCODE_DPAD_DOWN));
		drawDpadArrow(canvas, -1, 0, mPressedKeys.contains(KeyEvent.KEYCODE_DPAD_LEFT));
		drawDpadArrow(canvas, 1, 0, mPressedKeys.contains(KeyEvent.KEYCODE_DPAD_RIGHT));

		drawButton(canvas, mAX, mAY, mBtnR, "A", mPressedKeys.contains(KeyEvent.KEYCODE_A));
		drawButton(canvas, mBX, mBY, mBtnR, "B", mPressedKeys.contains(KeyEvent.KEYCODE_S));

		drawButton(canvas, mPauseX, mPauseY, mPauseR, "II", mPressedKeys.contains(KeyEvent.KEYCODE_ENTER));
		drawPill(canvas, mSettingsRect, "SCREEN", mPointerControl.containsValue(Control.SETTINGS));
		drawPill(canvas, mFfRect, mFastForward.label(), mFastForward.isLit());
		drawPill(canvas, mZoomRect, Sonic123FeatureButtons.zoomLabel(), mPointerControl.containsValue(Control.ZOOM));
		final int alpha = mText.getAlpha();
		drawPill(canvas, mMapRect, "MAP", mPointerControl.containsValue(Control.MAP), mMapAvailable ? 0xff : 0x50);
		mText.setAlpha(alpha);
	}

	private void drawDpadArrow(Canvas canvas, int dx, int dy, boolean pressed)
	{
		final float cx = mDpadX + dx * mDpadR * 0.58f;
		final float cy = mDpadY + dy * mDpadR * 0.58f;
		final float r = mDpadR * 0.30f;
		mFill.setColor(pressed ? FILL_PRESSED : FILL);
		canvas.drawCircle(cx, cy, r, mFill);
		// Small triangle pointing outwards
		final float s = r * 0.45f;
		android.graphics.Path p = new android.graphics.Path();
		p.moveTo(cx + dx * s, cy + dy * s);
		p.lineTo(cx - dx * s * 0.6f + dy * s, cy - dy * s * 0.6f + dx * s);
		p.lineTo(cx - dx * s * 0.6f - dy * s, cy - dy * s * 0.6f - dx * s);
		p.close();
		mFill.setColor(TEXT);
		canvas.drawPath(p, mFill);
	}

	private void drawButton(Canvas canvas, float x, float y, float r, String label, boolean pressed)
	{
		mFill.setColor(pressed ? FILL_PRESSED : FILL);
		canvas.drawCircle(x, y, r, mFill);
		mStroke.setColor(STROKE);
		canvas.drawCircle(x, y, r, mStroke);
		mText.setColor(TEXT);
		mText.setTextSize(r * 0.8f);
		canvas.drawText(label, x, y - (mText.descent() + mText.ascent()) / 2, mText);
	}

	private void drawPill(Canvas canvas, RectF rect, String label, boolean pressed)
	{
		drawPill(canvas, rect, label, pressed, 0xff);
	}

	private void drawPill(Canvas canvas, RectF rect, String label, boolean pressed, int alpha)
	{
		final float rr = rect.height() / 2;
		mFill.setColor(pressed ? FILL_PRESSED : FILL);
		if (alpha < 0xff) mFill.setAlpha(Math.min(mFill.getAlpha(), alpha / 4));
		canvas.drawRoundRect(rect, rr, rr, mFill);
		mStroke.setColor(STROKE);
		if (alpha < 0xff) mStroke.setAlpha(alpha / 3);
		canvas.drawRoundRect(rect, rr, rr, mStroke);
		mText.setColor(TEXT);
		if (alpha < 0xff) mText.setAlpha(alpha);
		mText.setTextSize(rect.height() * 0.38f);
		canvas.drawText(label, rect.centerX(), rect.centerY() - (mText.descent() + mText.ascent()) / 2, mText);
	}

	private Control hitTest(float x, float y)
	{
		if (dist(x, y, mPauseX, mPauseY) < mPauseR * 1.6f) return Control.PAUSE;
		if (mSettingsRect.contains(x, y)) return Control.SETTINGS;
		if (mFfRect.contains(x, y)) return Control.FF;
		if (mZoomRect.contains(x, y)) return Control.ZOOM;
		if (mMapRect.contains(x, y)) return Control.MAP;
		if (dist(x, y, mDpadX, mDpadY) < mDpadR * 1.25f) return Control.DPAD;
		final float dA = dist(x, y, mAX, mAY), dB = dist(x, y, mBX, mBY);
		if (Math.min(dA, dB) < mBtnR * 1.4f) return (dA <= dB) ? Control.A : Control.B;
		return Control.NONE;
	}

	private static float dist(float x0, float y0, float x1, float y1)
	{
		return (float)Math.hypot(x0 - x1, y0 - y1);
	}

	@Override
	public boolean onTouchEvent(MotionEvent ev)
	{
		final int action = ev.getActionMasked();
		final int index = ev.getActionIndex();
		switch (action)
		{
			case MotionEvent.ACTION_DOWN:
			case MotionEvent.ACTION_POINTER_DOWN:
			{
				final int id = ev.getPointerId(index);
				final Control c = hitTest(ev.getX(index), ev.getY(index));
				mPointerControl.put(id, c);
				if (c == Control.FF) mFastForward.down();
				else if (c == Control.ZOOM) Sonic123FeatureButtons.cycleZoom(this);
				mPointerPos.put(id, new float[] { ev.getX(index), ev.getY(index) });
				break;
			}
			case MotionEvent.ACTION_MOVE:
				for (int i = 0; i < ev.getPointerCount(); ++i)
				{
					final int id = ev.getPointerId(i);
					mPointerPos.put(id, new float[] { ev.getX(i), ev.getY(i) });
					// Sliding between the face buttons switches buttons; the d-pad keeps its pointer
					final Control c = mPointerControl.get(id);
					if (c == Control.A || c == Control.B || c == Control.NONE)
					{
						final Control now = hitTest(ev.getX(i), ev.getY(i));
						if (now == Control.A || now == Control.B)
							mPointerControl.put(id, now);
					}
				}
				break;
			case MotionEvent.ACTION_UP:
			case MotionEvent.ACTION_POINTER_UP:
			{
				final int id = ev.getPointerId(index);
				if (mPointerControl.get(id) == Control.SETTINGS && mSettingsRect.contains(ev.getX(index), ev.getY(index)) && mListener != null)
					mListener.onSettingsPressed();
				if (mPointerControl.get(id) == Control.FF)
					mFastForward.up();
				if (mPointerControl.get(id) == Control.MAP && mMapRect.contains(ev.getX(index), ev.getY(index)) && mMapListener != null && mMapAvailable)
				{
					performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
					post(mMapListener);
				}
				mPointerControl.remove(id);
				mPointerPos.remove(id);
				break;
			}
			case MotionEvent.ACTION_CANCEL:
				if (mPointerControl.containsValue(Control.FF))
					mFastForward.cancel();
				mPointerControl.clear();
				mPointerPos.clear();
				break;
		}
		updateKeys();
		return true;
	}

	private void updateKeys()
	{
		Set<Integer> keys = new HashSet<>();
		for (Map.Entry<Integer, Control> e : mPointerControl.entrySet())
		{
			switch (e.getValue())
			{
				case A:		keys.add(KeyEvent.KEYCODE_A);		break;
				case B:		keys.add(KeyEvent.KEYCODE_S);		break;
				case PAUSE:	keys.add(KeyEvent.KEYCODE_ENTER);	break;
				case DPAD:
				{
					final float[] p = mPointerPos.get(e.getKey());
					if (p == null) break;
					final float dx = p[0] - mDpadX, dy = p[1] - mDpadY;
					if (Math.hypot(dx, dy) < mDpadR * 0.22f) break;	// Dead zone
					// 8-way: each axis is pressed when the angle is within 67.5 degrees of it
					final double angle = Math.toDegrees(Math.atan2(dy, dx));	// 0 = right, 90 = down
					if (Math.abs(angleDiff(angle, 0)) < 67.5)	keys.add(KeyEvent.KEYCODE_DPAD_RIGHT);
					if (Math.abs(angleDiff(angle, 180)) < 67.5)	keys.add(KeyEvent.KEYCODE_DPAD_LEFT);
					if (Math.abs(angleDiff(angle, 90)) < 67.5)	keys.add(KeyEvent.KEYCODE_DPAD_DOWN);
					if (Math.abs(angleDiff(angle, -90)) < 67.5)	keys.add(KeyEvent.KEYCODE_DPAD_UP);
					break;
				}
				default:
					break;
			}
		}

		boolean newPress = false;
		for (int key : mPressedKeys)
			if (!keys.contains(key))
				SDLActivity.onNativeKeyUp(key);
		for (int key : keys)
		{
			if (!mPressedKeys.contains(key))
			{
				SDLActivity.onNativeKeyDown(key);
				newPress = true;
			}
		}
		if (newPress)
			performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
		mPressedKeys.clear();
		mPressedKeys.addAll(keys);
		invalidate();
	}

	private static double angleDiff(double a, double b)
	{
		double d = (a - b) % 360.0;
		if (d > 180) d -= 360;
		if (d < -180) d += 360;
		return d;
	}

	// Release everything, e.g. when the controls get hidden
	public void releaseAll()
	{
		if (mPointerControl.containsValue(Control.FF))
			mFastForward.cancel();
		mPointerControl.clear();
		mPointerPos.clear();
		updateKeys();
	}
}

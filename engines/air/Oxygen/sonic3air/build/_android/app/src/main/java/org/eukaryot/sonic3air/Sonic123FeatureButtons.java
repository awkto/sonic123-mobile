// SPDX-License-Identifier: MIT
// sonic123: on-screen fast-forward and zoom buttons (#6 #7).
//
//  - FF: fast-forward while held. Holding it for LATCH_MS (a long haptic tick confirms) latches it on, so it
//    keeps running after release ("FF ON"); a tap while it is on turns it off again.
//  - ZOOM: next zoom level (0 -> 1 -> 2 -> 0).
//
// The press logic is shared by the portrait pad (Sonic123TouchControls, top bar) and the small landscape
// overlay (the View in this file, two pills at the top centre of the game). Engine calls go through
// Sonic123Native (thread-safe, applied on the next game frame).
package org.eukaryot.sonic3air;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

public class Sonic123FeatureButtons extends View
{
	public static final long LATCH_MS = 600;

	// Press logic for the FF button, shared by both layouts
	public static final class FastForward
	{
		private final View mView;
		private final Handler mHandler = new Handler(Looper.getMainLooper());
		private boolean mDown = false;
		private boolean mJustLatched = false;		// Latched during this press, until the engine reports it
		private boolean mToggledOnDown = false;
		private final Runnable mLatch = new Runnable()
		{
			@Override public void run()
			{
				if (!mDown)
					return;
				mJustLatched = true;
				Sonic123Native.toggleFastForward();
				mView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
				mView.invalidate();
			}
		};

		public FastForward(View view)	{ mView = view; }

		// Toggled on in the engine (by this button, Shift+F or the gamepad L button)
		private static boolean engineToggled()
		{
			try { return (Sonic123Native.getState() & 0x02) != 0; } catch (UnsatisfiedLinkError e) { return false; }
		}

		public void down()
		{
			if (mDown)
				return;
			mDown = true;
			mJustLatched = false;
			mToggledOnDown = engineToggled();
			mView.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
			if (mToggledOnDown)
				return;		// Releasing turns it off
			Sonic123Native.setFastForwardHeld(true);
			mHandler.postDelayed(mLatch, LATCH_MS);
		}

		public void up()
		{
			if (!mDown)
				return;
			mDown = false;
			mHandler.removeCallbacks(mLatch);
			Sonic123Native.setFastForwardHeld(false);
			if (mToggledOnDown)
				Sonic123Native.toggleFastForward();
			mJustLatched = false;
			mView.postDelayed(mView::invalidate, 100);
		}

		public void cancel()
		{
			mDown = false;
			mJustLatched = false;
			mHandler.removeCallbacks(mLatch);
			Sonic123Native.setFastForwardHeld(false);
		}

		public boolean isLit()			{ return mDown || mJustLatched || engineToggled(); }
		public String label()			{ return (mJustLatched || (engineToggled() && !mDown)) ? "FF ON" : "FF"; }
	}

	public static void cycleZoom(View view)
	{
		Sonic123Native.cycleZoom();
		view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
		// The engine applies it on its next frame; redraw a moment later to show the new level
		view.postDelayed(view::invalidate, 100);
	}

	public static String zoomLabel()
	{
		int zoom = 0;
		try { zoom = Sonic123Native.getZoomLevel(); } catch (UnsatisfiedLinkError e) { /* library not loaded */ }
		return "ZOOM " + zoom;
	}


	// Landscape overlay: two small pills at the top centre, translucent like A.I.R.'s own touch buttons
	private static final int FILL = 0x33FFFFFF;
	private static final int FILL_PRESSED = 0xC050A0FF;
	private static final int STROKE = 0x55FFFFFF;
	private static final int TEXT = 0xB0FFFFFF;

	private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint mStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint mText = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final RectF mFfRect = new RectF();
	private final RectF mZoomRect = new RectF();
	private final FastForward mFastForward = new FastForward(this);
	private int mFfPointer = -1;
	private boolean mZoomDown = false;

	public Sonic123FeatureButtons(Context context)
	{
		super(context);
		mStroke.setStyle(Paint.Style.STROKE);
		mText.setTextAlign(Paint.Align.CENTER);
		mText.setFakeBoldText(true);
		setHapticFeedbackEnabled(true);
	}

	// Preferred size of this overlay in pixels (two pills side by side plus margins)
	public static int preferredWidth(Context c)		{ return Math.round(2 * 76 * c.getResources().getDisplayMetrics().density + 30 * c.getResources().getDisplayMetrics().density); }
	public static int preferredHeight(Context c)	{ return Math.round(44 * c.getResources().getDisplayMetrics().density); }

	@Override
	protected void onSizeChanged(int w, int h, int oldw, int oldh)
	{
		final float density = getResources().getDisplayMetrics().density;
		final float m = 6 * density, gap = 10 * density;
		final float pillW = (w - 2 * m - gap) / 2, pillH = h - 2 * m;
		mFfRect.set(m, m, m + pillW, m + pillH);
		mZoomRect.set(m + pillW + gap, m, w - m, m + pillH);
		mStroke.setStrokeWidth(Math.max(2f, 1.5f * density));
	}

	@Override
	protected void onDraw(Canvas canvas)
	{
		drawPill(canvas, mFfRect, mFastForward.label(), mFastForward.isLit());
		drawPill(canvas, mZoomRect, zoomLabel(), mZoomDown);
	}

	private void drawPill(Canvas canvas, RectF rect, String label, boolean pressed)
	{
		final float rr = rect.height() / 2;
		mFill.setColor(pressed ? FILL_PRESSED : FILL);
		canvas.drawRoundRect(rect, rr, rr, mFill);
		mStroke.setColor(STROKE);
		canvas.drawRoundRect(rect, rr, rr, mStroke);
		mText.setColor(TEXT);
		mText.setTextSize(rect.height() * 0.42f);
		canvas.drawText(label, rect.centerX(), rect.centerY() - (mText.descent() + mText.ascent()) / 2, mText);
	}

	@Override
	public boolean onTouchEvent(MotionEvent ev)
	{
		final int action = ev.getActionMasked();
		final int index = ev.getActionIndex();
		final int id = ev.getPointerId(index);
		final float x = ev.getX(index), y = ev.getY(index);
		switch (action)
		{
			case MotionEvent.ACTION_DOWN:
			case MotionEvent.ACTION_POINTER_DOWN:
				if (mFfRect.contains(x, y) && mFfPointer < 0)
				{
					mFfPointer = id;
					mFastForward.down();
				}
				else if (mZoomRect.contains(x, y))
				{
					mZoomDown = true;
					cycleZoom(this);
				}
				break;
			case MotionEvent.ACTION_UP:
			case MotionEvent.ACTION_POINTER_UP:
				if (id == mFfPointer)
				{
					mFfPointer = -1;
					mFastForward.up();
				}
				if (action == MotionEvent.ACTION_UP)
					mZoomDown = false;
				break;
			case MotionEvent.ACTION_CANCEL:
				mFfPointer = -1;
				mFastForward.cancel();
				mZoomDown = false;
				break;
		}
		invalidate();
		return true;
	}

	public void releaseAll()
	{
		mFfPointer = -1;
		mFastForward.cancel();
		mZoomDown = false;
		invalidate();
	}
}

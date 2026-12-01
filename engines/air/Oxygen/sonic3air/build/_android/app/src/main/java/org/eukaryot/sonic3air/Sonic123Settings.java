// SPDX-License-Identifier: MIT
// sonic123: app-side settings (screen orientation), stored in SharedPreferences.
package org.eukaryot.sonic3air;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.ActivityInfo;

public final class Sonic123Settings
{
	public static final int ORIENTATION_AUTO = 0;		// Follow the device rotation (sensor)
	public static final int ORIENTATION_PORTRAIT = 1;
	public static final int ORIENTATION_LANDSCAPE = 2;

	private static final String PREFS = "sonic123";
	private static final String KEY_ORIENTATION = "orientation";
	private static final String[] ORIENTATION_NAMES = { "Rotate with the device", "Portrait", "Landscape" };

	private Sonic123Settings() {}

	public static int getOrientation(Context context)
	{
		return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_ORIENTATION, ORIENTATION_AUTO);
	}

	public static void setOrientation(Context context, int value)
	{
		context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_ORIENTATION, value).apply();
	}

	// Value for Activity.setRequestedOrientation.
	// Portrait uses USER_PORTRAIT, not PORTRAIT: SDLSurface treats a wide surface under (SENSOR_)PORTRAIT as
	// "not ready yet", and in our portrait layout the game surface is the wide 16:9 band at the top.
	public static int requestedOrientation(Context context)
	{
		switch (getOrientation(context))
		{
			case ORIENTATION_PORTRAIT:	return ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT;
			case ORIENTATION_LANDSCAPE:	return ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
			default:					return ActivityInfo.SCREEN_ORIENTATION_SENSOR;
		}
	}

	public static void showOrientationDialog(final Activity activity, final Runnable onChanged)
	{
		showOrientationDialog(activity, onChanged, null);
	}

	// onClosed runs when the dialog goes away, whether something was chosen or not
	public static void showOrientationDialog(final Activity activity, final Runnable onChanged, final Runnable onClosed)
	{
		new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
			.setTitle("Screen orientation")
			.setSingleChoiceItems(ORIENTATION_NAMES, getOrientation(activity), (dialog, which) -> {
				setOrientation(activity, which);
				dialog.dismiss();
				if (onChanged != null)
					onChanged.run();
			})
			.setNegativeButton("Cancel", null)
			.setOnDismissListener(dialog -> { if (onClosed != null) onClosed.run(); })
			.show();
	}
}

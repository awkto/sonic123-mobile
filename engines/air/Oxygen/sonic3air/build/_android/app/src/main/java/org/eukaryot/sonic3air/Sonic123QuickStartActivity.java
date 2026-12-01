// SPDX-License-Identifier: MIT
// sonic123: "Quick start" launcher entry. Pick a zone/act and character, then GameActivity starts
// straight into that level (intent extras "stage" / "char", see GameActivity.getArguments).
package org.eukaryot.sonic3air;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.Toast;

public class Sonic123QuickStartActivity extends Activity
{
	private static final String[][] ZONES = {
		{ "aiz", "Angel Island" }, { "hcz", "Hydrocity" }, { "mgz", "Marble Garden" }, { "cnz", "Carnival Night" },
		{ "fbz", "Flying Battery" }, { "icz", "IceCap" }, { "lbz", "Launch Base" }, { "mhz", "Mushroom Hill" },
		{ "soz", "Sandopolis" }, { "lrz", "Lava Reef" }, { "ssz", "Sky Sanctuary" }, { "dez", "Death Egg" }, { "ddz", "The Doomsday" } };
	private static final String[][] CHARS = {
		{ "sonictails", "Sonic & Tails" }, { "sonic", "Sonic" }, { "tails", "Tails" }, { "knuckles", "Knuckles" }, { "knucklestails", "Knuckles & Tails" } };

	@Override
	protected void onCreate(Bundle savedInstanceState)
	{
		super.onCreate(savedInstanceState);

		if (GameActivity.instance != null)
		{
			// The engine starts its level only when it launches, so quick start needs the game closed first;
			// the screen orientation can still be changed (applied when the game comes back)
			Toast.makeText(this, "Game is running: quick start needs it closed first", Toast.LENGTH_LONG).show();
			Sonic123Settings.showOrientationDialog(this, null, this::finish);
			return;
		}

		final java.util.ArrayList<String> stageIds = new java.util.ArrayList<>();
		final java.util.ArrayList<String> stageNames = new java.util.ArrayList<>();
		for (String[] zone : ZONES)
		{
			for (int act = 1; act <= 2; ++act)
			{
				if (act == 2 && (zone[0].equals("ssz") || zone[0].equals("ddz")))
					continue;
				stageIds.add(zone[0] + act);
				stageNames.add(zone[1] + " " + act);
			}
		}
		final String[] charNames = new String[CHARS.length];
		for (int i = 0; i < CHARS.length; ++i)
			charNames[i] = CHARS[i][1];

		final SharedPreferences prefs = getSharedPreferences("sonic123_quickstart", MODE_PRIVATE);
		final Spinner stageSpinner = new Spinner(this);
		ArrayAdapter<String> stageAdapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, stageNames);
		stageAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
		stageSpinner.setAdapter(stageAdapter);
		stageSpinner.setSelection(Math.max(0, Math.min(prefs.getInt("stage", 0), stageNames.size() - 1)));
		final Spinner charSpinner = new Spinner(this);
		ArrayAdapter<String> charAdapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, charNames);
		charAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
		charSpinner.setAdapter(charAdapter);
		charSpinner.setSelection(Math.max(0, Math.min(prefs.getInt("char", 0), charNames.length - 1)));

		LinearLayout layout = new LinearLayout(this);
		layout.setOrientation(LinearLayout.VERTICAL);
		final int pad = (int)(16 * getResources().getDisplayMetrics().density);
		layout.setPadding(pad, pad / 2, pad, 0);
		layout.addView(stageSpinner);
		layout.addView(charSpinner);

		new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
			.setTitle("Quick start")
			.setView(layout)
			.setPositiveButton("Start", (dialog, which) -> {
				prefs.edit().putInt("stage", stageSpinner.getSelectedItemPosition()).putInt("char", charSpinner.getSelectedItemPosition()).apply();
				Intent intent = new Intent(this, GameActivity.class);
				intent.putExtra("stage", stageIds.get(stageSpinner.getSelectedItemPosition()));
				intent.putExtra("char", CHARS[charSpinner.getSelectedItemPosition()][0]);
				startActivity(intent);
				finish();
			})
			.setNegativeButton("Cancel", (dialog, which) -> finish())
			.setNeutralButton("Screen", (dialog, which) -> Sonic123Settings.showOrientationDialog(this, null, this::finish))
			.setOnCancelListener(dialog -> finish())
			.show();
	}
}

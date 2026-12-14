// SPDX-License-Identifier: MIT
package dev.awkto.sonic3;

import android.content.ComponentName;
import android.content.Context;

import java.io.File;

import dev.awkto.sonic123.sk.MenuEnv;

/**
 * What the Sonic &amp; Knuckles pause page and picture extractor (games/sk) need while the add-on is on: the app's ROM and a picture folder of
 * their own. Only the pause page and the art are used (the S&amp;K menu itself is part of the S3&amp;K one), so the launcher parts are unused.
 */
final class SkEnv implements MenuEnv {
    private final Env base = new Env();

    @Override public File rom(Context c) { return base.rom(c); }

    @Override public File artDir(Context c) { return new File(c.getFilesDir(), "art-sk"); }

    @Override public String prefsName() { return "sk"; }

    @Override public ComponentName launcher(Context c) { return Addon.menu(c); }

    @Override public SlotAdapter slotAdapter() { return IDENTITY; }

    @Override public String appLabel() { return "Sonic 3"; }

    @Override public String sourceUrl() { return BuildConfig.SOURCE_URL; }
}

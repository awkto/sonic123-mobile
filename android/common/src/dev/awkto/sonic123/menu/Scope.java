// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import android.content.Context;
import android.content.ContextWrapper;

import java.io.File;

/**
 * Which folders the save code (Slots) reads and writes: the app's own (Sonic Classics' cards) or a launcher's own
 * (files/launchers/&lt;scope&gt;/, see ScopePaths). A launcher's menu activity wraps its base context ({@link #wrap}); the game
 * process of a launcher's game sets the process scope from the launch intent (GameMenuHost.EXTRA_SCOPE, {@link #setProcess}).
 * Only the save paths follow the scope: the imported game data, the menu art, the ROM and the engines' own files stay where they are.
 */
public final class Scope extends ContextWrapper {
    private static volatile String process;
    private final String name;

    private Scope(Context base, String name) {
        super(base);
        this.name = name;
    }

    public static Context wrap(Context base, String scope) {
        return ScopePaths.valid(scope) ? new Scope(base, scope) : base;
    }

    /** the game process: the scope of the running launch, null for a Classics card (set on every launch) */
    public static void setProcess(String scope) {
        process = ScopePaths.valid(scope) ? scope : null;
    }

    /** the game process notes its launch scope (files/RUN_FILE: the launcher's name, "" for a Classics card) for the card's resume check */
    public static void markRun(Context c, String scope) {
        try {
            java.nio.file.Files.write(new File(c.getFilesDir(), ScopePaths.RUN_FILE).toPath(),
                    ScopePaths.runScope(scope).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    /** the scope the running (or last) game process was launched with, "" = a Classics card, null = unknown */
    public static String runMarker(Context c) {
        try {
            return new String(java.nio.file.Files.readAllBytes(new File(c.getFilesDir(), ScopePaths.RUN_FILE).toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    /** the scope the context belongs to, null = the app's own */
    public static String of(Context c) {
        Context x = c;
        for (int n = 0; n < 8 && x != null; n++) {
            if (x instanceof Scope) return ((Scope) x).name;
            if (!(x instanceof ContextWrapper)) break;
            Context b = ((ContextWrapper) x).getBaseContext();
            if (b == x) break;
            x = b;
        }
        return process;
    }

    public static File files(Context c) {
        return ScopePaths.dir(c.getFilesDir(), of(c));
    }

    /** the external files dir (A.I.R.'s app data), or the internal one without external storage */
    public static File ext(Context c) {
        File e = c.getExternalFilesDir(null);
        return ScopePaths.dir(e != null ? e : c.getFilesDir(), of(c));
    }
}

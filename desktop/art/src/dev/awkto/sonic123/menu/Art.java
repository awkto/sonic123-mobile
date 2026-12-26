// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import java.io.File;

/** Stand-in for the Android app's art cache: every game's folder is the output folder. */
public final class Art {
    private final File out;

    public Art(File out) { this.out = out; }

    public File dir(String sub) { return out; }

    public void forget() {}
}

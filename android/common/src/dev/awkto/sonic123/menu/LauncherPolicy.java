// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

/** Whether a game's app-drawer entry is on: its data is imported and the player has not hidden it. */
public final class LauncherPolicy {
    private LauncherPolicy() {}

    public static boolean enabled(boolean imported, boolean hidden) {
        return imported && !hidden;
    }
}

// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

/**
 * The "Allow zoom out in boss fights" setting (off by default): a zoomed-out picture can break a boss arena or its camera lock, so while a
 * boss fight runs the zoom is held at the default 1x and the zoom button is out of reach, unless the player allowed zoom there. The level
 * the player picked is kept the whole time and comes back after the fight. Pure decisions, shared by every game (the engines apply them).
 */
public final class BossZoom {
    private BossZoom() {}

    /** the zoom is held at 1x now: a boss fight runs and zoom is not allowed in it */
    public static boolean locked(boolean allowInBoss, boolean bossActive) {
        return bossActive && !allowInBoss;
    }

    /** the level to show: the player's level, or 0 (the game's own view) while the zoom is held */
    public static int level(int wanted, boolean allowInBoss, boolean bossActive) {
        return locked(allowInBoss, bossActive) ? 0 : wanted;
    }

    /** the zoom button is shown and usable (false: hidden for the fight) */
    public static boolean buttonVisible(boolean allowInBoss, boolean bossActive) {
        return !locked(allowInBoss, bossActive);
    }
}

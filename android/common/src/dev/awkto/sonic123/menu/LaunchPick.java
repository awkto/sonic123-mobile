// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

/** How a per-launch setting resolves: the launching intent beats the app's static, which beats the default (null = not set). */
final class LaunchPick {
    private LaunchPick() {}

    static <T> T pick(T fromIntent, T fromStatic, T dflt) {
        return fromIntent != null ? fromIntent : fromStatic != null ? fromStatic : dflt;
    }
}

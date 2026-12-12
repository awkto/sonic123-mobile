// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import java.lang.reflect.Method;

/**
 * Engine entry points that other builds of the engines may or may not have yet (the emerald getters, the live spin dash and the
 * live Tails assist of wave 3): looked up by name, never a link error. Every call returns the "unknown" answer when the method
 * or its native library is missing.
 */
public final class Native {
    private Native() {}

    /** a static int getter with no arguments, or -1 */
    public static int getInt(String cls, String method) {
        try {
            Method m = Class.forName(cls).getMethod(method);
            return ((Number) m.invoke(null)).intValue();
        } catch (Throwable t) {
            return -1;
        }
    }

    /** a static void setter with one int argument; false when it is not there */
    public static boolean setInt(String cls, String method, int v) {
        try {
            Class.forName(cls).getMethod(method, int.class).invoke(null, v);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** a static void setter with one boolean argument; false when it is not there */
    public static boolean setBool(String cls, String method, boolean v) {
        try {
            Class.forName(cls).getMethod(method, boolean.class).invoke(null, v);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** the same setter, taking an int (0 / 1) or a boolean, whichever the engine declares */
    public static boolean setFlag(String cls, String method, boolean v) {
        return setBool(cls, method, v) || setInt(cls, method, v ? 1 : 0);
    }
}

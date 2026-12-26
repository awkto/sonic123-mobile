// SPDX-License-Identifier: MIT
package android.util;

/** Stand-in for Android's log: messages go to stderr. */
public final class Log {
    private Log() {}

    public static int i(String tag, String s) { System.err.println(s); return 0; }
    public static int w(String tag, String s) { failed = true; System.err.println("warning: " + s); return 0; }
    public static int w(String tag, String s, Throwable t) { return w(tag, s + ": " + t); }

    /** something was reported as missing or failed */
    public static boolean failed;
}

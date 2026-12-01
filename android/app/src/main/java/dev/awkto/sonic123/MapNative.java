// SPDX-License-Identifier: MIT
package dev.awkto.sonic123;

/**
 * Level map (#10): the engine side, engines/rsdkv4/RSDKv4/S123Map.cpp (JNI names Java_dev_awkto_sonic123_MapNative_*).
 * Call nativePause(true) until it returns true (the engine loop is then parked), then the rest from one worker thread;
 * nativePause(false) resumes. Pixels come back as Android ARGB ints.
 */
final class MapNative {
    private MapNative() {}

    static native boolean nativePause(boolean on);
    static native boolean nativeInStage();                    // a zone is running (not the menus, a special stage or a load)
    static native String nativeOpen();                        // stage, player (+ sidekick), layers, objects (JSON)
    static native String nativeCapture(int first, int count); // object stamps for objects [first, first + count) (JSON)
    static native void nativeStamp(int id, int[] out);
    static native void nativePlayerStamp(int k, int[] out);   // 0 the player, 1 the sidekick
    static native void nativeRender(int layer, int px, int py, int w, int h, int shift, int[] out);
    static native void nativeBackdrop(int camX, int camY, int w, int h, int[] out);
    static native void nativeClose();
}

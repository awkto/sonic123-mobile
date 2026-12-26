// SPDX-License-Identifier: MIT
package android.graphics;

/** Stand-in for Android's Matrix: only the mirroring the extractors use. */
public class Matrix {
    float sx = 1, sy = 1;

    public boolean preScale(float x, float y) { sx *= x; sy *= y; return true; }
}

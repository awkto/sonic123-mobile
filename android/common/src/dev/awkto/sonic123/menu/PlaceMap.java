// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

/** A cartridge's menu slots against the places of the Sonic 3 &amp; Knuckles card (S3kSlots.placesFor): menu slot k is the k-th place. Plain Java (host tests). */
public final class PlaceMap {
    private PlaceMap() {}

    /** the place of a menu slot, -1 when the menu slot has none */
    public static int place(int[] places, int menuSlot) {
        return menuSlot >= 0 && menuSlot < places.length ? places[menuSlot] : -1;
    }

    /** the menu slot of a place, -1 when the menu does not show it */
    public static int menuSlot(int[] places, int place) {
        if (place < 0) return -1;
        for (int i = 0; i < places.length; i++) if (places[i] == place) return i;
        return -1;
    }
}

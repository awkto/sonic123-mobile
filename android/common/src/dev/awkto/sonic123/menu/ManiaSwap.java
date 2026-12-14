// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

/**
 * Whether Sonic Mania's SWAP button shows. The game is the truth: it reports the swap style it plays under (SwapStyles: 0 none,
 * 1 free, 2 Encore) whenever a play setup is applied, whether the setup came from the app's setup word (a Classics slot) or from
 * the game's own menu (a launcher or "Original title and menus", which have no Classics slot record). The slot's record is only
 * the fallback for an engine that does not report it. Plain Java (host tests).
 */
public final class ManiaSwap {
    private ManiaSwap() {}

    public static final int UNKNOWN = -1, NONE = 0, FREE = 1, ENCORE = 2;

    /** the swap style in a setup word (EngineStart.maniaSetup / the game's SAVEGAME_SETUP_SWAP); 0 = no setup word */
    public static int ofWord(int word) {
        return (word & 0xFF000000) == 0x5E000000 ? (word >> 16) & 0xF : NONE;
    }

    /** engineStyle: what the game reports (UNKNOWN when the engine has no report); recordStyle: the slot's "swap" rule id */
    public static boolean show(boolean buddyIn, int engineStyle, String recordStyle) {
        if (!buddyIn) return false;
        if (engineStyle >= 0) return engineStyle != NONE;
        return !"none".equals(recordStyle);
    }
}

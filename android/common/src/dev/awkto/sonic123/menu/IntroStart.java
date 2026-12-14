// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

/**
 * The game's own intro before a game menu (#108): Sonic 3 A.I.R. plays the SEGA logo and the title screen with its music
 * (the remastered soundtrack when it is downloaded, else the original), then hands over to the menu. One tap skips it.
 * Plain Java (host tests): when to play it, the engine arguments and the menu option's key.
 */
public final class IntroStart {
    private IntroStart() {}

    /** the A.I.R. argument value: 2 = the intro and the title, ended before the attract demo (see MenuBridge.h) */
    public static final String AIR_ARG = "-s123intro=2";

    /** the RSDKv4 argument (Sonic 1 / 2): the same, S123Menu.hpp. 1 is Classics' "Play intro" extra (no tap mode) */
    public static final String RSDK_ARG = "s123intro=2";

    /** Sonic CD (TimeFlash): the same argument tells GameMenuHost; the engine's NativeStart for it (S123Cd.cpp) */
    public static final String CD_START = "intro 2";

    /** is this engine argument a launcher intro (the host takes the taps)? */
    public static boolean isTapArg(String arg) {
        return AIR_ARG.equals(arg) || RSDK_ARG.equals(arg);
    }

    /** the menu option "Play intro on start", one per game (hosts that show several game menus share one preference file) */
    public static String prefKey(String game) {
        return "introOnStart." + game;
    }

    /** on unless the player turned it off */
    public static boolean optionOn(Integer stored) {
        return stored == null || stored != 0;
    }

    /**
     * Only a fresh start from the app drawer (category LAUNCHER, no saved state) plays it: never a home-screen shortcut, a game
     * that comes back to the menu, a recreated activity or a game still running in the background.
     */
    public static boolean shouldPlay(boolean fromLauncher, boolean freshStart, boolean optionOn, boolean menuReady, boolean gameRunning) {
        return fromLauncher && freshStart && optionOn && menuReady && !gameRunning;
    }

    /** A.I.R.'s arguments: the game (s3 / sk / s3k), the intro mode and the volume sliders (null = never moved, no argument) */
    public static String[] airArgs(String game, Integer musicPct, Integer sfxPct) {
        EngineStart.Launch l = new EngineStart.Launch();
        l.args.add("-s123game=" + game);
        l.args.add(AIR_ARG);
        EngineStart.volumes(l, "s3k", musicPct, sfxPct);
        return l.argv();
    }

    /** RSDKv4's arguments (Sonic 1 / 2): the intro mode and the volume sliders (null = never moved, no argument) */
    public static String[] rsdkArgs(String game, Integer musicPct, Integer sfxPct) {
        EngineStart.Launch l = new EngineStart.Launch();
        l.args.add(RSDK_ARG);
        EngineStart.volumes(l, game, musicPct, sfxPct);
        return l.argv();
    }

    /** the title screen's game mode (A.I.R. / the S3K ROM, 0xfffff600 & 0x7f) */
    public static final int MODE_TITLE = 0x04;

    public enum Tap { SKIP_ANIMATION, OPEN_MENU }

    /**
     * What a tap (or key) does in the intro (#113), as in the original games: while the SEGA logo and the title's animation run,
     * it jumps to the finished title (music keeps playing); once the title waits for a button it opens the menu.
     * titleIdle: 1 finished, 0 animating, -1 the engine cannot say (still loading): open the menu.
     */
    public static Tap tap(int titleIdle) {
        return titleIdle == 0 ? Tap.SKIP_ANIMATION : Tap.OPEN_MENU;
    }

    /** the intro is over once the title has been on screen and the game moves on from it (the attract demo, a level) */
    public static boolean titleOver(boolean titleSeen, int gameMode) {
        return titleSeen && gameMode >= 0 && (gameMode & 0x7f) != MODE_TITLE;
    }
}

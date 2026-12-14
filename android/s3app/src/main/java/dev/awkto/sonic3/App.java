package dev.awkto.sonic3;

import android.app.Application;

import dev.awkto.sonic123.games.s3.MenuEnv;
import dev.awkto.sonic123.games.s3.PauseSkin;
import dev.awkto.sonic123.menu.GameMenuHost;

/**
 * Installs the menus' environments in every process; in the game process (":air") the pause screen is this app's own page instead of Sonic
 * Classics' sheet. With the "&amp; Knuckles" add-on on, a game names its pause page in the launch intent (EXTRA_SKIN): the Sonic 3 page for
 * Sonic 3 games, the Sonic &amp; Knuckles page for S&amp;K games, a chooser for Sonic 3 &amp; Knuckles games. Games of the plain Sonic 3 menu
 * name none and keep the static Sonic 3 page.
 */
public class App extends Application {
    public static final String SKIN_S3 = "s3", SKIN_SK = "sk", SKIN_S3K = "s3k";

    @Override
    public void onCreate() {
        super.onCreate();
        MenuEnv.install(new Env());
        dev.awkto.sonic123.games.s3k.MenuEnv.install(new AddonEnv());
        dev.awkto.sonic123.sk.SkPaths.install(new SkEnv()); // the Sonic & Knuckles pause page and pictures
        String name = null;
        if (android.os.Build.VERSION.SDK_INT >= 28) name = Application.getProcessName();
        if (name != null && name.endsWith(":air")) {
            // a WebView data directory belongs to one process: the game process takes its own before the page is created
            try {
                android.webkit.WebView.setDataDirectorySuffix("air");
            } catch (RuntimeException ignored) {
            }
            final PauseSkin s3Pause = new PauseSkin();
            GameMenuHost.skin = s3Pause;
            GameMenuHost.registerSkin(SKIN_S3, () -> s3Pause);
            GameMenuHost.registerSkin(SKIN_SK, dev.awkto.sonic123.sk.SkPause.factory());
            // an S3&K game: Sonic 3's page in Sonic 3's zones, the S&K page (zone names and pictures, Knuckles) in the rest, chosen at each pause
            final GameMenuHost.PauseSkin skPause = dev.awkto.sonic123.sk.SkPause.factory().create();
            GameMenuHost.registerSkin(SKIN_S3K, () -> (act, ctl) -> {
                int z = ctl.zoneKey() >> 8;
                boolean s3Zone = ctl.zoneKey() >= 0 && (z <= 3 || z == 5 || z == 6);
                return (s3Zone ? s3Pause : skPause).show(act, ctl);
            });
        }
    }
}

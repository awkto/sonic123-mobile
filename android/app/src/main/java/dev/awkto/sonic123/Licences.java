// SPDX-License-Identifier: MIT
package dev.awkto.sonic123;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Settings > Licences & source (#15): which licence covers which part of the app, the licence texts and where the complete
 * source is. Sonic 3 A.I.R. is GPL-3.0, so every copy of the app carries the licence text and the source location.
 *
 * The texts are the assets "licences/" (copied at build time from the files listed in tools/licences.txt).
 */
public final class Licences {
    /**
     * The complete source of this build. A placeholder default (the public repository); a fork or CI sets its own with
     * S123_SOURCE_URL at build time (android/app/build.gradle).
     */
    public static final String SOURCE_URL = BuildConfig.SOURCE_URL;

    /** {asset file in licences/, title, what it covers} in the order the sheet lists them */
    public static final String[][] TEXTS = {
            { "NOTICE.md", "How the parts are licensed", "NOTICE.md: the whole app, in short" },
            { "Sonic3AIR-GPL-3.0.txt", "Sonic 3 A.I.R.: GPL-3.0", "Sonic 3 & Knuckles engine (Eukaryot and contributors)" },
            { "RSDKv4-decompilation-LICENSE.md", "RSDKv4 decompilation licence", "Sonic 1 / Sonic 2 engine (non-commercial)" },
            { "TimeFlash-RSDKv3-decompilation-LICENSE.md", "TimeFlash: RSDKv3 decompilation licence", "Sonic CD engine (non-commercial)" },
            { "TimeFlash-MIT.txt", "TimeFlash: MIT", "TimeFlash's own code, its mod settings and jump sounds" },
            { "TimeFlash-NOTICE.md", "TimeFlash: notices and credits", "How TimeFlash's parts are licensed" },
            { "TimeFlash-Sonic-CD-scripts.md", "Sonic CD scripts (© SEGA)", "TimeFlash's mod: the game's scripts as text, not MIT" },
            { "TimeFlash-third-party.txt", "TimeFlash: third-party notices", "TinyXML-2, TheoraPlay, libtheora, Inter font, ..." },
            { "SonicMania-decompilation-LICENSE.md", "Sonic Mania decompilation licence", "Sonic Mania's game code (non-commercial)" },
            { "RSDKv5-decompilation-LICENSE.md", "RSDKv5(U) decompilation licence", "Sonic Mania's engine (non-commercial, Plus off by default)" },
            { "ManiaMobile-MIT.txt", "Mania Mobile: MIT", "Its own files: level map, touch layout, Android code" },
            { "sonic123-MIT.txt", "Sonic Classics: MIT", "The menu, controls, map and build scripts" },
            { "SDL2-zlib.txt", "SDL2: zlib", "Shared by the RSDKv4, RSDKv3 and A.I.R. engines" },
            { "libogg-BSD.txt", "libogg: BSD", null },
            { "libvorbis-BSD.txt", "libvorbis: BSD", null },
            { "zlib-minizip.txt", "zlib / minizip", null },
            { "imgui-MIT.txt", "Dear ImGui: MIT", null },
            { "curl.txt", "curl", null },
            { "jsoncpp.txt", "JsonCpp", null },
            { "DroidSans-Apache-2.0.txt", "Apache-2.0", "Droid Sans font; Android Game Development Kit (GameActivity, Paddleboat, Swappy), Oboe, AndroidX" },
            { "iniparser-MIT.txt", "iniparser: MIT", "Sonic Mania's engine" },
            { "miniz-MIT.md", "miniz: MIT", "Sonic Mania's engine" },
            { "libtheora-BSD.txt", "libtheora: BSD", "Sonic CD's and Sonic Mania's videos" },
            { "tinyxml2-zlib.txt", "TinyXML-2: zlib", null },
            { "stb-image.txt", "stb_image", null },
            { "asio-BSL-1.0.txt", "Asio: Boost Software License", null },
    };

    public static final String SUMMARY = "Sonic Classics is free and non-commercial. Sonic 1 and Sonic 2 run on the RSDKv4 decompilation "
            + "(Rubberduckycooly and st×tic; original Retro Engine by Christian \"Taxman\" Whitehead) under its own non-commercial "
            + "licence. Sonic 3 & Knuckles runs on Sonic 3 A.I.R. (Eukaryot and contributors) under the GNU GPL-3.0. Sonic CD runs on "
            + "TimeFlash (awkto), the RSDKv3 decompilation (Rubberduckycooly and st×tic) with instant time travel, under the same "
            + "non-commercial decompilation licence; its mod carries Sonic CD's scripts as text (© SEGA, decompiled by RSDKModding). "
            + "Sonic Mania runs on Mania Mobile (awkto): the RSDKv5(U) decompilation (Rubberduckycooly and chuliRMG; original RSDK by "
            + "Evening Star) and the Sonic Mania decompilation, each under its own non-commercial licence, Plus content off by "
            + "default (on only for a Plus Data.rsdk you own). "
            + "Our own code "
            + "is MIT. No game data comes with this app. Sonic the Hedgehog is a trademark of SEGA; this app is not affiliated "
            + "with SEGA.";

    private Licences() {}

    /** the text of licences/&lt;name&gt;, or null if this build has none */
    public static String read(Context c, String name) {
        try (InputStream in = c.getAssets().open("licences/" + name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }
}

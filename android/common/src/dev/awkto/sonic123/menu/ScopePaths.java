// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.menu;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Where a launcher keeps its saves (plain Java, host tested). A launcher hosted in Sonic Classics has its own folder next to the
 * app's own data: files/launchers/&lt;scope&gt;/ (and the same under the external files dir), laid out like the app's folders
 * (s1/SData.bin, meta/, art/thumb/, sonic123/slots-s3.bin, cd/...). No scope = the app's own folders (the Classics cards).
 */
public final class ScopePaths {
    private ScopePaths() {}

    /** a scope is a short lower case name (s1, s2, s3, sk, cd, mania) */
    public static boolean valid(String scope) {
        return scope != null && scope.matches("[a-z0-9]{1,16}");
    }

    /** base itself without a (valid) scope, else base/launchers/&lt;scope&gt; */
    public static File dir(File base, String scope) {
        return valid(scope) ? new File(new File(base, "launchers"), scope) : base;
    }

    /**
     * Make link a symbolic link to target (the engines look for Data.rsdk next to their saves; the big file stays where it is, once).
     * A link that points elsewhere is replaced, a link to a file that is gone is removed. True when link now leads to a file.
     */
    public static boolean link(File target, File link) {
        try {
            Path l = link.toPath(), t = target.toPath();
            boolean exists = Files.isSymbolicLink(l);
            if (!target.isFile()) {
                if (exists) Files.delete(l);
                return false;
            }
            if (exists) {
                if (Files.readSymbolicLink(l).equals(t) && link.isFile()) return true;
                Files.delete(l);
            } else if (link.exists()) {
                return link.isFile(); // a real file of its own: leave it
            }
            link.getParentFile().mkdirs();
            Files.createSymbolicLink(l, t);
            return link.isFile();
        } catch (Exception | LinkageError e) {
            return false;
        }
    }
}

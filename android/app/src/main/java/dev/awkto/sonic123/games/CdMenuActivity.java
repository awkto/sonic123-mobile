// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games;

import dev.awkto.timeflash.FrontActivity;

/**
 * The Sonic CD menu inside Sonic Classics: TimeFlash's own menus (library module tfmenus), in their own task ("Sonic CD" in
 * Recents, from {@link ClassicsCdHost}), main process, not exported (a debug build exports it for adb). The subclass exists
 * for the manifest: an activity-alias cannot set a task affinity.
 */
public class CdMenuActivity extends FrontActivity {
}

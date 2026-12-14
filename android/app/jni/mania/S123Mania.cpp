// SPDX-License-Identifier: MIT
// Sonic Classics: the app's bridge built into Sonic Mania's engine (RSDKv5 from the engines/sonicmania submodule, through its
// CMake option RETRO_EXTRA_SOURCES). JNI functions of dev.awkto.sonic123.mania.ManiaActivity next to the engine's own
// (androidHelpers.cpp, put on the same class by RETRO_ANDROID_JNI_CLASS).
#include "RSDK/Core/RetroEngine.hpp"

#include <jni.h>
#include <cstring>

using namespace RSDK;

extern "C" {

// the scene being played, as the game's scene list names it ("Green Hill Zone 1"), or null before the list is loaded
JNIEXPORT jstring JNICALL Java_dev_awkto_sonic123_mania_ManiaActivity_nativeSceneName(JNIEnv *env, jclass)
{
    if (!sceneInfo.listData || sceneInfo.activeCategory >= sceneInfo.categoryCount)
        return NULL;
    SceneListInfo *cat = &sceneInfo.listCategory[sceneInfo.activeCategory];
    if (sceneInfo.listPos < cat->sceneOffsetStart || sceneInfo.listPos >= cat->sceneOffsetEnd)
        return NULL;
    char name[sizeof(sceneInfo.listData[0].name) + 1] = {};
    memcpy(name, sceneInfo.listData[sceneInfo.listPos].name, sizeof(name) - 1);
    return env->NewStringUTF(name);
}

} // extern "C"

extern "C" {

// the scene's folder ("Menu", "Title", "Logos", a zone's folder), or null: the app ends a slot's run when the game is back
// at its menus or title, and opens its pause sheet on the title
JNIEXPORT jstring JNICALL Java_dev_awkto_sonic123_mania_ManiaActivity_nativeSceneFolder(JNIEnv *env, jclass)
{
    if (!sceneInfo.listData || sceneInfo.activeCategory >= sceneInfo.categoryCount)
        return NULL;
    char folder[sizeof(sceneInfo.listData[0].folder) + 1] = {};
    memcpy(folder, sceneInfo.listData[sceneInfo.listPos].folder, sizeof(folder) - 1);
    return env->NewStringUTF(folder);
}

} // extern "C"

extern "C" {

// a second player (the buddy) is in the stage and the game would take a swap: slot 1 holds the same object as player 1 (Mania's
// SLOT_PLAYER2) and is shown, and the stage clock runs (the game's swap refuses while it is stopped: title card, results, story
// cutscenes). The app shows its swap button then (the game swaps on Y, Mania Mobile's play setup). Polled live: in the Angel Island
// intros (the Cutscenes category, not a Mania / Encore Mode act) the buddy is hidden or not there at the start and joins later.
JNIEXPORT jboolean JNICALL Java_dev_awkto_sonic123_mania_ManiaActivity_nativeBuddy(JNIEnv *, jclass)
{
    if (!SM_InPlay() || !sceneInfo.timeEnabled)
        return JNI_FALSE;
    auto *lead = &objectEntityList[0], *buddy = &objectEntityList[1];
    return lead->classID != 0 && buddy->classID == lead->classID && buddy->visible ? JNI_TRUE : JNI_FALSE;
}

} // extern "C"

extern "C" {

// the swap style the game plays under (0 none, 1 free, 2 Encore). The game reports it (SetVideoSetting 0x5C08) each time it applies a
// play setup, from the app's setup word or from its own menu; -1 until the first start. The app shows SWAP only for 1 and 2.
JNIEXPORT jint JNICALL Java_dev_awkto_sonic123_mania_ManiaActivity_nativeSwapStyle(JNIEnv *, jclass)
{
    return smSwapStyle;
}

} // extern "C"

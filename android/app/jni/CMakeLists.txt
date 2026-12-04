# SPDX-License-Identifier: MIT
cmake_minimum_required(VERSION 3.10)
project(SonicClassics)

# One native build for the four engines, each loaded only in its own process (RsdkActivity ":rsdk", GameActivity ":air",
# CdActivity ":cd", ManiaActivity ":mania"):
#  - SDL2 once: A.I.R.'s vendored SDL 2.32.10 (its Java glue is the one in the app), shared by both engines -> libSDL2.so
#  - RSDKv4 (engines/rsdkv4, ogg / vorbis fetched by tools/build-apk.sh) -> libRetroEngine.so
#  - Sonic 3 A.I.R. (its upstream Android CMakeLists) -> libmain.so, librmxbase.so, librmxmedia.so, liboggvorbis.so, libminizip.so
#  - Sonic CD: TimeFlash's RSDKv3 (the engines/timeflash submodule, plus engines/timeflash-patches until TimeFlash has its
#    embedding options; ogg / vorbis from RSDKv4's fetched sources, theora fetched by tools/build-apk.sh) -> libRetroEngineV3.so.
#    TimeFlash's embedding options (docs/platforms.md there) rename its targets (RetroEngineV3, v3ogg, v3vorbis, v3theora) and
#    put its JNI functions on dev.awkto.sonic123.cd.CdActivity / MapNative, so nothing clashes with RSDKv4; the app's bridge
#    (cd/S123Cd.cpp, TimeFlash's TF_Embed* hooks) is built into it.
#  - Sonic Mania: Mania Mobile's RSDKv5 and the Mania decompilation (the engines/sonicmania submodule, plus
#    engines/sonicmania-patches until it has its embedding options) -> libRetroEngineV5.so (on the Android Game Development
#    Kit: GameActivity, Paddleboat, Swappy, Oboe, from Gradle's prefab packages) and libGame.so (the game, loaded by the
#    engine). Its options rename its targets (RetroEngineV5, v5ogg, v5theora) and put its JNI functions on
#    dev.awkto.sonic123.mania.ManiaActivity, so nothing clashes with RSDKv4 / RSDKv3; the app's bridge (mania/S123Mania.cpp)
#    is built into it. Plus content is off (RETRO_DISABLE_PLUS=ON, as for every shared RSDK build).
set(S123_ROOT ${CMAKE_CURRENT_LIST_DIR}/../../..)
set(SDL_SHARED ON CACHE BOOL "" FORCE)
set(SDL_STATIC OFF CACHE BOOL "" FORCE)
set(SDL_TEST OFF CACHE BOOL "" FORCE)
add_subdirectory(${S123_ROOT}/engines/air/framework/external/sdl/SDL2 SDL)

add_subdirectory(${S123_ROOT}/engines/rsdkv4 rsdkv4)

set(SONIC123_SHARED_SDL ON)   # the A.I.R. CMakeLists then uses the SDL2 target above instead of adding its own
add_subdirectory(${S123_ROOT}/engines/air/Oxygen/sonic3air/build/_android/app/jni air)

set(S123_DEPS ${S123_ROOT}/engines/rsdkv4/dependencies/android)
set(TF_TARGET RetroEngineV3 CACHE STRING "" FORCE)
set(TF_DEP_PREFIX v3 CACHE STRING "" FORCE)
set(TF_OGG_DIR ${S123_DEPS}/libogg CACHE PATH "" FORCE)
set(TF_VORBIS_DIR ${S123_DEPS}/libvorbis CACHE PATH "" FORCE)
set(TF_THEORA_DIR ${S123_DEPS}/libtheora CACHE PATH "" FORCE)
set(TF_JNI_GAME_CLASS dev.awkto.sonic123.cd.CdActivity CACHE STRING "" FORCE)
set(TF_JNI_MAP_CLASS dev.awkto.sonic123.cd.MapNative CACHE STRING "" FORCE)
set(TF_EXTRA_SOURCES ${CMAKE_CURRENT_LIST_DIR}/cd/S123Cd.cpp CACHE STRING "" FORCE)
add_subdirectory(${S123_ROOT}/engines/timeflash/engine timeflash)

set(RETRO_TARGET RetroEngineV5 CACHE STRING "" FORCE)
set(RETRO_DEP_PREFIX v5 CACHE STRING "" FORCE)
set(RETRO_ANDROID_JNI_CLASS dev.awkto.sonic123.mania.ManiaActivity CACHE STRING "" FORCE)
set(RETRO_EXTRA_SOURCES ${CMAKE_CURRENT_LIST_DIR}/mania/S123Mania.cpp CACHE STRING "" FORCE)
set(RETRO_ANDROID_FINISH_ON_EXIT ON CACHE BOOL "" FORCE)
add_subdirectory(${S123_ROOT}/engines/sonicmania mania)

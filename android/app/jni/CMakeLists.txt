# SPDX-License-Identifier: MIT
cmake_minimum_required(VERSION 3.10)
project(SonicClassics)

# One native build for both engines, each loaded only in its own process (RsdkActivity ":rsdk", GameActivity ":air"):
#  - SDL2 once: A.I.R.'s vendored SDL 2.32.10 (its Java glue is the one in the app), shared by both engines -> libSDL2.so
#  - RSDKv4 (engines/rsdkv4, ogg / vorbis fetched by tools/build-apk.sh) -> libRetroEngine.so
#  - Sonic 3 A.I.R. (its upstream Android CMakeLists) -> libmain.so, librmxbase.so, librmxmedia.so, liboggvorbis.so, libminizip.so
# No library name is used twice, so nothing is renamed.
set(S123_ROOT ${CMAKE_CURRENT_LIST_DIR}/../../..)
set(SDL_SHARED ON CACHE BOOL "" FORCE)
set(SDL_STATIC OFF CACHE BOOL "" FORCE)
set(SDL_TEST OFF CACHE BOOL "" FORCE)
add_subdirectory(${S123_ROOT}/engines/air/framework/external/sdl/SDL2 SDL)

add_subdirectory(${S123_ROOT}/engines/rsdkv4 rsdkv4)

set(SONIC123_SHARED_SDL ON)   # the A.I.R. CMakeLists then uses the SDL2 target above instead of adding its own
add_subdirectory(${S123_ROOT}/engines/air/Oxygen/sonic3air/build/_android/app/jni air)

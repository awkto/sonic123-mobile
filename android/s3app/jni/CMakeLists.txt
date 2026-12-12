# SPDX-License-Identifier: MIT
cmake_minimum_required(VERSION 3.10)
project(Sonic3)

# The standalone Sonic 3 app: Sonic 3 A.I.R. only (its upstream Android CMakeLists, loaded in the game process ":air"), on A.I.R.'s
# vendored SDL2 (libSDL2.so). The same engine build as android/app/jni, without the other engines.
set(S123_ROOT ${CMAKE_CURRENT_LIST_DIR}/../../..)
set(SDL_SHARED ON CACHE BOOL "" FORCE)
set(SDL_STATIC OFF CACHE BOOL "" FORCE)
set(SDL_TEST OFF CACHE BOOL "" FORCE)
add_subdirectory(${S123_ROOT}/engines/air/framework/external/sdl/SDL2 SDL)

set(SONIC123_SHARED_SDL ON)   # the A.I.R. CMakeLists then uses the SDL2 target above instead of adding its own
add_subdirectory(${S123_ROOT}/engines/air/Oxygen/sonic3air/build/_android/app/jni air)

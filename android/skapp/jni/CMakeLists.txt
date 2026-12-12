# SPDX-License-Identifier: MIT
cmake_minimum_required(VERSION 3.10)
project(SonicKnucklesApp)

# Sonic & Knuckles (standalone app, #86): only Sonic 3 A.I.R. (libmain.so and its libraries) with its vendored SDL2.
set(S123_ROOT ${CMAKE_CURRENT_LIST_DIR}/../../..)
set(SDL_SHARED ON CACHE BOOL "" FORCE)
set(SDL_STATIC OFF CACHE BOOL "" FORCE)
set(SDL_TEST OFF CACHE BOOL "" FORCE)
add_subdirectory(${S123_ROOT}/engines/air/framework/external/sdl/SDL2 SDL)

set(SONIC123_SHARED_SDL ON)   # A.I.R.'s CMakeLists then uses the SDL2 target above instead of adding its own
add_subdirectory(${S123_ROOT}/engines/air/Oxygen/sonic3air/build/_android/app/jni air)

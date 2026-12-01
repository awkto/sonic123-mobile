# SPDX-License-Identifier: MIT
cmake_minimum_required(VERSION 3.10)
project(Sonic123Android)

# SDL2 and libogg / libvorbis are fetched by tools/build-apk.sh into engines/rsdkv4/dependencies/android/;
# ogg / vorbis are built by the engine's own CMakeLists (platforms/Android.cmake). Output: libSDL2.so + libRetroEngine.so.
set(S123_ROOT ${CMAKE_CURRENT_LIST_DIR}/../../..)
set(SDL_SHARED ON CACHE BOOL "" FORCE)
set(SDL_STATIC OFF CACHE BOOL "" FORCE)
set(SDL_TEST OFF CACHE BOOL "" FORCE)
add_subdirectory(${S123_ROOT}/engines/rsdkv4/dependencies/android/SDL SDL)
add_subdirectory(${S123_ROOT}/engines/rsdkv4 engine)

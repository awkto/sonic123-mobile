# sonic123: WebAssembly build (tools/build-web.sh drives emcmake). The hardware renderer (needed by the menus) is
# OpenGL 1.x fixed function, which runs on WebGL through Emscripten's legacy GL emulation.
# SDL2, ogg and vorbis come from Emscripten ports. Networking (asio) is off.
add_executable(RetroEngine ${RETRO_FILES})

set(S123_WEB_PORTS -sUSE_SDL=2 -sUSE_OGG=1 -sUSE_VORBIS=1)
target_compile_options(RetroEngine PRIVATE ${S123_WEB_PORTS} -O2)
target_link_options(RetroEngine PRIVATE
    ${S123_WEB_PORTS}
    -O2
    -sLEGACY_GL_EMULATION=1
    -sGL_UNSAFE_OPTS=0
    -sALLOW_MEMORY_GROWTH=1
    -sINITIAL_MEMORY=268435456
    -sSTACK_SIZE=1048576
    -sFORCE_FILESYSTEM=1
    "-sEXPORTED_RUNTIME_METHODS=FS,ENV,callMain,UTF8ToString,HEAPU8"
    "-sEXPORTED_FUNCTIONS=_main,_malloc,_free"
    -sINVOKE_RUN=0)

set_target_properties(RetroEngine PROPERTIES SUFFIX ".js" CXX_STANDARD 17 CXX_STANDARD_REQUIRED ON)

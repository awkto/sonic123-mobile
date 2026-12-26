// sonic123: the bridge between the Android app (android/, dev.awkto.sonic123.RsdkActivity) and the engine (#5).
// - portrait: the app shrinks the game surface to a band at the top and draws its own controls below. The engine follows
//   the surface (its width is 240 x the surface's aspect, 400 for the portrait band) and hides its own touch controls.
// - on-screen pad: a bitmask of held buttons from the app's TouchControlsView, merged into ProcessInput (Input.cpp).
// The app calls in on the UI thread, the engine runs on SDL's thread: everything crosses through atomics and is applied
// at the start of the next engine frame (S123_AndroidFrame). Compiled everywhere; the JNI exports exist only on Android.
#include "RetroEngine.hpp"

#if !RETRO_USE_ORIGINAL_CODE
#include <atomic>
#if RETRO_PLATFORM == RETRO_ANDROID
#include <android/log.h>
#endif

static std::atomic<int> s123TouchMask(0);  // held now
static std::atomic<int> s123TouchLatch(0); // pressed since the last engine step: a tap shorter than a frame still counts
static std::atomic<int> s123Portrait(0);
static int s123TouchStep = 0;

int S123_TouchMask() { return s123TouchStep; }

bool S123_TouchHeld(int input)
{
    int m = s123TouchStep;
    if (!m)
        return false;
    switch (input) {
        case INPUT_UP: return m & S123_TOUCH_UP;
        case INPUT_DOWN: return m & S123_TOUCH_DOWN;
        case INPUT_LEFT: return m & S123_TOUCH_LEFT;
        case INPUT_RIGHT: return m & S123_TOUCH_RIGHT;
        case INPUT_BUTTONA: return m & S123_TOUCH_A;
        case INPUT_BUTTONB: return m & S123_TOUCH_B;
        case INPUT_START: return m & S123_TOUCH_START;
        default: return false;
    }
}

void S123_TouchStep() { s123TouchStep = s123TouchMask.load() | s123TouchLatch.exchange(0); }

bool S123_Portrait() { return s123Portrait.load() != 0; }

#if RETRO_PLATFORM == RETRO_ANDROID
// Follow the game surface: it changes on rotation and when the app switches between the portrait band and full screen.
static void S123_FitSurface()
{
    int w = 0, h = 0;
    SDL_GL_GetDrawableSize(Engine.window, &w, &h);
    static int fitW = 0, fitH = 0, maxWidth = 0;
    if (w <= 0 || h <= 0 || (w == fitW && h == fitH))
        return;
    if (!maxWidth)
        maxWidth = SCREEN_XSIZE; // the engine sized its buffers for the widest picture (the display's long side) at start
    fitW = w;
    fitH = h;
    // engine width = 240 x the surface aspect, even, within what the buffers hold (the portrait band is 400 x 240)
    int width = (int)(SCREEN_YSIZE_BASE * (w / (float)h) + 0.5f) & ~1;
    if (width > maxWidth)
        width = maxWidth;
    if (width < 320)
        width = 320;
    // as the stock Android start (InitRenderDevice then SetFullScreen): SetupViewport at the game's resolution (it sets the
    // engine width and remakes the screen texture; at 240 lines it keeps the hi-res path off, which draws stages wrong on
    // GLES), then the viewport over the real surface
    displaySettings.width   = width;
    displaySettings.height  = SCREEN_YSIZE_BASE;
    displaySettings.offsetX = 0;
    glMatrixMode(GL_PROJECTION); // SetupViewport scales the projection matrix, so start it from identity as at start
    glLoadIdentity();
    SetupViewport(); // between frames (start of the frame)
    // SetupViewport builds the screen quad's texture coordinates from the previous screen texture's size before it sets
    // the new one, so when the texture size changes (e.g. 400 -> 520 wide: 512 -> 1024) a second pass gets them right
    glMatrixMode(GL_PROJECTION);
    glLoadIdentity();
    SetupViewport();
    displaySettings.width   = w;
    displaySettings.height  = h;
    displaySettings.offsetX = 0;
    if (width * h != SCREEN_YSIZE_BASE * w) { // clamped: keep the picture's aspect, pillarbox
        displaySettings.width   = width * h / SCREEN_YSIZE_BASE;
        displaySettings.offsetX = (w - displaySettings.width) / 2;
    }
    glViewport(displaySettings.offsetX, 0, displaySettings.width, displaySettings.height);
    __android_log_print(ANDROID_LOG_INFO, "sonic123", "surface %dx%d -> engine width %d", w, h, SCREEN_XSIZE);
}
#endif

// Test aid for the runtime width change on Linux: S123_TEST_WIDTH=400 switches to that width 3 s into the run, back at 6 s
static void S123_TestWidth()
{
    static int frames = 0;
    static const char *env = getenv("S123_TEST_WIDTH");
    if (!env || !*env || (++frames != 180 && frames != 360)) // (run-linux.sh passes it empty when unset)
        return;
    int width               = frames == 180 ? atoi(env) : SCREEN_XSIZE_CONFIG; // and back at 6 s
    displaySettings.width   = width * 2;
    displaySettings.height  = SCREEN_YSIZE_BASE * 2;
    displaySettings.offsetX = 0;
    glMatrixMode(GL_PROJECTION);
    glLoadIdentity();
    SetupViewport();
    printf("sonic123: test width %d -> %d\n", width, SCREEN_XSIZE);
}

void S123_AndroidFrame()
{
#if RETRO_PLATFORM == RETRO_ANDROID
    S123_FitSurface();
#elif RETRO_PLATFORM == RETRO_LINUX && !defined(__EMSCRIPTEN__)
    S123_TestWidth();
#endif
    // in portrait the app draws the controls below the game, so the engine's own on-screen pad is hidden
    // (options.touchControls: the scripts' touch controls and the VirtualDPad); restored when back in landscape
    static int savedTouchControls = -1;
    if (!S123_Portrait() && savedTouchControls < 0)
        return;
    int id = GetGlobalVariableID("options.touchControls");
    if (id == 0xFF)
        return;
    if (S123_Portrait()) {
        if (savedTouchControls < 0)
            savedTouchControls = globalVariables[id];
        globalVariables[id] = 0;
    }
    else if (savedTouchControls >= 0) {
        globalVariables[id] = savedTouchControls;
        savedTouchControls  = -1;
    }
}

#ifdef __EMSCRIPTEN__
// the desktop app: the shell sends the held buttons (S123TouchBits), as the Android app's pad does
#include <emscripten.h>
extern "C" EMSCRIPTEN_KEEPALIVE void s123_set_pad(int mask)
{
    int old = s123TouchMask.exchange(mask);
    s123TouchLatch.fetch_or(mask & ~old);
}
#endif

#if RETRO_PLATFORM == RETRO_ANDROID
extern "C" {
JNIEXPORT void JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeSetTouchPad(JNIEnv *, jclass, jint mask)
{
    int old = s123TouchMask.exchange(mask);
    s123TouchLatch.fetch_or(mask & ~old);
}
JNIEXPORT void JNICALL Java_dev_awkto_sonic123_RsdkActivity_nativeSetPortrait(JNIEnv *, jclass, jint portrait)
{
    s123Portrait.store(portrait);
}
}
#endif

#endif

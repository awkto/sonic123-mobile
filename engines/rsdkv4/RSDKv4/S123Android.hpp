#ifndef S123ANDROID_H
#define S123ANDROID_H
// sonic123: Android app bridge (#5), see S123Android.cpp

#if !RETRO_USE_ORIGINAL_CODE
// on-screen pad bits, must match TouchControlsView.java
enum S123TouchBits {
    S123_TOUCH_UP    = 1,
    S123_TOUCH_DOWN  = 2,
    S123_TOUCH_LEFT  = 4,
    S123_TOUCH_RIGHT = 8,
    S123_TOUCH_A     = 16,
    S123_TOUCH_B     = 32,
    S123_TOUCH_START = 64,
};

void S123_TouchStep();
int S123_TouchMask();
bool S123_TouchHeld(int input);
bool S123_Portrait();
void S123_AndroidFrame();
#endif

#endif

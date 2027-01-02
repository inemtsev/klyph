/* Fingers.jvm.kt */
#include <SDL3/SDL.h>

#include "klyphjni.h"

jboolean klyph_isTouchScreen(JNIEnv *env, jobject self, jlong touch_id) {
    return SDL_GetTouchDeviceType((SDL_TouchID)touch_id) == SDL_TOUCH_DEVICE_DIRECT;
}

/* Writes the size in points of the window with that id into `size`, or returns false for no such window or one with no area. */
jboolean klyph_getWindowSizeById(JNIEnv *env, jobject self, jint window_id, jintArray size) {
    SDL_Window *window = window_id == 0 ? NULL : SDL_GetWindowFromID((SDL_WindowID)window_id);
    int width = 0;
    int height = 0;
    if (window == NULL || !SDL_GetWindowSize(window, &width, &height) || width <= 0 || height <= 0) return JNI_FALSE;
    const jint measured[2] = {width, height};
    (*env)->SetIntArrayRegion(env, size, 0, 2, measured);
    return JNI_TRUE;
}

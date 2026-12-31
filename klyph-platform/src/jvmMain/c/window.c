/* Window.jvm.kt */
#include <SDL3/SDL.h>
#include <stdlib.h>

#include "klyphjni.h"

/* Returns the window, or 0 when SDL failed. */
jlong klyph_createWindow(JNIEnv *env, jobject self, jbyteArray title, jint width, jint height, jlong flags) {
    const char *chars = klyph_string(env, title);
    if (chars == NULL) return 0;
    SDL_Window *window = SDL_CreateWindow(chars, width, height, (SDL_WindowFlags)flags);
    klyph_release_string(env, title, chars);
    return KLYPH_HANDLE(window);
}

void klyph_destroyWindow(JNIEnv *env, jobject self, jlong window) {
    SDL_DestroyWindow(KLYPH_POINTER(SDL_Window, window));
}

jint klyph_getWindowWidth(JNIEnv *env, jobject self, jlong window) {
    int width = 0;
    SDL_GetWindowSize(KLYPH_POINTER(SDL_Window, window), &width, NULL);
    return width;
}

jint klyph_getWindowHeight(JNIEnv *env, jobject self, jlong window) {
    int height = 0;
    SDL_GetWindowSize(KLYPH_POINTER(SDL_Window, window), NULL, &height);
    return height;
}

jint klyph_getWindowPixelWidth(JNIEnv *env, jobject self, jlong window) {
    int width = 0;
    SDL_GetWindowSizeInPixels(KLYPH_POINTER(SDL_Window, window), &width, NULL);
    return width;
}

jint klyph_getWindowPixelHeight(JNIEnv *env, jobject self, jlong window) {
    int height = 0;
    SDL_GetWindowSizeInPixels(KLYPH_POINTER(SDL_Window, window), NULL, &height);
    return height;
}

jfloat klyph_getWindowPixelDensity(JNIEnv *env, jobject self, jlong window) {
    return SDL_GetWindowPixelDensity(KLYPH_POINTER(SDL_Window, window));
}

jlong klyph_getWindowFlags(JNIEnv *env, jobject self, jlong window) {
    return (jlong)SDL_GetWindowFlags(KLYPH_POINTER(SDL_Window, window));
}

jboolean klyph_clearWindowFullscreenMode(JNIEnv *env, jobject self, jlong window) {
    return SDL_SetWindowFullscreenMode(KLYPH_POINTER(SDL_Window, window), NULL);
}

jboolean klyph_setWindowFullscreen(JNIEnv *env, jobject self, jlong window, jboolean fullscreen) {
    return SDL_SetWindowFullscreen(KLYPH_POINTER(SDL_Window, window), fullscreen);
}

jlong klyph_allocateRect(JNIEnv *env, jobject self) {
    SDL_Rect *rect = calloc(1, sizeof *rect);
    if (rect == NULL) klyph_throw_out_of_memory(env, "There is no memory for a rectangle.");
    return KLYPH_HANDLE(rect);
}

void klyph_freeRect(JNIEnv *env, jobject self, jlong rect) {
    free(KLYPH_POINTER(SDL_Rect, rect));
}

jboolean klyph_getWindowSafeArea(JNIEnv *env, jobject self, jlong window, jlong rect) {
    return SDL_GetWindowSafeArea(KLYPH_POINTER(SDL_Window, window), KLYPH_POINTER(SDL_Rect, rect));
}

jint klyph_getRectValue(JNIEnv *env, jobject self, jlong rect, jint index) {
    const SDL_Rect *values = KLYPH_POINTER(SDL_Rect, rect);
    switch (index) {
        case 0: return values->x;
        case 1: return values->y;
        case 2: return values->w;
        default: return values->h;
    }
}

jboolean klyph_isCursorVisible(JNIEnv *env, jobject self) {
    return SDL_CursorVisible();
}

void klyph_showCursor(JNIEnv *env, jobject self) {
    SDL_ShowCursor();
}

void klyph_hideCursor(JNIEnv *env, jobject self) {
    SDL_HideCursor();
}

/* Returns the cursor, 0 when SDL_CreateSurfaceFrom failed or -1 when SDL_CreateColorCursor did. */
jlong klyph_createCursor(JNIEnv *env, jobject self, jbyteArray pixels, jint width, jint height, jint hotspot_x,
                         jint hotspot_y) {
    jbyte *data = (*env)->GetByteArrayElements(env, pixels, NULL);
    if (data == NULL) return 0;
    jlong result = 0;
    /* The surface borrows the pixels; the cursor copies them, so both can go right away. */
    SDL_Surface *surface = SDL_CreateSurfaceFrom(width, height, SDL_PIXELFORMAT_RGBA32, data, width * 4);
    if (surface != NULL) {
        SDL_Cursor *cursor = SDL_CreateColorCursor(surface, hotspot_x, hotspot_y);
        result = cursor != NULL ? KLYPH_HANDLE(cursor) : -1;
        SDL_DestroySurface(surface);
    }
    (*env)->ReleaseByteArrayElements(env, pixels, data, JNI_ABORT);
    return result;
}

jboolean klyph_setCursor(JNIEnv *env, jobject self, jlong cursor) {
    return SDL_SetCursor(KLYPH_POINTER(SDL_Cursor, cursor));
}

void klyph_showDefaultCursor(JNIEnv *env, jobject self) {
    SDL_Cursor *cursor = SDL_GetDefaultCursor();
    if (cursor != NULL) SDL_SetCursor(cursor);
}

void klyph_destroyCursor(JNIEnv *env, jobject self, jlong cursor) {
    SDL_DestroyCursor(KLYPH_POINTER(SDL_Cursor, cursor));
}

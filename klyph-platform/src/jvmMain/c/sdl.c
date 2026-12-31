/* Sdl.jvm.kt */
#define SDL_MAIN_HANDLED
#include <SDL3/SDL.h>
#include <SDL3/SDL_main.h>

#include "klyphjni.h"

jbyteArray klyph_getError(JNIEnv *env, jobject self) {
    return klyph_text(env, SDL_GetError());
}

void klyph_setMainReady(JNIEnv *env, jobject self) {
    SDL_SetMainReady();
}

jboolean klyph_initSdl(JNIEnv *env, jobject self, jint flags) {
    return SDL_Init((SDL_InitFlags)flags);
}

void klyph_quitSdl(JNIEnv *env, jobject self) {
    SDL_Quit();
}

void klyph_delay(JNIEnv *env, jobject self, jint milliseconds) {
    SDL_Delay((Uint32)milliseconds);
}

jbyteArray klyph_getEnvironmentVariable(JNIEnv *env, jobject self, jbyteArray name) {
    const char *chars = klyph_string(env, name);
    if (chars == NULL) return NULL;
    jbyteArray value = klyph_text(env, SDL_getenv(chars));
    klyph_release_string(env, name, chars);
    return value;
}

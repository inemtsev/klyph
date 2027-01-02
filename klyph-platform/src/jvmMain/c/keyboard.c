/* Keyboard.jvm.kt */
#include <SDL3/SDL.h>

#include "klyphjni.h"

jint klyph_getScancodeFromKey(JNIEnv *env, jobject self, jint key) {
    return (jint)SDL_GetScancodeFromKey((SDL_Keycode)key, NULL);
}

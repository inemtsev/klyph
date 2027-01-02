/* Files.jvm.kt. SDL's error text stays set for the call that reads it, as nothing here clears it. */
#include <SDL3/SDL.h>
#include <stdint.h>

#include "klyphjni.h"

jbyteArray klyph_getBasePath(JNIEnv *env, jobject self) {
    /* SDL owns and caches this one. */
    return klyph_text(env, SDL_GetBasePath());
}

jbyteArray klyph_getPrefPath(JNIEnv *env, jobject self, jbyteArray name) {
    const char *chars = klyph_string(env, name);
    if (chars == NULL) return NULL;
    char *path = SDL_GetPrefPath(NULL, chars);
    klyph_release_string(env, name, chars);
    jbyteArray result = klyph_text(env, path);
    SDL_free(path);
    return result;
}

/* Returns the file's bytes; a String with the reason when SDL has none to give; NULL when SDL failed. */
jobject klyph_loadFile(JNIEnv *env, jobject self, jbyteArray path) {
    const char *chars = klyph_string(env, path);
    if (chars == NULL) return NULL;
    size_t size = 0;
    void *data = SDL_LoadFile(chars, &size);
    klyph_release_string(env, path, chars);
    if (data == NULL) return NULL;
    jobject result = size > INT32_MAX
        ? (jobject)(*env)->NewStringUTF(env, "it is larger than 2147483647 bytes") /* ASCII */
        : (jobject)klyph_bytes(env, data, size);
    SDL_free(data);
    return result;
}

jboolean klyph_saveFile(JNIEnv *env, jobject self, jbyteArray path, jbyteArray bytes) {
    const char *chars = klyph_string(env, path);
    if (chars == NULL) return JNI_FALSE;
    jsize size = (*env)->GetArrayLength(env, bytes);
    bool saved = false;
    if (size == 0) {
        saved = SDL_SaveFile(chars, NULL, 0);
    } else {
        jbyte *data = (*env)->GetByteArrayElements(env, bytes, NULL);
        if (data != NULL) {
            saved = SDL_SaveFile(chars, data, (size_t)size);
            (*env)->ReleaseByteArrayElements(env, bytes, data, JNI_ABORT);
        }
    }
    klyph_release_string(env, path, chars);
    return saved;
}

jboolean klyph_getPathInfo(JNIEnv *env, jobject self, jbyteArray path) {
    const char *chars = klyph_string(env, path);
    if (chars == NULL) return JNI_FALSE;
    bool found = SDL_GetPathInfo(chars, NULL);
    klyph_release_string(env, path, chars);
    return found;
}

jboolean klyph_removePath(JNIEnv *env, jobject self, jbyteArray path) {
    const char *chars = klyph_string(env, path);
    if (chars == NULL) return JNI_FALSE;
    bool removed = SDL_RemovePath(chars);
    klyph_release_string(env, path, chars);
    return removed;
}

jboolean klyph_renamePath(JNIEnv *env, jobject self, jbyteArray from, jbyteArray to) {
    const char *from_chars = klyph_string(env, from);
    if (from_chars == NULL) return JNI_FALSE;
    bool renamed = false;
    const char *to_chars = klyph_string(env, to);
    if (to_chars != NULL) {
        renamed = SDL_RenamePath(from_chars, to_chars);
        klyph_release_string(env, to, to_chars);
    }
    klyph_release_string(env, from, from_chars);
    return renamed;
}

void klyph_createDirectory(JNIEnv *env, jobject self, jbyteArray path) {
    const char *chars = klyph_string(env, path);
    if (chars == NULL) return;
    SDL_CreateDirectory(chars);
    klyph_release_string(env, path, chars);
}

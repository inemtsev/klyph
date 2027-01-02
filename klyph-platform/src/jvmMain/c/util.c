#include <stdint.h>
#include <string.h>

#include "klyphjni.h"

const char *klyph_string(JNIEnv *env, jbyteArray text) {
    return (const char *)(*env)->GetByteArrayElements(env, text, NULL);
}

void klyph_release_string(JNIEnv *env, jbyteArray text, const char *chars) {
    /* JNI_ABORT: nothing was written, so nothing is copied back. */
    (*env)->ReleaseByteArrayElements(env, text, (jbyte *)chars, JNI_ABORT);
}

void klyph_throw_out_of_memory(JNIEnv *env, const char *message) {
    jclass error = (*env)->FindClass(env, "java/lang/OutOfMemoryError");
    if (error != NULL) (*env)->ThrowNew(env, error, message);
}

jbyteArray klyph_bytes(JNIEnv *env, const void *data, size_t size) {
    if (size > INT32_MAX) {
        klyph_throw_out_of_memory(env, "A native result is too large for an array.");
        return NULL;
    }
    jbyteArray array = (*env)->NewByteArray(env, (jsize)size);
    if (array == NULL) return NULL;
    if (size > 0) (*env)->SetByteArrayRegion(env, array, 0, (jsize)size, (const jbyte *)data);
    return array;
}

jbyteArray klyph_text(JNIEnv *env, const char *text) {
    return text == NULL ? NULL : klyph_bytes(env, text, strlen(text));
}

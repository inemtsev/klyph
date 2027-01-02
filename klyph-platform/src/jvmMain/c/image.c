/* Image.jvm.kt */
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#define STBI_NO_STDIO
#define STBI_WRITE_NO_STDIO
#include <stb_image.h>
#include <stb_image_write.h>

#include "klyphjni.h"

/* Bytes of one pixel of an Image: red, green, blue and alpha. Image.kt has the same number. */
#define BYTES_PER_PIXEL 4

/*
 * Returns the pixels, four bytes each whatever the file holds, and writes the width and height into `size`; a String
 * with stb's reason when the bytes cannot be decoded; NULL with an exception pending.
 */
jobject klyph_decodeImage(JNIEnv *env, jobject self, jbyteArray bytes, jintArray size) {
    jsize length = (*env)->GetArrayLength(env, bytes);
    jbyte *data = (*env)->GetByteArrayElements(env, bytes, NULL);
    if (data == NULL) return NULL;
    int width = 0;
    int height = 0;
    int file_channels = 0;
    stbi_uc *pixels = stbi_load_from_memory((const stbi_uc *)data, length, &width, &height, &file_channels, BYTES_PER_PIXEL);
    (*env)->ReleaseByteArrayElements(env, bytes, data, JNI_ABORT);
    if (pixels == NULL) {
        const char *reason = stbi_failure_reason();
        return (*env)->NewStringUTF(env, reason != NULL ? reason : "unknown format"); /* stb's reasons are ASCII */
    }
    const jint measured[2] = {width, height};
    (*env)->SetIntArrayRegion(env, size, 0, 2, measured);
    jobject result = NULL;
    if (!(*env)->ExceptionCheck(env)) result = klyph_bytes(env, pixels, (size_t)width * (size_t)height * BYTES_PER_PIXEL);
    stbi_image_free(pixels);
    return result;
}

/* What stb_image_write hands to its write callback, which it may call more than once. */
typedef struct {
    unsigned char *data;
    size_t size;
    size_t capacity;
    int failed;
} png_sink;

static void png_append(void *context, void *data, int count) {
    png_sink *sink = context;
    if (count <= 0 || sink->failed) return;
    size_t needed = sink->size + (size_t)count;
    if (needed > sink->capacity) {
        size_t capacity = needed > sink->capacity * 2 ? needed : sink->capacity * 2;
        unsigned char *grown = realloc(sink->data, capacity);
        if (grown == NULL) {
            sink->failed = 1;
            return;
        }
        sink->data = grown;
        sink->capacity = capacity;
    }
    memcpy(sink->data + sink->size, data, (size_t)count);
    sink->size = needed;
}

/* Returns `width` by `height` RGBA pixels as a PNG, or NULL when it cannot be encoded. */
jbyteArray klyph_encodePng(JNIEnv *env, jobject self, jbyteArray pixels, jint width, jint height) {
    jbyte *data = (*env)->GetByteArrayElements(env, pixels, NULL);
    if (data == NULL) return NULL;
    png_sink sink = {NULL, 0, 0, 0};
    int written = stbi_write_png_to_func(png_append, &sink, width, height, BYTES_PER_PIXEL, data, width * BYTES_PER_PIXEL);
    (*env)->ReleaseByteArrayElements(env, pixels, data, JNI_ABORT);
    jbyteArray result = written != 0 && !sink.failed ? klyph_bytes(env, sink.data, sink.size) : NULL;
    free(sink.data);
    return result;
}

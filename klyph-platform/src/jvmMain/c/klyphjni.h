/*
 * The C half of klyph.platform.Jni, one klyph_<name> for each of its `external fun`s, in a file
 * named after the Kotlin file that calls it.
 *
 * Text crosses as UTF-8 in byte arrays, both ways: JNI's own strings are a "modified" UTF-8 that
 * differs from what SDL reads and writes. Kotlin ends each array it passes with a 0 byte, so its
 * elements are a C string as they are.
 *
 * Every function checks what can fail and returns at once after a JNI call that left an exception
 * pending; the exception is thrown when it returns.
 */
#ifndef KLYPH_JNI_H
#define KLYPH_JNI_H

#include <jni.h>
#include <stddef.h>
#include <stdint.h>

#include "methods.h"

#define KLYPH_DECLARE(result, name, signature, parameters) result klyph_##name parameters;
KLYPH_METHODS(KLYPH_DECLARE)
#undef KLYPH_DECLARE

/* A native pointer as the `Long` Kotlin holds, and back. */
#define KLYPH_HANDLE(pointer) ((jlong)(intptr_t)(pointer))
#define KLYPH_POINTER(type, handle) ((type *)(intptr_t)(handle))

/* Keeps the virtual machine for klyph_thread_env. */
void klyph_init_threads(JavaVM *vm);

/*
 * Returns the environment of the calling thread, which must be one SDL made or one the virtual
 * machine knows. SDL's threads are attached already on Android; elsewhere the first call attaches
 * one, as a daemon called `name`, and it is detached as it ends. Returns NULL when it cannot be
 * attached.
 */
JNIEnv *klyph_thread_env(const char *name);

/* Leaves an OutOfMemoryError pending. `message` is ASCII. */
void klyph_throw_out_of_memory(JNIEnv *env, const char *message);

/* Returns the text of a 0-terminated array, or NULL with an exception pending. Release it with klyph_release_string. */
const char *klyph_string(JNIEnv *env, jbyteArray text);

/* Gives back what klyph_string returned for the same array. Allowed with an exception pending. */
void klyph_release_string(JNIEnv *env, jbyteArray text, const char *chars);

/* Returns a new array of `size` bytes copied from `data`, or NULL with an exception pending. */
jbyteArray klyph_bytes(JNIEnv *env, const void *data, size_t size);

/* Returns the bytes of a C string without its 0, or NULL for NULL or with an exception pending. */
jbyteArray klyph_text(JNIEnv *env, const char *text);

#endif

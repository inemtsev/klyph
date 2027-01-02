/*
 * The one table of klyph.platform.Jni's native functions: result, name, JNI signature and
 * parameters. klyphjni.h declares a klyph_<name> for every entry and onload.c registers the same
 * entries, so an entry with no function does not link, a function with no entry or other parameters
 * does not compile, and an entry with no `external fun` fails when the library loads.
 */
#ifndef KLYPH_METHODS_H
#define KLYPH_METHODS_H

#define KLYPH_METHODS(X)                                                                                          \
    /* onload.c */                                                                                                \
    X(jbyteArray, registeredMethods, "()[B", (JNIEnv * env, jobject self))                                        \
    /* sdl.c */                                                                                                   \
    X(jbyteArray, getError, "()[B", (JNIEnv * env, jobject self))                                                 \
    X(void, setMainReady, "()V", (JNIEnv * env, jobject self))                                                    \
    X(jboolean, initSdl, "(I)Z", (JNIEnv * env, jobject self, jint flags))                                        \
    X(void, quitSdl, "()V", (JNIEnv * env, jobject self))                                                         \
    X(void, delay, "(I)V", (JNIEnv * env, jobject self, jint milliseconds))                                       \
    X(jbyteArray, getEnvironmentVariable, "([B)[B", (JNIEnv * env, jobject self, jbyteArray name))                \
    /* files.c */                                                                                                 \
    X(jbyteArray, getBasePath, "()[B", (JNIEnv * env, jobject self))                                              \
    X(jbyteArray, getPrefPath, "([B)[B", (JNIEnv * env, jobject self, jbyteArray name))                           \
    X(jobject, loadFile, "([B)Ljava/lang/Object;", (JNIEnv * env, jobject self, jbyteArray path))                 \
    X(jboolean, saveFile, "([B[B)Z", (JNIEnv * env, jobject self, jbyteArray path, jbyteArray bytes))             \
    X(jboolean, getPathInfo, "([B)Z", (JNIEnv * env, jobject self, jbyteArray path))                              \
    X(jboolean, removePath, "([B)Z", (JNIEnv * env, jobject self, jbyteArray path))                               \
    X(jboolean, renamePath, "([B[B)Z", (JNIEnv * env, jobject self, jbyteArray from, jbyteArray to))              \
    X(void, createDirectory, "([B)V", (JNIEnv * env, jobject self, jbyteArray path))                              \
    /* image.c */                                                                                                 \
    X(jobject, decodeImage, "([B[I)Ljava/lang/Object;",                                                           \
      (JNIEnv * env, jobject self, jbyteArray bytes, jintArray size))                                             \
    X(jbyteArray, encodePng, "([BII)[B", (JNIEnv * env, jobject self, jbyteArray pixels, jint width, jint height)) \
    /* keyboard.c */                                                                                              \
    X(jint, getScancodeFromKey, "(I)I", (JNIEnv * env, jobject self, jint key))                                   \
    /* audio.c */                                                                                                 \
    X(jboolean, openAudioStream, "(IILklyph/platform/AudioCallback;[F[J)Z",                                       \
      (JNIEnv * env, jobject self, jint sample_rate, jint buffer_frames, jobject callback, jfloatArray buffer,    \
       jlongArray handles))                                                                                       \
    X(jboolean, isAudioStreamPaused, "(J)Z", (JNIEnv * env, jobject self, jlong stream))                          \
    X(jboolean, pauseAudioStream, "(J)Z", (JNIEnv * env, jobject self, jlong stream))                             \
    X(jboolean, resumeAudioStream, "(J)Z", (JNIEnv * env, jobject self, jlong stream))                            \
    X(void, closeAudioStream, "(JJ)V", (JNIEnv * env, jobject self, jlong stream, jlong state))                   \
    /* samples.c */                                                                                               \
    X(jobject, decodeWav, "([B[I)Ljava/lang/Object;", (JNIEnv * env, jobject self, jbyteArray bytes, jintArray format)) \
    /* vorbis.c */                                                                                                \
    X(jboolean, openVorbis, "([B[J)Z", (JNIEnv * env, jobject self, jbyteArray bytes, jlongArray file))           \
    X(jboolean, probeVorbis, "([B[J)Z", (JNIEnv * env, jobject self, jbyteArray bytes, jlongArray file))          \
    X(jlong, allocateVorbisScratch, "(I)J", (JNIEnv * env, jobject self, jint floats))                            \
    X(jint, readVorbis, "(JJII[FII)I",                                                                            \
      (JNIEnv * env, jobject self, jlong decoder, jlong scratch, jint scratch_frames, jint channels,              \
       jfloatArray output, jint destination_offset, jint frames))                                                 \
    X(void, rewindVorbis, "(J)V", (JNIEnv * env, jobject self, jlong decoder))                                    \
    X(void, closeVorbis, "(JJJ)V", (JNIEnv * env, jobject self, jlong data, jlong decoder, jlong scratch))

#endif

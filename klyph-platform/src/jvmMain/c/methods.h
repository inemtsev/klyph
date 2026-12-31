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
    X(jobject, decodeImage, "([BI[I)Ljava/lang/Object;",                                                          \
      (JNIEnv * env, jobject self, jbyteArray bytes, jint channels, jintArray size))                              \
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
    X(void, closeVorbis, "(JJJ)V", (JNIEnv * env, jobject self, jlong data, jlong decoder, jlong scratch))        \
    /* window.c */                                                                                                \
    X(jlong, createWindow, "([BIIJ)J",                                                                            \
      (JNIEnv * env, jobject self, jbyteArray title, jint width, jint height, jlong flags))                       \
    X(void, destroyWindow, "(J)V", (JNIEnv * env, jobject self, jlong window))                                    \
    X(jint, getWindowWidth, "(J)I", (JNIEnv * env, jobject self, jlong window))                                   \
    X(jint, getWindowHeight, "(J)I", (JNIEnv * env, jobject self, jlong window))                                  \
    X(jint, getWindowPixelWidth, "(J)I", (JNIEnv * env, jobject self, jlong window))                              \
    X(jint, getWindowPixelHeight, "(J)I", (JNIEnv * env, jobject self, jlong window))                             \
    X(jfloat, getWindowPixelDensity, "(J)F", (JNIEnv * env, jobject self, jlong window))                          \
    X(jlong, getWindowFlags, "(J)J", (JNIEnv * env, jobject self, jlong window))                                  \
    X(jboolean, clearWindowFullscreenMode, "(J)Z", (JNIEnv * env, jobject self, jlong window))                    \
    X(jboolean, setWindowFullscreen, "(JZ)Z", (JNIEnv * env, jobject self, jlong window, jboolean fullscreen))    \
    X(jlong, allocateRect, "()J", (JNIEnv * env, jobject self))                                                   \
    X(void, freeRect, "(J)V", (JNIEnv * env, jobject self, jlong rect))                                           \
    X(jboolean, getWindowSafeArea, "(JJ)Z", (JNIEnv * env, jobject self, jlong window, jlong rect))               \
    X(jint, getRectValue, "(JI)I", (JNIEnv * env, jobject self, jlong rect, jint index))                          \
    X(jboolean, isCursorVisible, "()Z", (JNIEnv * env, jobject self))                                             \
    X(void, showCursor, "()V", (JNIEnv * env, jobject self))                                                      \
    X(void, hideCursor, "()V", (JNIEnv * env, jobject self))                                                      \
    X(jlong, createCursor, "([BIIII)J",                                                                           \
      (JNIEnv * env, jobject self, jbyteArray pixels, jint width, jint height, jint hotspot_x, jint hotspot_y))   \
    X(jboolean, setCursor, "(J)Z", (JNIEnv * env, jobject self, jlong cursor))                                    \
    X(void, showDefaultCursor, "()V", (JNIEnv * env, jobject self))                                               \
    X(void, destroyCursor, "(J)V", (JNIEnv * env, jobject self, jlong cursor))                                    \
    /* fingers.c */                                                                                               \
    X(jboolean, isTouchScreen, "(J)Z", (JNIEnv * env, jobject self, jlong touch_id))                              \
    X(jboolean, getWindowSizeById, "(I[I)Z", (JNIEnv * env, jobject self, jint window_id, jintArray size))        \
    /* events.c */                                                                                                \
    X(jboolean, pollEvent, "([J[F)Z", (JNIEnv * env, jobject self, jlongArray integers, jfloatArray floats))      \
    X(jboolean, waitEvent, "([J[FI)Z",                                                                            \
      (JNIEnv * env, jobject self, jlongArray integers, jfloatArray floats, jint milliseconds))                   \
    X(void, turnOffTouchEmulation, "()V", (JNIEnv * env, jobject self))                                           \
    X(jlong, openGamepad, "(I)J", (JNIEnv * env, jobject self, jint id))                                          \
    X(jbyteArray, getGamepadName, "(J)[B", (JNIEnv * env, jobject self, jlong gamepad))                           \
    X(jboolean, hasGamepadRumble, "(J)Z", (JNIEnv * env, jobject self, jlong gamepad))                            \
    X(void, closeGamepad, "(J)V", (JNIEnv * env, jobject self, jlong gamepad))                                    \
    X(void, rumbleGamepad, "(JII)V", (JNIEnv * env, jobject self, jlong gamepad, jint speed, jint milliseconds))  \
    X(jfloat, getPixelDensityById, "(I)F", (JNIEnv * env, jobject self, jint window_id))                          \
    X(jboolean, getSafeAreaById, "(I[I)Z", (JNIEnv * env, jobject self, jint window_id, jintArray area))          \
    X(jlong, addLifecycleWatch, "(Lklyph/platform/LifecycleWatch;)J",                                             \
      (JNIEnv * env, jobject self, jobject watch))                                                                \
    X(void, removeLifecycleWatch, "(J)V", (JNIEnv * env, jobject self, jlong watch))                              \
    X(void, queueWakeUp, "()V", (JNIEnv * env, jobject self))

#endif

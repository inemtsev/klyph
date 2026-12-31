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
    X(jbyteArray, registeredMethods, "()[B", (JNIEnv * env, jobject self))

#endif

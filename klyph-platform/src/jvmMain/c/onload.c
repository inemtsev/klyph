#include "klyphjni.h"

/* The class is JNINativeMethod's; its fields are not const, the strings are never written. */
#define KLYPH_ENTRY(result, name, signature, parameters) {(char *)#name, (char *)signature, (void *)klyph_##name},
static const JNINativeMethod methods[] = {KLYPH_METHODS(KLYPH_ENTRY)};
#undef KLYPH_ENTRY

/* The table as text, one "name(arguments)result" a line, which a test compares with Jni's own functions. */
jbyteArray klyph_registeredMethods(JNIEnv *env, jobject self) {
#define KLYPH_LINE(result, name, signature, parameters) #name signature "\n"
    static const char lines[] = KLYPH_METHODS(KLYPH_LINE);
#undef KLYPH_LINE
    return klyph_text(env, lines);
}

/*
 * Binds Jni's `external fun`s to the functions above, so a function of the table that Jni does not
 * declare, or declares with other types, fails here, when the library loads: RegisterNatives leaves
 * a NoSuchMethodError naming it, which System.loadLibrary throws.
 */
JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    JNIEnv *env;
    if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
    klyph_init_threads(vm);
    jclass jni = (*env)->FindClass(env, "klyph/platform/Jni");
    if (jni == NULL) return JNI_ERR;
    if ((*env)->RegisterNatives(env, jni, methods, sizeof methods / sizeof methods[0]) != JNI_OK) return JNI_ERR;
    return JNI_VERSION_1_6;
}

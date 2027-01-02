/*
 * The start of a game on Android. SDL's activity loads libklyphjni.so and calls its SDL_main on the
 * thread the game runs on, once there is a surface to draw into; on every other system the JVM has
 * a main of its own and this file is empty.
 */
#ifdef __ANDROID__
#include <SDL3/SDL.h>
#include <SDL3/SDL_main.h>

#include "klyphjni.h"

/* Prints the exception, which Android writes to logcat as System.err, and returns the status of a failed run. */
static int fail(JNIEnv *env) {
    (*env)->ExceptionDescribe(env);
    (*env)->ExceptionClear(env);
    return 1;
}

/* Returns the program's arguments, those after the class name, as a String[], or NULL with an exception pending. */
static jobjectArray arguments_from(JNIEnv *env, int count, char **values) {
    jclass string = (*env)->FindClass(env, "java/lang/String");
    if (string == NULL) return NULL;
    jobjectArray arguments = (*env)->NewObjectArray(env, count, string, NULL);
    for (int i = 0; arguments != NULL && i < count; i++) {
        /* SDL made these from Java's strings with JNI's own UTF-8, so this one turns them back. */
        jstring value = (*env)->NewStringUTF(env, values[i]);
        if (value == NULL) return NULL;
        (*env)->SetObjectArrayElement(env, arguments, i, value);
        (*env)->DeleteLocalRef(env, value);
    }
    return arguments;
}

/*
 * Runs `main(String[])` of the class named by the first of the activity's arguments, such as
 * `game.MainKt`, with the rest, and returns 0, or 1 when it threw. argv[0] is SDL's own.
 */
int SDL_main(int argc, char *argv[]) {
    if (argc < 2) {
        SDL_Log("klyph: the activity's getArguments() must start with the name of the class to run, such as game.MainKt.");
        return 1;
    }
    /*
     * SDL's environment for this thread, which needs nothing of this library: an activity that names it as
     * the main shared object and not in getLibraries() has SDL open it with dlopen, so JNI_OnLoad has not
     * run and runs when the game first reaches Jni, which loads it. SDL called from a Java method of its
     * activity, so FindClass looks where the app's classes are.
     */
    JNIEnv *env = SDL_GetAndroidJNIEnv();
    if (env == NULL) {
        SDL_Log("klyph: SDL has no Java environment for the game's thread: %s", SDL_GetError());
        return 1;
    }
    char *name = SDL_strdup(argv[1]);
    if (name == NULL) {
        SDL_Log("klyph: out of memory before the game started.");
        return 1;
    }
    for (char *c = name; *c != '\0'; c++) {
        if (*c == '.') *c = '/';
    }
    jclass program = (*env)->FindClass(env, name);
    SDL_free(name);
    if (program == NULL) return fail(env);
    jmethodID main_method = (*env)->GetStaticMethodID(env, program, "main", "([Ljava/lang/String;)V");
    if (main_method == NULL) return fail(env);
    jobjectArray arguments = arguments_from(env, argc - 2, argv + 2);
    if (arguments == NULL) return fail(env);
    (*env)->CallStaticVoidMethod(env, program, main_method, arguments);
    return (*env)->ExceptionCheck(env) ? fail(env) : 0;
}
#endif

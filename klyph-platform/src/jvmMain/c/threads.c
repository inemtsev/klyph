#include <SDL3/SDL.h>

#include "klyphjni.h"

static JavaVM *java_vm;

/* Set on the threads klyph_thread_env attached, so that each is detached as it ends. */
static SDL_TLSID attached;

void klyph_init_threads(JavaVM *vm) {
    java_vm = vm;
}

static void SDLCALL detach(void *vm) {
    JavaVM *attached_to = vm;
    (*attached_to)->DetachCurrentThread(attached_to);
}

JNIEnv *klyph_thread_env(const char *name) {
    /* Not set while only dlopen has loaded the library, since JNI_OnLoad runs for System.loadLibrary alone. */
    if (java_vm == NULL) return NULL;
    JNIEnv *env = NULL;
    const jint state = (*java_vm)->GetEnv(java_vm, (void **)&env, JNI_VERSION_1_6);
    if (state == JNI_OK) return env;
    if (state != JNI_EDETACHED) return NULL;
    JavaVMAttachArgs arguments = {JNI_VERSION_1_6, (char *)name, NULL};
    /* A daemon thread does not keep a program from ending. The JDK and the NDK declare the second parameter differently. */
    if ((*java_vm)->AttachCurrentThreadAsDaemon(java_vm, (void *)&env, &arguments) != JNI_OK) return NULL;
    /*
     * SDL runs the destructor as its thread's function returns. The destructor of a pthread key runs
     * later, and on macOS too late: the JDK has lost its record of the thread by then, so detaching
     * does nothing and the Thread stays alive for good.
     */
    if (!SDL_SetTLS(&attached, java_vm, detach)) {
        (*java_vm)->DetachCurrentThread(java_vm);
        return NULL;
    }
    return env;
}

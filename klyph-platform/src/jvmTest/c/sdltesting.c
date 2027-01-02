/* SdlTestJni.kt: what the JVM tests ask SDL directly. A library of its own, which only they load. */
#include <SDL3/SDL.h>
#include <jni.h>
#include <stdint.h>
#include <string.h>

#define TEST_FUNCTION(result, name) JNIEXPORT result JNICALL Java_klyph_platform_SdlTestJni_##name

TEST_FUNCTION(void, pushEvent)(JNIEnv *env, jobject self, jint type, jlong timestamp, jint window_id, jint which, jint a,
                               jint b, jboolean flag, jlong touch_id, jlong finger_id, jfloat x, jfloat y, jfloat dx,
                               jfloat dy) {
    SDL_Event event;
    SDL_zero(event);
    event.type = (Uint32)type;
    event.common.timestamp = (Uint64)timestamp;
    switch (event.type) {
        case SDL_EVENT_KEY_DOWN:
        case SDL_EVENT_KEY_UP:
            event.key.key = (SDL_Keycode)a;
            event.key.scancode = (SDL_Scancode)b;
            event.key.repeat = flag;
            break;
        case SDL_EVENT_MOUSE_MOTION:
            event.motion.which = (SDL_MouseID)which;
            event.motion.x = x;
            event.motion.y = y;
            event.motion.xrel = dx;
            event.motion.yrel = dy;
            break;
        case SDL_EVENT_MOUSE_BUTTON_DOWN:
        case SDL_EVENT_MOUSE_BUTTON_UP:
            event.button.which = (SDL_MouseID)which;
            event.button.button = (Uint8)a;
            event.button.clicks = (Uint8)b;
            event.button.x = x;
            event.button.y = y;
            break;
        case SDL_EVENT_MOUSE_WHEEL:
            event.wheel.which = (SDL_MouseID)which;
            event.wheel.direction = flag ? SDL_MOUSEWHEEL_FLIPPED : SDL_MOUSEWHEEL_NORMAL;
            event.wheel.x = x;
            event.wheel.y = y;
            break;
        case SDL_EVENT_FINGER_DOWN:
        case SDL_EVENT_FINGER_MOTION:
        case SDL_EVENT_FINGER_UP:
        case SDL_EVENT_FINGER_CANCELED:
            event.tfinger.touchID = (SDL_TouchID)touch_id;
            event.tfinger.fingerID = (SDL_FingerID)finger_id;
            event.tfinger.windowID = (SDL_WindowID)window_id;
            event.tfinger.x = x;
            event.tfinger.y = y;
            event.tfinger.dx = dx;
            event.tfinger.dy = dy;
            break;
        case SDL_EVENT_GAMEPAD_ADDED:
        case SDL_EVENT_GAMEPAD_REMOVED:
            event.gdevice.which = (SDL_JoystickID)which;
            break;
        case SDL_EVENT_GAMEPAD_BUTTON_DOWN:
        case SDL_EVENT_GAMEPAD_BUTTON_UP:
            event.gbutton.which = (SDL_JoystickID)which;
            event.gbutton.button = (Uint8)a;
            break;
        case SDL_EVENT_GAMEPAD_AXIS_MOTION:
            event.gaxis.which = (SDL_JoystickID)which;
            event.gaxis.axis = (Uint8)a;
            event.gaxis.value = (Sint16)b;
            break;
        case SDL_EVENT_WINDOW_PIXEL_SIZE_CHANGED:
            event.window.data1 = a;
            event.window.data2 = b;
            break;
        case SDL_EVENT_WINDOW_DISPLAY_SCALE_CHANGED:
        case SDL_EVENT_WINDOW_SAFE_AREA_CHANGED:
            event.window.windowID = (SDL_WindowID)window_id;
            break;
        default:
            break;
    }
    SDL_PushEvent(&event);
}

static void push_lifecycle_event(int signal) {
    static const SDL_EventType types[] = {
        SDL_EVENT_WILL_ENTER_BACKGROUND, SDL_EVENT_DID_ENTER_BACKGROUND, SDL_EVENT_WILL_ENTER_FOREGROUND,
        SDL_EVENT_DID_ENTER_FOREGROUND,  SDL_EVENT_LOW_MEMORY,           SDL_EVENT_TERMINATING,
    };
    SDL_Event event;
    SDL_zero(event);
    event.type = types[signal];
    SDL_PushEvent(&event);
}

TEST_FUNCTION(void, pushLifecycleEvent)(JNIEnv *env, jobject self, jint signal) {
    push_lifecycle_event(signal);
}

static int SDLCALL push_on_thread(void *signal) {
    push_lifecycle_event((int)(intptr_t)signal);
    return 0;
}

TEST_FUNCTION(void, pushLifecycleEventOnSdlThread)(JNIEnv *env, jobject self, jint signal) {
    SDL_WaitThread(SDL_CreateThread(push_on_thread, "test pusher", (void *)(intptr_t)signal), NULL);
}

TEST_FUNCTION(void, flushEvents)(JNIEnv *env, jobject self) {
    SDL_FlushEvents(SDL_EVENT_FIRST, SDL_EVENT_LAST);
}

static void SDLCALL push_unqueued_low_memory(void *userdata) {
    (void)userdata;
    push_lifecycle_event(4);
    SDL_FlushEvent(SDL_EVENT_LOW_MEMORY);
}

static int SDLCALL send_low_memory(void *userdata) {
    (void)userdata;
    SDL_Delay(100);
    return SDL_RunOnMainThread(push_unqueued_low_memory, NULL, false);
}

TEST_FUNCTION(jlong, startLowMemorySender)(JNIEnv *env, jobject self) {
    return (jlong)(intptr_t)SDL_CreateThread(send_low_memory, "lifecycle sender", NULL);
}

TEST_FUNCTION(jboolean, finishLowMemorySender)(JNIEnv *env, jobject self, jlong thread) {
    int sent = 0;
    SDL_WaitThread((SDL_Thread *)(intptr_t)thread, &sent);
    return sent != 0;
}

TEST_FUNCTION(jbyteArray, getHint)(JNIEnv *env, jobject self, jbyteArray name) {
    jbyte *chars = (*env)->GetByteArrayElements(env, name, NULL);
    if (chars == NULL) return NULL;
    const char *value = SDL_GetHint((const char *)chars);
    (*env)->ReleaseByteArrayElements(env, name, chars, JNI_ABORT);
    if (value == NULL) return NULL;
    const jsize size = (jsize)strlen(value);
    jbyteArray result = (*env)->NewByteArray(env, size);
    if (result != NULL) (*env)->SetByteArrayRegion(env, result, 0, size, (const jbyte *)value);
    return result;
}

/* Resets the hint for NULL. */
TEST_FUNCTION(void, setVideoDriver)(JNIEnv *env, jobject self, jbyteArray name) {
    if (name == NULL) {
        SDL_ResetHint(SDL_HINT_VIDEO_DRIVER);
        return;
    }
    jbyte *chars = (*env)->GetByteArrayElements(env, name, NULL);
    if (chars == NULL) return;
    SDL_SetHint(SDL_HINT_VIDEO_DRIVER, (const char *)chars);
    (*env)->ReleaseByteArrayElements(env, name, chars, JNI_ABORT);
}

TEST_FUNCTION(jint, getWindowId)(JNIEnv *env, jobject self, jlong window) {
    return (jint)SDL_GetWindowID((SDL_Window *)(intptr_t)window);
}

TEST_FUNCTION(void, setWindowSize)(JNIEnv *env, jobject self, jlong window, jint width, jint height) {
    SDL_SetWindowSize((SDL_Window *)(intptr_t)window, width, height);
}

TEST_FUNCTION(jlong, allocateFloats)(JNIEnv *env, jobject self, jint count) {
    return (jlong)(intptr_t)SDL_calloc((size_t)count, sizeof(jfloat));
}

TEST_FUNCTION(void, readFloats)(JNIEnv *env, jobject self, jlong address, jfloatArray destination) {
    (*env)->SetFloatArrayRegion(env, destination, 0, (*env)->GetArrayLength(env, destination),
                                (const jfloat *)(intptr_t)address);
}

TEST_FUNCTION(void, freeFloats)(JNIEnv *env, jobject self, jlong address) {
    SDL_free((void *)(intptr_t)address);
}

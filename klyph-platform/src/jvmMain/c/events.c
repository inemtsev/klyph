/* EventSource.jvm.kt */
#include <SDL3/SDL.h>
#include <stdlib.h>

#include "klyphjni.h"

/* The elements of the two arrays an event is written into. EventSource.jvm.kt reads them by the same numbers. */
enum { TYPE, TIMESTAMP, WINDOW_ID, WHICH, A, B, FLAG, TOUCH_ID, FINGER_ID, INTEGER_COUNT };
enum { X, Y, DX, DY, FLOAT_COUNT };

/* Writes what EventRecord keeps of an event of this type, reading only the union member of the type. */
static void describe(const SDL_Event *event, jlong *integers, jfloat *floats) {
    integers[TYPE] = event->type;
    integers[TIMESTAMP] = (jlong)event->common.timestamp;
    switch (event->type) {
        case SDL_EVENT_KEY_DOWN:
        case SDL_EVENT_KEY_UP:
            integers[A] = event->key.key;
            integers[B] = event->key.scancode;
            integers[FLAG] = event->key.repeat;
            break;
        case SDL_EVENT_MOUSE_MOTION:
            integers[WHICH] = event->motion.which;
            floats[X] = event->motion.x;
            floats[Y] = event->motion.y;
            floats[DX] = event->motion.xrel;
            floats[DY] = event->motion.yrel;
            break;
        case SDL_EVENT_MOUSE_BUTTON_DOWN:
        case SDL_EVENT_MOUSE_BUTTON_UP:
            integers[WHICH] = event->button.which;
            integers[A] = event->button.button;
            integers[B] = event->button.clicks;
            floats[X] = event->button.x;
            floats[Y] = event->button.y;
            break;
        case SDL_EVENT_MOUSE_WHEEL:
            integers[WHICH] = event->wheel.which;
            integers[FLAG] = event->wheel.direction == SDL_MOUSEWHEEL_FLIPPED;
            floats[X] = event->wheel.x;
            floats[Y] = event->wheel.y;
            break;
        case SDL_EVENT_FINGER_DOWN:
        case SDL_EVENT_FINGER_MOTION:
        case SDL_EVENT_FINGER_UP:
        case SDL_EVENT_FINGER_CANCELED:
            integers[TOUCH_ID] = (jlong)event->tfinger.touchID;
            integers[FINGER_ID] = (jlong)event->tfinger.fingerID;
            integers[WINDOW_ID] = event->tfinger.windowID;
            floats[X] = event->tfinger.x;
            floats[Y] = event->tfinger.y;
            floats[DX] = event->tfinger.dx;
            floats[DY] = event->tfinger.dy;
            break;
        case SDL_EVENT_GAMEPAD_ADDED:
        case SDL_EVENT_GAMEPAD_REMOVED:
            integers[WHICH] = event->gdevice.which;
            break;
        case SDL_EVENT_GAMEPAD_BUTTON_DOWN:
        case SDL_EVENT_GAMEPAD_BUTTON_UP:
            integers[WHICH] = event->gbutton.which;
            integers[A] = event->gbutton.button;
            break;
        case SDL_EVENT_GAMEPAD_AXIS_MOTION:
            integers[WHICH] = event->gaxis.which;
            integers[A] = event->gaxis.axis;
            integers[B] = event->gaxis.value;
            break;
        case SDL_EVENT_WINDOW_PIXEL_SIZE_CHANGED:
            integers[A] = event->window.data1;
            integers[B] = event->window.data2;
            break;
        case SDL_EVENT_WINDOW_DISPLAY_SCALE_CHANGED:
        case SDL_EVENT_WINDOW_SAFE_AREA_CHANGED:
            integers[WINDOW_ID] = event->window.windowID;
            break;
        default:
            break;
    }
}

/* Writes `event` into the arrays, which keep what an earlier event left in the elements its type does not set. */
static void write_event(JNIEnv *env, const SDL_Event *event, jlongArray integers, jfloatArray floats) {
    jlong integer_values[INTEGER_COUNT];
    jfloat float_values[FLOAT_COUNT];
    (*env)->GetLongArrayRegion(env, integers, 0, INTEGER_COUNT, integer_values);
    (*env)->GetFloatArrayRegion(env, floats, 0, FLOAT_COUNT, float_values);
    if ((*env)->ExceptionCheck(env)) return;
    describe(event, integer_values, float_values);
    (*env)->SetLongArrayRegion(env, integers, 0, INTEGER_COUNT, integer_values);
    (*env)->SetFloatArrayRegion(env, floats, 0, FLOAT_COUNT, float_values);
}

jboolean klyph_pollEvent(JNIEnv *env, jobject self, jlongArray integers, jfloatArray floats) {
    SDL_Event event;
    if (!SDL_PollEvent(&event)) return JNI_FALSE;
    write_event(env, &event, integers, floats);
    return JNI_TRUE;
}

jboolean klyph_waitEvent(JNIEnv *env, jobject self, jlongArray integers, jfloatArray floats, jint milliseconds) {
    SDL_Event event;
    if (!SDL_WaitEventTimeout(&event, milliseconds)) return JNI_FALSE;
    write_event(env, &event, integers, floats);
    return JNI_TRUE;
}

void klyph_turnOffTouchEmulation(JNIEnv *env, jobject self) {
    /* klyph turns fingers into the mouse itself, and a pen stays the mouse; SDL must not do either as well. */
    SDL_SetHint(SDL_HINT_TOUCH_MOUSE_EVENTS, "0");
    SDL_SetHint(SDL_HINT_MOUSE_TOUCH_EVENTS, "0");
    SDL_SetHint(SDL_HINT_PEN_TOUCH_EVENTS, "0");
}

jlong klyph_openGamepad(JNIEnv *env, jobject self, jint id) {
    return KLYPH_HANDLE(SDL_OpenGamepad((SDL_JoystickID)id));
}

jbyteArray klyph_getGamepadName(JNIEnv *env, jobject self, jlong gamepad) {
    return klyph_text(env, SDL_GetGamepadName(KLYPH_POINTER(SDL_Gamepad, gamepad)));
}

jboolean klyph_hasGamepadRumble(JNIEnv *env, jobject self, jlong gamepad) {
    const SDL_PropertiesID properties = SDL_GetGamepadProperties(KLYPH_POINTER(SDL_Gamepad, gamepad));
    return SDL_GetBooleanProperty(properties, SDL_PROP_GAMEPAD_CAP_RUMBLE_BOOLEAN, false);
}

void klyph_closeGamepad(JNIEnv *env, jobject self, jlong gamepad) {
    SDL_CloseGamepad(KLYPH_POINTER(SDL_Gamepad, gamepad));
}

/* Runs both motors at `speed`, 0 to 65535. */
void klyph_rumbleGamepad(JNIEnv *env, jobject self, jlong gamepad, jint speed, jint milliseconds) {
    SDL_RumbleGamepad(KLYPH_POINTER(SDL_Gamepad, gamepad), (Uint16)speed, (Uint16)speed, (Uint32)milliseconds);
}

/* Returns 0 when there is no window with that id. */
jfloat klyph_getPixelDensityById(JNIEnv *env, jobject self, jint window_id) {
    SDL_Window *window = SDL_GetWindowFromID((SDL_WindowID)window_id);
    return window == NULL ? 0.0f : SDL_GetWindowPixelDensity(window);
}

/* Writes x, y, width and height into `area`, or returns false, leaving it as it was. */
jboolean klyph_getSafeAreaById(JNIEnv *env, jobject self, jint window_id, jintArray area) {
    SDL_Window *window = SDL_GetWindowFromID((SDL_WindowID)window_id);
    SDL_Rect rect;
    if (window == NULL || !SDL_GetWindowSafeArea(window, &rect)) return JNI_FALSE;
    const jint values[4] = {rect.x, rect.y, rect.w, rect.h};
    (*env)->SetIntArrayRegion(env, area, 0, 4, values);
    return JNI_TRUE;
}

/* What watch_lifecycle is given: the LifecycleWatch, a global reference, and its deliver(int). */
typedef struct {
    jobject watch;
    jmethodID deliver;
} lifecycle_watch;

/* Returns the index in LifecycleSignal of the signal SDL reports with an event of this type, or -1 for any other event. */
static jint signal_of(Uint32 type) {
    switch (type) {
        case SDL_EVENT_WILL_ENTER_BACKGROUND: return 0;
        case SDL_EVENT_DID_ENTER_BACKGROUND: return 1;
        case SDL_EVENT_WILL_ENTER_FOREGROUND: return 2;
        case SDL_EVENT_DID_ENTER_FOREGROUND: return 3;
        case SDL_EVENT_LOW_MEMORY: return 4;
        case SDL_EVENT_TERMINATING: return 5;
        default: return -1;
    }
}

/*
 * SDL calls this for every event it adds, on the thread that adds it, and for the lifecycle events,
 * which on Android come from the thread that pumps. It asks for the environment only for a
 * lifecycle event, so every other one stays in C. No local reference is made, since on a thread SDL
 * started nothing would free it. The return value only matters to an event filter.
 */
static bool SDLCALL watch_lifecycle(void *userdata, SDL_Event *event) {
    const jint signal = signal_of(event->type);
    if (signal < 0) return true;
    const lifecycle_watch *state = userdata;
    JNIEnv *env = klyph_thread_env("klyph events");
    if (env == NULL) return true;
    (*env)->CallVoidMethod(env, state->watch, state->deliver, signal);
    /* deliver keeps the listener's exceptions, so this one is the virtual machine's; SDL must not see it. */
    if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
    return true;
}

static void free_watch(JNIEnv *env, lifecycle_watch *state) {
    if (state->watch != NULL) (*env)->DeleteGlobalRef(env, state->watch);
    free(state);
}

/* Has SDL call watch.deliver with each lifecycle signal and returns the watch's state, or 0 when SDL failed. */
jlong klyph_addLifecycleWatch(JNIEnv *env, jobject self, jobject watch) {
    /* Looked up here: a thread attached from C would not find the program's classes on Android. */
    jmethodID deliver = (*env)->GetMethodID(env, (*env)->GetObjectClass(env, watch), "deliver", "(I)V");
    if (deliver == NULL) return 0;
    lifecycle_watch *state = calloc(1, sizeof *state);
    if (state != NULL) {
        state->deliver = deliver;
        state->watch = (*env)->NewGlobalRef(env, watch);
    }
    if (state == NULL || state->watch == NULL) {
        free(state);
        if (!(*env)->ExceptionCheck(env)) klyph_throw_out_of_memory(env, "There is no memory for an event watch.");
        return 0;
    }
    if (!SDL_AddEventWatch(watch_lifecycle, state)) {
        free_watch(env, state);
        return 0;
    }
    return KLYPH_HANDLE(state);
}

/* SDL calls the watches holding a lock that SDL_RemoveEventWatch takes, so once it returns no other thread is in this one. */
void klyph_removeLifecycleWatch(JNIEnv *env, jobject self, jlong watch) {
    lifecycle_watch *state = KLYPH_POINTER(lifecycle_watch, watch);
    SDL_RemoveEventWatch(watch_lifecycle, state);
    free_watch(env, state);
}

/* SDL_PeepEvents adds the event without calling the watches again. */
void klyph_queueWakeUp(JNIEnv *env, jobject self) {
    SDL_Event event;
    SDL_zero(event);
    event.type = SDL_EVENT_USER;
    SDL_PeepEvents(&event, 1, SDL_ADDEVENT, SDL_EVENT_USER, SDL_EVENT_USER);
}

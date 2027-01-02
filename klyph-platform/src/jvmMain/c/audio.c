/* AudioDevice.jvm.kt */
#include <SDL3/SDL.h>
#include <stdlib.h>

#include "klyphjni.h"

#define CHANNELS 2
#define BYTES_PER_FRAME (CHANNELS * (int)sizeof(float))

/* What the audio thread works with, made before the device opens and freed after it is closed. */
typedef struct {
    jobject callback;    /* the AudioCallback, a global reference */
    jfloatArray buffer;  /* the array its render fills, buffer_frames long, a global reference */
    jmethodID render;    /* its render(int), valid while `callback` keeps the class loaded */
    float *samples;      /* one block, on its way from the array to SDL */
    int buffer_frames;
} callback_state;

static void free_state(JNIEnv *env, callback_state *state) {
    if (state->callback != NULL) (*env)->DeleteGlobalRef(env, state->callback);
    if (state->buffer != NULL) (*env)->DeleteGlobalRef(env, state->buffer);
    free(state->samples);
    free(state);
}

/*
 * SDL calls this on its audio thread whenever the stream needs `additional` more bytes, holding the
 * stream's lock and the device's. It makes no Java object and no local reference: on a thread that
 * is attached here, or by SDL as on Android, no call returns to Java, so a local reference would
 * live as long as the thread. What it leaves unfilled SDL plays as silence.
 */
static void SDLCALL fill_stream(void *userdata, SDL_AudioStream *stream, int additional, int total) {
    (void)total;
    if (additional <= 0) return;
    const callback_state *state = userdata;
    JNIEnv *env = klyph_thread_env("klyph audio");
    if (env == NULL) return;
    int remaining = additional / BYTES_PER_FRAME + (additional % BYTES_PER_FRAME != 0);
    while (remaining > 0) {
        const int frames = SDL_min(remaining, state->buffer_frames);
        (*env)->CallVoidMethod(env, state->callback, state->render, (jint)frames);
        if ((*env)->ExceptionCheck(env)) {
            /* render keeps the renderer's own exceptions, so this one is the virtual machine's; SDL must not see it. */
            (*env)->ExceptionClear(env);
            return;
        }
        /* A copy and not a critical section: SDL takes a lock and may allocate as it is given the samples. */
        (*env)->GetFloatArrayRegion(env, state->buffer, 0, frames * CHANNELS, state->samples);
        SDL_PutAudioStreamData(stream, state->samples, frames * BYTES_PER_FRAME);
        remaining -= frames;
    }
}

/* Returns the state for `callback`, or NULL with an exception pending. */
static callback_state *new_state(JNIEnv *env, jobject callback, jfloatArray buffer, jint buffer_frames) {
    /* Looked up here and not on the audio thread, which, attached from C, would not find the program's classes on Android. */
    jmethodID render = (*env)->GetMethodID(env, (*env)->GetObjectClass(env, callback), "render", "(I)V");
    if (render == NULL) return NULL;
    callback_state *state = calloc(1, sizeof *state);
    if (state != NULL) {
        state->render = render;
        state->buffer_frames = buffer_frames;
        state->samples = malloc((size_t)buffer_frames * BYTES_PER_FRAME);
        /* Each step only once the one before has worked: a NewGlobalRef that failed may leave an exception pending. */
        if (state->samples != NULL) state->callback = (*env)->NewGlobalRef(env, callback);
        if (state->callback != NULL) state->buffer = (*env)->NewGlobalRef(env, buffer);
        if (state->buffer != NULL) return state;
        free_state(env, state);
    }
    if (!(*env)->ExceptionCheck(env)) klyph_throw_out_of_memory(env, "There is no memory for an audio device.");
    return NULL;
}

/*
 * Opens the default playback device, paused, and writes the stream's handle and the callback
 * state's into `handles`. Returns false when SDL failed, which has the reason.
 */
jboolean klyph_openAudioStream(JNIEnv *env, jobject self, jint sample_rate, jint buffer_frames, jobject callback,
                               jfloatArray buffer, jlongArray handles) {
    callback_state *state = new_state(env, callback, buffer, buffer_frames);
    if (state == NULL) return JNI_FALSE;
    char hint[16];
    SDL_snprintf(hint, sizeof hint, "%d", (int)buffer_frames);
    SDL_SetHint(SDL_HINT_AUDIO_DEVICE_SAMPLE_FRAMES, hint);
    const SDL_AudioSpec spec = {SDL_AUDIO_F32, CHANNELS, sample_rate};
    SDL_AudioStream *stream = SDL_OpenAudioDeviceStream(SDL_AUDIO_DEVICE_DEFAULT_PLAYBACK, &spec, fill_stream, state);
    if (stream == NULL) {
        free_state(env, state);
        return JNI_FALSE;
    }
    const jlong opened[2] = {KLYPH_HANDLE(stream), KLYPH_HANDLE(state)};
    (*env)->SetLongArrayRegion(env, handles, 0, 2, opened);
    return JNI_TRUE;
}

jboolean klyph_isAudioStreamPaused(JNIEnv *env, jobject self, jlong stream) {
    return SDL_AudioStreamDevicePaused(KLYPH_POINTER(SDL_AudioStream, stream));
}

jboolean klyph_pauseAudioStream(JNIEnv *env, jobject self, jlong stream) {
    return SDL_PauseAudioStreamDevice(KLYPH_POINTER(SDL_AudioStream, stream));
}

jboolean klyph_resumeAudioStream(JNIEnv *env, jobject self, jlong stream) {
    return SDL_ResumeAudioStreamDevice(KLYPH_POINTER(SDL_AudioStream, stream));
}

/*
 * SDL_DestroyAudioStream closes the device the stream was opened with. For that it takes the device's
 * lock, which SDL's audio thread holds for as long as fill_stream runs, and unbinds the stream before
 * it lets go, so once it returns the callback has ended and is not called again, and `state` is
 * nobody's. It waits here in C, where the virtual machine counts this thread as stopped, so a
 * garbage collection the callback starts or waits for is not held up. The callback must not itself
 * wait for this thread.
 */
void klyph_closeAudioStream(JNIEnv *env, jobject self, jlong stream, jlong state) {
    SDL_DestroyAudioStream(KLYPH_POINTER(SDL_AudioStream, stream));
    free_state(env, KLYPH_POINTER(callback_state, state));
}

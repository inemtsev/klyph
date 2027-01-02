/* AudioSamples.jvm.kt */
#include <SDL3/SDL.h>
#include <stdint.h>

#include "klyphjni.h"

/*
 * Returns `length` bytes of native-order 32-bit floats as a float[], whole frames only, and writes
 * the channels and the sample rate into `format`; NULL with an exception pending.
 */
static jfloatArray float_samples(JNIEnv *env, const Uint8 *data, int length, int channels, int rate, jintArray format) {
    const jint measured[2] = {channels, rate};
    (*env)->SetIntArrayRegion(env, format, 0, 2, measured);
    if ((*env)->ExceptionCheck(env)) return NULL;
    const jsize floats = length / (int)sizeof(jfloat) / channels * channels;
    jfloatArray samples = (*env)->NewFloatArray(env, floats);
    if (samples == NULL) return NULL;
    if (floats > 0) (*env)->SetFloatArrayRegion(env, samples, 0, floats, (const jfloat *)(const void *)data);
    return samples;
}

/*
 * Returns the samples as a float[] and writes the channels and the sample rate into `format`; a
 * String with the reason when SDL has none to give; NULL when SDL failed.
 */
jobject klyph_decodeWav(JNIEnv *env, jobject self, jbyteArray bytes, jintArray format) {
    jsize size = (*env)->GetArrayLength(env, bytes);
    jbyte *file = (*env)->GetByteArrayElements(env, bytes, NULL);
    if (file == NULL) return NULL;
    SDL_AudioSpec source = {0};
    Uint8 *data = NULL;
    Uint32 length = 0;
    SDL_IOStream *io = SDL_IOFromConstMem(file, (size_t)size);
    /* closeio = true: SDL closes the stream on success and on failure. */
    bool loaded = io != NULL && SDL_LoadWAV_IO(io, true, &source, &data, &length);
    (*env)->ReleaseByteArrayElements(env, bytes, file, JNI_ABORT);
    if (!loaded) return NULL;

    const int channels = SDL_min(source.channels, 2);
    jobject result = NULL;
    if (data == NULL || length == 0) {
        result = float_samples(env, NULL, 0, channels, source.freq, format);
    } else if (length > INT32_MAX) {
        result = (*env)->NewStringUTF(env, "it holds more than 2147483647 bytes of audio"); /* ASCII */
    } else if (source.format == SDL_AUDIO_F32 && source.channels <= 2) {
        result = float_samples(env, data, (int)length, channels, source.freq, format);
    } else {
        const SDL_AudioSpec target = {SDL_AUDIO_F32, channels, source.freq};
        Uint8 *converted = NULL;
        int converted_length = 0;
        if (SDL_ConvertAudioSamples(&source, data, (int)length, &target, &converted, &converted_length)) {
            result = float_samples(env, converted, converted == NULL ? 0 : converted_length, channels, source.freq, format);
            SDL_free(converted);
        }
    }
    SDL_free(data);
    return result;
}

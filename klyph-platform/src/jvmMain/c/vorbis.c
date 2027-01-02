/* VorbisStream.jvm.kt */
#define STB_VORBIS_HEADER_ONLY
#define STB_VORBIS_NO_STDIO
#define STB_VORBIS_NO_PUSHDATA_API
#include <stb_vorbis.c>

#include <stdint.h>
#include <stdlib.h>

#include "klyphjni.h"

/* What openVorbis and probeVorbis write for Kotlin: the VorbisFile, or the error in the first slot. */
#define FILE_SLOTS 5

static jboolean write_error(JNIEnv *env, jlongArray file, int error) {
    const jlong slot = error;
    (*env)->SetLongArrayRegion(env, file, 0, 1, &slot);
    return JNI_FALSE;
}

static void write_file(JNIEnv *env, jlongArray file, void *data, stb_vorbis *decoder, stb_vorbis *kept) {
    const stb_vorbis_info info = stb_vorbis_get_info(decoder);
    const jlong slots[FILE_SLOTS] = {
        KLYPH_HANDLE(data), KLYPH_HANDLE(kept), info.channels, info.sample_rate,
        stb_vorbis_stream_length_in_samples(decoder), /* unsigned, so a long file's length stays positive */
    };
    (*env)->SetLongArrayRegion(env, file, 0, FILE_SLOTS, slots);
}

jboolean klyph_openVorbis(JNIEnv *env, jobject self, jbyteArray bytes, jlongArray file) {
    jsize size = (*env)->GetArrayLength(env, bytes);
    unsigned char *data = malloc((size_t)size);
    if (data == NULL) {
        klyph_throw_out_of_memory(env, "There is no memory for a copy of the Ogg Vorbis file.");
        return JNI_FALSE;
    }
    (*env)->GetByteArrayRegion(env, bytes, 0, size, (jbyte *)data);
    int error = 0;
    stb_vorbis *decoder = stb_vorbis_open_memory(data, size, &error, NULL);
    if (decoder == NULL) {
        free(data);
        return write_error(env, file, error);
    }
    write_file(env, file, data, decoder, decoder);
    return JNI_TRUE;
}

jboolean klyph_probeVorbis(JNIEnv *env, jobject self, jbyteArray bytes, jlongArray file) {
    jsize size = (*env)->GetArrayLength(env, bytes);
    /* The virtual machine may copy the bytes here. A critical section would not, but reading a header is too long for one. */
    jbyte *data = (*env)->GetByteArrayElements(env, bytes, NULL);
    if (data == NULL) return JNI_FALSE;
    int error = 0;
    stb_vorbis *decoder = stb_vorbis_open_memory((const unsigned char *)data, size, &error, NULL);
    if (decoder != NULL) {
        write_file(env, file, NULL, decoder, NULL);
        stb_vorbis_close(decoder);
    }
    (*env)->ReleaseByteArrayElements(env, bytes, data, JNI_ABORT);
    return decoder != NULL ? JNI_TRUE : write_error(env, file, error);
}

jlong klyph_allocateVorbisScratch(JNIEnv *env, jobject self, jint floats) {
    float *scratch = malloc((size_t)floats * sizeof(float));
    if (scratch == NULL) klyph_throw_out_of_memory(env, "There is no memory to decode Ogg Vorbis into.");
    return KLYPH_HANDLE(scratch);
}

/*
 * Runs on the thread that mixes, so it makes no Java object. The decoder writes into `scratch` and
 * each block is copied up at once: decoding straight into the array would hold up a garbage
 * collection for as long as it takes.
 */
jint klyph_readVorbis(JNIEnv *env, jobject self, jlong decoder, jlong scratch, jint scratch_frames, jint channels,
                      jfloatArray output, jint destination_offset, jint frames) {
    stb_vorbis *vorbis = KLYPH_POINTER(stb_vorbis, decoder);
    float *buffer = KLYPH_POINTER(float, scratch);
    int total = 0;
    while (total < frames) {
        const int want = frames - total < scratch_frames ? frames - total : scratch_frames;
        const int got = stb_vorbis_get_samples_float_interleaved(vorbis, channels, buffer, want * channels);
        if (got <= 0) break;
        /* VorbisStream has checked that `frames` frames fit from destination_offset, so this cannot overflow. */
        (*env)->SetFloatArrayRegion(env, output, destination_offset + total * channels, got * channels, buffer);
        if ((*env)->ExceptionCheck(env)) break;
        total += got;
        if (got < want) break;
    }
    return total;
}

void klyph_rewindVorbis(JNIEnv *env, jobject self, jlong decoder) {
    stb_vorbis_seek_start(KLYPH_POINTER(stb_vorbis, decoder));
}

void klyph_closeVorbis(JNIEnv *env, jobject self, jlong data, jlong decoder, jlong scratch) {
    stb_vorbis_close(KLYPH_POINTER(stb_vorbis, decoder));
    free(KLYPH_POINTER(float, scratch));
    free(KLYPH_POINTER(unsigned char, data));
}

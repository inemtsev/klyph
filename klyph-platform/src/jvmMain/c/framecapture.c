/* FrameCapture.jvm.kt */
#include <SDL3/SDL.h>

#include "klyphjni.h"

jlong klyph_createDownloadBuffer(JNIEnv *env, jobject self, jlong device, jint size) {
    const SDL_GPUTransferBufferCreateInfo info = {
        .usage = SDL_GPU_TRANSFERBUFFERUSAGE_DOWNLOAD,
        .size = (Uint32)size,
    };
    return KLYPH_HANDLE(SDL_CreateGPUTransferBuffer(KLYPH_POINTER(SDL_GPUDevice, device), &info));
}

void klyph_downloadTexture(JNIEnv *env, jobject self, jlong pass, jlong texture, jint width, jint height,
                           jlong buffer) {
    const SDL_GPUTextureRegion region = {
        .texture = KLYPH_POINTER(SDL_GPUTexture, texture),
        .w = (Uint32)width,
        .h = (Uint32)height,
        .d = 1,
    };
    const SDL_GPUTextureTransferInfo destination = {
        .transfer_buffer = KLYPH_POINTER(SDL_GPUTransferBuffer, buffer),
        .pixels_per_row = (Uint32)width,
        .rows_per_layer = (Uint32)height,
    };
    SDL_DownloadFromGPUTexture(KLYPH_POINTER(SDL_GPUCopyPass, pass), &region, &destination);
}

/* Fills `destination` from the start of the transfer buffer. Returns false when SDL cannot map it. */
jboolean klyph_readTransferBuffer(JNIEnv *env, jobject self, jlong device, jlong buffer, jbyteArray destination) {
    const jsize size = (*env)->GetArrayLength(env, destination);
    SDL_GPUDevice *gpu = KLYPH_POINTER(SDL_GPUDevice, device);
    SDL_GPUTransferBuffer *transfer = KLYPH_POINTER(SDL_GPUTransferBuffer, buffer);
    const jbyte *memory = SDL_MapGPUTransferBuffer(gpu, transfer, false);
    if (memory == NULL) return JNI_FALSE;
    (*env)->SetByteArrayRegion(env, destination, 0, size, memory);
    SDL_UnmapGPUTransferBuffer(gpu, transfer);
    return JNI_TRUE;
}

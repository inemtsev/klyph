/* GpuDevice.jvm.kt */
#include <SDL3/SDL.h>

#include "klyphjni.h"

jboolean klyph_submitCommandBuffer(JNIEnv *env, jobject self, jlong commands) {
    return SDL_SubmitGPUCommandBuffer(KLYPH_POINTER(SDL_GPUCommandBuffer, commands));
}

/* Returns the fence, or 0 when SDL failed. */
jlong klyph_submitCommandBufferAndAcquireFence(JNIEnv *env, jobject self, jlong commands) {
    return KLYPH_HANDLE(SDL_SubmitGPUCommandBufferAndAcquireFence(KLYPH_POINTER(SDL_GPUCommandBuffer, commands)));
}

jboolean klyph_cancelCommandBuffer(JNIEnv *env, jobject self, jlong commands) {
    return SDL_CancelGPUCommandBuffer(KLYPH_POINTER(SDL_GPUCommandBuffer, commands));
}

/* Returns the device, or 0 when no driver takes one of the shader formats in `formats`. */
jlong klyph_createGpuDevice(JNIEnv *env, jobject self, jint formats, jboolean validation) {
    return KLYPH_HANDLE(SDL_CreateGPUDevice((SDL_GPUShaderFormat)formats, validation, NULL));
}

void klyph_destroyGpuDevice(JNIEnv *env, jobject self, jlong device) {
    SDL_DestroyGPUDevice(KLYPH_POINTER(SDL_GPUDevice, device));
}

jbyteArray klyph_getGpuDriverName(JNIEnv *env, jobject self, jlong device) {
    return klyph_text(env, SDL_GetGPUDeviceDriver(KLYPH_POINTER(SDL_GPUDevice, device)));
}

jint klyph_getGpuShaderFormats(JNIEnv *env, jobject self, jlong device) {
    return (jint)SDL_GetGPUShaderFormats(KLYPH_POINTER(SDL_GPUDevice, device));
}

jboolean klyph_claimWindow(JNIEnv *env, jobject self, jlong device, jlong window) {
    return SDL_ClaimWindowForGPUDevice(KLYPH_POINTER(SDL_GPUDevice, device), KLYPH_POINTER(SDL_Window, window));
}

void klyph_unclaimWindow(JNIEnv *env, jobject self, jlong device, jlong window) {
    SDL_ReleaseWindowFromGPUDevice(KLYPH_POINTER(SDL_GPUDevice, device), KLYPH_POINTER(SDL_Window, window));
}

jboolean klyph_setPresentMode(JNIEnv *env, jobject self, jlong device, jlong window, jint mode) {
    return SDL_SetGPUSwapchainParameters(KLYPH_POINTER(SDL_GPUDevice, device), KLYPH_POINTER(SDL_Window, window),
                                         SDL_GPU_SWAPCHAINCOMPOSITION_SDR, (SDL_GPUPresentMode)mode);
}

jboolean klyph_supportsPresentMode(JNIEnv *env, jobject self, jlong device, jlong window, jint mode) {
    return SDL_WindowSupportsGPUPresentMode(KLYPH_POINTER(SDL_GPUDevice, device), KLYPH_POINTER(SDL_Window, window),
                                            (SDL_GPUPresentMode)mode);
}

jint klyph_getSwapchainFormat(JNIEnv *env, jobject self, jlong device, jlong window) {
    return (jint)SDL_GetGPUSwapchainTextureFormat(KLYPH_POINTER(SDL_GPUDevice, device),
                                                  KLYPH_POINTER(SDL_Window, window));
}

jlong klyph_acquireCommandBuffer(JNIEnv *env, jobject self, jlong device) {
    return KLYPH_HANDLE(SDL_AcquireGPUCommandBuffer(KLYPH_POINTER(SDL_GPUDevice, device)));
}

jboolean klyph_waitForFence(JNIEnv *env, jobject self, jlong device, jlong fence) {
    SDL_GPUFence *const fences[] = {KLYPH_POINTER(SDL_GPUFence, fence)};
    return SDL_WaitForGPUFences(KLYPH_POINTER(SDL_GPUDevice, device), true, fences, 1);
}

/* Pushes 16 bytes, the size uniforms are padded to: `value` and three zeros. */
void klyph_pushVertexUniformUInt(JNIEnv *env, jobject self, jlong commands, jint slot, jint value) {
    const Uint32 values[4] = {(Uint32)value, 0, 0, 0};
    SDL_PushGPUVertexUniformData(KLYPH_POINTER(SDL_GPUCommandBuffer, commands), (Uint32)slot, values, sizeof values);
}

void klyph_setScissor(JNIEnv *env, jobject self, jlong pass, jint x, jint y, jint width, jint height) {
    const SDL_Rect rect = {x, y, width, height};
    SDL_SetGPUScissor(KLYPH_POINTER(SDL_GPURenderPass, pass), &rect);
}

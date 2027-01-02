/* GpuCommands.jvm.kt. Every struct lives on the stack and starts zeroed, so recording a frame allocates nothing. */
#include <SDL3/SDL.h>

#include "klyphjni.h"

/* Uniforms up to this many floats, a matrix and a vector, cross on the stack. */
#define MAX_INLINE_UNIFORM_FLOATS 20

void klyph_endCopyPass(JNIEnv *env, jobject self, jlong pass) {
    SDL_EndGPUCopyPass(KLYPH_POINTER(SDL_GPUCopyPass, pass));
}

void klyph_endRenderPass(JNIEnv *env, jobject self, jlong pass) {
    SDL_EndGPURenderPass(KLYPH_POINTER(SDL_GPURenderPass, pass));
}

/*
 * Waits for the swapchain's next texture and writes its handle, 0 when there is none to draw into,
 * its width and its height into `acquired`. Returns false, writing nothing, when SDL failed.
 */
jboolean klyph_acquireSwapchainTexture(JNIEnv *env, jobject self, jlong commands, jlong window, jlongArray acquired) {
    SDL_GPUTexture *texture = NULL;
    Uint32 width = 0;
    Uint32 height = 0;
    if (!SDL_WaitAndAcquireGPUSwapchainTexture(KLYPH_POINTER(SDL_GPUCommandBuffer, commands),
                                               KLYPH_POINTER(SDL_Window, window), &texture, &width, &height)) {
        return JNI_FALSE;
    }
    const jlong values[3] = {KLYPH_HANDLE(texture), width, height};
    (*env)->SetLongArrayRegion(env, acquired, 0, 3, values);
    return JNI_TRUE;
}

jlong klyph_beginCopyPass(JNIEnv *env, jobject self, jlong commands) {
    return KLYPH_HANDLE(SDL_BeginGPUCopyPass(KLYPH_POINTER(SDL_GPUCommandBuffer, commands)));
}

void klyph_uploadToBuffer(JNIEnv *env, jobject self, jlong pass, jlong source, jlong destination, jint size,
                          jboolean cycle, jint source_offset, jint destination_offset) {
    const SDL_GPUTransferBufferLocation location = {
        .transfer_buffer = KLYPH_POINTER(SDL_GPUTransferBuffer, source),
        .offset = (Uint32)source_offset,
    };
    const SDL_GPUBufferRegion region = {
        .buffer = KLYPH_POINTER(SDL_GPUBuffer, destination),
        .offset = (Uint32)destination_offset,
        .size = (Uint32)size,
    };
    SDL_UploadToGPUBuffer(KLYPH_POINTER(SDL_GPUCopyPass, pass), &location, &region, cycle);
}

void klyph_uploadToTexture(JNIEnv *env, jobject self, jlong pass, jlong source, jlong destination, jint width,
                           jint height, jint source_offset, jint x, jint y) {
    const SDL_GPUTextureTransferInfo transfer = {
        .transfer_buffer = KLYPH_POINTER(SDL_GPUTransferBuffer, source),
        .offset = (Uint32)source_offset,
        .pixels_per_row = (Uint32)width,
        .rows_per_layer = (Uint32)height,
    };
    const SDL_GPUTextureRegion region = {
        .texture = KLYPH_POINTER(SDL_GPUTexture, destination),
        .x = (Uint32)x,
        .y = (Uint32)y,
        .w = (Uint32)width,
        .h = (Uint32)height,
        .d = 1,
    };
    SDL_UploadToGPUTexture(KLYPH_POINTER(SDL_GPUCopyPass, pass), &transfer, &region, false);
}

void klyph_blitTexture(JNIEnv *env, jobject self, jlong commands, jlong source, jlong destination, jint width,
                       jint height) {
    const SDL_GPUBlitInfo info = {
        .source = {.texture = KLYPH_POINTER(SDL_GPUTexture, source), .w = (Uint32)width, .h = (Uint32)height},
        .destination = {.texture = KLYPH_POINTER(SDL_GPUTexture, destination), .w = (Uint32)width, .h = (Uint32)height},
        .load_op = SDL_GPU_LOADOP_DONT_CARE,
        .filter = SDL_GPU_FILTER_NEAREST,
    };
    SDL_BlitGPUTexture(KLYPH_POINTER(SDL_GPUCommandBuffer, commands), &info);
}

jlong klyph_beginRenderPass(JNIEnv *env, jobject self, jlong commands, jlong target, jfloat red, jfloat green,
                            jfloat blue, jfloat alpha, jboolean cycle) {
    const SDL_GPUColorTargetInfo info = {
        .texture = KLYPH_POINTER(SDL_GPUTexture, target),
        .clear_color = {red, green, blue, alpha},
        .load_op = SDL_GPU_LOADOP_CLEAR,
        .store_op = SDL_GPU_STOREOP_STORE,
        .cycle = cycle,
    };
    return KLYPH_HANDLE(SDL_BeginGPURenderPass(KLYPH_POINTER(SDL_GPUCommandBuffer, commands), &info, 1, NULL));
}

void klyph_pushVertexUniforms(JNIEnv *env, jobject self, jlong commands, jint slot, jfloatArray floats) {
    const jsize count = (*env)->GetArrayLength(env, floats);
    const Uint32 size = (Uint32)count * sizeof(jfloat);
    SDL_GPUCommandBuffer *buffer = KLYPH_POINTER(SDL_GPUCommandBuffer, commands);
    if (count <= MAX_INLINE_UNIFORM_FLOATS) {
        jfloat values[MAX_INLINE_UNIFORM_FLOATS];
        (*env)->GetFloatArrayRegion(env, floats, 0, count, values);
        SDL_PushGPUVertexUniformData(buffer, (Uint32)slot, values, size);
        return;
    }
    jfloat *values = (*env)->GetFloatArrayElements(env, floats, NULL);
    if (values == NULL) return;
    SDL_PushGPUVertexUniformData(buffer, (Uint32)slot, values, size);
    (*env)->ReleaseFloatArrayElements(env, floats, values, JNI_ABORT);
}

void klyph_bindPipeline(JNIEnv *env, jobject self, jlong pass, jlong pipeline) {
    SDL_BindGPUGraphicsPipeline(KLYPH_POINTER(SDL_GPURenderPass, pass),
                                KLYPH_POINTER(SDL_GPUGraphicsPipeline, pipeline));
}

void klyph_bindVertexStorageBuffer(JNIEnv *env, jobject self, jlong pass, jint slot, jlong buffer) {
    SDL_GPUBuffer *const buffers[] = {KLYPH_POINTER(SDL_GPUBuffer, buffer)};
    SDL_BindGPUVertexStorageBuffers(KLYPH_POINTER(SDL_GPURenderPass, pass), (Uint32)slot, buffers, 1);
}

void klyph_bindFragmentSampler(JNIEnv *env, jobject self, jlong pass, jint slot, jlong texture, jlong sampler) {
    const SDL_GPUTextureSamplerBinding binding = {
        .texture = KLYPH_POINTER(SDL_GPUTexture, texture),
        .sampler = KLYPH_POINTER(SDL_GPUSampler, sampler),
    };
    SDL_BindGPUFragmentSamplers(KLYPH_POINTER(SDL_GPURenderPass, pass), (Uint32)slot, &binding, 1);
}

void klyph_draw(JNIEnv *env, jobject self, jlong pass, jint vertex_count, jint first_vertex) {
    SDL_DrawGPUPrimitives(KLYPH_POINTER(SDL_GPURenderPass, pass), (Uint32)vertex_count, 1, (Uint32)first_vertex, 0);
}

/*
 * GpuResources.jvm.kt. Each create returns 0 when SDL failed. The enums cross as SDL's own values,
 * which Kotlin has from the generated SdlConstants.kt and sdlconstants.c checks.
 *
 * The copies into transfer memory use Get<Type>ArrayRegion, which copies straight from the Java
 * array to the mapped address and holds no lock the collector waits for.
 */
#include <SDL3/SDL.h>

#include "klyphjni.h"

jlong klyph_createTransferBuffer(JNIEnv *env, jobject self, jlong device, jint size) {
    const SDL_GPUTransferBufferCreateInfo info = {
        .usage = SDL_GPU_TRANSFERBUFFERUSAGE_UPLOAD,
        .size = (Uint32)size,
    };
    return KLYPH_HANDLE(SDL_CreateGPUTransferBuffer(KLYPH_POINTER(SDL_GPUDevice, device), &info));
}

void klyph_releaseTransferBuffer(JNIEnv *env, jobject self, jlong device, jlong buffer) {
    SDL_ReleaseGPUTransferBuffer(KLYPH_POINTER(SDL_GPUDevice, device), KLYPH_POINTER(SDL_GPUTransferBuffer, buffer));
}

jlong klyph_createBuffer(JNIEnv *env, jobject self, jlong device, jint usage, jint size) {
    const SDL_GPUBufferCreateInfo info = {.usage = (SDL_GPUBufferUsageFlags)usage, .size = (Uint32)size};
    return KLYPH_HANDLE(SDL_CreateGPUBuffer(KLYPH_POINTER(SDL_GPUDevice, device), &info));
}

void klyph_releaseBuffer(JNIEnv *env, jobject self, jlong device, jlong buffer) {
    SDL_ReleaseGPUBuffer(KLYPH_POINTER(SDL_GPUDevice, device), KLYPH_POINTER(SDL_GPUBuffer, buffer));
}

/* Copies all of `bytes` to byte `offset` of the transfer buffer. Returns false when SDL cannot map it. */
jboolean klyph_writeBytes(JNIEnv *env, jobject self, jlong device, jlong buffer, jbyteArray bytes, jint offset,
                          jboolean cycle) {
    const jsize size = (*env)->GetArrayLength(env, bytes);
    SDL_GPUDevice *gpu = KLYPH_POINTER(SDL_GPUDevice, device);
    SDL_GPUTransferBuffer *transfer = KLYPH_POINTER(SDL_GPUTransferBuffer, buffer);
    jbyte *memory = SDL_MapGPUTransferBuffer(gpu, transfer, cycle);
    if (memory == NULL) return JNI_FALSE;
    (*env)->GetByteArrayRegion(env, bytes, 0, size, memory + offset);
    SDL_UnmapGPUTransferBuffer(gpu, transfer);
    return JNI_TRUE;
}

/* Copies the first `count` floats to the start of the transfer buffer. Returns false when SDL cannot map it. */
jboolean klyph_writeFloats(JNIEnv *env, jobject self, jlong device, jlong buffer, jfloatArray floats, jint count,
                           jboolean cycle) {
    SDL_GPUDevice *gpu = KLYPH_POINTER(SDL_GPUDevice, device);
    SDL_GPUTransferBuffer *transfer = KLYPH_POINTER(SDL_GPUTransferBuffer, buffer);
    jfloat *memory = SDL_MapGPUTransferBuffer(gpu, transfer, cycle);
    if (memory == NULL) return JNI_FALSE;
    (*env)->GetFloatArrayRegion(env, floats, 0, count, memory);
    SDL_UnmapGPUTransferBuffer(gpu, transfer);
    return JNI_TRUE;
}

/* Returns the address of the transfer buffer's memory, or 0 when SDL cannot map it. */
jlong klyph_mapTransferBuffer(JNIEnv *env, jobject self, jlong device, jlong buffer, jboolean cycle) {
    return KLYPH_HANDLE(SDL_MapGPUTransferBuffer(KLYPH_POINTER(SDL_GPUDevice, device),
                                                 KLYPH_POINTER(SDL_GPUTransferBuffer, buffer), cycle));
}

/* Copies the first `count` floats to `memory`, which klyph_mapTransferBuffer returned for the buffer, and unmaps it. */
void klyph_unmapTransferBuffer(JNIEnv *env, jobject self, jlong device, jlong buffer, jlong memory, jfloatArray floats,
                               jint count) {
    if (count > 0) (*env)->GetFloatArrayRegion(env, floats, 0, count, KLYPH_POINTER(jfloat, memory));
    SDL_UnmapGPUTransferBuffer(KLYPH_POINTER(SDL_GPUDevice, device), KLYPH_POINTER(SDL_GPUTransferBuffer, buffer));
}

jlong klyph_createTexture(JNIEnv *env, jobject self, jlong device, jint width, jint height, jint format, jint usage) {
    const SDL_GPUTextureCreateInfo info = {
        .type = SDL_GPU_TEXTURETYPE_2D,
        .format = (SDL_GPUTextureFormat)format,
        .usage = (SDL_GPUTextureUsageFlags)usage,
        .width = (Uint32)width,
        .height = (Uint32)height,
        .layer_count_or_depth = 1,
        .num_levels = 1,
    };
    return KLYPH_HANDLE(SDL_CreateGPUTexture(KLYPH_POINTER(SDL_GPUDevice, device), &info));
}

void klyph_releaseTexture(JNIEnv *env, jobject self, jlong device, jlong texture) {
    SDL_ReleaseGPUTexture(KLYPH_POINTER(SDL_GPUDevice, device), KLYPH_POINTER(SDL_GPUTexture, texture));
}

jlong klyph_createSampler(JNIEnv *env, jobject self, jlong device, jint filter, jint address_mode) {
    const SDL_GPUSamplerCreateInfo info = {
        .min_filter = (SDL_GPUFilter)filter,
        .mag_filter = (SDL_GPUFilter)filter,
        .mipmap_mode = SDL_GPU_SAMPLERMIPMAPMODE_NEAREST,
        .address_mode_u = (SDL_GPUSamplerAddressMode)address_mode,
        .address_mode_v = (SDL_GPUSamplerAddressMode)address_mode,
        .address_mode_w = SDL_GPU_SAMPLERADDRESSMODE_CLAMP_TO_EDGE,
    };
    return KLYPH_HANDLE(SDL_CreateGPUSampler(KLYPH_POINTER(SDL_GPUDevice, device), &info));
}

void klyph_releaseSampler(JNIEnv *env, jobject self, jlong device, jlong sampler) {
    SDL_ReleaseGPUSampler(KLYPH_POINTER(SDL_GPUDevice, device), KLYPH_POINTER(SDL_GPUSampler, sampler));
}

jlong klyph_createShader(JNIEnv *env, jobject self, jlong device, jbyteArray code, jint format, jint stage,
                         jbyteArray entry_point, jint samplers, jint storage_textures, jint storage_buffers,
                         jint uniform_buffers) {
    const jsize size = (*env)->GetArrayLength(env, code);
    const char *entry = klyph_string(env, entry_point);
    if (entry == NULL) return 0;
    /* An array's elements start on four bytes or more, as SPIR-V's words need. */
    jbyte *bytes = (*env)->GetByteArrayElements(env, code, NULL);
    jlong shader = 0;
    if (bytes != NULL) {
        const SDL_GPUShaderCreateInfo info = {
            .code_size = (size_t)size,
            .code = (const Uint8 *)bytes,
            .entrypoint = entry,
            .format = (SDL_GPUShaderFormat)format,
            .stage = (SDL_GPUShaderStage)stage,
            .num_samplers = (Uint32)samplers,
            .num_storage_textures = (Uint32)storage_textures,
            .num_storage_buffers = (Uint32)storage_buffers,
            .num_uniform_buffers = (Uint32)uniform_buffers,
        };
        shader = KLYPH_HANDLE(SDL_CreateGPUShader(KLYPH_POINTER(SDL_GPUDevice, device), &info));
        (*env)->ReleaseByteArrayElements(env, code, bytes, JNI_ABORT);
    }
    klyph_release_string(env, entry_point, entry);
    return shader;
}

void klyph_releaseShader(JNIEnv *env, jobject self, jlong device, jlong shader) {
    SDL_ReleaseGPUShader(KLYPH_POINTER(SDL_GPUDevice, device), KLYPH_POINTER(SDL_GPUShader, shader));
}

/* The factors multiply the colors; alpha is always `src + dst * (1 - src.a)`. They count only with `blends`. */
jlong klyph_createGraphicsPipeline(JNIEnv *env, jobject self, jlong device, jlong vertex, jlong fragment, jint format,
                                   jboolean blends, jint source_factor, jint destination_factor) {
    SDL_GPUColorTargetDescription target = {.format = (SDL_GPUTextureFormat)format};
    if (blends) {
        target.blend_state = (SDL_GPUColorTargetBlendState){
            .src_color_blendfactor = (SDL_GPUBlendFactor)source_factor,
            .dst_color_blendfactor = (SDL_GPUBlendFactor)destination_factor,
            .color_blend_op = SDL_GPU_BLENDOP_ADD,
            .src_alpha_blendfactor = SDL_GPU_BLENDFACTOR_ONE,
            .dst_alpha_blendfactor = SDL_GPU_BLENDFACTOR_ONE_MINUS_SRC_ALPHA,
            .alpha_blend_op = SDL_GPU_BLENDOP_ADD,
            .enable_blend = true,
        };
    }
    const SDL_GPUGraphicsPipelineCreateInfo info = {
        .vertex_shader = KLYPH_POINTER(SDL_GPUShader, vertex),
        .fragment_shader = KLYPH_POINTER(SDL_GPUShader, fragment),
        .primitive_type = SDL_GPU_PRIMITIVETYPE_TRIANGLELIST,
        .target_info = {.color_target_descriptions = &target, .num_color_targets = 1},
    };
    return KLYPH_HANDLE(SDL_CreateGPUGraphicsPipeline(KLYPH_POINTER(SDL_GPUDevice, device), &info));
}

void klyph_releasePipeline(JNIEnv *env, jobject self, jlong device, jlong pipeline) {
    SDL_ReleaseGPUGraphicsPipeline(KLYPH_POINTER(SDL_GPUDevice, device),
                                   KLYPH_POINTER(SDL_GPUGraphicsPipeline, pipeline));
}

void klyph_releaseFence(JNIEnv *env, jobject self, jlong device, jlong fence) {
    SDL_ReleaseGPUFence(KLYPH_POINTER(SDL_GPUDevice, device), KLYPH_POINTER(SDL_GPUFence, fence));
}

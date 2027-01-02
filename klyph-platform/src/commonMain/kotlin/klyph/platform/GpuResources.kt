// The internal expect functions that do the GPU resources' native work are kept in their file, beside the functions that call them.
@file:Suppress("TooManyFunctions")

package klyph.platform

import klyph.platform.sdl.SDL_GPU_BUFFERUSAGE_GRAPHICS_STORAGE_READ
import klyph.platform.sdl.SDL_GPU_BUFFERUSAGE_INDEX
import klyph.platform.sdl.SDL_GPU_BUFFERUSAGE_VERTEX
import klyph.platform.sdl.SDL_GPU_FILTER_LINEAR
import klyph.platform.sdl.SDL_GPU_FILTER_NEAREST
import klyph.platform.sdl.SDL_GPU_SAMPLERADDRESSMODE_CLAMP_TO_EDGE
import klyph.platform.sdl.SDL_GPU_SAMPLERADDRESSMODE_REPEAT
import klyph.platform.sdl.SDL_GPU_SHADERSTAGE_FRAGMENT
import klyph.platform.sdl.SDL_GPU_SHADERSTAGE_VERTEX
import klyph.platform.sdl.SDL_GPU_TEXTUREUSAGE_COLOR_TARGET
import klyph.platform.sdl.SDL_GPU_TEXTUREUSAGE_SAMPLER
import kotlin.jvm.JvmInline

/**
 * A texture owned by the GPU. Swapchain textures are valid only for the frame they were acquired
 * in; created textures live until [GpuDevice.release].
 */
@KlyphPlatformApi
@JvmInline
public value class GpuTexture @PublishedApi internal constructor(
    /** The address of the native object. */
    internal val address: Long,
) {
    override fun toString(): String = "GpuTexture"
}

/**
 * A buffer in GPU memory. Fill it through a [TransferBuffer] and a [CopyPass].
 */
@KlyphPlatformApi
@JvmInline
public value class GpuBuffer internal constructor(
    /** The address of the native object. */
    internal val address: Long,
) {
    override fun toString(): String = "GpuBuffer"
}

/**
 * CPU-visible staging memory used to move data to the GPU. Map it, write, unmap, then upload in a [CopyPass].
 */
@KlyphPlatformApi
@JvmInline
public value class TransferBuffer internal constructor(
    /** The address of the native object. */
    internal val address: Long,
) {
    override fun toString(): String = "TransferBuffer"
}

/** What a [MappedFloats] points at: native memory, or on the JVM an array that [GpuDevice.unmap] copies from. */
internal expect class MappedMemory

/**
 * Mapped transfer-buffer memory, addressed as 32-bit floats. Valid until [GpuDevice.unmap].
 * The setters inline to plain stores, so filling a buffer allocates nothing.
 */
@KlyphPlatformApi
@JvmInline
public value class MappedFloats @PublishedApi internal constructor(
    @PublishedApi internal val rawAddress: MappedMemory,
) {
    /** Writes [value] at float [index]. No bounds check: the caller owns the buffer size. */
    @Suppress("NOTHING_TO_INLINE")
    public inline operator fun set(index: Int, value: Float) {
        platformSetFloat(rawAddress, index, value)
    }

    /**
     * Copies [count] floats from [source] starting at [sourceStart] into this mapping at
     * [destinationIndex]. The caller owns the mapped buffer size.
     *
     * @throws IllegalArgumentException if [destinationIndex] is negative or the source slice is out of bounds.
     */
    public fun copyFrom(
        source: FloatArray,
        destinationIndex: Int,
        sourceStart: Int = 0,
        count: Int = source.size - sourceStart,
    ) {
        require(destinationIndex >= 0) { "Destination index $destinationIndex is negative." }
        require(sourceStart in 0..source.size && count in 0..(source.size - sourceStart)) {
            "Copy slice [$sourceStart, $count] is outside 0..${source.size}."
        }
        if (count == 0) return
        platformCopyFloats(source, sourceStart, rawAddress, destinationIndex, count)
    }

    override fun toString(): String = "MappedFloats"
}

/**
 * Sampling state for textures: filtering and addressing.
 */
@KlyphPlatformApi
@JvmInline
public value class Sampler internal constructor(
    /** The address of the native object. */
    internal val address: Long,
) {
    override fun toString(): String = "Sampler"
}

/**
 * A compiled shader stage.
 */
@KlyphPlatformApi
@JvmInline
public value class GpuShader internal constructor(
    /** The address of the native object. */
    internal val address: Long,
) {
    override fun toString(): String = "GpuShader"
}

/**
 * A graphics pipeline: shaders plus fixed-function state, for triangle lists without vertex
 * buffers. Vertex data is pulled from storage buffers by vertex index.
 */
@KlyphPlatformApi
@JvmInline
public value class GraphicsPipeline internal constructor(
    /** The address of the native object. */
    internal val address: Long,
) {
    override fun toString(): String = "GraphicsPipeline"
}

/**
 * What a [GpuBuffer] is bound as.
 */
@KlyphPlatformApi
public enum class BufferUsage(internal val bits: UInt) {
    /** Holds vertex data. */
    VERTEX(SDL_GPU_BUFFERUSAGE_VERTEX),

    /** Holds index data. */
    INDEX(SDL_GPU_BUFFERUSAGE_INDEX),

    /** Read by shaders as a storage buffer; the vertex-pulling path uses this. */
    STORAGE_READ(SDL_GPU_BUFFERUSAGE_GRAPHICS_STORAGE_READ),
}

/**
 * How a sampler picks texels when a texture is scaled.
 */
public enum class SamplerFilter(internal val raw: UInt) {
    /** Picks the closest texel. Right for pixel art. */
    NEAREST(SDL_GPU_FILTER_NEAREST),

    /** Blends the surrounding texels. */
    LINEAR(SDL_GPU_FILTER_LINEAR),
}

/**
 * How a sampler reads a texture at texture coordinates outside the range from 0 to 1, where 0 is
 * the texture's left or top edge and 1 its right or bottom edge, on both axes. A sprite meets such
 * coordinates when it repeats one texture across an area larger than the texture.
 */
public enum class SamplerAddress(internal val raw: UInt) {
    /** Reads the texel at the nearest edge, so the texture never repeats. Right for images and atlases. */
    CLAMP(SDL_GPU_SAMPLERADDRESSMODE_CLAMP_TO_EDGE),

    /**
     * Wraps around, so a coordinate of 2.25 reads where 0.25 does and the texture tiles. With
     * [SamplerFilter.LINEAR] the texels at one edge blend with those at the opposite edge, which
     * keeps repeats seamless and tints the border of a texture that is drawn only once.
     */
    REPEAT(SDL_GPU_SAMPLERADDRESSMODE_REPEAT),
}

/**
 * Pipeline stage a [GpuShader] runs in.
 */
@KlyphPlatformApi
public enum class ShaderStage(internal val raw: UInt) {
    /** Runs once per vertex. */
    VERTEX(SDL_GPU_SHADERSTAGE_VERTEX),

    /** Runs once per covered pixel. */
    FRAGMENT(SDL_GPU_SHADERSTAGE_FRAGMENT),
}

/**
 * How a pipeline combines its output with what is already in the color target.
 */
@KlyphPlatformApi
public enum class BlendMode {
    /** Output replaces the target. */
    NONE,

    /** Straight alpha: `out = src * src.a + dst * (1 - src.a)`. */
    ALPHA,

    /** Premultiplied alpha: `out = src + dst * (1 - src.a)`. */
    PREMULTIPLIED,

    /** Adds the output to the target. */
    ADDITIVE,
}

/**
 * Whether a map or upload may hand out fresh memory when the previous contents are still in use
 * by the GPU. Cycling avoids a stall but discards the old contents.
 */
@KlyphPlatformApi
public enum class Cycle {
    /** Reuse the same memory. Correct only when the GPU is done with it. */
    KEEP,

    /** Take fresh memory if the old is busy. Use for data rewritten every frame. */
    CYCLE,
}

/**
 * What a created texture is used for.
 */
@KlyphPlatformApi
public enum class TextureUsage(internal val bits: UInt) {
    /** Read by shaders through a sampler. */
    SAMPLED(SDL_GPU_TEXTUREUSAGE_SAMPLER),

    /** Drawn into by a render pass, and also readable by shaders. */
    RENDER_TARGET(SDL_GPU_TEXTUREUSAGE_COLOR_TARGET or SDL_GPU_TEXTUREUSAGE_SAMPLER),
}

/**
 * One shader compiled for every backend: MSL source for Metal, SPIR-V for Vulkan and DXIL for
 * Direct3D 12, with the resource counts SDL needs. Produced by the `compileShaders` build task
 * from HLSL; create the backend's shader with [GpuDevice.createShader].
 */
@KlyphPlatformApi
public class CompiledShader(
    /** The pipeline stage the shader runs in. */
    public val stage: ShaderStage,
    private val msl: String,
    private val spirvBase64: String,
    private val dxilBase64: String,
    /** Number of texture samplers the shader reads. */
    public val samplers: Int,
    /** Number of read-only storage textures the shader reads. */
    public val storageTextures: Int,
    /** Number of read-only storage buffers the shader reads. */
    public val storageBuffers: Int,
    /** Number of uniform buffers the shader reads. */
    public val uniformBuffers: Int,
) {
    /** Returns the code for [format], and the entry point name that code uses. */
    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    internal fun code(format: ShaderFormat): Pair<ByteArray, String> = when (format) {
        // SPIRV-Cross renames `main` because Metal reserves it.
        ShaderFormat.MSL -> msl.encodeToByteArray() to "main0"
        ShaderFormat.SPIRV -> kotlin.io.encoding.Base64.decode(spirvBase64) to "main"
        ShaderFormat.DXIL -> kotlin.io.encoding.Base64.decode(dxilBase64) to "main"
    }

    override fun toString(): String =
        "CompiledShader(stage=$stage, samplers=$samplers, storageBuffers=$storageBuffers, uniformBuffers=$uniformBuffers)"
}

/**
 * Creates a buffer of [sizeInBytes] bytes for [usage].
 *
 * @throws IllegalArgumentException if [sizeInBytes] is not positive.
 * @throws SdlException if the GPU cannot allocate it.
 */
@KlyphPlatformApi
public fun GpuDevice.createBuffer(usage: BufferUsage, sizeInBytes: Int): GpuBuffer {
    require(sizeInBytes > 0) { "Buffer size $sizeInBytes is not positive." }
    val buffer = platformCreateBuffer(address, usage, sizeInBytes)
    if (buffer == 0L) sdlFailure("SDL_CreateGPUBuffer")
    return GpuBuffer(buffer)
}

/** Frees [buffer]. Work already submitted may still read it; SDL defers the actual release. */
@KlyphPlatformApi
public fun GpuDevice.release(buffer: GpuBuffer) {
    platformReleaseBuffer(address, buffer.address)
}

/**
 * Creates an upload staging buffer of [sizeInBytes] bytes.
 *
 * @throws IllegalArgumentException if [sizeInBytes] is not positive.
 * @throws SdlException if it cannot be allocated.
 */
@KlyphPlatformApi
public fun GpuDevice.createTransferBuffer(sizeInBytes: Int): TransferBuffer {
    require(sizeInBytes > 0) { "Transfer buffer size $sizeInBytes is not positive." }
    val buffer = platformCreateTransferBuffer(address, sizeInBytes)
    if (buffer == 0L) sdlFailure("SDL_CreateGPUTransferBuffer")
    return TransferBuffer(buffer)
}

/** Frees [buffer]. */
@KlyphPlatformApi
public fun GpuDevice.release(buffer: TransferBuffer) {
    platformReleaseTransferBuffer(address, buffer.address)
}

/**
 * Maps [buffer] for writing and returns its memory as floats. Call [unmap] before uploading.
 *
 * @throws SdlException if mapping fails.
 */
@KlyphPlatformApi
public fun GpuDevice.map(buffer: TransferBuffer, cycle: Cycle): MappedFloats {
    return MappedFloats(platformMapTransferBuffer(address, buffer.address, cycle))
}

/**
 * Ends a mapping started with [map]. The [MappedFloats] handed out is invalid afterwards.
 *
 * [floatCount] is how many floats from the start of the mapping hold something to upload, by default
 * all of them; what lies past them is not defined afterwards. On the JVM a mapping is an array that
 * this call copies to the GPU's memory, so a count that leaves out the unused end of a large buffer
 * saves that part of the copy. Kotlin/Native writes to the memory itself and copies nothing.
 *
 * @throws IllegalArgumentException if [floatCount] is negative.
 */
@KlyphPlatformApi
public fun GpuDevice.unmap(buffer: TransferBuffer, floatCount: Int = Int.MAX_VALUE) {
    require(floatCount >= 0) { "Float count $floatCount is negative." }
    platformUnmapTransferBuffer(address, buffer.address, floatCount)
}

/**
 * Copies [bytes] into [buffer] at byte [offset]. Convenient for one-off uploads such as texture
 * pixels; per-frame data should be written through [map] instead to avoid the extra copy. Empty
 * [bytes] write nothing.
 *
 * @throws SdlException if mapping fails.
 */
@KlyphPlatformApi
public fun GpuDevice.write(buffer: TransferBuffer, bytes: ByteArray, offset: Int = 0, cycle: Cycle = Cycle.KEEP) {
    if (bytes.isEmpty()) return
    if (!platformWriteBytes(address, buffer.address, bytes, offset, cycle)) sdlFailure("SDL_MapGPUTransferBuffer")
}

/**
 * Copies the first [count] floats of [floats] into [buffer] in one contiguous copy.
 *
 * @throws IllegalArgumentException if [count] is negative or exceeds [floats].size.
 * @throws SdlException if mapping fails.
 */
@KlyphPlatformApi
public fun GpuDevice.write(buffer: TransferBuffer, floats: FloatArray, count: Int, cycle: Cycle = Cycle.CYCLE) {
    require(count in 0..floats.size) { "Count $count is outside 0..${floats.size}." }
    if (count == 0) return
    if (!platformWriteFloats(address, buffer.address, floats, count, cycle)) sdlFailure("SDL_MapGPUTransferBuffer")
}

/**
 * Creates a 2D texture of [width] by [height] texels in [format] for [usage].
 *
 * @throws IllegalArgumentException if a dimension is not positive.
 * @throws SdlException if the texture cannot be created.
 */
@KlyphPlatformApi
public fun GpuDevice.createTexture(
    width: Int,
    height: Int,
    format: TextureFormat = TextureFormat.RGBA8,
    usage: TextureUsage = TextureUsage.SAMPLED,
): GpuTexture {
    require(width > 0) { "Texture width $width is not positive." }
    require(height > 0) { "Texture height $height is not positive." }
    val texture = platformCreateTexture(address, width, height, format, usage)
    if (texture == 0L) sdlFailure("SDL_CreateGPUTexture")
    return GpuTexture(texture)
}

/**
 * Creates an [RGBA8][TextureFormat.RGBA8] texture of the size of [image] for
 * [sampling][TextureUsage.SAMPLED] and uploads its pixels.
 *
 * The upload is submitted on its own command buffer before this function returns, so the texture
 * can be drawn with right away. Later changes to [image] do not reach the texture.
 *
 * @throws SdlException if the texture or its staging memory cannot be created, or the upload
 *   cannot be submitted.
 */
@KlyphPlatformApi
public fun GpuDevice.createTexture(image: Image): GpuTexture {
    val texture = createTexture(image.width, image.height)
    try {
        uploadToTexture(texture, image, x = 0, y = 0)
    } catch (e: Throwable) {
        release(texture)
        throw e
    }
    return texture
}

/**
 * Copies the pixels of [image] into [texture] as given, alpha included and nothing blended, with
 * the image's top-left corner at texel [x], [y], and leaves the rest of [texture] as it was. The
 * image must lie inside [texture], an [RGBA8][TextureFormat.RGBA8] texture; SDL does not check it.
 *
 * The upload is submitted on its own command buffer before this function returns. SDL runs it
 * after the work submitted earlier, so a frame already submitted still sees the old texels and the
 * next one sees the new. Later changes to [image] do not reach the texture.
 *
 * @throws IllegalArgumentException if [x] or [y] is negative.
 * @throws SdlException if the staging memory cannot be created or the upload cannot be submitted.
 */
@KlyphPlatformApi
public fun GpuDevice.uploadToTexture(texture: GpuTexture, image: Image, x: Int, y: Int) {
    require(x >= 0 && y >= 0) { "Upload corner ($x, $y) is negative." }
    val staging = ensureUploadStaging(image.pixels.size)
    write(staging, image.pixels, cycle = Cycle.CYCLE)
    val commands = acquireCommandBuffer()
    val copy = commands.beginCopyPass()
    copy.uploadToTexture(staging, texture, image.width, image.height, x = x, y = y)
    copy.end()
    commands.submit()
}

/** Frees [texture]. Never call this on a swapchain texture. */
@KlyphPlatformApi
public fun GpuDevice.release(texture: GpuTexture) {
    platformReleaseTexture(address, texture.address)
}

/**
 * Creates a sampler using [filter] for both minification and magnification, with texture
 * coordinates outside the texture handled as [address] says, on both axes of a 2D texture.
 *
 * @throws SdlException if the sampler cannot be created.
 */
@KlyphPlatformApi
public fun GpuDevice.createSampler(filter: SamplerFilter, address: SamplerAddress = SamplerAddress.CLAMP): Sampler {
    val sampler = platformCreateSampler(this.address, filter, address)
    if (sampler == 0L) sdlFailure("SDL_CreateGPUSampler")
    return Sampler(sampler)
}

/** Frees [sampler]. */
@KlyphPlatformApi
public fun GpuDevice.release(sampler: Sampler) {
    platformReleaseSampler(address, sampler.address)
}

/**
 * Creates a shader for [stage] from [code] in [format]. The resource counts must match what the
 * shader declares, or binding at draw time fails. Pass the `Int` counts by name.
 *
 * @throws IllegalArgumentException if [code] is empty or a count is negative.
 * @throws SdlException if the backend rejects the shader.
 */
@KlyphPlatformApi
public fun GpuDevice.createShader(
    code: ByteArray,
    format: ShaderFormat,
    stage: ShaderStage,
    entryPoint: String,
    samplers: Int = 0,
    storageTextures: Int = 0,
    storageBuffers: Int = 0,
    uniformBuffers: Int = 0,
): GpuShader {
    require(code.isNotEmpty()) { "Shader code is empty." }
    require(samplers >= 0 && storageTextures >= 0 && storageBuffers >= 0 && uniformBuffers >= 0) {
        "Shader resource counts $samplers, $storageTextures, $storageBuffers, $uniformBuffers include a negative value."
    }
    val shader = platformCreateShader(
        address,
        code,
        format,
        stage,
        entryPoint,
        samplers = samplers,
        storageTextures = storageTextures,
        storageBuffers = storageBuffers,
        uniformBuffers = uniformBuffers,
    )
    if (shader == 0L) sdlFailure("SDL_CreateGPUShader")
    return GpuShader(shader)
}

/** Frees [shader]. Pipelines built from it keep working. */
@KlyphPlatformApi
public fun GpuDevice.release(shader: GpuShader) {
    platformReleaseShader(address, shader.address)
}

/**
 * Creates a pipeline drawing triangle lists with [vertex] and [fragment] into a single color
 * target of [colorFormat], blended with [blend]. No vertex buffers: vertex data is pulled from
 * storage buffers by vertex index.
 *
 * @throws SdlException if the backend rejects the pipeline.
 */
@KlyphPlatformApi
public fun GpuDevice.createGraphicsPipeline(
    vertex: GpuShader,
    fragment: GpuShader,
    colorFormat: TextureFormat,
    blend: BlendMode,
): GraphicsPipeline {
    val pipeline = platformCreateGraphicsPipeline(address, vertex.address, fragment.address, colorFormat, blend)
    if (pipeline == 0L) sdlFailure("SDL_CreateGPUGraphicsPipeline")
    return GraphicsPipeline(pipeline)
}

/** Frees [pipeline]. */
@KlyphPlatformApi
public fun GpuDevice.release(pipeline: GraphicsPipeline) {
    platformReleasePipeline(address, pipeline.address)
}

/** Frees [fence]. */
@KlyphPlatformApi
public fun GpuDevice.release(fence: GpuFence) {
    platformReleaseFence(address, fence.address)
}

/**
 * Creates the backend's shader from [shader], picking the format this device supports.
 *
 * @throws SdlException if the backend rejects the shader.
 */
@KlyphPlatformApi
public fun GpuDevice.createShader(shader: CompiledShader): GpuShader {
    val format = shaderFormats.first()
    val (code, entryPoint) = shader.code(format)
    return createShader(
        code = code,
        format = format,
        stage = shader.stage,
        entryPoint = entryPoint,
        samplers = shader.samplers,
        storageTextures = shader.storageTextures,
        storageBuffers = shader.storageBuffers,
        uniformBuffers = shader.uniformBuffers,
    )
}

/** Returns the address of a new upload transfer buffer of [sizeInBytes] bytes, or 0 when SDL cannot allocate it. */
internal expect fun platformCreateTransferBuffer(device: Long, sizeInBytes: Int): Long

/** Frees the transfer buffer at [buffer]. */
internal expect fun platformReleaseTransferBuffer(device: Long, buffer: Long)

/** Returns the address of a new buffer of [sizeInBytes] bytes for [usage], or 0 when SDL cannot allocate it. */
internal expect fun platformCreateBuffer(device: Long, usage: BufferUsage, sizeInBytes: Int): Long

/** Frees the buffer at [buffer]. */
internal expect fun platformReleaseBuffer(device: Long, buffer: Long)

/** Copies [bytes], at least one, into the transfer buffer at [buffer] from byte [offset], and returns whether SDL could map it. */
internal expect fun platformWriteBytes(device: Long, buffer: Long, bytes: ByteArray, offset: Int, cycle: Cycle): Boolean

/**
 * Copies the first [count] floats of [floats], at least one, into the transfer buffer at [buffer], and returns whether
 * SDL could map it.
 */
internal expect fun platformWriteFloats(device: Long, buffer: Long, floats: FloatArray, count: Int, cycle: Cycle): Boolean

/** Returns the address of a new [width] by [height] 2D texture, or 0 when SDL cannot create it. */
internal expect fun platformCreateTexture(device: Long, width: Int, height: Int, format: TextureFormat, usage: TextureUsage): Long

/** Frees the texture at [texture]. */
internal expect fun platformReleaseTexture(device: Long, texture: Long)

/** Returns the address of a new sampler, or 0 when SDL cannot create it. */
internal expect fun platformCreateSampler(device: Long, filter: SamplerFilter, address: SamplerAddress): Long

/** Frees the sampler at [sampler]. */
internal expect fun platformReleaseSampler(device: Long, sampler: Long)

/** Returns the address of a new shader made from [code], which is not retained, or 0 when the backend rejects it. */
// SDL's shader description has these nine values, and the public createShader takes the same.
@Suppress("LongParameterList")
internal expect fun platformCreateShader(
    device: Long,
    code: ByteArray,
    format: ShaderFormat,
    stage: ShaderStage,
    entryPoint: String,
    samplers: Int,
    storageTextures: Int,
    storageBuffers: Int,
    uniformBuffers: Int,
): Long

/** Frees the shader at [shader]. */
internal expect fun platformReleaseShader(device: Long, shader: Long)

/** Returns the address of a new pipeline, or 0 when the backend rejects it. */
internal expect fun platformCreateGraphicsPipeline(
    device: Long,
    vertex: Long,
    fragment: Long,
    colorFormat: TextureFormat,
    blend: BlendMode,
): Long

/** Frees the pipeline at [pipeline]. */
internal expect fun platformReleasePipeline(device: Long, pipeline: Long)

/** Frees the fence at [fence]. */
internal expect fun platformReleaseFence(device: Long, fence: Long)

/**
 * Returns the memory of the transfer buffer at [buffer], mapped for writing.
 *
 * @throws SdlException if mapping fails.
 */
internal expect fun platformMapTransferBuffer(device: Long, buffer: Long, cycle: Cycle): MappedMemory

/** Ends the mapping of the transfer buffer at [buffer], whose first [floatCount] floats, or all when it has fewer, are written. */
internal expect fun platformUnmapTransferBuffer(device: Long, buffer: Long, floatCount: Int)

/** Writes [value] at float [index] of [memory]. */
@PublishedApi
internal expect fun platformSetFloat(memory: MappedMemory, index: Int, value: Float)

/** Copies [count] floats, at least one, from [source] at [sourceStart] to float [destinationIndex] of [memory]. */
internal expect fun platformCopyFloats(source: FloatArray, sourceStart: Int, memory: MappedMemory, destinationIndex: Int, count: Int)

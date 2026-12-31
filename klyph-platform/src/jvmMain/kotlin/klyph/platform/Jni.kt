package klyph.platform

/**
 * The native functions of the JVM target, one for each call into SDL or stb, implemented in
 * `src/jvmMain/c`. The library's `JNI_OnLoad` binds them all from one table (`methods.h`) when it
 * loads; a function added here needs its line there and its C function.
 *
 * A handle is a `Long`, the native pointer, 0 for null, and no Kotlin code knows the layout of an
 * SDL struct: arguments cross as primitives, strings and primitive arrays. Text crosses as UTF-8
 * in a `ByteArray`, which [cString] makes for an argument.
 */
// One function for each native call, in one object, so that one class is registered when the library loads.
@Suppress("TooManyFunctions")
internal object Jni {
    init {
        loadJniLibrary(System::loadLibrary)
    }

    /** Returns the table the library registered, one `name(arguments)result` a line. */
    external fun registeredMethods(): ByteArray

    external fun getError(): ByteArray?

    external fun setMainReady()

    external fun initSdl(flags: Int): Boolean

    external fun quitSdl()

    external fun delay(milliseconds: Int)

    external fun getEnvironmentVariable(name: ByteArray): ByteArray?

    external fun getBasePath(): ByteArray?

    external fun getPrefPath(name: ByteArray): ByteArray?

    /** Returns the contents as a `ByteArray`, a reason as a `String`, or `null` when SDL failed and has the reason. */
    external fun loadFile(path: ByteArray): Any?

    external fun saveFile(path: ByteArray, bytes: ByteArray): Boolean

    external fun getPathInfo(path: ByteArray): Boolean

    external fun removePath(path: ByteArray): Boolean

    external fun renamePath(from: ByteArray, to: ByteArray): Boolean

    external fun createDirectory(path: ByteArray)

    /** Returns the pixels as a `ByteArray` and writes the width and height into [size], or returns the reason as a `String`. */
    external fun decodeImage(bytes: ByteArray, channels: Int, size: IntArray): Any

    external fun encodePng(pixels: ByteArray, width: Int, height: Int): ByteArray?

    external fun getScancodeFromKey(key: Int): Int

    /**
     * Opens a paused stream whose callback has [callback] fill [buffer] and writes the handles of the stream and of the
     * callback's state into [handles]. Returns `false` when SDL failed and has the reason.
     */
    external fun openAudioStream(
        sampleRate: Int,
        bufferFrames: Int,
        callback: AudioCallback,
        buffer: FloatArray,
        handles: LongArray,
    ): Boolean

    external fun isAudioStreamPaused(stream: Long): Boolean

    external fun pauseAudioStream(stream: Long): Boolean

    external fun resumeAudioStream(stream: Long): Boolean

    /** Waits for a callback that is running, then frees the stream and [state]. */
    external fun closeAudioStream(stream: Long, state: Long)

    /**
     * Returns the samples as a `FloatArray` and writes the channels and the sample rate into [format], or returns a reason
     * as a `String`, or `null` when SDL failed and has the reason.
     */
    external fun decodeWav(bytes: ByteArray, format: IntArray): Any?

    /**
     * Writes the handle of a copy of [bytes], the decoder over it, the channels, the sample rate and the length in frames
     * into [file], or stb_vorbis's error into its first element and returns `false`.
     */
    external fun openVorbis(bytes: ByteArray, file: LongArray): Boolean

    /** Writes into [file] what [openVorbis] does, with 0 for both handles, and keeps nothing open. */
    external fun probeVorbis(bytes: ByteArray, file: LongArray): Boolean

    external fun allocateVorbisScratch(floats: Int): Long

    /** Runs on the audio thread, so it allocates nothing. */
    external fun readVorbis(
        decoder: Long,
        scratch: Long,
        scratchFrames: Int,
        channels: Int,
        output: FloatArray,
        destinationOffset: Int,
        frames: Int,
    ): Int

    external fun rewindVorbis(decoder: Long)

    external fun closeVorbis(data: Long, decoder: Long, scratch: Long)

    external fun createWindow(title: ByteArray, width: Int, height: Int, flags: Long): Long

    external fun destroyWindow(window: Long)

    external fun getWindowWidth(window: Long): Int

    external fun getWindowHeight(window: Long): Int

    external fun getWindowPixelWidth(window: Long): Int

    external fun getWindowPixelHeight(window: Long): Int

    external fun getWindowPixelDensity(window: Long): Float

    external fun getWindowFlags(window: Long): Long

    external fun clearWindowFullscreenMode(window: Long): Boolean

    external fun setWindowFullscreen(window: Long, fullscreen: Boolean): Boolean

    external fun allocateRect(): Long

    external fun freeRect(rect: Long)

    external fun getWindowSafeArea(window: Long, rect: Long): Boolean

    /** Returns x, y, the width or the height of [rect] for an [index] from 0 to 3. */
    external fun getRectValue(rect: Long, index: Int): Int

    external fun isCursorVisible(): Boolean

    external fun showCursor()

    external fun hideCursor()

    /** Returns the cursor, 0 when `SDL_CreateSurfaceFrom` failed or -1 when `SDL_CreateColorCursor` did. */
    external fun createCursor(pixels: ByteArray, width: Int, height: Int, hotspotX: Int, hotspotY: Int): Long

    external fun setCursor(cursor: Long): Boolean

    external fun showDefaultCursor()

    external fun destroyCursor(cursor: Long)

    external fun isTouchScreen(touchId: Long): Boolean

    /** Writes the width and height of a window with an area into [size], or returns `false` for any other id. */
    external fun getWindowSizeById(windowId: Int, size: IntArray): Boolean

    /** Writes the next event into [integers] and [floats], whose elements `JniEventSource` names, or returns `false`. */
    external fun pollEvent(integers: LongArray, floats: FloatArray): Boolean

    /** Does what [pollEvent] does for the event that arrives within [milliseconds], or at any time for -1. */
    external fun waitEvent(integers: LongArray, floats: FloatArray, milliseconds: Int): Boolean

    external fun turnOffTouchEmulation()

    external fun openGamepad(id: Int): Long

    external fun getGamepadName(gamepad: Long): ByteArray?

    external fun hasGamepadRumble(gamepad: Long): Boolean

    external fun closeGamepad(gamepad: Long)

    external fun rumbleGamepad(gamepad: Long, speed: Int, milliseconds: Int)

    external fun getPixelDensityById(windowId: Int): Float

    /** Writes x, y, width and height into [area], or returns `false`. */
    external fun getSafeAreaById(windowId: Int, area: IntArray): Boolean

    /** Returns the handle [removeLifecycleWatch] takes, or 0 when SDL failed and has the reason. */
    external fun addLifecycleWatch(watch: LifecycleWatch): Long

    external fun removeLifecycleWatch(watch: Long)

    external fun queueWakeUp()

    external fun submitCommandBuffer(commands: Long): Boolean

    external fun submitCommandBufferAndAcquireFence(commands: Long): Long

    external fun cancelCommandBuffer(commands: Long): Boolean

    external fun createGpuDevice(formats: Int, validation: Boolean): Long

    external fun destroyGpuDevice(device: Long)

    external fun getGpuDriverName(device: Long): ByteArray?

    external fun getGpuShaderFormats(device: Long): Int

    external fun claimWindow(device: Long, window: Long): Boolean

    external fun unclaimWindow(device: Long, window: Long)

    external fun setPresentMode(device: Long, window: Long, mode: Int): Boolean

    external fun supportsPresentMode(device: Long, window: Long, mode: Int): Boolean

    external fun getSwapchainFormat(device: Long, window: Long): Int

    external fun acquireCommandBuffer(device: Long): Long

    external fun waitForFence(device: Long, fence: Long): Boolean

    external fun pushVertexUniformUInt(commands: Long, slot: Int, value: Int)

    external fun setScissor(pass: Long, x: Int, y: Int, width: Int, height: Int)

    external fun endCopyPass(pass: Long)

    external fun endRenderPass(pass: Long)

    /** Writes the texture, 0 when there is none, its width and its height into [acquired], or returns `false`. */
    external fun acquireSwapchainTexture(commands: Long, window: Long, acquired: LongArray): Boolean

    external fun beginCopyPass(commands: Long): Long

    @Suppress("LongParameterList")
    external fun uploadToBuffer(
        pass: Long,
        source: Long,
        destination: Long,
        size: Int,
        cycle: Boolean,
        sourceOffset: Int,
        destinationOffset: Int,
    )

    @Suppress("LongParameterList")
    external fun uploadToTexture(
        pass: Long,
        source: Long,
        destination: Long,
        width: Int,
        height: Int,
        sourceOffset: Int,
        x: Int,
        y: Int,
    )

    external fun blitTexture(commands: Long, source: Long, destination: Long, width: Int, height: Int)

    @Suppress("LongParameterList")
    external fun beginRenderPass(
        commands: Long,
        target: Long,
        red: Float,
        green: Float,
        blue: Float,
        alpha: Float,
        cycle: Boolean,
    ): Long

    external fun pushVertexUniforms(commands: Long, slot: Int, floats: FloatArray)

    external fun bindPipeline(pass: Long, pipeline: Long)

    external fun bindVertexStorageBuffer(pass: Long, slot: Int, buffer: Long)

    external fun bindFragmentSampler(pass: Long, slot: Int, texture: Long, sampler: Long)

    external fun draw(pass: Long, vertexCount: Int, firstVertex: Int)

    external fun createTransferBuffer(device: Long, size: Int): Long

    external fun releaseTransferBuffer(device: Long, buffer: Long)

    external fun createBuffer(device: Long, usage: Int, size: Int): Long

    external fun releaseBuffer(device: Long, buffer: Long)

    external fun writeBytes(device: Long, buffer: Long, bytes: ByteArray, offset: Int, cycle: Boolean): Boolean

    external fun writeFloats(device: Long, buffer: Long, floats: FloatArray, count: Int, cycle: Boolean): Boolean

    /** Returns the address of the memory of [buffer], or 0 when SDL cannot map it. */
    external fun mapTransferBuffer(device: Long, buffer: Long, cycle: Boolean): Long

    /**
     * Copies the first [count] floats of [floats] to [memory], the address [mapTransferBuffer]
     * returned, and unmaps the buffer.
     */
    external fun unmapTransferBuffer(device: Long, buffer: Long, memory: Long, floats: FloatArray, count: Int)

    external fun createTexture(device: Long, width: Int, height: Int, format: Int, usage: Int): Long

    external fun releaseTexture(device: Long, texture: Long)

    external fun createSampler(device: Long, filter: Int, addressMode: Int): Long

    external fun releaseSampler(device: Long, sampler: Long)

    @Suppress("LongParameterList")
    external fun createShader(
        device: Long,
        code: ByteArray,
        format: Int,
        stage: Int,
        entryPoint: ByteArray,
        samplers: Int,
        storageTextures: Int,
        storageBuffers: Int,
        uniformBuffers: Int,
    ): Long

    external fun releaseShader(device: Long, shader: Long)

    /** Blends with the two factors, values of `SDL_GPUBlendFactor`, when [blends]. */
    @Suppress("LongParameterList")
    external fun createGraphicsPipeline(
        device: Long,
        vertex: Long,
        fragment: Long,
        format: Int,
        blends: Boolean,
        sourceFactor: Int,
        destinationFactor: Int,
    ): Long

    external fun releasePipeline(device: Long, pipeline: Long)

    external fun releaseFence(device: Long, fence: Long)

    external fun createDownloadBuffer(device: Long, size: Int): Long

    external fun downloadTexture(pass: Long, texture: Long, width: Int, height: Int, buffer: Long)

    external fun readTransferBuffer(device: Long, buffer: Long, destination: ByteArray): Boolean
}

/**
 * Loads `libklyphjni` through [load], which is `System.loadLibrary` but for a test. On Android
 * SDL's activity has loaded it already, and loading it again does nothing.
 *
 * @throws UnsatisfiedLinkError if there is no such library to load, saying where one comes from.
 */
internal fun loadJniLibrary(load: (String) -> Unit) {
    try {
        load(JNI_LIBRARY)
    } catch (e: UnsatisfiedLinkError) {
        throw UnsatisfiedLinkError(
            "klyph's native library $JNI_LIBRARY could not be loaded: ${e.message}. " +
                "An Android app must hold lib$JNI_LIBRARY.so and libSDL3.so for its ABI; " +
                "for the engine's JVM tests, build it with ./gradlew :klyph-platform:compileJniHost.",
        ).apply { initCause(e) }
    }
}

private const val JNI_LIBRARY = "klyphjni"

/** Returns [text] as C reads it: its UTF-8 bytes and a 0. */
internal fun cString(text: String): ByteArray {
    val bytes = text.encodeToByteArray()
    return bytes.copyOf(bytes.size + 1)
}

package klyph.platform

import cnames.structs.SDL_Cursor
import cnames.structs.SDL_GPUTexture
import cnames.structs.SDL_Window
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.free
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import sdl3.SDL_CreateColorCursor
import sdl3.SDL_CreateSurfaceFrom
import sdl3.SDL_CreateWindow
import sdl3.SDL_CursorVisible
import sdl3.SDL_DestroyCursor
import sdl3.SDL_DestroySurface
import sdl3.SDL_DestroyWindow
import sdl3.SDL_GetDefaultCursor
import sdl3.SDL_GetWindowFlags
import sdl3.SDL_GetWindowPixelDensity
import sdl3.SDL_GetWindowSafeArea
import sdl3.SDL_GetWindowSize
import sdl3.SDL_GetWindowSizeInPixels
import sdl3.SDL_HideCursor
import sdl3.SDL_PIXELFORMAT_RGBA32
import sdl3.SDL_Rect
import sdl3.SDL_SetCursor
import sdl3.SDL_SetWindowFullscreen
import sdl3.SDL_SetWindowFullscreenMode
import sdl3.SDL_ShowCursor
import sdl3.SDL_WINDOW_BORDERLESS
import sdl3.SDL_WINDOW_FULLSCREEN
import sdl3.SDL_WINDOW_HIDDEN
import sdl3.SDL_WINDOW_HIGH_PIXEL_DENSITY
import sdl3.SDL_WINDOW_RESIZABLE
import kotlin.experimental.ExperimentalNativeApi

/**
 * Options a [Window] is created with.
 */
@KlyphPlatformApi
public enum class WindowFlag(internal val bit: ULong) {
    /** The user can resize the window. */
    RESIZABLE(SDL_WINDOW_RESIZABLE),

    /** The window's drawable uses the display's full pixel density. */
    HIGH_PIXEL_DENSITY(SDL_WINDOW_HIGH_PIXEL_DENSITY),

    /** The window covers the whole display. */
    FULLSCREEN(SDL_WINDOW_FULLSCREEN),

    /** The window is not shown until it is made visible. */
    HIDDEN(SDL_WINDOW_HIDDEN),
}

/**
 * Whether the mouse cursor is drawn over a [Window].
 */
public enum class CursorMode {
    /** The cursor is drawn: the system arrow, or the image set with [Window.setCursor]. */
    VISIBLE,

    /** The cursor is not drawn while it is over the window. Mouse input still arrives. */
    HIDDEN,
}

/**
 * How a [Window] takes up the screen.
 */
public enum class WindowMode {
    /** A normal window with a title bar, at the size it was created with or resized to. */
    WINDOWED,

    /**
     * A borderless window covering its whole display at the display's own resolution, without a
     * change of video mode, so switching in and out is quick and other windows keep working.
     */
    FULLSCREEN,
}

/**
 * An operating-system window. Create one with the [Window] factory and [close] it when done.
 *
 * Samples live in the sandbox because they need a display.
 */
public class Window internal constructor(
    internal val handle: CPointer<SDL_Window>,
    private val title: String,
) : AutoCloseable {
    /** The cursor made by the last [setCursor], or `null` while the system arrow is in use. */
    private var customCursor: CPointer<SDL_Cursor>? = null

    /** Files [capture] queued since the last frame read back. */
    private val queuedCaptures = ArrayList<CaptureFile>()

    /** The swapchain texture last acquired for this window, and its size in pixels. */
    internal var swapchainTexture: CPointer<SDL_GPUTexture>? = null
    internal var swapchainWidth: Int = 0
    internal var swapchainHeight: Int = 0

    /**
     * Width of the client area in points, the logical unit the window was created with. On a
     * high-density display one point covers several pixels; see [pixelDensity].
     */
    public val width: Int
        get() = memScoped {
            val width = alloc<IntVar>()
            SDL_GetWindowSize(handle, width.ptr, null)
            width.value
        }

    /** Height of the client area in points. */
    public val height: Int
        get() = memScoped {
            val height = alloc<IntVar>()
            SDL_GetWindowSize(handle, null, height.ptr)
            height.value
        }

    /** Width of the drawable area in pixels, which exceeds the point size on high-density displays. */
    public val pixelWidth: Int
        get() = memScoped {
            val width = alloc<IntVar>()
            SDL_GetWindowSizeInPixels(handle, width.ptr, null)
            width.value
        }

    /** Height of the drawable area in pixels. */
    public val pixelHeight: Int
        get() = memScoped {
            val height = alloc<IntVar>()
            SDL_GetWindowSizeInPixels(handle, null, height.ptr)
            height.value
        }

    /**
     * Number of pixels per point along each axis: 2 on a Retina display, 1 on a standard one.
     *
     * [pixelWidth] is about [width] times this value. It changes when the window moves to a
     * display with a different density, and it is 1 when the platform cannot report it.
     */
    public val pixelDensity: Float
        get() = SDL_GetWindowPixelDensity(handle).takeIf { it > 0f } ?: 1f

    /** The native rectangle [readSafeArea] fills, so reading the safe area allocates nothing. */
    private val safeArea = nativeHeap.alloc<SDL_Rect>()

    /**
     * Left edge of the window's safe area, in points from the client area's left edge.
     *
     * The safe area is the part of the client area that nothing covers: on an iPhone or iPad it
     * leaves out the camera housing, the rounded corners and the home indicator, so it changes
     * between portrait and landscape. On a desktop it is the whole client area, except where the system reports
     * a covered strip, such as beside the camera of a Mac with a notch while the window is in
     * fullscreen. [EventPump] reports a change as [PlatformEventKind.WINDOW_SAFE_AREA_CHANGED],
     * and a resize changes it too.
     *
     * Reading it throws after the window has closed, and when the platform cannot report the
     * area, which does not happen for an open window.
     *
     * @throws IllegalStateException if the window is closed.
     * @throws SdlException if the platform cannot report the area.
     */
    @KlyphPlatformApi
    public val safeAreaX: Int
        get() = readSafeArea().x

    /**
     * Top edge of the window's safe area, in points from the client area's top edge; see [safeAreaX].
     *
     * @throws IllegalStateException if the window is closed.
     * @throws SdlException if the platform cannot report the area.
     */
    @KlyphPlatformApi
    public val safeAreaY: Int
        get() = readSafeArea().y

    /**
     * Width of the window's safe area in points; see [safeAreaX].
     *
     * @throws IllegalStateException if the window is closed.
     * @throws SdlException if the platform cannot report the area.
     */
    @KlyphPlatformApi
    public val safeAreaWidth: Int
        get() = readSafeArea().w

    /**
     * Height of the window's safe area in points; see [safeAreaX].
     *
     * @throws IllegalStateException if the window is closed.
     * @throws SdlException if the platform cannot report the area.
     */
    @KlyphPlatformApi
    public val safeAreaHeight: Int
        get() = readSafeArea().h

    /**
     * Returns [safeArea] filled with the window's safe area, which is the whole client area when
     * nothing is covered. SDL fails only for a window it does not know, which an open window
     * never is, and then this throws [SdlException] rather than return the last read's values.
     */
    private fun readSafeArea(): SDL_Rect {
        check(!isClosed) { "Window $title is closed." }
        if (!SDL_GetWindowSafeArea(handle, safeArea.ptr)) sdlFailure("SDL_GetWindowSafeArea")
        return safeArea
    }

    /**
     * Whether the mouse cursor is drawn while it is over the window. Starts as
     * [CursorMode.VISIBLE].
     *
     * The platform hides the cursor only while it is over the window; it reappears when it moves
     * onto another window or the desktop, and disappears again when it comes back. The setting is
     * shared by every window of the process, since the platform has one cursor. A touch screen has
     * no cursor, so there the setting shows nothing either way.
     */
    public var cursor: CursorMode
        get() = if (SDL_CursorVisible()) CursorMode.VISIBLE else CursorMode.HIDDEN
        set(value) {
            when (value) {
                CursorMode.VISIBLE -> SDL_ShowCursor()
                CursorMode.HIDDEN -> SDL_HideCursor()
            }
        }

    /**
     * How the window takes up the screen. Setting it switches between a normal window and
     * borderless fullscreen on the display that holds the window.
     *
     * Reading it returns the window's current state, which the platform may change later than the
     * assignment: on macOS the switch to fullscreen animates for about half a second, and the
     * user can leave fullscreen with the window's own controls. Each change of size arrives as a
     * resize event once it has happened.
     *
     * On an iPhone or iPad the window fills the screen in either mode.
     *
     * @throws SdlException if the platform refuses the switch.
     */
    public var mode: WindowMode
        get() = if (SDL_GetWindowFlags(handle) and SDL_WINDOW_FULLSCREEN != 0uL) WindowMode.FULLSCREEN else WindowMode.WINDOWED
        set(value) {
            val fullscreen = value == WindowMode.FULLSCREEN
            // No exclusive display mode: fullscreen is the borderless desktop kind.
            if (fullscreen && !SDL_SetWindowFullscreenMode(handle, null)) sdlFailure("SDL_SetWindowFullscreenMode")
            if (!SDL_SetWindowFullscreen(handle, fullscreen)) sdlFailure("SDL_SetWindowFullscreen")
        }

    /**
     * Replaces the cursor with [image] while it is over the window, with the pixel at column
     * [hotspotX] and row [hotspotY] of the image marking the point that clicks land on. The cursor
     * keeps its own copy of the pixels, so later changes to [image] do not reach it.
     *
     * The image replaces the one from an earlier call, which is freed. [resetCursor] goes back to
     * the system arrow, and [close] does so too. [cursor] still decides whether it is drawn. Like
     * [cursor], the image is shared by every window of the process. A touch screen has no
     * cursor, so on an iPhone or iPad the call checks the hotspot and then shows nothing.
     *
     * @throws IllegalArgumentException if the hotspot is outside the image.
     * @throws SdlException if the platform cannot make a cursor from the image.
     */
    public fun setCursor(image: Image, hotspotX: Int, hotspotY: Int) {
        require(hotspotX in 0..<image.width && hotspotY in 0..<image.height) {
            "Cursor hotspot ($hotspotX, $hotspotY) is outside the image size ${image.width}x${image.height}."
        }
        val created = image.pixels.usePinned { pinned ->
            // The surface borrows the pixels; the cursor copies them, so the surface can go right away.
            val surface = SDL_CreateSurfaceFrom(
                image.width,
                image.height,
                SDL_PIXELFORMAT_RGBA32,
                pinned.addressOf(0),
                image.width * 4,
            ) ?: sdlFailure("SDL_CreateSurfaceFrom")
            try {
                SDL_CreateColorCursor(surface, hotspotX, hotspotY) ?: sdlFailure("SDL_CreateColorCursor")
            } finally {
                SDL_DestroySurface(surface)
            }
        }
        if (!SDL_SetCursor(created)) {
            val message = sdlFailureMessage("SDL_SetCursor")
            SDL_DestroyCursor(created)
            throw SdlException(message)
        }
        customCursor?.let { SDL_DestroyCursor(it) }
        customCursor = created
    }

    /**
     * Goes back to the system arrow after [setCursor] and frees the image cursor. Does nothing
     * when no image cursor is set. [cursor] still decides whether the arrow is drawn.
     */
    public fun resetCursor() {
        val custom = customCursor ?: return
        SDL_GetDefaultCursor()?.let { SDL_SetCursor(it) }
        SDL_DestroyCursor(custom)
        customCursor = null
    }

    /**
     * Queues a capture of the next frame drawn for this window and saves it to [path] as a PNG
     * file with four 8-bit channels, every pixel opaque. A relative [path] resolves against
     * the directory [captureDirectory] returns, or [Files.basePath] when none is set; a missing
     * directory on the way to the file is created when it is written, as [Files.writeBytes] does.
     * On an iPhone or iPad nothing can be written under [Files.basePath], so there the engine
     * points [captureDirectory] at the folder the game keeps its saved files in. A file saved
     * under [captureDirectory] prints one line to standard output once it is written,
     * `klyph: frame capture <path> saved to <full path>`, which the Gradle plugin's phone run task
     * reads to copy the file back to the Mac; without [captureDirectory] nothing is printed.
     *
     * The capture is asynchronous: it applies to the next frame drawn after the call, which the
     * renderer reads back once the GPU has finished it, and the file is written before the frame
     * after that one starts. It covers the whole drawable area, [pixelWidth] by [pixelHeight] pixels, as
     * presented, or the offscreen texture when the frame is drawn into one. Several calls before
     * a frame each get a file of that same frame. The frame that holds a capture waits for the GPU
     * to finish it, so it takes longer than the others.
     *
     * A capture that fails, for example because the file cannot be written or [captureDirectory]
     * cannot find its directory, prints one line to standard error through [printError] and is
     * dropped; nothing is thrown or reported anywhere else.
     *
     * Has no sample because it needs a display.
     *
     * @throws IllegalArgumentException if [path] is empty.
     */
    public fun capture(path: String) {
        require(path.isNotEmpty()) { "Capture path is empty." }
        try {
            queuedCaptures += captureFileOf(path, captureDirectory)
        } catch (e: FileException) {
            printError("klyph: frame capture to $path failed: ${e.message}")
        }
    }

    /**
     * Returns the directory a relative [capture] path is saved under, ending with a path
     * separator, or is `null`, the default, for [Files.basePath]. [capture] calls it for each
     * relative path, so a directory that has to be created first is only created once a capture
     * asks for it. A [FileException] it throws drops that capture, as [capture] describes.
     */
    @KlyphPlatformApi
    public var captureDirectory: (() -> String)? = null

    /** Whether at least one frame capture is queued by [capture]. */
    @KlyphPlatformApi
    public val hasQueuedCapture: Boolean
        get() = queuedCaptures.isNotEmpty()

    /** Width in pixels of the swapchain texture last acquired for this window. */
    @KlyphPlatformApi
    public val swapchainPixelWidth: Int
        get() = swapchainWidth

    /** Height in pixels of the swapchain texture last acquired for this window. */
    @KlyphPlatformApi
    public val swapchainPixelHeight: Int
        get() = swapchainHeight

    /**
     * Left edge of the part of the window a game sees, in the units it draws its screen space in:
     * points, or design units when the game sets a design size. The engine sets it, with
     * [visibleY], [visibleWidth] and [visibleHeight], whenever the window changes size, and the
     * engine's `Window.visibleArea` returns the four as a rectangle. Each is 0 until the engine
     * sets it.
     */
    @KlyphPlatformApi
    public var visibleX: Float = 0f

    /** Top edge of the part of the window a game sees, in the units of [visibleX]. */
    @KlyphPlatformApi
    public var visibleY: Float = 0f

    /** Width of the part of the window a game sees, in the units of [visibleX]. */
    @KlyphPlatformApi
    public var visibleWidth: Float = 0f

    /** Height of the part of the window a game sees, in the units of [visibleX]. */
    @KlyphPlatformApi
    public var visibleHeight: Float = 0f

    /**
     * Units of [visibleX] per window point across: 1 without a design size. The engine sets it,
     * with [screenScaleY], [screenOffsetX] and [screenOffsetY], whenever it sets the visible area,
     * and the engine's `Window.safeArea` maps the points of [safeAreaX] and the rest through them,
     * a screen x being `pointX * screenScaleX + screenOffsetX`.
     */
    @KlyphPlatformApi
    public var screenScaleX: Float = 1f

    /** Units of [visibleY] per window point down; see [screenScaleX]. */
    @KlyphPlatformApi
    public var screenScaleY: Float = 1f

    /** The screen x, in the units of [visibleX], of the window's left edge; see [screenScaleX]. */
    @KlyphPlatformApi
    public var screenOffsetX: Float = 0f

    /** The screen y, in the units of [visibleY], of the window's top edge; see [screenScaleX]. */
    @KlyphPlatformApi
    public var screenOffsetY: Float = 0f

    /**
     * Whether the engine's `Window.safeArea` cuts the mapped safe area to the visible area, which
     * it does when the game sets a design size, so the area never reaches into a bar. The engine
     * sets it with [screenScaleX]; `false` until then.
     */
    @KlyphPlatformApi
    public var isSafeAreaClipped: Boolean = false

    /** Returns the files queued by [capture] and empties the queue, or returns `null` when it is empty. */
    internal fun takeQueuedCapturesOrNull(): List<CaptureFile>? {
        if (queuedCaptures.isEmpty()) return null
        val files = queuedCaptures.toList()
        queuedCaptures.clear()
        return files
    }

    private var isClosed = false

    /** Destroys the window and frees the image cursor of [setCursor]. Calling it again does nothing. */
    override fun close() {
        if (isClosed) return
        isClosed = true
        resetCursor()
        SDL_DestroyWindow(handle)
        nativeHeap.free(safeArea)
    }

    override fun toString(): String = "Window(title=$title)"
}

/**
 * Creates a window titled [title] with a client area of [width] by [height] points. Both sizes
 * must be positive.
 *
 * On an iPhone or iPad the window is always borderless, which SDL reads as a game's window: the
 * status bar is hidden and the system defers its gestures at every edge of the screen. Leaving
 * the app takes two swipes up from the bottom edge, the first of which only shows the home
 * indicator, so a thumb resting on an on-screen control there does not leave the game; Control
 * Center and the notifications take two swipes down in the same way.
 *
 * @throws IllegalArgumentException if [width] or [height] is not positive.
 * @throws SdlException if the window cannot be created.
 */
@KlyphPlatformApi
public fun Window(title: String, width: Int, height: Int, flags: Set<WindowFlag> = emptySet()): Window {
    require(width > 0) { "Window width $width is not positive." }
    require(height > 0) { "Window height $height is not positive." }
    val bits = windowFlagBits(flags, isIos = isIos)
    val handle = SDL_CreateWindow(title, width, height, bits) ?: sdlFailure("SDL_CreateWindow")
    return Window(handle, title)
}

/** Returns the SDL window flags for [flags], with the borderless bit added on iOS ([isIos]). */
internal fun windowFlagBits(flags: Set<WindowFlag>, isIos: Boolean): ULong {
    var bits = if (isIos) SDL_WINDOW_BORDERLESS else 0uL
    for (flag in flags) bits = bits or flag.bit
    return bits
}

/** Whether this program was built for an iPhone or iPad, where every [Window] is borderless. */
@OptIn(ExperimentalNativeApi::class)
private val isIos: Boolean = Platform.osFamily == OsFamily.IOS

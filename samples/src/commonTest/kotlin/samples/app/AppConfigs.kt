package samples.app

import klyph.app.AppConfig
import klyph.app.GpuSync
import klyph.app.HapticsStart
import klyph.app.RenderTarget
import klyph.app.TextureAtlas
import klyph.input.MouseEmulation
import klyph.input.TouchSimulation
import klyph.platform.SamplerFilter
import klyph.platform.Scancode
import samples.Sample
import samples.assertPrints
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.milliseconds

class AppConfigs {
    @Sample
    fun appConfig() {
        val config = AppConfig(title = "Shooter", fixedRate = 50, target = RenderTarget.OFFSCREEN, gpuSync = GpuSync.WAIT_EACH_FRAME)
        assertPrints(config.title, "Shooter")
        assertPrints(config.width, "1280")
        assertPrints(config.fixedRate, "50")
        assertPrints(config.overlayKey == Scancode.F3, "true")
        // No key toggles the debug overlay; the game sets app.overlay.isVisible itself.
        assertPrints(AppConfig(overlayKey = null).overlayKey, "null")
        // Textures load with linear sampling; a pixel-art game sets nearest sampling once for all of them.
        assertPrints(config.textureFilter, "LINEAR")
        assertPrints(AppConfig(textureFilter = SamplerFilter.NEAREST).textureFilter, "NEAREST")
        // Frames last as long as they took; a frame delta gives every frame the same length, so runs repeat.
        assertPrints(config.frameDelta, "null")
        assertPrints(AppConfig(frameDelta = 16.milliseconds).frameDelta, "16ms")
        // assets.region packs files into shared textures; NONE gives each its own, to compare while debugging.
        assertPrints(config.atlas, "AUTOMATIC")
        assertPrints(AppConfig(atlas = TextureAtlas.NONE).atlas, "NONE")
        // The first finger on a touch screen also drives the mouse; a game that reads its fingers alone turns that off.
        assertPrints(config.mouseEmulation, "FIRST_FINGER")
        assertPrints(AppConfig(mouseEmulation = MouseEmulation.NONE).mouseEmulation, "NONE")
        // The mouse acts as one finger, to try touch controls on a desktop; KLYPH_TOUCH=1 sets it too.
        assertPrints(config.touchSimulation, "NONE")
        assertPrints(AppConfig(touchSimulation = TouchSimulation.MOUSE).touchSimulation, "MOUSE")
        // Haptic taps play from the start; a test run such as an autopilot turns them off, as KLYPH_HAPTICS=0 does.
        assertPrints(config.haptics, "ENABLED")
        assertPrints(AppConfig(haptics = HapticsStart.DISABLED).haptics, "DISABLED")
        assertFailsWith<IllegalArgumentException> { AppConfig(width = 0) }
    }

    @Sample
    fun fromEnvironment() {
        // KLYPH_FRAMES=600 in the environment would quit after 600 frames; the title stays the game's.
        val config = AppConfig.fromEnvironment(AppConfig(title = "Shooter"))
        assertPrints(config.title, "Shooter")
    }
}

package com.eventslooped.klyph.gradle

import org.gradle.api.GradleException
import java.io.File

/**
 * Environment for run tasks. Each `KLYPH_*` variable can be set in the shell or as a Gradle
 * property, so IDE run configurations can pass `-Pklyph.sprites=50000`. The property is the
 * name in lower camel case, so `KLYPH_FRAME_DELTA` is `-Pklyph.frameDelta`. A Gradle property wins
 * over the shell. File paths (`KLYPH_MUSIC`, and the path after the first colon of
 * `KLYPH_SCREENSHOT=<frame>:<path>`) resolve against the root project directory, since the tasks
 * run in their own module's directory.
 *
 * On a phone ([forDevice]) every `KLYPH_*` shell variable and the listed properties pass as they
 * are: a relative path is the phone's, inside the app, and an absolute one, which names a place on
 * the Mac, stops the run.
 */
internal object RunEnvironment {
    val variables: List<String> = listOf(
        "SPRITES", "CHILDREN", "TEXTURES", "INTERPOLATE", "FRAMES", "SECONDS", "OFFSCREEN",
        "VSYNC", "VALIDATION", "AUTOPILOT", "MUSIC", "CELL", "OVERLAY", "SCREENSHOT", "FULLSCREEN", "FRAME_DELTA",
        "ATLAS", "MOVING",
    )

    private val paths = setOf("MUSIC")

    fun of(
        property: (String) -> String?,
        environment: (String) -> String?,
        rootDirectory: File,
        defaults: Map<String, String> = emptyMap(),
    ): Map<String, String> {
        val result = LinkedHashMap(defaults)
        for ((variable, value) in valuesOf(property, environment)) {
            result[variable] = when (variable.removePrefix("KLYPH_")) {
                in paths -> rootDirectory.resolve(value).normalize().path
                "SCREENSHOT" -> resolveScreenshot(value, rootDirectory)
                else -> value
            }
        }
        return result
    }

    /**
     * Returns the `KLYPH_*` variables that are set, by variable name, each from its Gradle property
     * or, failing that, from the shell, with nothing resolved.
     */
    fun valuesOf(property: (String) -> String?, environment: (String) -> String?): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        for (name in variables) {
            val variable = "KLYPH_$name"
            result[variable] = property(propertyOf(name)) ?: environment(variable) ?: continue
        }
        return result
    }

    /**
     * Returns the environment of a run on a phone: every `KLYPH_*` variable of the shell
     * [environment], as a desktop run inherits them all, with the `klyph.<name>` Gradle
     * [properties] of [variables] on top, every value as it is. A relative `KLYPH_SCREENSHOT` path
     * is saved in the game's save folder, where the run task finds it, and a relative
     * `KLYPH_MUSIC` path is read from inside the app, where the game's `assets/` folder is.
     *
     * @throws GradleException if a screenshot value is malformed or a path is absolute, which
     *   names a place on the Mac; see [deviceProblem].
     */
    fun forDevice(properties: Map<String, String>, environment: Map<String, String>): Map<String, String> {
        deviceProblem(properties, environment)?.let { throw GradleException(it) }
        return deviceValuesOf(properties, environment)
    }

    /** Returns the values [forDevice] gives, unchecked. */
    fun deviceValuesOf(properties: Map<String, String>, environment: Map<String, String>): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        for ((name, value) in environment) if (name.startsWith("KLYPH_")) result[name] = value
        for (name in variables) properties[propertyOf(name)]?.let { result["KLYPH_$name"] = it }
        return result
    }

    /**
     * Returns why the run properties cannot go to a phone, naming the value and where it came
     * from, or `null` when they can: a `KLYPH_SCREENSHOT` not of the form `<frame>:<path>`, which
     * the engine would ignore, or an absolute path in it or in `KLYPH_MUSIC`.
     */
    fun deviceProblem(properties: Map<String, String>, environment: Map<String, String>): String? {
        val values = deviceValuesOf(properties, environment)
        val screenshot = values["KLYPH_SCREENSHOT"]
        val shotPath = screenshot?.let { screenshotPathOf(it) }
        val music = values["KLYPH_MUSIC"]
        return when {
            screenshot != null && (shotPath == null || screenshotFrameOf(screenshot) == null) ->
                "${sourceOf("SCREENSHOT", screenshot, properties)} is not of the form <frame>:<path>, with the frame counted from 1, " +
                    "so the game would ignore it. Pass one such as -Pklyph.screenshot=20:shot.png."
            shotPath != null && isAbsolute(shotPath) ->
                "${sourceOf("SCREENSHOT", screenshot, properties)} saves to a path on this Mac, which an app on a phone cannot write to. " +
                    "Pass a relative path, as in -Pklyph.screenshot=${screenshot.substringBefore(':')}:shot.png; " +
                    "the run task copies the file back to that path under the root project folder."
            music != null && isAbsolute(music) ->
                "${sourceOf("MUSIC", music, properties)} names a file on this Mac, which an app on a phone cannot read. " +
                    "Put the file in the game's assets folder and pass its path inside the app, as in -Pklyph.music=assets/music.ogg."
            else -> null
        }
    }

    /** Returns where the value of `KLYPH_<name>` came from: `-Pklyph.<name>=…` or the environment variable. */
    private fun sourceOf(name: String, value: String, properties: Map<String, String>): String =
        if (properties.containsKey(propertyOf(name))) "-P${propertyOf(name)}=$value" else "The environment variable KLYPH_$name=$value"

    /** Returns the frame of a `<frame>:<path>` screenshot [value], as the engine reads it, or `null` when it is not 1 or more. */
    private fun screenshotFrameOf(value: String): Int? = value.substringBefore(':').trim().toIntOrNull()?.takeIf { it >= 1 }

    /**
     * Returns the path of a `<frame>:<path>` screenshot [value], or `null` when it has none, as the
     * engine reads it: everything after the first colon.
     */
    fun screenshotPathOf(value: String): String? {
        val colon = value.indexOf(':')
        return if (colon < 0 || colon == value.length - 1) null else value.substring(colon + 1)
    }

    private fun isAbsolute(path: String): Boolean = path.startsWith('/') || path.startsWith('~') || File(path).isAbsolute

    /** Returns the Gradle property of `KLYPH_<name>`: `klyph.` and the name in lower camel case, `klyph.frameDelta` for `FRAME_DELTA`. */
    private fun propertyOf(name: String): String {
        val words = name.lowercase().split('_')
        return "klyph." + words.first() + words.drop(1).joinToString("") { word -> word.replaceFirstChar { it.uppercase() } }
    }

    /** Resolves the path of a `<frame>:<path>` screenshot value, leaving a value without a colon as it is. */
    private fun resolveScreenshot(value: String, rootDirectory: File): String {
        val path = screenshotPathOf(value) ?: return value
        return value.substringBefore(':') + ":" + rootDirectory.resolve(path).normalize().path
    }
}

package com.eventslooped.klyph.gradle

/**
 * A setting of the iOS app, its [value] and its [source], where the build took it from as the
 * messages name it, such as `-Pklyph.ios.bundleId` or `klyph { ios { teamId } }`.
 */
internal class IosSetting(val value: String, val source: String) {
    override fun toString(): String = "IosSetting($value, from $source)"
}

/**
 * The rules an iOS app's settings follow, and the sentences the iOS tasks stop with when one is
 * broken. Pure functions, so the unit tests cover them without Xcode.
 */
internal object IosApp {
    /** Example bundle id the messages show. */
    const val EXAMPLE_BUNDLE_ID: String = "com.example.mygame"

    /** Example team id the messages show; a real one has the same shape. */
    const val EXAMPLE_TEAM_ID: String = "ABCDE12345"

    /**
     * The command that prints the team of every Apple Development certificate in the keychain,
     * after `OU=`. The list is empty until Xcode has signed in to an Apple account.
     */
    const val TEAM_ID_COMMAND: String =
        "security find-certificate -a -c \"Apple Development\" -p | openssl crl2pkcs7 -nocrl -certfile /dev/stdin | " +
            "openssl pkcs7 -print_certs -noout | grep subject"

    /** Returns the line a phone build prints before it signs: the team [teamId] and [source], where it came from. */
    fun signingWith(teamId: String, source: String): String = "Signing with team $teamId, from $source."

    private val bundleIdPattern = Regex("[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+")
    private val teamIdPattern = Regex("[A-Z0-9]{10}")
    private const val DISPLAY_NAME_FIX = "Leave the $ out of displayName."
    private const val TASK_PATH_FIX = "Rename the Gradle project so that its path has no $."

    /**
     * Returns why [bundleId] cannot be an app's bundle identifier, or `null` when it can: Apple
     * allows letters, digits, hyphens and periods, and an identifier has at least two parts.
     * [source] names where the value came from, such as `klyph { ios { bundleId } }`.
     */
    fun bundleIdProblem(bundleId: String, source: String): String? {
        if (bundleIdPattern.matches(bundleId)) return null
        return "The bundle id \"$bundleId\" from $source may hold only letters, digits, hyphens and periods, " +
            "in at least two parts separated by periods, such as $EXAMPLE_BUNDLE_ID."
    }

    /**
     * Returns the app's version for `CFBundleShortVersionString`: the leading dotted numbers of
     * the project's [version], at most three of them, or `1.0` when it starts with none, such
     * as Gradle's `unspecified`. `1.6.0-alpha01` gives `1.6.0`.
     */
    fun marketingVersion(version: String): String {
        val numbers = Regex("^\\d+(\\.\\d+)*").find(version.trim())?.value ?: return "1.0"
        return numbers.split('.').take(3).joinToString(".")
    }

    /**
     * Returns the name of the Xcode project, its target and the `.app` for a Gradle project
     * named [projectName]: the name with every character other than a letter, digit, hyphen or
     * underscore replaced by a hyphen, or `App` when nothing is left.
     */
    fun productName(projectName: String): String {
        val name = projectName.map { if (isNameCharacter(it)) it else '-' }.joinToString("").trim('-')
        return name.ifEmpty { "App" }
    }

    private fun isNameCharacter(char: Char): Boolean =
        char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char == '-' || char == '_'

    /**
     * Returns why [teamId], which comes from [source], cannot be an Apple team id, or `null` when
     * it can: a team id is ten capital letters and digits.
     */
    fun teamIdProblem(teamId: String, source: String): String? {
        if (teamIdPattern.matches(teamId)) return null
        return "The team id \"$teamId\" from $source is not ten capital letters and digits, " +
            "such as $EXAMPLE_TEAM_ID; a team's name is not its id. $TEAM_ID_COMMAND prints the ids after OU=."
    }

    /**
     * Returns why the build setting [value], which comes from [source], cannot go into the Xcode
     * project, or `null` when it can. Xcode reads `$` as the start of a build setting's name and
     * replaces it, so a value with one would come out changed; [fix] says what to do instead.
     */
    fun buildSettingProblem(value: String, source: String, fix: String): String? {
        if ('$' !in value) return null
        return "$source \"$value\" holds a $, which Xcode reads as the start of a build setting and replaces. $fix"
    }

    /**
     * Returns why the project for [spec] cannot be written, or `null` when it can: the team id,
     * which comes from [teamIdSource], must have a team id's shape, and no value that becomes a
     * build setting may hold a `$`.
     */
    fun projectProblem(spec: XcodeProjectSpec, teamIdSource: String = "klyph { ios { teamId } }"): String? {
        val pathFix = "Move the project, or the Gradle user home that holds SDL3, to a folder whose path has no $."
        val paths = with(spec.executables) { listOf(debugDevice, debugSimulator, releaseDevice, releaseSimulator) } +
            spec.xcframework + spec.gradleRoot
        val tasks = with(spec.linkTasks) { listOf(debugDevice, debugSimulator, releaseDevice, releaseSimulator) }
        return spec.teamId?.let { teamIdProblem(it, teamIdSource) }
            ?: buildSettingProblem(spec.displayName, "The display name from klyph { ios { displayName } }", DISPLAY_NAME_FIX)
            ?: paths.firstNotNullOfOrNull { buildSettingProblem(it, "The path", pathFix) }
            ?: tasks.firstNotNullOfOrNull { buildSettingProblem(it, "The task path", TASK_PATH_FIX) }
    }


    private val pngSignature = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    /** The icon size Xcode's one-image app icon takes, in pixels on each side. */
    const val ICON_SIZE: Int = 1024

    /**
     * Returns the width and height a PNG's header gives, read from the first 24 bytes of the
     * file in [header], or `null` when they are not the start of a PNG.
     */
    fun pngSize(header: ByteArray): Pair<Int, Int>? {
        val isPng = header.size >= 24 && header.copyOf(8).contentEquals(pngSignature) &&
            String(header, 12, 4, Charsets.US_ASCII) == "IHDR"
        return if (isPng) intAt(header, 16) to intAt(header, 20) else null
    }

    private fun intAt(bytes: ByteArray, offset: Int): Int =
        (0 until 4).fold(0) { value, i -> (value shl 8) or (bytes[offset + i].toInt() and 0xFF) }

    /**
     * Returns why the file at [path], whose first bytes are [header], cannot be the app icon, or
     * `null` when it can: it must be a PNG of 1024 by 1024 pixels.
     */
    fun iconProblem(path: String, header: ByteArray): String? {
        val size = pngSize(header)
        return when {
            size == null ->
                "The icon $path from klyph { ios { icon } } is not a PNG file. Export it as a PNG of $ICON_SIZE by $ICON_SIZE pixels."
            size.first == ICON_SIZE && size.second == ICON_SIZE -> null
            else -> "The icon $path from klyph { ios { icon } } is ${size.first} by ${size.second} pixels. " +
                "Export it at $ICON_SIZE by $ICON_SIZE; Xcode makes the smaller sizes from it."
        }
    }
}

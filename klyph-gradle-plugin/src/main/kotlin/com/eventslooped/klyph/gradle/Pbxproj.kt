package com.eventslooped.klyph.gradle

/**
 * Writes the text of a `project.pbxproj`, Xcode's project file in the old property list format,
 * laid out with tabs as Xcode lays it out, so a project Xcode saves again shows a small diff.
 */
internal class Pbxproj {
    private val text = StringBuilder()

    /** Appends [line] and a line end. */
    fun line(line: String = "") {
        text.appendLine(line)
    }

    /** Appends a `Begin`/`End` section of objects of type [name], with [body] between. */
    fun section(name: String, body: Pbxproj.() -> Unit) {
        line("/* Begin $name section */")
        body()
        line("/* End $name section */")
        line()
    }

    /** Appends the object [id], with [comment] after it when it has one, and [body] as its contents. */
    fun block(id: String, comment: String?, body: Pbxproj.() -> Unit) {
        line(if (comment == null) "\t\t$id = {" else "\t\t$id /* $comment */ = {")
        body()
        line("\t\t};")
    }

    /** Appends `key = value;`, the value quoted as it needs to be, or as given when [raw]. */
    fun setting(key: String, value: String, raw: Boolean = false) {
        line("\t\t\t${quote(key)} = ${if (raw) value else quote(value)};")
    }

    /** Appends `key = ( item, ... );` with [items] as they are given. */
    fun list(key: String, items: List<String>) {
        line("\t\t\t$key = (")
        for (item in items) line("\t\t\t\t$item,")
        line("\t\t\t);")
    }

    /** Appends the build configuration [id] named [name], with [settings] in the order given. */
    fun configuration(id: String, name: String, settings: List<Pair<String, String>>) {
        block(id, name) {
            setting("isa", "XCBuildConfiguration")
            line("\t\t\tbuildSettings = {")
            for ((key, value) in settings) line("\t\t\t\t${quote(key)} = ${quote(value)};")
            line("\t\t\t};")
            setting("name", name)
        }
    }

    /** Appends the configuration list [id] of the [owner] object named [name], holding [debug] and [release]. */
    fun configurationList(id: String, owner: String, name: String, debug: String, release: String) {
        block(id, "Build configuration list for $owner \"$name\"") {
            setting("isa", "XCConfigurationList")
            list("buildConfigurations", listOf("$debug /* Debug */", "$release /* Release */"))
            setting("defaultConfigurationIsVisible", "0")
            setting("defaultConfigurationName", "Release")
        }
    }

    override fun toString(): String = text.toString()

    companion object {
        /**
         * Returns [value] as it may stand in a `.pbxproj`: bare when it holds only letters,
         * digits and `_$/:.-` and no `//`, which would open a comment, otherwise quoted with
         * backslashes, quotes, tabs and line ends escaped. A star is never bare, so a block comment cannot open either.
         */
        fun quote(value: String): String {
            if (value.isNotEmpty() && value.all { isBare(it) } && "//" !in value) return value
            val escaped = value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t")
            return "\"$escaped\""
        }

        private fun isBare(char: Char): Boolean = char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char in "_$/:.-"
    }
}

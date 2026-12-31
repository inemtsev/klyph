package klyph.platform

internal actual fun platformScancodeFromKey(code: UInt): UInt = Jni.getScancodeFromKey(code.toInt()).toUInt()

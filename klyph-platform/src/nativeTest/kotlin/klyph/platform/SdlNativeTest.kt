package klyph.platform

import kotlin.experimental.ExperimentalNativeApi
import kotlin.test.Test
import kotlin.test.assertEquals

class SdlNativeTest {
    @OptIn(ExperimentalNativeApi::class)
    @Test
    fun onlyIosIsTouchFirstAmongTheNativeTargets() {
        assertEquals(Platform.osFamily == OsFamily.IOS, Sdl.isTouchFirst)
    }
}

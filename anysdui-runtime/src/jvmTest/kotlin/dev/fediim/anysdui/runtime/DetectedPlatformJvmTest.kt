package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.AnysduiPlatform
import kotlin.test.Test
import kotlin.test.assertEquals

/** #1892: the JVM build reports DESKTOP whatever the host OS. */
class DetectedPlatformJvmTest {
    @Test
    fun jvmTargetReportsDesktop() {
        assertEquals(AnysduiPlatform.DESKTOP, detectedAnysduiPlatform())
        assertEquals("desktop", detectedAnysduiPlatform().wireValue)
    }
}

package dev.fediim.anysdui.agent.design

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.protocol.AnysduiPlatform
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DesignGuideLoaderTest {
    private fun directory(vararg files: Pair<String, String>): File =
        createTempDirectory("guides").toFile().also { root ->
            root.deleteOnExit()
            for ((name, text) in files) {
                File(root, name).apply { parentFile.mkdirs() }.writeText(text)
            }
        }

    @Test
    fun loadsCoreAndKnownOverlaysOnly() {
        val root =
            directory(
                "core/SKILL.md" to "core text",
                "android/SKILL.md" to "android text",
                "notes/SKILL.md" to "ignored",
            )
        val set = loadDesignGuides(root)
        assertEquals("core text", set.core)
        assertEquals(mapOf(AnysduiPlatform.ANDROID to "android text"), set.overlays)
    }

    @Test
    fun missingCoreIsRefused() {
        val error =
            assertFailsWith<IllegalArgumentException> {
                loadDesignGuides(directory("android/SKILL.md" to "a"))
            }
        assertEquals(true, "core/SKILL.md" in error.message.orEmpty())
    }

    @Test
    fun anOverlayOneCharOverTheCapIsRefused() {
        val limits = AgentLimits(maxDesignGuideChars = 5)
        val root = directory("core/SKILL.md" to "12345", "web/SKILL.md" to "123456")
        assertFailsWith<IllegalArgumentException> { loadDesignGuides(root, limits) }
    }

    @Test
    fun aFileOverTheByteBoundIsRefused() {
        val limits = AgentLimits(maxDesignGuideChars = 5)
        val root = directory("core/SKILL.md" to "x".repeat(16))
        // Refused by the loader before reading, so the message names the file, not the set's text.
        val error = assertFailsWith<IllegalArgumentException> { loadDesignGuides(root, limits) }
        assertEquals(true, "core/SKILL.md" in error.message.orEmpty(), error.message)
    }
}

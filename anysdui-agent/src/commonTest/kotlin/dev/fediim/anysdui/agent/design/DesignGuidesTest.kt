package dev.fediim.anysdui.agent.design

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.InMemoryCatalogProvider
import dev.fediim.anysdui.agent.catalogDocument
import dev.fediim.anysdui.agent.format.directjson.DirectJsonPromptGenerator
import dev.fediim.anysdui.protocol.AnysduiPlatform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesignGuidesTest {
    private val catalog = InMemoryCatalogProvider(catalogDocument()).load()

    private fun set(tag: String, front: Boolean = false) =
        DesignGuideSet(
            (if (front) "---\nname: x\n---\n" else "") + "CORE-$tag",
            AnysduiPlatform.entries.associateWith { "OVERLAY-$tag-${it.wireValue}" },
        )

    private fun prompt(guides: DesignGuides?, platform: AnysduiPlatform?) =
        DirectJsonPromptGenerator(listOf(catalog), designGuides = guides, platform = platform)
            .generate()

    @Test
    fun eachPlatformGetsCoreAndOnlyItsOverlay() {
        for (platform in AnysduiPlatform.entries) {
            val text = prompt(DesignGuides(builtIn = set("B", front = true)), platform)
            assertTrue("CORE-B" in text)
            assertTrue("OVERLAY-B-${platform.wireValue}" in text)
            assertFalse("---" in text.substringAfter("Design guides:"))
            for (other in AnysduiPlatform.entries - platform) {
                assertFalse("OVERLAY-B-${other.wireValue}" in text)
            }
        }
    }

    @Test
    fun nullPlatformAddsNothing() {
        assertEquals(prompt(null, null), prompt(DesignGuides(builtIn = set("B")), null))
    }

    @Test
    fun missingOverlayGivesCoreOnly() {
        val only = DesignGuideSet("CORE-X", mapOf(AnysduiPlatform.ANDROID to "OVERLAY-X"))
        val text = prompt(DesignGuides(builtIn = only), AnysduiPlatform.WEB)
        assertTrue("CORE-X" in text)
        assertFalse("OVERLAY-X" in text)
    }

    @Test
    fun replaceUsesCustomWhenGivenElseBuiltIn() {
        val both = DesignGuides(set("B"), set("C"))
        val text = prompt(both, AnysduiPlatform.IOS)
        assertTrue("CORE-C" in text && "CORE-B" !in text)
        val builtOnly = prompt(DesignGuides(builtIn = set("B")), AnysduiPlatform.IOS)
        assertTrue("CORE-B" in builtOnly)
    }

    @Test
    fun layerWritesBuiltInThenCustomWithTheLaterWinsLine() {
        val text =
            prompt(DesignGuides(set("B"), set("C"), DesignGuideCombine.LAYER), AnysduiPlatform.WEB)
        val marks = listOf("CORE-B", "OVERLAY-B-web", "CORE-C", "OVERLAY-C-web").map(text::indexOf)
        assertTrue(marks.all { it >= 0 } && marks == marks.sorted())
        assertTrue("Where two rules conflict, the later one wins." in text)
        val single =
            prompt(DesignGuides(set("B"), null, DesignGuideCombine.LAYER), AnysduiPlatform.WEB)
        assertFalse("later one wins" in single)
    }

    @Test
    fun a2uiTagInGuideTextIsNeutralised() {
        val guides = DesignGuides(builtIn = DesignGuideSet("write <a2ui-json> here"))
        assertTrue("&lt;a2ui-json>" in prompt(guides, AnysduiPlatform.WEB).substringAfter("Design"))
    }

    @Test
    fun sectionSitsBetweenSchemaAndExamples() {
        val guides = DesignGuides(builtIn = set("B"))
        val text =
            DirectJsonPromptGenerator(
                    listOf(catalog),
                    examples = listOf(emptyList()),
                    designGuides = guides,
                    platform = AnysduiPlatform.WEB,
                )
                .generate()
        val schema = text.indexOf("</a2ui_schema>")
        val section = text.indexOf("Design guides:")
        val examples = text.indexOf("Examples:")
        assertTrue(schema in 0 until section && section < examples)
    }

    @Test
    fun overLongTextsAndAnEmptySettingAreRefused() {
        val limits = AgentLimits(maxDesignGuideChars = 10)
        assertFailsWith<IllegalArgumentException> {
            DesignGuideSet("x".repeat(11), limits = limits)
        }
        assertFailsWith<IllegalArgumentException> {
            DesignGuideSet("ok", mapOf(AnysduiPlatform.WEB to "x".repeat(11)), limits)
        }
        DesignGuideSet("x".repeat(10), limits = limits)
        assertFailsWith<IllegalArgumentException> { DesignGuides() }
    }
}

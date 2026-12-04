package dev.fediim.anysdui.agent.processor

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class A2uiRendererCapabilitiesTest {
    private fun assertRefused(text: String, limits: AgentLimits = AgentLimits()) {
        assertFailsWith<A2uiCatalogException> { A2uiRendererCapabilities.fromJson(text, limits) }
    }

    private fun versioned(body: String) = """{"1.0": $body}"""

    @Test
    fun readsTheIdsAndTheInlineCatalogs() {
        val read =
            A2uiRendererCapabilities.fromJson(
                versioned(
                    """{"supportedCatalogIds": ["a", "b"], "inlineCatalogs": [{"catalogId": "c"}]}"""
                )
            )
        assertEquals(listOf("a", "b"), read.supportedCatalogIds)
        assertEquals(1, read.inlineCatalogs.size)
        assertEquals(
            emptyList(),
            A2uiRendererCapabilities.fromJson(versioned("""{"supportedCatalogIds": []}"""))
                .inlineCatalogs,
        )
    }

    @Test
    fun refusesTextOverTheLengthLimit() {
        val text = versioned("""{"supportedCatalogIds": ["a"]}""")
        A2uiRendererCapabilities.fromJson(text, AgentLimits(maxCapabilitiesChars = text.length))
        assertRefused(text, AgentLimits(maxCapabilitiesChars = text.length - 1))
    }

    @Test
    fun refusesTextOverTheDepthLimit() {
        val text =
            versioned("""{"supportedCatalogIds": [], "inlineCatalogs": [{"a": {"b": {"c": 1}}}]}""")
        A2uiRendererCapabilities.fromJson(text, AgentLimits(maxJsonDepth = 6))
        assertRefused(text, AgentLimits(maxJsonDepth = 5))
    }

    @Test
    fun refusesTextOnlyALenientDecoderAccepts() {
        assertRefused(versioned("""{supportedCatalogIds: ["a"]}"""))
        assertRefused(versioned("""{"supportedCatalogIds": ["a"] /* note */}"""))
        assertRefused("not json")
    }

    @Test
    fun refusesAMissingVersionObject() {
        assertRefused("""{"v0.8": {"supportedCatalogIds": ["a"]}}""")
        assertRefused("""{"1.0": []}""")
        assertRefused("[]")
    }

    @Test
    fun refusesSupportedCatalogIdsThatAreMissingOrNotStrings() {
        assertRefused(versioned("{}"))
        assertRefused(versioned("""{"supportedCatalogIds": "a"}"""))
        assertRefused(versioned("""{"supportedCatalogIds": ["a", 1]}"""))
        assertRefused(versioned("""{"supportedCatalogIds": [null]}"""))
    }

    @Test
    fun refusesInlineCatalogsThatAreNotAnArrayOfObjects() {
        assertRefused(versioned("""{"supportedCatalogIds": [], "inlineCatalogs": "a"}"""))
        assertRefused(versioned("""{"supportedCatalogIds": [], "inlineCatalogs": ["a"]}"""))
    }

    @Test
    fun aPrefixedVersionKeyHasNoObject() {
        // #1567: only "1.0" is read; "v1.0" is an unsupported version.
        val failure =
            assertFailsWith<A2uiCatalogException> {
                A2uiRendererCapabilities.fromJson("""{"v1.0": {"supportedCatalogIds": ["a"]}}""")
            }
        assertEquals(true, failure.message.orEmpty().contains("have no '1.0' object"))
    }
}

package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.agent.catalog.InMemoryCatalogProvider
import dev.fediim.anysdui.agent.conformance.AgentConformanceSuite
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * The vendored basic catalog: the six components that take `checks` from `common_types.json` are
 * complete.
 */
class DirectJsonPromptGeneratorBasicCatalogTest {
    private fun document(path: String): JsonObject =
        Json.parseToJsonElement(File(AgentConformanceSuite.repoRoot, path).readText()) as JsonObject

    private val catalog =
        InMemoryCatalogProvider(document("contract/a2ui-agent/catalogs/basic/v1/catalog.json"))
            .load()
    private val commonTypes = document("contract/a2ui/common_types.json")

    /** The lines of [component]'s detail: from its heading to the blank line that ends it. */
    private fun detail(snippet: String, component: String): String =
        snippet.substringAfter("\n$component: ").substringBefore("\n\n")

    private companion object {
        val EXTERNAL = Regex("""\w+ \(external type\)""")
    }

    @Test
    fun checkableComponentsListChecksWhenCommonTypesAreSupplied() {
        val snippet =
            DirectJsonPromptGenerator(
                    listOf(catalog),
                    referencedDocuments = mapOf("common_types.json" to commonTypes),
                )
                .generate()
        for (component in
            listOf("Button", "TextField", "CheckBox", "ChoicePicker", "Slider", "DateTimeInput")) {
            assertTrue(
                "\n- @checks (" in detail(snippet, component),
                "no checks in ${detail(snippet, component)}",
            )
        }
        assertFalse("\n- @checks (" in detail(snippet, "Text"))
        assertEquals(1, snippet.split("\n- \"CheckRule\": ").size - 1)
        // common_types.json refers back to the catalog (`catalog.json#/$defs/anyFunction`), which
        // no one supplied.
        assertEquals(
            setOf("anyFunction (external type)"),
            EXTERNAL.findAll(snippet).map { it.value }.toSet(),
        )
    }

    @Test
    fun withoutCommonTypesButtonNamesCheckableAsExternal() {
        val button =
            detail(
                DirectJsonPromptGenerator(listOf(catalog), referencedDocuments = emptyMap())
                    .generate(),
                "Button",
            )
        assertTrue("Includes: Checkable (external type)" in button, button)
        assertFalse("checks" in button, button)
    }

    @Test
    fun theDefaultPromptEqualsTheOneGivenTheVendoredCommonTypes() {
        assertEquals(
            DirectJsonPromptGenerator(
                    listOf(catalog),
                    referencedDocuments = mapOf("common_types.json" to commonTypes),
                )
                .generate(),
            DirectJsonPromptGenerator(listOf(catalog)).generate(),
        )
    }
}

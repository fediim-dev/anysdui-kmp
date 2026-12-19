package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.InMemoryCatalogProvider
import dev.fediim.anysdui.agent.catalog.checkedValidator
import dev.fediim.anysdui.agent.conformance.AgentConformanceSuite
import dev.fediim.anysdui.protocol.CreateSurface
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * #1081, on the generated basic catalog (`contract/catalogs/compose-foundation-catalog.json`): a
 * child written inline, where the catalog asks for a component id, is refused with a line that says
 * what to send instead.
 */
class AgentChildReferenceTest {
    private val catalog =
        InMemoryCatalogProvider(
                Json.parseToJsonElement(
                    File(
                            AgentConformanceSuite.repoRoot,
                            "contract/catalogs/compose-foundation-catalog.json",
                        )
                        .readText()
                ) as JsonObject
            )
            .load()

    private fun created(vararg components: String) =
        listOf(
            CreateSurface(
                "s1",
                catalog.catalogId,
                components = components.map { Json.parseToJsonElement(it) as JsonObject },
            )
        )

    private val inlineChildren =
        created(
            """{"id": "root", "component": "Column", "children": [{"id": "title", "component": "Text", "text": "Hi"}]}"""
        )

    private val inlineTabChild =
        created(
            """{"id": "root", "component": "Tabs", "tabs": [{"title": "A", "child": {"id": "x", "component": "Text", "text": "Hi"}}]}"""
        )

    @Test
    fun aColumnOfInlineComponentsIsRefusedAtTheItem() {
        assertEquals(
            listOf("/components/0/children/0"),
            AgentMessageValidator(listOf(catalog)).validate(inlineChildren).paths(),
        )
    }

    @Test
    fun aTabWithAnInlineChildIsRefusedAtTheChild() {
        assertEquals(
            listOf("/components/0/tabs/0/child"),
            AgentMessageValidator(listOf(catalog)).validate(inlineTabChild).paths(),
        )
    }

    @Test
    fun aColumnOfInlineComponentsIsAcceptedOnlyAfterCanonicalizing() {
        val canonicalizer = AstCanonicalizer(listOf(checkedValidator(catalog, AgentLimits())))
        assertEquals(
            emptyList(),
            AgentMessageValidator(listOf(catalog))
                .validate(canonicalizer.canonicalize(inlineChildren)),
        )
        assertEquals(
            listOf("/components/0/children/0"),
            AgentMessageValidator(listOf(catalog)).validate(inlineChildren).paths(),
        )
        assertEquals(
            listOf("/components/0/tabs/0/child"),
            AgentMessageValidator(listOf(catalog))
                .validate(canonicalizer.canonicalize(inlineTabChild))
                .paths(),
        )
    }

    @Test
    fun theSameLayoutsWithIdsAreAccepted() {
        val text = """{"id": "title", "component": "Text", "text": "Hi"}"""
        val validator = AgentMessageValidator(listOf(catalog))
        assertEquals(
            emptyList(),
            validator.validate(
                created("""{"id": "root", "component": "Column", "children": ["title"]}""", text)
            ),
        )
        assertEquals(
            emptyList(),
            AgentMessageValidator(listOf(catalog))
                .validate(
                    created(
                        """{"id": "root", "component": "Tabs", "tabs": [{"title": "A", "child": "title"}]}""",
                        text,
                    )
                ),
        )
    }

    @Test
    fun theRepairLineSaysWhereTheChildGoesAndRepeatsNothingOfIt() {
        for (messages in listOf(inlineChildren, inlineTabChild)) {
            val error = AgentMessageValidator(listOf(catalog)).validateReadable(messages).single()
            assertEquals(ModelErrorKind.INVALID_VALUE, error.kind)
            assertTrue(
                "component id string" in error.expected &&
                    "its own entry in 'components'" in error.expected,
                error.expected,
            )
            val prompt = listOf(error).toPromptText()
            assertTrue(error.path in prompt && "its own entry in 'components'" in prompt, prompt)
            assertFalse("Hi" in prompt, prompt)
        }
    }
}

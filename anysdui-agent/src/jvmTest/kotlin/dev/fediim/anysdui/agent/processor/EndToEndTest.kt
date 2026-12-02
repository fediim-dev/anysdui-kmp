package dev.fediim.anysdui.agent.processor

import dev.fediim.anysdui.agent.catalog.InMemoryCatalogProvider
import dev.fediim.anysdui.agent.conformance.AgentConformanceSuite
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Catalogs to prompt snippet to a recorded response to validated messages, through the public
 * facade only.
 */
class EndToEndTest {
    private fun catalog(name: String) =
        InMemoryCatalogProvider(
                Json.parseToJsonElement(
                    File(
                            AgentConformanceSuite.repoRoot,
                            "contract/a2ui-agent/conformance/test_data/catalogs/$name",
                        )
                        .readText()
                ) as JsonObject
            )
            .load()

    private val generator =
        A2uiGenerator(
            listOf(
                CatalogConfig(catalog("simplified_catalog_v1_0.json")),
                CatalogConfig(catalog("custom_catalog_v1_0.json")),
            )
        )

    /** What the renderer sent with its request. */
    private val capabilities =
        """{"1.0": {"supportedCatalogIds": ["conformance/simplified", "conformance/custom"]}}"""

    /**
     * A response as a model writes it after reading the snippet: prose, a block, prose, a second
     * block.
     */
    private val recorded =
        """
        Here is the revenue overview.

        <a2ui-json>
        ```json
        [
          {"version": "1.0", "createSurface": {"surfaceId": "overview", "catalogId": "conformance/simplified", "components": [
            {"id": "root", "component": "Column", "children": ["title", "chart"]},
            {"id": "title", "component": "Text", "text": {"@call": "formatString", "args": {"value": "Revenue for Q3"}}},
            {"id": "chart", "component": "Chart", "catalogId": "conformance/custom", "values": [10, 20, 30], "caption": "Q1 to Q3",}
          ]}}
        ]
        ```
        </a2ui-json>

        I can add a gauge for the target.

        <a2ui-json>
        [{"version": "1.0", "updateComponents": {"surfaceId": "overview", "components": [
          {"id": "root", "component": "Column", "children": ["title", "chart", "target"]},
          {"id": "target", "component": "Gauge", "catalogId": "conformance/custom", "value": 75}
        ]}}]
        </a2ui-json>
        """
            .trimIndent()

    @Test
    fun catalogsToPromptToValidatedMessages() {
        val processor = generator.createProcessor(A2uiRendererCapabilities.fromJson(capabilities))
        val snippet = processor.promptSnippet
        for (expected in
            listOf(
                "<a2ui-json>",
                "conformance/simplified",
                "conformance/custom",
                "Column",
                "Chart",
                "Gauge",
                "formatString",
            )) {
            assertTrue(expected in snippet, "$expected is not in the snippet")
        }

        val parts = processor.parseResponse(recorded)
        assertEquals(
            listOf("TextPart", "A2uiPart", "TextPart", "A2uiPart"),
            parts.map { it::class.simpleName },
        )
        assertEquals("Here is the revenue overview.", (parts[0] as TextPart).text)
        val created = (parts[1] as A2uiPart).a2ui.single() as CreateSurface
        assertEquals(
            listOf("root", "title", "chart"),
            created.components!!.map { it["id"].toString().trim('"') },
        )
        val updated = (parts[3] as A2uiPart).a2ui.single() as UpdateComponents
        assertEquals("overview", updated.surfaceId)
    }

    @Test
    fun theSameResponseInChunksGivesTheSameMessages() {
        val whole =
            generator
                .createProcessor(A2uiRendererCapabilities.fromJson(capabilities))
                .parseResponse(recorded)
        val stream =
            generator
                .createProcessor(A2uiRendererCapabilities.fromJson(capabilities))
                .createStream()
        val third = recorded.length / 3
        val streamed =
            listOf(
                    recorded.substring(0, third),
                    recorded.substring(third, 2 * third),
                    recorded.substring(2 * third),
                )
                .flatMap(stream::accept) + stream.finish()
        // A block's messages may come over several parts, each in the call where it closes.
        assertEquals(
            whole.filterIsInstance<A2uiPart>().flatMap { it.a2ui },
            streamed.filterIsInstance<A2uiPart>().flatMap { it.a2ui },
        )
    }
}

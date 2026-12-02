package dev.fediim.anysdui.agent.a2a

import dev.fediim.anysdui.a2a.model.A2UI_RENDERER_CAPABILITIES_KEY
import dev.fediim.anysdui.a2a.model.a2uiRendererCapabilities
import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.processor.CatalogConfig
import dev.fediim.anysdui.agent.processor.resolveCatalogs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

class A2aCapabilitiesTest {
    private fun metadata(capabilities: JsonElement) =
        JsonObject(mapOf(A2UI_RENDERER_CAPABILITIES_KEY to capabilities))

    private fun capabilities(body: JsonObject) = metadata(JsonObject(mapOf("1.0" to body)))

    private fun ids(count: Int) = JsonArray(List(count) { JsonPrimitive("c$it") })

    /** [levels] arrays inside one another under a key of the capabilities object. */
    private fun nested(levels: Int): JsonObject {
        var value: JsonElement = JsonPrimitive("x")
        repeat(levels) { value = JsonArray(listOf(value)) }
        return metadata(
            JsonObject(
                mapOf(
                    "1.0" to
                        JsonObject(
                            mapOf("supportedCatalogIds" to JsonArray(emptyList()), "deep" to value)
                        )
                )
            )
        )
    }

    @Test
    fun aRequestWithoutCapabilitiesIsRefused() {
        val absent =
            listOf(
                null,
                JsonObject(emptyMap()),
                JsonObject(mapOf("other" to JsonPrimitive(1))),
                metadata(JsonPrimitive("1.0")),
                metadata(JsonArray(emptyList())),
            )
        for (metadata in absent) {
            val refused =
                assertFailsWith<A2uiCatalogException>(metadata.toString()) {
                    rendererCapabilitiesFromA2aMetadata(metadata)
                }
            assertTrue("no A2UI renderer capabilities" in refused.message.orEmpty())
        }
        // What the refusal prevents: with null capabilities every registered catalog becomes
        // active.
        assertEquals(
            listOf(CATALOG_ID),
            resolveCatalogs(listOf(CatalogConfig(testCatalog)), null).map { it.catalogId },
        )
    }

    @Test
    fun theShapeRulesAreThoseOfFromJson() {
        assertEquals(
            listOf("a", "b"),
            rendererCapabilitiesFromA2aMetadata(
                    metadata(a2uiRendererCapabilities(listOf("a", "b")))
                )
                .supportedCatalogIds,
        )
        assertFailsWith<A2uiCatalogException> {
            rendererCapabilitiesFromA2aMetadata(
                metadata(JsonObject(mapOf("v0.9" to JsonObject(emptyMap()))))
            )
        }
        assertFailsWith<A2uiCatalogException> {
            rendererCapabilitiesFromA2aMetadata(
                capabilities(
                    JsonObject(mapOf("supportedCatalogIds" to JsonArray(listOf(JsonPrimitive(1)))))
                )
            )
        }
        val inline = JsonObject(mapOf("catalogId" to JsonPrimitive("inline/one")))
        val read =
            rendererCapabilitiesFromA2aMetadata(
                metadata(a2uiRendererCapabilities(listOf("a"), listOf(inline)))
            )
        assertEquals(listOf(inline), read.inlineCatalogs)
    }

    @Test
    fun deepCapabilitiesAreRefusedWithoutRecursion() {
        val tooDeep =
            assertFailsWith<A2uiCatalogException> {
                rendererCapabilitiesFromA2aMetadata(nested(10_000))
            }
        assertTrue("nested deeper" in tooDeep.message.orEmpty())
        val limits = AgentLimits(maxJsonDepth = 8)
        // The capabilities object, the v1.0 object and the arrays are the containers counted.
        assertEquals(
            emptyList(),
            rendererCapabilitiesFromA2aMetadata(nested(6), limits).supportedCatalogIds,
        )
        assertFailsWith<A2uiCatalogException> {
            rendererCapabilitiesFromA2aMetadata(nested(7), limits)
        }
    }

    @Test
    fun wideCapabilitiesAreRefusedBeforeTheyBecomeText() {
        val limits = AgentLimits(maxCapabilitiesChars = 1_000)
        val wide = capabilities(JsonObject(mapOf("supportedCatalogIds" to ids(200_000))))
        val refused =
            assertFailsWith<A2uiCatalogException> {
                rendererCapabilitiesFromA2aMetadata(wide, limits)
            }
        // The walk's message names the metadata; fromJson's length message does not.
        assertTrue(
            "in the metadata are larger than 1000" in refused.message.orEmpty(),
            refused.message,
        )
    }

    @Test
    fun theTextLengthStillBoundsWhatTheWalkLetsThrough() {
        // 100 ids "c0".."c99": the walk counts 416, the text with its quotes and commas is 624
        // characters.
        val body = capabilities(JsonObject(mapOf("supportedCatalogIds" to ids(100))))
        val refused =
            assertFailsWith<A2uiCatalogException> {
                rendererCapabilitiesFromA2aMetadata(body, AgentLimits(maxCapabilitiesChars = 600))
            }
        assertTrue("longer than 600" in refused.message.orEmpty(), refused.message)
        assertEquals(
            100,
            rendererCapabilitiesFromA2aMetadata(body, AgentLimits(maxCapabilitiesChars = 624))
                .supportedCatalogIds
                .size,
        )
        // The walk never counts more than the text holds: numbers, the tightest case, are accepted
        // at the text's length.
        val numbers =
            capabilities(
                JsonObject(
                    mapOf(
                        "supportedCatalogIds" to JsonArray(emptyList()),
                        "n" to JsonArray(List(50) { JsonPrimitive(7) }),
                    )
                )
            )
        val text = numbers.getValue(A2UI_RENDERER_CAPABILITIES_KEY).toString()
        assertEquals(
            emptyList(),
            rendererCapabilitiesFromA2aMetadata(
                    numbers,
                    AgentLimits(maxCapabilitiesChars = text.length),
                )
                .supportedCatalogIds,
        )
    }
}

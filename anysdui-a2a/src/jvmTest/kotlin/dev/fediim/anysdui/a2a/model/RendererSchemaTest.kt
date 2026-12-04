package dev.fediim.anysdui.a2a.model

import dev.fediim.anysdui.contract.A2uiSchemas
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The A2UI extension helpers' output validates against the vendored v1.0 schemas in
 * `contract/a2ui/` (C2).
 */
class RendererSchemaTest {

    @Test
    fun rendererCapabilitiesConform() {
        val inline = A2uiSchemas.specDir.resolve("basic_catalog.json").readText()
        val capabilities =
            a2uiRendererCapabilities(
                listOf("https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json"),
                listOf(A2aJson.parseToJsonElement(inline) as kotlinx.serialization.json.JsonObject),
            )
        assertEquals(
            emptyList(),
            A2uiSchemas.validateAgainst("renderer_capabilities.json", capabilities.toString()),
        )
        assertEquals(
            emptyList(),
            A2uiSchemas.validateAgainst(
                "renderer_capabilities.json",
                a2uiRendererCapabilities(listOf("urn:a")).toString(),
            ),
        )
    }

    @Test
    fun rendererDataModelConforms() {
        val dataModel = a2uiRendererDataModel(mapOf("s1" to buildJsonObject { put("name", "Ada") }))
        assertEquals(
            emptyList(),
            A2uiSchemas.validateAgainst("renderer_data_model.json", dataModel.toString()),
        )
    }

    @Test
    fun agentExtensionParamsConform() {
        for (extension in
            listOf(
                a2uiAgentExtension(listOf("urn:a", "urn:b")),
                a2uiAgentExtension(acceptsInlineCatalogs = true),
                a2uiAgentExtension(listOf("urn:a"), acceptsInlineCatalogs = true),
            )) {
            assertEquals(
                emptyList(),
                A2uiSchemas.validateAgainst(
                    "agent_capabilities.json",
                    // The schema's shape is {"1.0": params}; the card carries the inner object.
                    JsonObject(mapOf(A2UI_VERSION to extension.params!!)).toString(),
                ),
                "$extension",
            )
        }
    }
}

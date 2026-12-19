package dev.fediim.anysdui.compose.mcp

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * #1209: the catalog this module generates equals upstream's MCP catalog: the id, `McpApp`,
 * `callMcpTool` and the `$defs` references.
 */
class McpCatalogSchemaTest {

    private fun repoFile(relative: String): File =
        listOf(File(relative), File("../$relative")).first { it.exists() }

    private val generatedDir =
        repoFile("anysdui-compose-mcp/build/generated/ksp/metadata/commonMain/resources")
    private val emitted =
        Json.parseToJsonElement(File(generatedDir, "catalog.json").readText()).jsonObject
    private val upstream =
        Json.parseToJsonElement(repoFile("contract/a2ui/mcp_catalog.json").readText()).jsonObject

    /**
     * Drops string-valued `description` and every `x-*` key at any depth; the equivalence ignores
     * them.
     */
    private fun JsonElement.normalised(): JsonElement =
        when (this) {
            is JsonObject ->
                JsonObject(
                    filterNot { (key, value) ->
                        key.startsWith("x-") ||
                            (key == "description" && value is JsonPrimitive && value.isString)
                    }
                        .mapValues { it.value.normalised() }
                )
            is JsonArray -> JsonArray(map { it.normalised() })
            else -> this
        }

    private fun JsonObject.withoutComponentMetadata(): JsonObject = JsonObject(this - "metadata")

    @Test
    fun theCatalogIdIsUpstreamsAndTheTypesFileUsesTheSlug() {
        assertEquals(upstream.getValue("catalogId"), emitted.getValue("catalogId"))
        assertTrue(File(generatedDir, "anysdui_types.compose-mcp.json").isFile)
    }

    @Test
    fun theComponentsAreExactlyMcpAppAndEqualUpstream() {
        val emittedComponents = emitted.getValue("components").jsonObject
        val upstreamComponents = upstream.getValue("components").jsonObject
        assertEquals(setOf("McpApp"), upstreamComponents.keys)
        assertEquals(upstreamComponents.keys, emittedComponents.keys)
        val emittedSchema = emittedComponents.getValue("McpApp").jsonObject
        assertEquals(
            upstreamComponents.getValue("McpApp").normalised(),
            emittedSchema.withoutComponentMetadata().normalised(),
        )
        val ontology =
            emittedSchema["metadata"]
                ?.jsonObject
                ?.get("extensions")
                ?.jsonObject
                ?.get("anysdui_ontology")
                ?.jsonObject
        assertNotNull(ontology, "McpApp must emit metadata.extensions.anysdui_ontology")
        assertEquals("embed", ontology["role"]?.jsonPrimitive?.content)
        assertEquals(
            listOf("mcp_app"),
            ontology["traits"]?.jsonArray?.map { it.jsonPrimitive.content },
        )
        assertEquals(
            listOf(
                "htmlContent",
                "title",
                "allowedTools",
                "allowedFunctions",
                "data",
                "csp",
                "permissions",
            ),
            ontology["paramOrder"]?.jsonArray?.map { it.jsonPrimitive.content },
        )
    }

    @Test
    fun callMcpToolEqualsUpstream() {
        val emittedFunctions = emitted.getValue("functions").jsonObject
        assertEquals(
            upstream.getValue("functions").jsonObject.getValue("callMcpTool"),
            emittedFunctions.getValue("callMcpTool"),
        )
    }

    @Test
    fun theDefsHoldUpstreamsReferences() {
        val defs = emitted.getValue("\$defs").jsonObject
        for ((name, definition) in upstream.getValue("\$defs").jsonObject) {
            val wanted = refs(definition)
            val held = refs(defs.getValue(name))
            assertTrue(wanted.isNotEmpty())
            assertTrue(held.containsAll(wanted), "\$defs/$name lacks ${wanted - held}")
        }
    }

    /** The `$ref` targets in the `oneOf` of a `$defs` entry. */
    private fun refs(definition: JsonElement): Set<String> =
        definition.jsonObject
            .getValue("oneOf")
            .jsonArray
            .map { it.jsonObject.getValue("\$ref").jsonPrimitive.content }
            .toSet()
}

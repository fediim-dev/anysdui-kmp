package dev.fediim.anysdui.compose.basic

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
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
 * #340, #341: the catalog this module generates equals upstream's basic catalog, component by
 * component.
 *
 * The processor's `BasicCatalogEquivalenceTest` proves the same for stubs; this one checks the
 * shipped module, whose input components take `value` raw with an `@SduiSchema` instead of the
 * stubs' types.
 */
class BasicCatalogSchemaTest {

    private fun repoFile(relative: String): File =
        listOf(File(relative), File("../$relative")).first { it.exists() }

    private val generatedDir =
        repoFile("anysdui-compose-basic/build/generated/ksp/metadata/commonMain/resources")
    private val emitted =
        Json.parseToJsonElement(File(generatedDir, "catalog.json").readText()).jsonObject
    private val upstream =
        Json.parseToJsonElement(repoFile("contract/a2ui/basic_catalog.json").readText()).jsonObject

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

    @Test
    fun theCatalogIdIsUpstreamsAndTheTypesFileUsesTheSlug() {
        assertEquals(upstream.getValue("catalogId"), emitted.getValue("catalogId"))
        assertTrue(File(generatedDir, "anysdui_types.compose-basic.json").isFile)
    }

    @Test
    fun everyComponentEqualsUpstream() {
        val emittedComponents = emitted.getValue("components").jsonObject
        val upstreamComponents = upstream.getValue("components").jsonObject
        assertEquals(18, upstreamComponents.size)
        assertEquals(upstreamComponents.keys, emittedComponents.keys)
        for ((name, schema) in upstreamComponents) {
            assertEquals(
                schema.normalised(),
                emittedComponents.getValue(name).normalised(),
                "component $name",
            )
        }
    }

    @Test
    fun theIconNamesAreUpstreams() {
        val names =
            upstream
                .getValue("components")
                .jsonObject
                .getValue("Icon")
                .jsonObject
                .getValue("properties")
                .jsonObject
                .getValue("name")
                .jsonObject
                .getValue("oneOf")
                .jsonArray
                .first()
                .jsonObject
                .getValue("enum")
                .jsonArray
                .map { it.jsonPrimitive.content }
        assertEquals(names, BASIC_ICON_NAMES)
    }
}

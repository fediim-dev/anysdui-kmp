package dev.fediim.anysdui.compose.foundation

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
 * #340, #341: the catalog this module generates equals upstream's basic catalog, component by
 * component, plus the five extras.
 *
 * The processor's `BasicCatalogEquivalenceTest` proves the same for stubs; this one checks the
 * shipped module, whose input components take `value` raw with an `@SduiSchema` instead of the
 * stubs' types.
 *
 * Foundation also injects an optional `modifier` (a ModifierOps reference) on every component,
 * which upstream lacks: the equivalence removes it from the generated side, and a separate
 * check requires it on each of the 18 and nothing else beyond upstream.
 */
class BasicCatalogSchemaTest {
    /** The components foundation adds to upstream's 18. */
    private val EXTRAS = setOf("Box", "Spacer", "FlowRow", "FlowColumn", "ThemeScope")

    private fun repoFile(relative: String): File =
        listOf(File(relative), File("../$relative")).first { it.exists() }

    private val generatedDir =
        repoFile("anysdui-compose-foundation/build/generated/ksp/metadata/commonMain/resources")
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

    private fun JsonObject.withoutComponentMetadata(): JsonObject = JsonObject(this - "metadata")

    /** The component's `properties` objects: its own, or the one inside an `allOf` branch. */
    private fun JsonObject.propertyObjects(): List<JsonObject> =
        listOfNotNull(this["properties"]?.jsonObject) +
            (this["allOf"]?.jsonArray.orEmpty()).flatMap { it.jsonObject.propertyObjects() }

    /** This schema without the injected `modifier` property, at the level it was injected. */
    private fun JsonObject.withoutModifier(): JsonObject =
        JsonObject(
            mapValues { (key, value) ->
                when {
                    key == "properties" -> JsonObject(value.jsonObject - "modifier")
                    key == "allOf" ->
                        JsonArray(value.jsonArray.map { it.jsonObject.withoutModifier() })
                    else -> value
                }
            }
        )

    @Test
    fun theCatalogIdIsUpstreamsAndTheTypesFileUsesTheSlug() {
        assertEquals(upstream.getValue("catalogId"), emitted.getValue("catalogId"))
        assertTrue(File(generatedDir, "anysdui_types.compose-foundation.json").isFile)
        val generatedDts = File(generatedDir, "compose-foundation.d.ts")
        assertTrue(generatedDts.isFile, "Expected generated compose-foundation.d.ts")
        val vendoredDts =
            listOf(
                    File("contract/catalogs/compose-foundation.d.ts"),
                    File("../contract/catalogs/compose-foundation.d.ts"),
                )
                .firstOrNull { it.isFile }
        assertNotNull(vendoredDts, "Expected vendored contract/catalogs/compose-foundation.d.ts")
        assertEquals(vendoredDts.readText(), generatedDts.readText())
    }

    @Test
    fun everyComponentEqualsUpstream() {
        val emittedComponents = emitted.getValue("components").jsonObject
        val upstreamComponents = upstream.getValue("components").jsonObject
        assertEquals(18, upstreamComponents.size)
        assertEquals(upstreamComponents.keys + EXTRAS, emittedComponents.keys)
        for ((name, schema) in upstreamComponents) {
            val emittedSchema = emittedComponents.getValue(name).jsonObject
            assertEquals(
                schema.normalised(),
                emittedSchema.withoutComponentMetadata().withoutModifier().normalised(),
                "component $name",
            )
            val ontology =
                emittedSchema["metadata"]
                    ?.jsonObject
                    ?.get("extensions")
                    ?.jsonObject
                    ?.get("anysdui_ontology")
                    ?.jsonObject
            assertNotNull(
                ontology,
                "component $name must emit metadata.extensions.anysdui_ontology",
            )
            assertNotNull(ontology["role"], "component $name ontology must carry role")
            assertNotNull(ontology["traits"], "component $name ontology must carry traits")
        }
    }

    @Test
    fun everyUpstreamComponentDeclaresModifierAsModifierOps() {
        val emittedComponents = emitted.getValue("components").jsonObject
        for (name in upstream.getValue("components").jsonObject.keys) {
            val modifiers =
                emittedComponents.getValue(name).jsonObject.propertyObjects().mapNotNull {
                    it["modifier"]
                }
            assertEquals(1, modifiers.size, "component $name declares modifier once")
            val ref = modifiers.single().jsonObject.getValue("\$ref").jsonPrimitive.content
            assertTrue(
                ref.endsWith("anysdui_types.compose-foundation.json#/\$defs/ModifierOps"),
                "component $name: $ref",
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

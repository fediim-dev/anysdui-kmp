package dev.fediim.anysdui.agent.format.semantic

import dev.fediim.anysdui.agent.composite.CompositeDefinition
import dev.fediim.anysdui.agent.conformance.AgentConformanceSuite
import dev.fediim.anysdui.agent.ontology.CatalogOverlay
import dev.fediim.anysdui.agent.ontology.ComponentOverride
import dev.fediim.anysdui.agent.ontology.OntologyOverlay
import dev.fediim.anysdui.validation.catalog.RcCatalog
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class SemanticSpecSchemaTest {
    private val catalogsDir = File(AgentConformanceSuite.repoRoot, "contract/catalogs")

    private fun loadCatalog(slug: String): RcCatalog {
        val file = File(catalogsDir, "$slug-catalog.json")
        return RcCatalog.fromJson(Json.parseToJsonElement(file.readText()).jsonObject)
    }

    @Test
    fun `schema stays bounded across single, 8-catalog union, and archetype overlay configurations`() {
        val allSlugs =
            listOf(
                "compose-material3",
                "compose-foundation",
                "compose-cupertino",
                "compose-charts",
                "compose-markdown",
                "compose-3d",
                "compose-mcp",
                "compose-xr",
            )
        val allCatalogs = allSlugs.map(::loadCatalog)
        val singleM3 = listOf(allCatalogs.first())
        val overlay =
            OntologyOverlay(
                catalogs =
                    mapOf(
                        allCatalogs.first().catalogId to
                            CatalogOverlay(
                                catalogId = allCatalogs.first().catalogId,
                                overrides =
                                    mapOf(
                                        "HeroTile" to
                                            ComponentOverride(
                                                role = "display",
                                                traits = setOf("plain_text"),
                                            )
                                    ),
                            )
                    ),
                archetypes =
                    mapOf(
                        "FlightBoardingPass" to
                            CompositeDefinition(
                                name = "FlightBoardingPass",
                                properties = emptyMap(),
                                body =
                                    listOf(
                                        buildJsonObject {
                                            put("id", "root")
                                            put("component", "Text")
                                            put("text", "Boarding Pass")
                                        }
                                    ),
                                rootId = "root",
                            )
                    ),
            )

        val schemas =
            listOf(
                "single-material3" to SemanticSpecSchema.build(singleM3),
                "all-8-catalogs" to SemanticSpecSchema.build(allCatalogs, includeRefusal = true),
                "all-8-with-overlay" to
                    SemanticSpecSchema.build(
                        allCatalogs,
                        overlay = overlay,
                        includeRefusal = true,
                    ),
            )

        for ((label, schema) in schemas) {
            val defs = schema["\$defs"]!!.jsonObject
            assertTrue(defs.size <= 6, "$label exceeded 6 defs: ${defs.keys}")
            assertEquals(false, schema["additionalProperties"]?.jsonPrimitive?.booleanOrNull, label)
            val props = schema["properties"]!!.jsonObject.keys.toList()
            assertTrue(
                props.indexOf("title") < props.indexOf("sections") &&
                    props.indexOf("sections") < props.indexOf("explanation"),
                "$label visual keys must precede explanation: $props",
            )

            // Verify no direct or mutually recursive cycles in $defs
            assertFalse(hasDefCycle(defs), "$label must keep \$defs acyclic")

            val metrics = measureSchemaComplexity(schema, defs)
            assertTrue(metrics.unionCount <= 12, "$label unionCount=${metrics.unionCount}")
            assertTrue(metrics.optionalCount <= 20, "$label optionalCount=${metrics.optionalCount}")
            assertTrue(
                metrics.expandedNodes <= 512,
                "$label expandedNodes=${metrics.expandedNodes}",
            )

            // Verify Field.defaultValue and CustomProp avoid inner anyOf unions and expose fidelity
            // keys
            val fieldProps = defs["Field"]!!.jsonObject["properties"]!!.jsonObject
            assertTrue("required" in fieldProps, "$label Field must declare required")
            val defaultValueSchema = fieldProps["defaultValue"]!!.jsonObject
            assertFalse(
                "anyOf" in defaultValueSchema || "oneOf" in defaultValueSchema,
                "$label Field.defaultValue must not use anyOf/oneOf: $defaultValueSchema",
            )
            val customProp = defs["CustomProp"]?.jsonObject
            if (label == "all-8-with-overlay") {
                assertTrue(customProp != null, "$label must emit CustomProp def for archetypes")
            }
            if (customProp != null) {
                assertFalse(
                    "anyOf" in customProp || "oneOf" in customProp,
                    "$label CustomProp must not use anyOf/oneOf: $customProp",
                )
                val customPropKeys = customProp["properties"]!!.jsonObject.keys
                assertEquals(
                    setOf("key", "kind", "value"),
                    customPropKeys,
                    "$label CustomProp keys",
                )
            }

            val sectionBranches = defs["Section"]!!.jsonObject["anyOf"]!!.jsonArray
            val actionsBranch = sectionBranches.first {
                it.jsonObject["properties"]!!
                    .jsonObject["type"]!!
                    .jsonObject["const"]!!
                    .jsonPrimitive
                    .content == "actions"
            }
            val actionItemProps =
                actionsBranch.jsonObject["properties"]!!
                    .jsonObject["items"]!!
                    .jsonObject["items"]!!
                    .jsonObject["properties"]!!
                    .jsonObject
            assertTrue("disabled" in actionItemProps, "$label actions[] must declare disabled")
            assertTrue("icon" in actionItemProps, "$label actions[] must declare icon")
        }
    }

    @Test
    fun `trait-gated branches are omitted when loaded catalogs lack matching traits`() {
        val m3Only = listOf(loadCatalog("compose-material3"))
        val schema = SemanticSpecSchema.build(m3Only)
        val sectionBranches =
            schema["\$defs"]!!.jsonObject["Section"]!!.jsonObject["anyOf"]!!.jsonArray
        val types =
            sectionBranches
                .map {
                    it.jsonObject["properties"]!!
                        .jsonObject["type"]!!
                        .jsonObject["const"]!!
                        .jsonPrimitive
                        .content
                }
                .toSet()

        assertTrue("header" in types)
        assertTrue("fields" in types)
        assertTrue("actions" in types)
        assertFalse(
            "model3d" in types,
            "model3d must not appear without embed/model3d trait: $types",
        )
        assertFalse("chart" in types, "chart must not appear without chart traits: $types")
        assertFalse("mcpApp" in types, "mcpApp must not appear without mcp_app trait: $types")
        assertFalse(
            "xrOrbiter" in types,
            "xrOrbiter must not appear without xr_orbiter trait: $types",
        )
    }

    private data class Complexity(
        val unionCount: Int,
        val optionalCount: Int,
        val expandedNodes: Int,
    )

    private fun hasDefCycle(defs: JsonObject): Boolean {
        fun visits(defName: String, stack: MutableSet<String>): Boolean {
            if (!stack.add(defName)) return true
            val body = defs[defName] ?: return false
            val refs = collectRefs(body)
            for (r in refs) {
                val target = r.removePrefix("#/\$defs/")
                if (target in defs && visits(target, stack)) return true
            }
            stack.remove(defName)
            return false
        }
        return defs.keys.any { visits(it, LinkedHashSet()) }
    }

    private fun collectRefs(el: JsonElement, out: MutableList<String> = ArrayList()): List<String> {
        when (el) {
            is JsonObject -> {
                (el["\$ref"] as? JsonPrimitive)?.content?.let(out::add)
                el.values.forEach { collectRefs(it, out) }
            }
            is JsonArray -> el.forEach { collectRefs(it, out) }
            else -> Unit
        }
        return out
    }

    private fun measureSchemaComplexity(root: JsonObject, defs: JsonObject): Complexity {
        var unions = 0
        var optionals = 0
        var expanded = 0

        fun walk(el: JsonElement) {
            if (expanded > 1000) return
            when (el) {
                is JsonObject -> {
                    (el["\$ref"] as? JsonPrimitive)?.content?.let { ref ->
                        defs[ref.removePrefix("#/\$defs/")]?.let(::walk)
                        return
                    }
                    expanded += 1
                    if ("anyOf" in el || "oneOf" in el) unions += 1
                    val props = el["properties"] as? JsonObject
                    if (props != null) {
                        val req =
                            (el["required"] as? JsonArray)
                                ?.mapNotNull {
                                    (it as? JsonPrimitive)?.content
                                }
                                ?.toSet()
                                .orEmpty()
                        optionals += props.keys.count { it !in req }
                    }
                    el.values.forEach(::walk)
                }
                is JsonArray -> el.forEach(::walk)
                else -> Unit
            }
        }
        walk(root)
        return Complexity(unions, optionals, expanded)
    }
}

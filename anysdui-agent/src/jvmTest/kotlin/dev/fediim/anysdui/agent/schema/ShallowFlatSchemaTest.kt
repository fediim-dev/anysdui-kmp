package dev.fediim.anysdui.agent.schema

import dev.fediim.anysdui.agent.composite.BuiltInComposites
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.agent.conformance.AgentConformanceSuite
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class ShallowFlatSchemaTest {

    private fun loadProfile(fileName: String): JsonObject =
        Json.parseToJsonElement(
                File(AgentConformanceSuite.repoRoot, "contract/catalogs/$fileName").readText()
            )
            .jsonObject

    private fun hasRefCycle(defs: JsonObject): Boolean {
        val adjacency = HashMap<String, List<String>>()
        for ((name, schema) in defs) {
            val refs = ArrayList<String>()
            val stack = ArrayDeque<JsonElement>()
            stack.addLast(schema)
            while (stack.isNotEmpty()) {
                when (val cur = stack.removeLast()) {
                    is JsonObject -> {
                        val ref = (cur["\$ref"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                        if (ref != null && ref.startsWith("#/\$defs/")) {
                            refs.add(ref.removePrefix("#/\$defs/"))
                        }
                        cur.values.forEach(stack::addLast)
                    }
                    is JsonArray -> cur.forEach(stack::addLast)
                    is JsonPrimitive -> Unit
                }
            }
            adjacency[name] = refs
        }
        val color = HashMap<String, Int>()
        for (start in defs.keys) {
            if (color[start] == 2) continue
            val stack = ArrayDeque<Pair<String, Int>>()
            color[start] = 1
            stack.addLast(start to 0)
            while (stack.isNotEmpty()) {
                val (node, idx) = stack.removeLast()
                val neighbors = adjacency[node].orEmpty()
                if (idx < neighbors.size) {
                    stack.addLast(node to (idx + 1))
                    val next = neighbors[idx]
                    when (color[next] ?: 0) {
                        1 -> return true
                        0 -> {
                            color[next] = 1
                            stack.addLast(next to 0)
                        }
                    }
                } else {
                    color[node] = 2
                }
            }
        }
        return false
    }

    @Test
    fun `SHALLOW_FLAT produces acyclic schema with at most 10 defs across foundation, material3, and 3d`() {
        val builder = StrictSchemaBuilder()
        val profiles =
            listOf(
                "compose-foundation.generation-profile.json" to
                    BuiltInComposites.forCatalog(BuiltInComposites.BASIC_CATALOG_ID),
                "compose-material3.generation-profile.json" to
                    BuiltInComposites.forCatalog(BuiltInComposites.MATERIAL3_CATALOG_ID),
                "compose-3d.generation-profile.json" to CompositeRegistry.EMPTY,
            )

        for ((fileName, composites) in profiles) {
            val profile = loadProfile(fileName)
            val liveNames =
                profile
                    .getValue("components")
                    .jsonObject
                    .entries
                    .filter { (_, v) ->
                        (v.jsonObject["deprecated"] as? JsonPrimitive)?.content != "true"
                    }
                    .map { it.key }
                    .take(StrictSchemaBuilder.MAX_SHORTLIST_SIZE)

            val schema =
                builder.build(
                    generationProfile = profile,
                    shortlist = liveNames,
                    composites = composites,
                    mode = StrictSchemaMode.SHALLOW_FLAT,
                )

            val defs = schema.getValue("\$defs").jsonObject
            assertTrue(
                defs.size <= 10,
                "$fileName SHALLOW_FLAT must have <= 10 \$defs, got ${defs.size}",
            )
            assertFalse(hasRefCycle(defs), "$fileName SHALLOW_FLAT must have zero \$ref cycles")

            val props = schema.getValue("properties").jsonObject
            assertTrue("components" in props)
            assertTrue("dataModelEntries" in props)
            assertTrue("requirements" in props)
            assertTrue("explanation" in props)

            val flatCompProps =
                defs.getValue("FlatComponent").jsonObject.getValue("properties").jsonObject
            val enumValues =
                flatCompProps.getValue("component").jsonObject.getValue("enum").jsonArray.map {
                    it.jsonPrimitive.content
                }
            assertEquals(liveNames, enumValues)
        }
    }

    @Test
    fun `SHALLOW_FLAT handles mixed and composites-only shortlists without empty component enum`() {
        val builder = StrictSchemaBuilder()
        val profile = loadProfile("compose-foundation.generation-profile.json")
        val composites = BuiltInComposites.forCatalog(BuiltInComposites.BASIC_CATALOG_ID)

        // Composites-only shortlist
        val compositesOnly =
            builder.build(
                generationProfile = profile,
                shortlist = listOf("FormCard", "MetricCard"),
                composites = composites,
                mode = StrictSchemaMode.SHALLOW_FLAT,
            )
        val defsOnly = compositesOnly.getValue("\$defs").jsonObject
        assertTrue(defsOnly.size <= 10)
        assertFalse(hasRefCycle(defsOnly))
        val compOnlyFlat = defsOnly.getValue("FlatComponent").jsonObject
        val compOnlyProps = compOnlyFlat.getValue("properties").jsonObject
        assertNull(
            compOnlyProps["component"],
            "Composites-only schema must not emit empty component.enum",
        )
        assertEquals(
            listOf("FormCard", "MetricCard"),
            compOnlyProps.getValue("\$composite").jsonObject.getValue("enum").jsonArray.map {
                it.jsonPrimitive.content
            },
        )
        assertEquals(
            listOf("id", "\$composite"),
            compOnlyFlat.getValue("required").jsonArray.map { it.jsonPrimitive.content },
        )

        // Mixed shortlist
        val mixed =
            builder.build(
                generationProfile = profile,
                shortlist = listOf("Column", "Text", "ProfileHeader"),
                composites = composites,
                mode = StrictSchemaMode.SHALLOW_FLAT,
            )
        val mixedFlat = mixed.getValue("\$defs").jsonObject.getValue("FlatComponent").jsonObject
        val mixedProps = mixedFlat.getValue("properties").jsonObject
        assertEquals(
            listOf("Column", "Text"),
            mixedProps.getValue("component").jsonObject.getValue("enum").jsonArray.map {
                it.jsonPrimitive.content
            },
        )
        assertEquals(
            listOf("ProfileHeader"),
            mixedProps.getValue("\$composite").jsonObject.getValue("enum").jsonArray.map {
                it.jsonPrimitive.content
            },
        )
        assertEquals(
            listOf("id"),
            mixedFlat.getValue("required").jsonArray.map { it.jsonPrimitive.content },
        )
    }

    @Test
    fun `SHALLOW_FLAT rejects invalid maxTreeDepth, empty, oversized, unknown, and deprecated shortlists`() {
        val builder = StrictSchemaBuilder()
        val profile = loadProfile("compose-foundation.generation-profile.json")

        assertFailsWith<IllegalArgumentException> {
            builder.build(
                profile,
                listOf("Text"),
                maxTreeDepth = 0,
                mode = StrictSchemaMode.SHALLOW_FLAT,
            )
        }
        assertFailsWith<IllegalArgumentException> {
            builder.build(profile, emptyList(), mode = StrictSchemaMode.SHALLOW_FLAT)
        }
        assertFailsWith<IllegalArgumentException> {
            builder.build(
                profile,
                (1..(StrictSchemaBuilder.MAX_SHORTLIST_SIZE + 1)).map { "C$it" },
                mode = StrictSchemaMode.SHALLOW_FLAT,
            )
        }
        assertFailsWith<IllegalArgumentException> {
            builder.build(
                profile,
                listOf("NonExistentWidget"),
                mode = StrictSchemaMode.SHALLOW_FLAT,
            )
        }

        val profileWithDeprecated =
            Json.parseToJsonElement(
                    """
                    {
                      "catalogId": "urn:test:dep:1.0",
                      "components": {
                        "OldBox": { "deprecated": true, "properties": { "component": { "const": "OldBox" } } }
                      }
                    }
                    """
                        .trimIndent()
                )
                .jsonObject
        assertFailsWith<IllegalArgumentException> {
            builder.build(
                profileWithDeprecated,
                listOf("OldBox"),
                mode = StrictSchemaMode.SHALLOW_FLAT,
            )
        }
    }
}

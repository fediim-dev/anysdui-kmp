package dev.fediim.anysdui.validation

import dev.fediim.anysdui.validation.CatalogValidator.ComponentDefinition
import dev.fediim.anysdui.validation.CatalogValidator.PropertyDefinition
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #862 part 3: validation looks a name up in a set built once per definition, never by scanning the
 * definition's list. Public definitions may be built from any list, so the lists here count every
 * scan.
 */
class CatalogListLookupTest {

    /** A list of names that counts the scans made over it. */
    private class CountingList(private val names: List<String>) : List<String> by names {
        var containsCalls = 0
        var indexOfCalls = 0
        var iterations = 0

        override fun contains(element: String): Boolean {
            containsCalls++
            return names.contains(element)
        }

        override fun indexOf(element: String): Int {
            indexOfCalls++
            return names.indexOf(element)
        }

        override fun iterator(): Iterator<String> {
            iterations++
            return names.iterator()
        }
    }

    /** 10,000 names with [last] at the end, where a scan finds it last. */
    private fun counting(last: String) = CountingList(List(9_999) { "name_$it" } + last)

    private val childList =
        "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/ChildList"

    @Test
    fun testEnumAndCompositionNamesAreLookedUpWithoutScanningTheLists() {
        val enumValues = counting("on")
        val allowedChildren = counting("Leaf")
        val allowedParents = counting("Box")
        val catalog =
            CatalogValidator(
                "urn:test:lists",
                mapOf(
                    "Box" to
                        ComponentDefinition(
                            "Box",
                            mapOf("children" to PropertyDefinition("children", ref = childList)),
                            emptySet(),
                            allowedChildren = allowedChildren,
                        ),
                    "Leaf" to
                        ComponentDefinition(
                            "Leaf",
                            mapOf(
                                "tone" to
                                    PropertyDefinition(
                                        "tone",
                                        enumValues = enumValues,
                                        schema = buildJsonObject { put("type", "string") },
                                    )
                            ),
                            emptySet(),
                            allowedParents = allowedParents,
                        ),
                ),
            )
        val leaves = 199
        val nodes: List<JsonObject> =
            listOf(
                buildJsonObject {
                    put("id", "root")
                    put("component", "Box")
                    put("children", buildJsonArray { repeat(leaves) { add("leaf$it") } })
                }
            ) +
                List(leaves) {
                    buildJsonObject {
                        put("id", "leaf$it")
                        put("component", "Leaf")
                        put("tone", JsonPrimitive("on"))
                    }
                }

        val result = catalog.validateTree(nodes, "s", ValidationMode.STRICT)

        assertEquals(emptyList(), result.errors)
        for ((name, list) in
            listOf(
                "enum" to enumValues,
                "allowedChildren" to allowedChildren,
                "allowedParents" to allowedParents,
            )) {
            assertEquals(0, list.containsCalls, "$name: contains")
            assertEquals(0, list.indexOfCalls, "$name: indexOf")
            assertTrue(list.iterations <= 1, "$name: ${list.iterations} iterations")
        }
    }
}

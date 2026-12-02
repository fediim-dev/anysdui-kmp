package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #860: a catalog document nested deeper than [MAX_JSON_DEPTH] is refused when it loads, so no
 * validation walk recurses through it.
 */
class CatalogDocumentDepthTest {

    /**
     * [schema] wrapped [levels] times by [wrap], built from the inside out so the test itself does
     * not recurse.
     */
    private fun nested(
        levels: Int,
        schema: JsonObject,
        wrap: (JsonObject) -> JsonObject,
    ): JsonObject {
        var current = schema
        repeat(levels) { current = wrap(current) }
        return current
    }

    private fun arrayOf(items: JsonObject) = buildJsonObject {
        put("type", "array")
        put("items", items)
    }

    private fun allOf(schema: JsonObject) = buildJsonObject {
        put("allOf", buildJsonArray { add(schema) })
    }

    private val string = buildJsonObject { put("type", "string") }

    private fun catalog(propertySchema: JsonObject = string, argumentSchema: JsonObject = string) =
        buildJsonObject {
            put("catalogId", "urn:test:depth")
            put(
                "components",
                buildJsonObject {
                    put(
                        "Box",
                        buildJsonObject {
                            put("properties", buildJsonObject { put("p", propertySchema) })
                        },
                    )
                },
            )
            put(
                "functions",
                buildJsonObject {
                    put(
                        "f",
                        buildJsonObject {
                            put("returnType", "string")
                            put(
                                "properties",
                                buildJsonObject {
                                    put(
                                        "args",
                                        buildJsonObject {
                                            put(
                                                "properties",
                                                buildJsonObject { put("a", argumentSchema) },
                                            )
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
            )
        }

    private val box = buildJsonObject {
        put("id", "root")
        put("component", "Box")
        put(
            "p",
            buildJsonObject {
                put("@call", "f")
                put("args", buildJsonObject { put("a", buildJsonArray { add("x") }) })
            },
        )
    }

    /** Loads [catalog] and validates one component that calls its function, as a host would. */
    private fun loadAndValidate(catalog: JsonObject) {
        CatalogValidator.fromJsonObject(catalog)
            .validateTree(listOf(box), "s1", ValidationMode.STRICT, null)
    }

    private fun refusal(block: () -> Unit): String =
        assertFailsWith<IllegalArgumentException> { block() }.message!!

    @Test
    fun testAFunctionArgumentSchemaOfTenThousandNestedItemsIsRefusedOnLoad() {
        val message = refusal {
            loadAndValidate(catalog(argumentSchema = nested(10_000, string, ::arrayOf)))
        }
        assertTrue("deeper than $MAX_JSON_DEPTH levels" in message, message)
    }

    @Test
    fun testAPropertySchemaOfTenThousandNestedAllOfIsRefusedOnLoad() {
        val message = refusal {
            loadAndValidate(catalog(propertySchema = nested(10_000, string, ::allOf)))
        }
        assertTrue("deeper than $MAX_JSON_DEPTH levels" in message, message)
    }

    @Test
    fun testACatalogAtTheDepthLimitLoadsAndOneLevelMoreIsRefused() {
        // root, components, Box, properties: the property's schema starts at level 5, and its
        // innermost is one more.
        fun ofDepth(levels: Int) = catalog(propertySchema = nested(levels - 5, string, ::arrayOf))
        assertTrue(
            !exceedsJsonDepth(ofDepth(MAX_JSON_DEPTH).toString()) &&
                exceedsJsonDepth(ofDepth(MAX_JSON_DEPTH + 1).toString())
        )

        assertTrue("Box" in CatalogValidator.fromJsonObject(ofDepth(MAX_JSON_DEPTH)).components)
        assertTrue(
            "Box" in CatalogValidator.fromJsonString(ofDepth(MAX_JSON_DEPTH).toString()).components
        )
        refusal { CatalogValidator.fromJsonObject(ofDepth(MAX_JSON_DEPTH + 1)) }
        refusal { CatalogValidator.fromJsonString(ofDepth(MAX_JSON_DEPTH + 1).toString()) }
    }

    @Test
    fun testADeepCatalogTextIsRefusedBeforeItIsParsed() {
        // Not JSON past the opening brackets. Without the scan the parser recurses once per bracket
        // and overflows the stack.
        val message = refusal {
            CatalogValidator.fromJsonString("{\"components\":" + "[".repeat(100_000))
        }
        assertTrue("deeper than $MAX_JSON_DEPTH levels" in message, message)
    }
}

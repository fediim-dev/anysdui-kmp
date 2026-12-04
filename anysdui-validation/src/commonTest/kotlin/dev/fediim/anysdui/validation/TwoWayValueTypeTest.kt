package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #611: a `DynamicBoolean` or `DynamicNumber` property marked `x-twoWay` refuses a JSON string in
 * STRICT, as upstream's common_types.json does. The same type without the mark keeps its verdict.
 */
class TwoWayValueTypeTest {

    private val catalog =
        CatalogValidator.fromJsonString(
            """
            {
              "catalogId": "urn:test:two-way-value:1.0.0",
              "components": {
                "Toggle": {
                  "type": "object",
                  "properties": {
                    "component": { "const": "Toggle" },
                    "value": {
                      "${'$'}ref": "common_types.json#/${'$'}defs/DynamicBoolean",
                      "x-twoWay": true
                    },
                    "plain": { "${'$'}ref": "common_types.json#/${'$'}defs/DynamicBoolean" }
                  },
                  "required": ["component", "value"]
                },
                "Level": {
                  "type": "object",
                  "properties": {
                    "component": { "const": "Level" },
                    "value": {
                      "${'$'}ref": "common_types.json#/${'$'}defs/DynamicNumber",
                      "x-twoWay": true
                    },
                    "plain": { "${'$'}ref": "common_types.json#/${'$'}defs/DynamicNumber" }
                  },
                  "required": ["component", "value"]
                }
              }
            }
            """
                .trimIndent()
        )

    private fun errors(component: String, key: String, value: JsonElement): Int {
        val node: JsonObject = buildJsonObject {
            put("id", "root")
            put("component", component)
            put("value", if (component == "Toggle") JsonPrimitive(true) else JsonPrimitive(0.5))
            put(key, value)
        }
        return catalog
            .validateTree(listOf(node), "s", ValidationMode.STRICT, catalog.catalogId)
            .errors
            .size
    }

    private fun path(p: String) = buildJsonObject { put("@path", p) }

    @Test
    fun aTwoWayBooleanRefusesAString() {
        for (text in listOf("true", "false", "TRUE")) {
            assertEquals(1, errors("Toggle", "value", JsonPrimitive(text)), "\"$text\"")
        }
        assertEquals(0, errors("Toggle", "value", JsonPrimitive(true)))
        assertEquals(0, errors("Toggle", "value", path("/p")))
    }

    @Test
    fun aTwoWayNumberRefusesAString() {
        assertEquals(1, errors("Level", "value", JsonPrimitive("0.5")))
        assertEquals(0, errors("Level", "value", JsonPrimitive(0.5)))
        assertEquals(0, errors("Level", "value", path("/p")))
    }

    @Test
    fun aTypeWithoutTheTwoWayMarkKeepsItsVerdict() {
        assertEquals(0, errors("Toggle", "plain", JsonPrimitive("true")))
        assertEquals(0, errors("Level", "plain", JsonPrimitive("0.5")))
    }
}

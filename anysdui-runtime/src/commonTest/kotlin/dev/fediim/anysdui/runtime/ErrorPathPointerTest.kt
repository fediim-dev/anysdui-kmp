package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentIntegrity
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #741: the paths the validator reports are RFC 6901 pointers whatever the agent's keys hold, and
 * decoding one gives back the keys exactly.
 */
class ErrorPathPointerTest {

    private fun types(name: String) =
        "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/$name"

    private val validator =
        CatalogValidator.fromJsonString(
            """
        {
          "catalogId": "urn:test:pointer:1.0.0",
          "components": {
            "Button": {
              "type": "object",
              "properties": { "action": { "${'$'}ref": "${types("Action")}" } },
              "required": []
            }
          },
          "functions": {
            "secret": {
              "returnType": "string", "allowedCallers": "agentOnly",
              "properties": { "@call": { "const": "secret" } }
            }
          }
        }
        """
                .trimIndent()
        )

    private val keys = listOf("a/b", "~x", "a~1b")

    private val secret = buildJsonObject { put("@call", "secret") }

    private fun paths(node: JsonObject): List<String> =
        validator.validateTree(listOf(node), "s", ValidationMode.STRICT).errors.map {
            it.path.orEmpty()
        }

    private fun button(vararg extra: Pair<String, JsonElement>) =
        JsonObject(
            mapOf("id" to JsonPrimitive("n"), "component" to JsonPrimitive("Button")) + extra
        )

    @Test
    fun aTopLevelKeyIsOneSegmentOfThePointer() {
        for (key in keys) {
            val found = paths(button(key to JsonPrimitive(1)))
            assertTrue(found.isNotEmpty(), "reported: $key")
            for (path in found) {
                assertTrue(ComponentIntegrity.isJsonPointer(path), path)
                assertEquals(listOf("components", "0", key), DataModel.decodePointer(path), path)
            }
        }
    }

    @Test
    fun anEventContextKeyIsOneSegmentOfThePointer() {
        for (key in keys) {
            val action = buildJsonObject {
                put(
                    "event",
                    buildJsonObject {
                        put("name", "go")
                        put("context", JsonObject(mapOf(key to secret)))
                    },
                )
            }
            val found = paths(button("action" to action))
            assertTrue(found.isNotEmpty(), "reported: $key")
            for (path in found) {
                assertTrue(ComponentIntegrity.isJsonPointer(path), path)
                assertEquals(
                    listOf("components", "0", "action", "event", "context", key),
                    DataModel.decodePointer(path).take(6),
                    path,
                )
            }
        }
    }
}

package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.strictMessageErrors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * FN-01 #337 ingress bounds for function calls (C6; PR #386 security and PR reviews): nesting is
 * capped exactly where evaluation caps it, hostile depth never overflows the stack, and every call
 * is checked, including calls inside literal templates.
 */
class FunctionCallValidationRuntimeTest {

    private val dynamicBoolean =
        "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/DynamicBoolean"
    private val dynamicString =
        "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/DynamicString"
    private val dynamicValue =
        "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/DynamicValue"

    private val validator =
        CatalogValidator.fromJsonString(
            """
        {
          "catalogId": "urn:test:fn:1.0.0",
          "components": {
            "Toggle": { "type": "object", "properties": { "enabled": { "${'$'}ref": "$dynamicBoolean" } }, "required": [] },
            "Label": { "type": "object", "properties": { "text": { "${'$'}ref": "$dynamicString" } }, "required": [] },
            "Pick": { "type": "object", "properties": { "value": { "${'$'}ref": "$dynamicValue" } }, "required": [] }
          },
          "functions": {
            "pick": {
              "returnType": "string",
              "properties": {
                "@call": { "const": "pick" },
                "args": { "type": "object", "properties": { "v": { "${'$'}ref": "$dynamicValue" } }, "required": ["v"] }
              }
            },
            "not": {
              "returnType": "boolean",
              "properties": {
                "@call": { "const": "not" },
                "args": { "type": "object", "properties": { "value": { "${'$'}ref": "$dynamicBoolean" } }, "required": ["value"] }
              }
            }
          }
        }
        """
                .trimIndent()
        )

    private fun notChain(depth: Int): JsonElement {
        var value: JsonElement = JsonPrimitive(true)
        repeat(depth) {
            val inner = value
            value = buildJsonObject {
                put("@call", "not")
                put("args", buildJsonObject { put("value", inner) })
            }
        }
        return value
    }

    private fun toggle(enabled: JsonElement) =
        JsonObject(
            mapOf(
                "id" to JsonPrimitive("t"),
                "component" to JsonPrimitive("Toggle"),
                "enabled" to enabled,
            )
        )

    private fun formatString(vararg args: Pair<String, String>) = buildJsonObject {
        put("@call", "formatString")
        put("args", buildJsonObject { args.forEach { (k, v) -> put(k, v) } })
    }

    @Test
    fun testCallNestingAtTheGlobalDepthIsAcceptedAndEvaluates() {
        val atTheLimit = listOf(toggle(notChain(23)))
        val result = validator.validateTree(atTheLimit, "s", ValidationMode.STRICT)
        assertTrue(result.isValid, "23 nested calls must validate: ${result.errors}")
        assertEquals(emptyList(), strictMessageErrors(atTheLimit, "s"))

        val scope = RenderScope(SurfaceState("s", "urn:test:fn:1.0.0"), NoRenderer)
        assertEquals(
            JsonPrimitive(false),
            scope.resolveValue(notChain(23)),
            "What STRICT accepts must evaluate",
        )
    }

    private object NoRenderer : CatalogRenderer {
        override val catalogId: String = "urn:test:fn:1.0.0"
        override val supportedComponentNames: Set<String> = emptySet()

        @Composable override fun Render(node: ComponentNode, scope: RenderScope) = Unit
    }

    // --- #421: an agentOnly function cannot be bound in a component (RFC-0004 A.5) ---

    private val callerCatalog = "urn:test:callers:1.0.0"

    private fun types(name: String) =
        "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/$name"

    private val callerValidator =
        CatalogValidator.fromJsonString(
            """
        {
          "catalogId": "$callerCatalog",
          "components": {
            "Label": { "type": "object", "properties": { "text": { "${'$'}ref": "${types("DynamicString")}" } }, "required": [] },
            "Button": {
              "type": "object",
              "properties": {
                "action": { "${'$'}ref": "${types("Action")}" },
                "note": { "type": "string" },
                "custom": { "${'$'}ref": "${types("HostDefinedType")}" },
                "@checks": { "${'$'}ref": "${types("Checkable")}" },
                "modifier": { "${'$'}ref": "${types("ModifierOps")}" }
              },
              "required": []
            }
          },
          "functions": {
            "secret": {
              "returnType": "string", "allowedCallers": "agentOnly",
              "properties": { "@call": { "const": "secret" }, "args": { "type": "object", "properties": { "v": { "${'$'}ref": "${types("DynamicValue")}" } } } }
            },
            "open": {
              "returnType": "string", "allowedCallers": "rendererOrAgent",
              "properties": { "@call": { "const": "open" }, "args": { "type": "object", "properties": { "v": { "${'$'}ref": "${types("DynamicValue")}" } } } }
            }
          }
        }
        """
                .trimIndent()
        )

    private fun call(name: String, v: JsonElement? = null) = buildJsonObject {
        put("@call", name)
        if (v != null) put("args", buildJsonObject { put("v", v) })
    }

    private fun callerLabel(text: JsonElement) =
        JsonObject(
            mapOf(
                "id" to JsonPrimitive("n"),
                "component" to JsonPrimitive("Label"),
                "text" to text,
            )
        )

    private fun button(vararg props: Pair<String, JsonElement>) =
        JsonObject(
            mapOf("id" to JsonPrimitive("n"), "component" to JsonPrimitive("Button")) + props
        )

    private fun event(vararg props: Pair<String, JsonElement>) =
        JsonObject(mapOf("event" to JsonObject(mapOf("name" to JsonPrimitive("go")) + props)))

    private fun clickable(action: JsonElement) =
        JsonArray(
            listOf(JsonObject(mapOf("type" to JsonPrimitive("clickable"), "action" to action)))
        )

    private fun check(condition: JsonElement) =
        JsonArray(
            listOf(JsonObject(mapOf("condition" to condition, "message" to JsonPrimitive("m"))))
        )

    /**
     * Every component position that carries a function call, built around [name]; the key is the
     * position.
     */
    private fun positions(name: String): Map<String, JsonObject> =
        mapOf(
            "a Dynamic property" to callerLabel(call(name)),
            "a nested argument" to callerLabel(call("open", call(name))),
            "a literal template" to callerLabel(formatString("value" to "Hi \${$name()}")),
            "an action" to button("action" to JsonObject(mapOf("functionCall" to call(name)))),
            "an action's argument" to
                button("action" to JsonObject(mapOf("functionCall" to call("open", call(name))))),
            "an array in an action's argument" to
                button(
                    "action" to
                        JsonObject(
                            mapOf("functionCall" to call("open", JsonArray(listOf(call(name)))))
                        )
                ),
            "a clickable op" to
                button("modifier" to clickable(JsonObject(mapOf("functionCall" to call(name))))),
            "a check condition" to button("@checks" to check(call(name))),
            "an event context value" to
                button("action" to event("context" to JsonObject(mapOf("k" to call(name))))),
            "an event userMessage" to button("action" to event("userMessage" to call(name))),
            "a property without a schema reference" to button("note" to call(name)),
            "an argument in a property without a schema reference" to
                button("note" to call("open", call(name))),
            "a property whose schema references a type the validator has no rule for" to
                button("custom" to call(name)),
        )

    private val agentOnlyMessage =
        "Function 'secret' is agentOnly and cannot be bound in a component"

    @Test
    fun testStrictHostDropsASurfaceThatBindsAnAgentOnlyFunction() {
        val host = SurfaceHost(validator = callerValidator, validationMode = ValidationMode.STRICT)

        host.apply(
            dev.fediim.anysdui.protocol.CreateSurface(
                surfaceId = "s",
                catalogId = callerCatalog,
                components =
                    listOf(
                        positions("secret").getValue("a clickable op").let {
                            JsonObject(it + ("id" to JsonPrimitive("root")))
                        }
                    ),
            )
        )

        assertEquals(listOf(agentOnlyMessage), host.emittedErrors.map { it.message })
        assertEquals(null, host.getSurface("s"))
    }
}

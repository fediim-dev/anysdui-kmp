package dev.fediim.anysdui.runtime.conformance

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The properties of each catalog component that are read as booleans: a `$ref` to a
 * `DynamicBoolean`, or a `oneOf`/`anyOf` with a `{type: boolean}` member.
 */
internal fun booleanProps(document: JsonObject): Map<String, Set<String>> =
    (document["components"] as? JsonObject).orEmpty().mapValues { (_, component) ->
        val properties = (component as? JsonObject)?.get("properties") as? JsonObject
        properties.orEmpty().filter { (_, schema) -> isBooleanSchema(schema) }.keys
    }

private fun isBooleanSchema(schema: JsonElement): Boolean {
    if (schema !is JsonObject) return false
    val ref = (schema["\$ref"] as? JsonPrimitive)?.content
    if (ref != null && ref.endsWith("/DynamicBoolean")) return true
    return listOf("oneOf", "anyOf").any { key ->
        (schema[key] as? JsonArray).orEmpty().any {
            ((it as? JsonObject)?.get("type") as? JsonPrimitive)?.content == "boolean"
        }
    }
}

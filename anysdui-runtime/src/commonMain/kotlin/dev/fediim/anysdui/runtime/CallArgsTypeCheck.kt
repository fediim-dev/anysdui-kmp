package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.validation.decimalOrNull
import dev.fediim.anysdui.validation.echoedId
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The first argument of an agent's `callRendererFunction` whose kind the held catalog's argument
 * schema [schema] refuses, as a failure message, or null when [args] pass.
 *
 * Reads only `type` (a string, or an array of strings of which any member may match) and recurses
 * through `properties` into object values. [Invariant] Refuses `string`, `boolean` and `null` for
 * an object or an array; `number` for a present, non-null value that [decimalOrNull] cannot read
 * (an object, an array, a boolean, non-numeric text, or a literal that is no JSON number);
 * `integer` for the same and for a number with a fraction (`2.0` and `1e2` are whole); `object` for
 * anything but an object; `array` for anything but an array. Text that reads as a number is a
 * number, as the handlers read it. [Invariant] Checks nothing else: `required`, `$ref`, `enum`,
 * `items`, undeclared keys and any other form of `type` pass. [Invariant] The message names the
 * declared path (cut by [echoedId]), the expected types and the kind found; it never repeats an
 * agent value. [call] is a function name the host knows, never one the agent chose freely.
 * [Invariant] Recursion follows the held [schema]'s `properties`, never `$ref`, so its depth is
 * bounded by the host's own catalog and not by how deeply [args] nest.
 */
internal fun argsTypeMismatch(schema: JsonObject, args: JsonObject, call: String): String? =
    mismatch(schema, args, "", call)

private fun mismatch(schema: JsonObject, value: JsonElement, path: String, call: String): String? {
    val types = declaredTypes(schema)
    if (types != null && types.none { accepts(it, value) }) {
        val where = if (path.isEmpty()) "" else " '${echoedId(path)}'"
        return "Invalid argument$where for function '$call': expected ${types.joinToString(" or ")}, got ${kindOf(value)}."
    }
    if (value !is JsonObject) return null
    val properties = schema["properties"] as? JsonObject ?: return null
    for ((key, declared) in properties) {
        val child = value[key] ?: continue
        val childSchema = declared as? JsonObject ?: continue
        val childPath = if (path.isEmpty()) key else "$path/$key"
        mismatch(childSchema, child, childPath, call)?.let {
            return it
        }
    }
    return null
}

/** The schema's `type` as a list of names, or null when it has none or in another form. */
private fun declaredTypes(schema: JsonObject): List<String>? {
    fun name(element: JsonElement): String? =
        (element as? JsonPrimitive)?.takeIf { it.isString }?.content
    return when (val type = schema["type"]) {
        is JsonPrimitive -> name(type)?.let(::listOf)
        is JsonArray -> type.map { name(it) ?: return null }.takeIf { it.isNotEmpty() }
        else -> null
    }
}

private fun accepts(type: String, value: JsonElement): Boolean =
    when (type) {
        "string",
        "boolean",
        "null" -> value !is JsonObject && value !is JsonArray
        "number" -> value is JsonNull || (value as? JsonPrimitive)?.decimalOrNull() != null
        "integer" ->
            value is JsonNull ||
                (value as? JsonPrimitive)?.decimalOrNull()?.let {
                    it.isFinite() && it % 1.0 == 0.0
                } == true
        "object" -> value is JsonObject
        "array" -> value is JsonArray
        else -> true
    }

private fun kindOf(value: JsonElement): String =
    when {
        value is JsonObject -> "object"
        value is JsonArray -> "array"
        value is JsonNull -> "null"
        value is JsonPrimitive && value.isString -> "string"
        value is JsonPrimitive && (value.content == "true" || value.content == "false") -> "boolean"
        (value as? JsonPrimitive)?.decimalOrNull() != null -> "number"
        else -> "literal"
    }

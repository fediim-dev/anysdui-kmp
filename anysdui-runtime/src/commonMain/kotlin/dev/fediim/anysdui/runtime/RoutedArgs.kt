package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.validation.echoedId
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The result of [parseDeclaredArgs]. */
internal sealed interface ParsedArgs {
    /** [args] passed, with the schema's defaults applied. */
    data class Valid(val args: JsonObject) : ParsedArgs

    /** The arguments were refused; [message] repeats no value the arguments held. */
    data class Invalid(val message: String) : ParsedArgs
}

/**
 * Parses the arguments of the routed call [call] against the JSON Schema [schema] of its `args`.
 *
 * Strict where [argsTypeMismatch] is lenient: a value must have the JSON type the schema names (a
 * number is not a `string`), a `required` property must be present once defaults are applied,
 * `additionalProperties: false` refuses an undeclared name, and a `default` fills an absent
 * property, nested objects included. Reads `type`, `properties`, `required`,
 * `additionalProperties`, `default` and `items`; any other keyword, `$ref` included, constrains
 * nothing.
 *
 * [Invariant] Arguments over [MAX_CALL_ARGS_BYTES] encoded, and a number with no JSON form (NaN or
 * an infinity) anywhere in them, are refused with any [schema], an empty one included. [Invariant]
 * The refusal reads "Validation failed for function '<call>'" followed by the argument path and
 * what was expected and found; it repeats no argument value, and a path or [call] is cut by
 * [echoedId]. [Invariant] Recursion follows [schema], so its depth is bounded by the held catalog
 * and not by how deeply [args] nest, except for the number scan, which is iterative.
 */
internal fun parseDeclaredArgs(schema: JsonObject, args: JsonObject, call: String): ParsedArgs {
    val name = echoedId(call)
    fun invalid(detail: String) =
        ParsedArgs.Invalid("Validation failed for function '$name': $detail")
    if (encodedBytes(args, stopAbove = MAX_CALL_ARGS_BYTES) > MAX_CALL_ARGS_BYTES) {
        return invalid("the arguments are larger than $MAX_CALL_ARGS_BYTES bytes.")
    }
    if (holdsNonFiniteNumber(args)) {
        return invalid("an argument is a number with no JSON form.")
    }
    return when (val parsed = parse(schema, args, "")) {
        is Parsed.Fault -> invalid(parsed.detail)
        is Parsed.Ok -> ParsedArgs.Valid(parsed.value as JsonObject)
    }
}

private sealed interface Parsed {
    class Ok(val value: JsonElement) : Parsed

    class Fault(val detail: String) : Parsed
}

private fun parse(schema: JsonObject, value: JsonElement, path: String): Parsed {
    val where = if (path.isEmpty()) "the arguments" else "argument '${echoedId(path)}'"
    val types = declaredTypes(schema)
    if (types != null && types.none { matches(it, value) }) {
        return Parsed.Fault("$where expected ${types.joinToString(" or ")}, got ${kindOf(value)}.")
    }
    if (value is JsonArray) {
        val items = schema["items"] as? JsonObject ?: return Parsed.Ok(value)
        val parsed = ArrayList<JsonElement>(value.size)
        for ((index, item) in value.withIndex()) {
            when (val one = parse(items, item, "$path/$index")) {
                is Parsed.Fault -> return one
                is Parsed.Ok -> parsed += one.value
            }
        }
        return Parsed.Ok(JsonArray(parsed))
    }
    if (value !is JsonObject) return Parsed.Ok(value)
    val properties = schema["properties"] as? JsonObject
    val result = LinkedHashMap<String, JsonElement>(value)
    if (properties != null) {
        for ((key, declared) in properties) {
            val childSchema = declared as? JsonObject ?: continue
            val childPath = if (path.isEmpty()) key else "$path/$key"
            val present = value[key]
            if (present == null) {
                childSchema["default"]?.let { result[key] = it }
                continue
            }
            when (val one = parse(childSchema, present, childPath)) {
                is Parsed.Fault -> return one
                is Parsed.Ok -> result[key] = one.value
            }
        }
    }
    val required =
        (schema["required"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }
    required
        ?.firstOrNull { it !in result }
        ?.let {
            return Parsed.Fault("$where is missing the required property '${echoedId(it)}'.")
        }
    val closed = (schema["additionalProperties"] as? JsonPrimitive)?.content == "false"
    if (closed && properties != null) {
        if (value.keys.any { it !in properties }) {
            return Parsed.Fault("$where has an undeclared property.")
        }
    }
    return Parsed.Ok(JsonObject(result))
}

private fun declaredTypes(schema: JsonObject): List<String>? {
    fun name(element: JsonElement): String? =
        (element as? JsonPrimitive)?.takeIf { it.isString }?.content
    return when (val type = schema["type"]) {
        is JsonPrimitive -> name(type)?.let(::listOf)
        is JsonArray -> type.map { name(it) ?: return null }.takeIf { it.isNotEmpty() }
        else -> null
    }
}

private fun matches(type: String, value: JsonElement): Boolean =
    when (type) {
        "string" -> value is JsonPrimitive && value !is JsonNull && value.isString
        "boolean" ->
            value is JsonPrimitive &&
                !value.isString &&
                value !is JsonNull &&
                (value.content == "true" || value.content == "false")
        "number" -> isJsonNumber(value)
        "integer" -> isJsonNumber(value) && (value as JsonPrimitive).content.toDouble() % 1.0 == 0.0
        "null" -> value is JsonNull
        "object" -> value is JsonObject
        "array" -> value is JsonArray
        else -> true
    }

private fun isJsonNumber(value: JsonElement): Boolean =
    value is JsonPrimitive &&
        value !is JsonNull &&
        !value.isString &&
        value.content.toDoubleOrNull()?.isFinite() == true

private fun kindOf(value: JsonElement): String =
    when {
        value is JsonObject -> "object"
        value is JsonArray -> "array"
        value is JsonNull -> "null"
        value is JsonPrimitive && value.isString -> "string"
        value is JsonPrimitive && (value.content == "true" || value.content == "false") -> "boolean"
        value is JsonPrimitive && value.content.toDoubleOrNull() != null -> "number"
        else -> "literal"
    }

/** Whether any number in [root] is NaN or an infinity; walks with an explicit stack. */
private fun holdsNonFiniteNumber(root: JsonElement): Boolean {
    val open = ArrayList<JsonElement>()
    open.add(root)
    while (open.isNotEmpty()) {
        when (val next = open.removeAt(open.lastIndex)) {
            is JsonObject -> open.addAll(next.values)
            is JsonArray -> open.addAll(next)
            is JsonNull -> {}
            is JsonPrimitive ->
                if (!next.isString && next.content.toDoubleOrNull()?.isFinite() == false)
                    return true
        }
    }
    return false
}

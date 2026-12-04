package dev.fediim.anysdui.validation.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.decimalOrNull
import dev.fediim.anysdui.validation.echoedId
import kotlinx.serialization.json.*

// Checks an agent theme against the `$defs.ThemeSpec` of a catalog's extension file
// (`anysdui_types.<slug>.json`, RFC-0004 A.3). Only the keywords that file uses are supported; any
// other keyword fails the load, so a host never believes a rule is enforced when it is not.

private val SCHEMA_TYPES =
    setOf("object", "array", "string", "number", "integer", "boolean", "null")

private val IGNORED_KEYWORDS = setOf("description", "title", "\$comment")

private val ENFORCED_KEYWORDS =
    setOf("type", "properties", "additionalProperties", "enum", "minimum", "maximum", "pattern")

/**
 * One schema node of a host's `ThemeSpec`, read and checked once at load.
 *
 * [Invariant] Enforces `type`, `properties`, schema-valued `additionalProperties`, `enum`,
 * `minimum`, `maximum` and `pattern` with JSON Schema 2020-12 semantics (`pattern` is a search).
 * `additionalProperties: false` is read but not enforced: unknown keys are ignored at every level
 * (RFC-0006 MD-8). [Invariant] The walk descends only where the schema descends, so its depth is
 * bounded by the schema the host loaded.
 */
internal class ThemeSchema
private constructor(
    private val types: List<String>?,
    private val properties: Map<String, ThemeSchema>,
    private val additional: ThemeSchema?,
    private val enumValues: List<JsonElement>?,
    private val minimum: Double?,
    private val maximum: Double?,
    private val pattern: Regex?,
) {

    /**
     * Errors of [theme] against this schema, paths below [basePath]: at most
     * [MAX_THEME_SPEC_ERRORS] plus one at [basePath] that counts the rest. Messages name the
     * keyword that failed and never the value.
     */
    fun errors(theme: JsonObject, surfaceId: String, basePath: String): List<A2uiError.Validation> {
        val errors = CappedThemeErrors()
        walk(theme, basePath, surfaceId, errors)
        return errors.withSummary(surfaceId, basePath)
    }

    private fun walk(
        instance: JsonElement,
        path: String,
        surfaceId: String,
        errors: CappedThemeErrors,
    ) {
        fun fail(message: String) {
            errors.add(A2uiError.Validation(message = message, surfaceId = surfaceId, path = path))
        }
        if (types != null && types.none { matchesType(it, instance) }) {
            fail("must be of type ${types.joinToString(" or ")}")
            return
        }
        if (enumValues != null && enumValues.none { jsonEquals(it, instance) }) {
            fail("must be one of the values the catalog's ThemeSpec schema lists")
            return
        }
        if (instance is JsonPrimitive && instance.isString) {
            if (pattern != null && !pattern.containsMatchIn(instance.content)) {
                fail("does not match the pattern the catalog's ThemeSpec schema requires")
            }
        }
        val number = numberOrNull(instance)
        if (number != null) {
            if (minimum != null && number < minimum) fail("must be at least $minimum")
            if (maximum != null && number > maximum) fail("must be at most $maximum")
        }
        if (instance is JsonObject) {
            for ((key, value) in instance) {
                val child = properties[key] ?: additional ?: continue
                child.walk(value, childPath(path, echoedId(key)!!), surfaceId, errors)
            }
        }
    }

    companion object {
        /**
         * Reads [schema] (a `ThemeSpec` definition) into a checked tree.
         *
         * @throws IllegalArgumentException if [schema] or any node under it uses a keyword outside
         *   the supported list, or gives one a value of the wrong shape, or has a `pattern` that
         *   does not compile.
         */
        fun parse(schema: JsonElement): ThemeSchema = parseNode(schema, "ThemeSpec")

        private fun parseNode(element: JsonElement, at: String): ThemeSchema {
            require(element is JsonObject) { "$at: a schema must be a JSON object" }
            for (keyword in element.keys) {
                require(keyword in ENFORCED_KEYWORDS || keyword in IGNORED_KEYWORDS) {
                    "$at: the keyword '${echoedId(keyword)}' is not supported in a ThemeSpec schema"
                }
            }
            return ThemeSchema(
                types = element["type"]?.let { parseTypes(it, at) },
                properties = parseProperties(element["properties"], at),
                additional = parseAdditional(element["additionalProperties"], at),
                enumValues =
                    element["enum"]?.let {
                        require(it is JsonArray) { "$at: 'enum' must be an array" }
                        it.toList()
                    },
                minimum = parseBound(element["minimum"], "minimum", at),
                maximum = parseBound(element["maximum"], "maximum", at),
                pattern = element["pattern"]?.let { parsePattern(it, at) },
            )
        }

        private fun parseTypes(element: JsonElement, at: String): List<String> {
            val names =
                when (element) {
                    is JsonArray ->
                        element.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
                    is JsonPrimitive -> listOf(element.takeIf { it.isString }?.content)
                    else -> emptyList()
                }
            require(names.isNotEmpty() && names.all { it in SCHEMA_TYPES }) {
                "$at: 'type' must be a type name or a non-empty array of type names"
            }
            return names.filterNotNull()
        }

        private fun parseProperties(element: JsonElement?, at: String): Map<String, ThemeSchema> {
            if (element == null) return emptyMap()
            require(element is JsonObject) { "$at: 'properties' must be an object" }
            return element.mapValues { (name, value) -> parseNode(value, "$at.${echoedId(name)}") }
        }

        private fun parseAdditional(element: JsonElement?, at: String): ThemeSchema? =
            when (element) {
                null -> null
                is JsonObject -> parseNode(element, "$at.additionalProperties")
                is JsonPrimitive -> {
                    require(!element.isString && element.booleanOrNull != null) {
                        "$at: 'additionalProperties' must be a boolean or an object"
                    }
                    null
                }
                else ->
                    throw IllegalArgumentException(
                        "$at: 'additionalProperties' must be a boolean or an object"
                    )
            }

        private fun parseBound(element: JsonElement?, keyword: String, at: String): Double? {
            if (element == null) return null
            return requireNotNull(numberOrNull(element)) { "$at: '$keyword' must be a number" }
        }

        private fun parsePattern(element: JsonElement, at: String): Regex {
            require(element is JsonPrimitive && element.isString) {
                "$at: 'pattern' must be a string"
            }
            // Kotlin/JS reports a bad pattern as a JavaScript error, not an
            // IllegalArgumentException.
            return try {
                Regex(element.content)
            } catch (e: Throwable) {
                throw IllegalArgumentException(
                    "$at: 'pattern' is not a valid regular expression",
                    e,
                )
            }
        }
    }
}

private fun numberOrNull(element: JsonElement): Double? =
    (element as? JsonPrimitive)?.takeIf { !it.isString }?.decimalOrNull()

private fun matchesType(type: String, instance: JsonElement): Boolean =
    when (type) {
        "object" -> instance is JsonObject
        "array" -> instance is JsonArray
        "string" -> instance is JsonPrimitive && instance.isString
        "number" -> numberOrNull(instance) != null
        "integer" ->
            numberOrNull(instance)?.let { it.isFinite() && it == kotlin.math.floor(it) } == true
        "boolean" ->
            instance is JsonPrimitive && !instance.isString && instance.booleanOrNull != null
        else -> instance is JsonNull
    }

private fun jsonEquals(a: JsonElement, b: JsonElement): Boolean {
    val x = numberOrNull(a)
    val y = numberOrNull(b)
    return if (x != null && y != null) x == y else a == b
}

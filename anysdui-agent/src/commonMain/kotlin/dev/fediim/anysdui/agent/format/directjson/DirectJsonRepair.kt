package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.agent.parser.A2uiParseException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Drops the trailing commas models commonly write: outside a string, a comma followed only by JSON
 * whitespace and then `]` or `}`. Everything else is left for the strict decoder to read or refuse.
 *
 * Curly quotes are deliberately not read as string delimiters: a model has no way to escape one
 * inside a value, so text echoed into a curly-quoted value could add keys of its own. [Invariant]
 * One forward pass, no recursion; the result is never longer than [block].
 */
internal fun dropTrailingCommas(block: String): String {
    val out = StringBuilder(block.length)
    // A comma is held back, with the whitespace after it, until the next character shows whether it
    // trails.
    var commaHeld = false
    val gap = StringBuilder()
    var inString = false
    var index = 0
    while (index < block.length) {
        val char = block[index]
        if (commaHeld && (char == ' ' || char == '\t' || char == '\n' || char == '\r')) {
            gap.append(char)
            index++
            continue
        }
        if (commaHeld) {
            if (char != ']' && char != '}') out.append(',')
            out.append(gap)
            gap.clear()
            commaHeld = false
        }
        when {
            inString && char == '\\' && index + 1 < block.length -> {
                out.append(char).append(block[index + 1])
                index++
            }
            char == '"' -> {
                inString = !inString
                out.append(char)
            }
            !inString && char == ',' -> commaHeld = true
            else -> out.append(char)
        }
        index++
    }
    if (commaHeld) out.append(',').append(gap)
    return out.toString()
}

private val BODY_IDENTIFIER_KEYS = setOf("surfaceId", "catalogId")
private val COMPONENT_IDENTIFIER_KEYS = setOf("id", "component", "child", "catalogId", "@catalogId")

/**
 * [envelope] with the carriage returns and line feeds that a model wrapped into identifiers taken
 * out, so that a wrapped name still names what it meant. Strings are read as decoded, so an escaped
 * `\n` counts like a raw one.
 *
 * Joined: the keys of the envelope, of its message bodies and of each object in a body's
 * `components` list; the string values of a body's `surfaceId` and `catalogId`; a component's `id`,
 * `component`, `child` and `@catalogId` (or the legacy `catalogId`) and the string items of its
 * `children`. Indentation and every other value stay, `dataModel`, `value` and `args` included.
 * [Invariant] Fixed depth, no recursion; a value is never made to end earlier or later, since only
 * decoded characters are removed.
 *
 * @throws A2uiParseException when two keys of one object become equal.
 */
internal fun joinBrokenIdentifiers(envelope: JsonObject): JsonObject {
    return joinKeys(envelope) { key, value ->
        if (key != "version" && value is JsonObject) joinBody(value) else value
    }
}

private fun joinBody(body: JsonObject): JsonObject =
    joinKeys(body) { key, value ->
        when {
            key in BODY_IDENTIFIER_KEYS -> joinString(value)
            key == "components" && value is JsonArray ->
                JsonArray(value.map { if (it is JsonObject) joinComponent(it) else it })
            else -> value
        }
    }

private fun joinComponent(component: JsonObject): JsonObject =
    joinKeys(component) { key, value ->
        when {
            key in COMPONENT_IDENTIFIER_KEYS -> joinString(value)
            key == "children" && value is JsonArray -> JsonArray(value.map(::joinString))
            else -> value
        }
    }

private fun joinKeys(
    source: JsonObject,
    mapValue: (String, JsonElement) -> JsonElement,
): JsonObject {
    val result = LinkedHashMap<String, JsonElement>()
    for ((rawKey, value) in source) {
        val key = withoutLineBreaks(rawKey)
        if (result.containsKey(key)) throw A2uiParseException("Two keys of an object are the same")
        result[key] = mapValue(key, value)
    }
    return JsonObject(result)
}

private fun joinString(element: JsonElement): JsonElement =
    if (element is JsonPrimitive && element.isString)
        JsonPrimitive(withoutLineBreaks(element.content))
    else element

private fun withoutLineBreaks(text: String): String {
    if (text.none { it == '\n' || it == '\r' }) return text
    val out = StringBuilder(text.length)
    for (char in text) if (char != '\n' && char != '\r') out.append(char)
    return out.toString()
}

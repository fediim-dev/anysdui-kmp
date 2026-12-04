package dev.fediim.anysdui.processor.scan

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Longest author-supplied fragment (name, key, value) echoed in one error. */
internal const val MAX_ECHO = 80

private val JSON_NUMBER = Regex("""-?(0|[1-9]\d*)(\.\d+)?([eE][+-]?\d+)?""")

/**
 * What an unquoted [token] of annotation JSON should have been, or null when the processor can
 * write it as it stands.
 *
 * The JSON reader takes any unquoted token as a literal, and the writer prints it as another value:
 * `hello` becomes "hello", `1f` becomes 1.0, `01` becomes 1. A number in JSON's grammar that no
 * `Double` holds (`1e999`) ends the writer with an exception.
 */
internal fun literalFault(token: String): String? =
    when {
        token == "true" || token == "false" || token == "null" -> null
        !JSON_NUMBER.matches(token) -> "a quoted string, a number, true, false or null"
        token.toDoubleOrNull()?.isFinite() != true -> "a number that fits a 64-bit float"
        else -> null
    }

/**
 * The first unquoted value in [element], in document order, for which [literalFault] is not null;
 * null when there is none.
 */
internal fun firstFaultyLiteral(element: JsonElement): JsonPrimitive? =
    when (element) {
        is JsonObject -> element.values.firstNotNullOfOrNull(::firstFaultyLiteral)
        is JsonArray -> element.firstNotNullOfOrNull(::firstFaultyLiteral)
        is JsonPrimitive -> element.takeIf { !it.isString && literalFault(it.content) != null }
    }

/**
 * [token] cut to [max] characters for a build message, with ISO control characters (U+007F to
 * U+009F, and those below U+0020) replaced by `?`.
 */
internal fun echoedToken(token: String, max: Int): String =
    token.take(max).map { if (it.isISOControl()) '?' else it }.joinToString("")

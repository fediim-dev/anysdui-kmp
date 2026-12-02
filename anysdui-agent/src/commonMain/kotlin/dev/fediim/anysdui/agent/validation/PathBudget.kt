package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.protocol.A2uiError
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Refuses components whose values, each weighed by the length of its JSON Pointer, exceed eight
 * times `maxBlockChars`. The runtime no longer builds a path per value it queues: a path it builds
 * is cut to 256 characters, so this budget is now a second line of defence for hosts and validators
 * that do not have that bound. A block of ordinary components weighs a few times its length.
 */
internal fun pathBudgetError(
    components: List<JsonObject>,
    surfaceId: String,
    maxBlockChars: Int,
): A2uiError? {
    var budget = PATH_BUDGET_PER_BLOCK_CHAR * maxBlockChars
    val open = ArrayDeque<Pair<JsonElement, Int>>()
    for (component in components) open.addLast(component to COMPONENT_PATH_CHARS)
    while (open.isNotEmpty()) {
        val (element, pathChars) = open.removeLast()
        // A template is parsed into calls, and each of its arguments can become an error with
        // the whole path.
        val paths =
            if (element is JsonPrimitive && element.isString && "\${" in element.content) {
                1 + minOf(element.content.length, MAX_TEMPLATE_CHARS) / MIN_TEMPLATE_ARGUMENT_CHARS
            } else {
                1
            }
        budget -= pathChars.toLong() * paths
        if (budget < 0) {
            return A2uiError.Validation(
                "the components hold too many values under long keys",
                surfaceId,
                "/components",
            )
        }
        when (element) {
            is JsonObject ->
                for ((key, child) in element) open.addLast(child to pathChars + key.length + 1)
            is JsonArray ->
                for (child in element) open.addLast(child to pathChars + INDEX_PATH_CHARS)
            else -> Unit
        }
    }
    return null
}

/** A block of ordinary components weighs a few times its length; eight leaves room. */
private const val PATH_BUDGET_PER_BLOCK_CHAR = 8L

/** `/components/` and an index of up to four digits. */
private const val COMPONENT_PATH_CHARS = 16

/** `/` and an index of up to seven digits; a longer array has spent the budget by then. */
private const val INDEX_PATH_CHARS = 8

/** The runtime reads no more of a template (`ExpressionEvaluator.MAX_EXPRESSION_LENGTH`). */
private const val MAX_TEMPLATE_CHARS = 10_000

/** The shortest named argument in a template: a name, a colon, a value and a comma. */
private const val MIN_TEMPLATE_ARGUMENT_CHARS = 4

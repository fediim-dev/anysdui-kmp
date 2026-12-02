package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.sanitizeForPrompt
import dev.fediim.anysdui.protocol.A2uiError

/**
 * A refused message in both forms: what [AgentMessageValidator.validate] and `validateReadable`
 * return.
 */
internal class Refusal(val errors: List<A2uiError>, val readable: List<ModelReadableError>)

/**
 * Messages a renderer would refuse; [errors] are sanitised copies, at most 21 of them, safe to log
 * and to render with [toPromptText]. The message names how many errors there were and the first
 * one; there is no cause.
 *
 * [readable] is the same refusal classified for a model ([AgentMessageValidator.validateReadable]):
 * sanitised copies, at most 20, each string bounded as [ModelReadableError] says; the length of an
 * `allowed` list is kept as given, and entries that list the same closed set share one copy of it.
 * Empty when the thrower passed none.
 */
class A2uiValidationException(
    errors: List<A2uiError>,
    readable: List<ModelReadableError> = emptyList(),
) : IllegalArgumentException(summary(errors)) {
    val errors: List<A2uiError> =
        errors.take(DEFAULTS.maxReportedErrors + 1).map {
            sanitisedCopy(it, DEFAULTS.maxEchoedValueChars)
        }
    val readable: List<ModelReadableError> =
        sanitisedCopies(readable.take(DEFAULTS.maxReportedErrors), DEFAULTS.maxEchoedValueChars)

    private companion object {
        val DEFAULTS = AgentLimits()

        fun summary(errors: List<A2uiError>): String {
            val first =
                errors.firstOrNull()?.let { sanitisedCopy(it, DEFAULTS.maxEchoedValueChars) }
                    ?: return "The messages were refused."
            return "${errors.size} validation errors; the first: ${first.code} " +
                sanitizeForPrompt(first.message, DEFAULTS.maxEchoedValueChars)
        }
    }
}

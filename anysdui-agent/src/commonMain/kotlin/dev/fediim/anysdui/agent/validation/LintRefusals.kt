package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.sanitizeForPrompt
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents

/** The number of components [message] sends; 0 for a message that sends none. */
internal fun componentCount(message: A2uiMessage): Int =
    when (message) {
        is CreateSurface -> message.components.orEmpty().size
        is UpdateComponents -> message.components.size
        else -> 0
    }

/**
 * [findings] as validation errors on [surfaceId], ahead of the tree's [errors]; a tree error at the
 * path of a wrapping `properties` object is left out, the finding says it better.
 */
internal fun lintAhead(
    findings: List<LintFinding>,
    surfaceId: String,
    errors: List<A2uiError>,
): List<A2uiError> {
    if (findings.isEmpty()) return errors
    val wrapped =
        findings
            .filter { it.code == SurfaceLinter.NESTED_PROPERTIES_WRAPPER }
            .map { it.toModelReadableError().path }
            .toSet()
    val lint = findings.map {
        A2uiError.Validation(
            sanitizeForPrompt(it.message + "; " + it.hint, MAX_ERROR_FIELD_CHARS),
            surfaceId,
            it.toModelReadableError().path,
            detailCode = it.code.lowercase(),
        )
    }
    return lint + errors.filter { it !is A2uiError.Validation || it.path !in wrapped }
}

/** The lint part of a refusal in readable form, and the tree errors left for the classifier. */
internal class LintSplit(val lint: List<ModelReadableError>, val rest: List<A2uiError>)

/**
 * Splits [errors], which [leading] findings lead, into the findings in readable form and the other
 * errors, together at most [max].
 */
internal fun splitLint(leading: List<LintFinding>, errors: List<A2uiError>, max: Int): LintSplit {
    val lint = leading.take(max).map { it.toModelReadableError() }
    return LintSplit(lint, errors.drop(leading.size).take(max - lint.size))
}

/**
 * The findings of [linter] for [messages], none when a message holds more than [maxComponents]
 * components; null when linting threw.
 */
internal fun lintCall(
    linter: SurfaceLinter,
    messages: List<A2uiMessage>,
    held: Map<String, HeldSurface>,
    maxComponents: Int,
): List<LintFinding>? =
    try {
        if (messages.any { componentCount(it) > maxComponents }) emptyList()
        else linter.lint(messages, held)
    } catch (_: Exception) {
        null
    }

/** The refusal for a lint that threw: not judged, so not to be sent. */
internal fun lintFault(): A2uiError =
    A2uiError.Validation(
        "the messages could not be linted",
        surfaceId = "",
        path = "/",
        detailCode = VALIDATOR_FAULT,
    )

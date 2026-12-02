package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.CallRendererFunction
import dev.fediim.anysdui.validation.EvalContext
import dev.fediim.anysdui.validation.EvaluationFailure
import dev.fediim.anysdui.validation.ExpressionEvaluator
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.echoedId
import kotlinx.serialization.json.JsonObject

/**
 * Evaluates the top-level arguments of [message] as dynamic values in one [EvalContext], so one
 * step, depth and output budget covers the whole call; returns them keyed as sent, or null after
 * answering the call with `INVALID_FUNCTION_CALL`. A path reads the model of
 * [CallRendererFunction.surfaceId] and nothing without it. [Invariant] Refused, in this order: an
 * unknown surface, a path read on a surface with `sendDataModel` false (no value is read), an
 * evaluation that stopped, and evaluated arguments over [MAX_CALL_ARGS_BYTES]. The last two answer
 * a fixed text that repeats no value, except that an evaluation stopped by an [EvaluationFailure]
 * (a function refused its arguments) is answered `EXECUTION_ERROR` with the failure's own message,
 * which repeats no data value. [Invariant] On a throttled host the first path read publishes the
 * surface's staged data writes, an exception to the repaint throttle, so the arguments see every
 * earlier envelope of the batch; a call that reads no path publishes nothing. [Invariant] Every
 * call evaluated for the arguments, nested or in a template part, meets the caller boundary of the
 * outer call: a `rendererOnly` function, a function that requires a user activation and a catalog
 * the host does not hold are each answered `INVALID_FUNCTION_CALL`, and the first one reached wins
 * over any `EXECUTION_ERROR`. A string literal sent under an argument the registry declared a
 * template ([FunctionRegistry.register]) is interpolated; a path or a call result never is.
 */
internal fun SurfaceHost.evaluateCallArgs(
    message: CallRendererFunction,
    call: String,
    liveValidator: SduiValidator?,
): JsonObject? {
    val scope = message.surfaceId?.let { surfaces[it] }
    if (message.surfaceId != null && scope == null) {
        respondWithFailure(
            message.functionCallId,
            "Surface not found: ${echoedId(message.surfaceId)}",
        )
        return null
    }
    var askedForPath = false
    var published = false
    var failure: EvaluationFailure? = null
    var refusal: String? = null
    val outerCatalogId = message.callFunction.catalogId
    val held = liveValidator?.supportedCatalogIds.orEmpty()
    val ctx =
        EvalContext(
            onFailure = { failure = it },
            catalogFailure = { id ->
                val target = id ?: outerCatalogId
                if (held.isNotEmpty() && target !in held) {
                    "Catalog not found: ${echoedId(target)}".also { refusal = refusal ?: it }
                } else null
            },
            callerRefusal = { name, id ->
                heldAgentCallRefusal(
                        name,
                        functionRegistry.get(name),
                        liveValidator,
                        id ?: outerCatalogId,
                    )
                    ?.also { refusal = refusal ?: it }
            },
            resolvePath = { path ->
                askedForPath = true
                if (scope == null || !scope.sendDataModel || scope.refusesReadPath(path)) {
                    null
                } else {
                    // A throttled host stages later data writes; the call sees every earlier
                    // envelope (L12), published once on the first path read.
                    if (!published) {
                        published = true
                        scope.publishStagedDataModel()
                    }
                    scope.boundedString(scope.resolvePointer(path))
                }
            },
            regexBudget = scope?.regexBudget ?: regexBudget,
            functions = expressionFunctions,
        )
    val sent = message.callFunction.args
    val evaluated = ExpressionEvaluator.evaluateArgs(sent, functionRegistry.templateArgs(call), ctx)
    if (scope != null && !scope.sendDataModel && askedForPath) {
        respondWithFailure(
            message.functionCallId,
            "Surface '${echoedId(message.surfaceId)}' does not share its data model (sendDataModel is false).",
        )
        return null
    }
    refusal?.let {
        respondWithFailure(message.functionCallId, it)
        return null
    }
    failure?.let {
        respondWithFailure(message.functionCallId, it.message, A2uiError.EXECUTION_ERROR)
        return null
    }
    val args = evaluated
    if (args == null || encodedBytes(args, stopAbove = MAX_CALL_ARGS_BYTES) > MAX_CALL_ARGS_BYTES) {
        respondWithFailure(
            message.functionCallId,
            "Arguments of '$call' could not be evaluated.",
        )
        return null
    }
    return args
}

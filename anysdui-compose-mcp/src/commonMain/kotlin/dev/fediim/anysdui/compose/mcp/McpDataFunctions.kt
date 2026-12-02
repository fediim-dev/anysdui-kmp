package dev.fediim.anysdui.compose.mcp

import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.runtime.writeFromAction
import dev.fediim.anysdui.validation.CallableFrom
import dev.fediim.anysdui.validation.EvalContext
import dev.fediim.anysdui.validation.EvaluationFailure
import dev.fediim.anysdui.validation.EvaluationFailureKind
import dev.fediim.anysdui.validation.ExpressionFunction
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.RegexCaptureOutcome
import dev.fediim.anysdui.validation.RegisteredFunction
import dev.fediim.anysdui.validation.SafeRegex
import dev.fediim.anysdui.validation.SduiFunctionHandler
import dev.fediim.anysdui.validation.captureFirstMatch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Most parts one `split` call returns, over all the elements of an array value. */
internal const val MAX_SPLIT_PARTS = 100_000

/** Most entries one `updateDataModel` call writes. */
internal const val MAX_DATA_UPDATES = 256

/**
 * Registers the MCP catalog's `split`, `regexCapture` and `updateDataModel` on this registry, so a
 * host runs them locally instead of sending the call to the agent; `transformData` and
 * `callMcpTool` still route to the agent.
 *
 * [Invariant] `split` and `regexCapture` are expression functions: they run in a binding, an action
 * and an outbound argument. `updateDataModel` runs only from a user-activated action and writes
 * through the action's scope. Every bound is in `contract/DEVIATIONS.md` §8. Returns this registry.
 * Throws [IllegalArgumentException] if a name is already an expression function of the renderer.
 */
fun FunctionRegistry<SurfaceHost>.registerMcpDataFunctions(): FunctionRegistry<SurfaceHost> {
    registerExpression("split", SPLIT)
    registerExpression("regexCapture", REGEX_CAPTURE)
    register(
        RegisteredFunction(
            name = "updateDataModel",
            callableFrom = CallableFrom.RENDERER_ONLY,
            returnType = "void",
            requiresUserActivation = true,
            handler = UPDATE_DATA_MODEL,
        )
    )
    return this
}

private fun failure(message: String) = EvaluationFailure(EvaluationFailureKind.EXPRESSION, message)

/** The string, or each string of an array, mapped by [one]; other values fail. */
private fun mapStrings(
    name: String,
    value: JsonElement?,
    one: (String) -> JsonElement,
): JsonElement =
    when {
        value is JsonPrimitive && value.isString -> one(value.content)
        value is JsonArray ->
            JsonArray(
                value.map {
                    if (it is JsonPrimitive && it.isString) one(it.content)
                    else throw failure("$name needs a string or an array of strings")
                }
            )
        else -> throw failure("$name needs a string or an array of strings")
    }

private fun stringArg(name: String, args: Map<String, JsonElement>, key: String): String {
    val value = args[key]
    if (value is JsonPrimitive && value.isString) return value.content
    throw failure("$name needs a string '$key'")
}

private val SPLIT = ExpressionFunction { args, _ ->
    val separator = stringArg("split", args, "separator")
    var parts = 0
    fun take(count: Int) {
        parts += count
        if (parts > MAX_SPLIT_PARTS)
            throw failure("split would return more than $MAX_SPLIT_PARTS parts")
    }
    mapStrings("split", args["value"]) { text ->
        val out = ArrayList<JsonElement>()
        if (separator.isEmpty()) {
            var k = 0
            while (k < text.length) {
                val pair =
                    text[k].isHighSurrogate() && k + 1 < text.length && text[k + 1].isLowSurrogate()
                val next = if (pair) k + 2 else k + 1
                take(1)
                out.add(JsonPrimitive(text.substring(k, next)))
                k = next
            }
        } else {
            var from = 0
            while (true) {
                val at = text.indexOf(separator, from)
                take(1)
                if (at < 0) {
                    out.add(JsonPrimitive(text.substring(from)))
                    break
                }
                out.add(JsonPrimitive(text.substring(from, at)))
                from = at + separator.length
            }
        }
        JsonArray(out)
    }
}

private val REGEX_CAPTURE = ExpressionFunction { args, ctx: EvalContext ->
    val pattern = stringArg("regexCapture", args, "pattern")
    mapStrings("regexCapture", args["value"]) { text ->
        when (val outcome = SafeRegex.captureFirstMatch(text, ctx.regexBudget) { pattern }) {
            is RegexCaptureOutcome.Matched ->
                JsonArray(outcome.groups.map { JsonPrimitive(it ?: "") })
            RegexCaptureOutcome.NoMatch -> JsonNull
            is RegexCaptureOutcome.Rejected ->
                throw failure("regexCapture pattern is rejected: ${outcome.rejection.name}")
            RegexCaptureOutcome.Failed ->
                throw failure(
                    "regexCapture could not be evaluated: step budget spent or run failed"
                )
        }
    }
}

private val UPDATE_DATA_MODEL =
    SduiFunctionHandler<SurfaceHost> { args, host ->
        val updates = args["updates"] as? JsonObject ?: throw IllegalArgumentException("updates")
        require(updates.size <= MAX_DATA_UPDATES) { "updates" }
        for ((path, value) in updates) {
            require(host.writeFromAction(path, value)) { "updates" }
        }
        JsonNull
    }

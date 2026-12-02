package dev.fediim.anysdui.validation

import kotlinx.serialization.json.JsonElement

/**
 * What an evaluation reads: data-model paths, resolved against the caller's scope, and the loop
 * index of the enclosing `ChildList` template, if any. Also counts steps, depth and budgets for one
 * top-level evaluation.
 */
@AnysduiInternalApi
class EvalContext(
    val resolvePath: (String) -> JsonElement?,
    val index: Int? = null,
    val functions: Map<String, ExpressionFunction> = ExpressionFunctions.DEFAULT,
    /**
     * Asked for a function that is not in [functions], a `@` name excepted: returns null, without
     * calling `args`, when the call is not routed to the agent; otherwise the call site's current
     * value, `JsonNull` while it has none. A call routed to the agent that has no value, because it
     * is pending, failed or was refused, raises [unsettled] on [ctx], and the hook does not send a
     * call whose own arguments raised it. A function in a template part is never offered.
     */
    val agentCall:
        ((
            site: Any,
            name: String,
            catalogId: String?,
            ctx: EvalContext,
            args: () -> Map<String, JsonElement>,
        ) -> JsonElement?)? =
        null,
    /**
     * Asked once per call, before its arguments are evaluated, with the call's own `catalogId`
     * (null when it names none): returns why the call resolves to no catalog, or null when it does.
     * A call never inherits the catalog of the call that holds it.
     */
    val catalogFailure: ((catalogId: String?) -> String?)? = null,
    /**
     * Told of the [EvaluationFailure] that stopped an evaluation, once, before [stopped] is set;
     * the message repeats no value.
     */
    val onFailure: ((EvaluationFailure) -> Unit)? = null,
    /** The surface's regex step budget, charged by `regex` calls; null for none. */
    val regexBudget: RegexStepBudget? = null,
    /**
     * Asked once per call, right after [catalogFailure] and before the call is evaluated, with the
     * call's name and own `catalogId`: returns why the renderer may not call the function, or null
     * when it may. A text stops the evaluation as an [EvaluationFailureKind.EXPRESSION] failure.
     */
    val callerRefusal: ((name: String, catalogId: String?) -> String?)? = null,
) {
    /**
     * Set when [ExpressionEvaluator.evaluate] gave up on this context: a bound, a parse error or an
     * unexpected error.
     */
    var stopped = false

    /**
     * How many calls in this evaluation have no value because they wait for the agent or failed. A
     * call is skipped when evaluating its arguments raised it, so a function never runs on the
     * `null` that stands in for an answer that has not come.
     */
    @AnysduiInternalApi var unsettled = 0
    internal var steps = 0
    internal var depth = 0
    internal var arrayDepth = 0
    internal var parsedChars = 0
}

/** Why an evaluation stopped on a rule of the function it ran, as upstream's error categories. */
@AnysduiInternalApi
enum class EvaluationFailureKind {
    /** A function refused its arguments (`ExpressionError`). */
    EXPRESSION,

    /** A call resolved to no catalog (`CatalogError`). */
    CATALOG,
}

/** A failure that stops the whole top-level evaluation; [message] repeats no data value. */
@AnysduiInternalApi
class EvaluationFailure(val kind: EvaluationFailureKind, override val message: String) :
    Exception(message)

package dev.fediim.anysdui.validation

import kotlinx.serialization.json.JsonElement

/**
 * What [ChecksEvaluator] asks of the place a check is evaluated in: values, agent answers and the
 * text bound. Implement it to evaluate a component's `checks` without a UI; `RenderScope` is the
 * runtime's.
 *
 * [Invariant] Not thread-safe unless the implementation says so: one check is evaluated at a time
 * per scope. [Anti-Pattern] Returning a previous answer from [resolveValue] for an agent call whose
 * arguments changed while [requiringAgentAnswers] runs: a check would read the answer to other
 * arguments.
 */
interface CheckScope {
    /**
     * The current value of a dynamic value (a literal, a `{"@path"}` binding, a function call), or
     * null for no value. Never throws. A call is evaluated, or answered by the agent where the
     * scope routes it; a call the scope cannot evaluate is no value.
     */
    fun resolveValue(element: JsonElement?): JsonElement?

    /**
     * Runs [block] and returns its result, or false when a call routed to the agent that
     * [resolveValue] read during it failed or was refused. A call that is still pending does not
     * fail it: the result is true, since the rule waits for the agent (blueprint "Checks"). An
     * implementation whose [resolveValue] can be stopped by a limit or an error fails the block for
     * that too, since the value it returned is then no result.
     *
     * [Invariant] May be nested: a failed call found by an inner block also fails the outer one,
     * and a pending one also lets it pass.
     */
    fun requiringAgentAnswers(block: () -> Boolean): Boolean

    /**
     * Whether [text] is longer than this scope shows; a check message that is refused is passed
     * over. May report a diagnostic.
     */
    fun refusesText(text: String): Boolean

    /**
     * The regex step budget of the host this scope evaluates for, or null for none (the per-call
     * cap still applies). Defaults to null, so implementations from before the budget still
     * compile.
     *
     * [Invariant] Internal API: the type is not part of the supported surface.
     */
    @AnysduiInternalApi
    val regexBudget: RegexStepBudget?
        get() = null
}

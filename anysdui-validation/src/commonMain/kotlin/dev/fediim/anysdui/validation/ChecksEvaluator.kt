package dev.fediim.anysdui.validation

import kotlin.concurrent.Volatile
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Result of one check rule: the Kotlin form of the A2UI v1.0 `ValidationResult`.
 *
 * [Invariant] A failing result from [ChecksEvaluator.evaluateRule] always has a [message]: the
 * result's own or the rule's `message` (the rule's first for a `@call` check), else "Invalid
 * value". A passing one carries no [message] or [code]. [Invariant] Only [CheckSeverity.ERROR], or
 * no severity, puts a component in the error state; see `RenderScope.checkResults`.
 */
data class CheckResult(
    val isValid: Boolean,
    val message: String? = null,
    /**
     * Machine-readable reason such as `INVALID_EMAIL`; null when the check function names none.
     * Like [message] it may be agent-supplied text (a bound object or an agent's answer): treat
     * both as untrusted when logging or branching on them. A failing rule's [message] is at most
     * 64,000 characters; the code is bounded only by the transport.
     */
    val code: String? = null,
    /**
     * The severity the function's own ValidationResult object declared, `ERROR` when that object
     * names none; null when the function returned a plain boolean. Read a null as
     * [CheckSeverity.ERROR].
     */
    val severity: CheckSeverity? = null,
)

/**
 * Severity of a failing [CheckResult]; the wire value is the lower-case name. An unknown wire value
 * is [ERROR].
 */
enum class CheckSeverity {
    ERROR,
    WARNING,
    INFO,
}

/**
 * Evaluates standard A2UI v1.0 `Checkable.checks` items against a component node and surface data
 * model.
 *
 * [Invariant] Operates purely synchronously within composition and layout without suspending or
 * coroutine context. [Invariant] Evaluates check conditions against the live data model via
 * [CheckScope.resolveValue]. [Invariant] A check does not fail while a function routed to the agent
 * that it evaluates, the condition itself or a nested argument, waits for its answer (RFC-0004 A.5;
 * blueprint "Checks"): it passes, so what the check gates stays usable until the agent answers. It
 * fails once such a call failed or was refused, and when a limit or an error stops an expression it
 * evaluates (see [CheckScope.requiringAgentAnswers]); the previous answer to other arguments is
 * never read. A condition that is itself a call other than a check function (an expression
 * function, or one routed to the agent) passes only on the JSON literal `true` (a bare `TRUE`
 * fails) or a ValidationResult object with `valid: true`. [Invariant] A condition that yields a
 * JSON object, from a binding or a routed call, is read as a ValidationResult and fails closed
 * unless `valid` is a boolean; an object nested under `and`/`or`/`not` is read by
 * [ExpressionEvaluator.coerceDynamicBoolean] instead.
 *
 * [Recipe]
 *
 * ```kotlin
 * val result = ChecksEvaluator.evaluateRule(ruleElem, node, scope)
 * if (!result.isValid) {
 *     // Surface error message from result.message
 * }
 * ```
 *
 * [SideEffects] Shares a process-wide cache of up to [MAX_CACHED_PATTERNS] `regex` patterns; a
 * rejected pattern is reported through [SduiDiagnostics].
 *
 * [Anti-Pattern] Never invoke [ChecksEvaluator] directly from UI composable renderers. Use
 * `RenderScope.evaluateChecks`, `RenderScope.isNodeError`, or `RenderScope.nodeErrorMessage` so
 * that layer-4 theme overrides and accessibility semantics are consistently resolved.
 */
object ChecksEvaluator {

    /**
     * The message upstream's `email` function returns, pinned by the conformance suite's
     * `validation_result.yaml`.
     */
    private const val EMAIL_MESSAGE = "Please enter a valid email address (e.g. user@example.com)."

    private const val EMAIL_PATTERN = "^[^@\\s]+@[^@\\s]+\\.[^@\\s]{2,}$"

    private val EMAIL_REGEX = EMAIL_PATTERN.toRegex()

    /** Longest value the `email` check tests, in characters (1,024). */
    @AnysduiInternalApi const val MAX_EMAIL_INPUT_LENGTH: Int = 1024

    /** Most distinct `regex` patterns kept in the cache; the oldest entry is evicted first. */
    internal const val MAX_CACHED_PATTERNS = 64

    /** The longest pattern, in UTF-16 units, that [SafeRegex] can accept; it is cached whole. */
    private const val MAX_CACHED_KEY_UNITS = 2 * SafeRegex.MAX_PATTERN_CODE_POINTS

    /**
     * Told the steps of each piece of regex work (an analysis, a build and run) after it was
     * charged. For tests that add the work up.
     */
    internal var regexWorkObserver: ((Long) -> Unit)? = null

    internal sealed interface CachedPattern {
        class Compiled(val regex: A2uiRegex) : CachedPattern

        class Rejected(val rejection: RegexRejection) : CachedPattern
    }

    /**
     * Compiled or rejected `regex` patterns, keyed by pattern text, cut at [MAX_CACHED_KEY_UNITS] +
     * 1 units (every longer pattern is rejected alike).
     *
     * [Invariant] Copy-on-write: a miss publishes a new map, so a concurrent miss may drop an entry
     * but can never corrupt the cache.
     */
    @Volatile private var patternCache: Map<String, CachedPattern> = emptyMap()

    /** Number of `Regex` compilations the pattern cache has performed; read by tests. */
    @AnysduiInternalApi
    var compileCount: Int = 0
        private set

    /**
     * Empties the pattern cache and resets [compileCount], so cache assertions do not depend on
     * test order.
     */
    @AnysduiInternalApi
    fun resetPatternCacheForTests() {
        patternCache = emptyMap()
        compileCount = 0
    }

    /**
     * Evaluates a single check rule [ruleElem] on [node] within [scope].
     *
     * Supports both standard A2UI v1.0 `CheckRule` objects (`{"condition": DynamicBoolean,
     * "message": string?}`) and shorthand function call rules (`{"@call": string, "args":
     * JsonObject?, "message": string?}`).
     *
     * [Invariant] For a `@call` condition or shorthand rule, the rule's `message` wins over the
     * function's own (guide :207, deviating from spec :1139); for a `@path` or `valid` result, the
     * message the result carries wins and the rule's is the fallback. A message of more than 64,000
     * characters is passed over, with one diagnostic: the other applies, else `Invalid value`.
     * [Invariant] A rule whose condition would pass but for an agent call that failed or was
     * refused is a plain ERROR with the rule's message; one that waits for its call passes.
     * [Invariant] If [ruleElem] omits `args.value`, defaults to evaluating the parent component's
     * own `"value"` (or `"text"`, `"checked"`). [Invariant] The shorthand `{"valid": …}` passes
     * only when its value resolves to the JSON literal `true` (a bare `TRUE` fails); an object is
     * read as a ValidationResult; anything else fails. The shorthand `@call` rule's own string
     * `catalogId` names the catalog of a routed check, as a condition's does. Ingress accepts
     * neither shorthand in a `Checkable`.
     */
    fun evaluateRule(ruleElem: JsonElement, node: ComponentNode, scope: CheckScope): CheckResult {
        val ruleObj =
            ruleElem as? JsonObject
                ?: return CheckResult(
                    isValid = false,
                    message = "Malformed check rule: expected JSON object",
                )

        val ruleMessage = (ruleObj["message"] as? JsonPrimitive)?.takeIf { it.isString }?.content

        val conditionElem = ruleObj["condition"]
        val callVal = (ruleObj["@call"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val validElem = ruleObj["valid"]
        var result = FAILED
        // Mirrors the branch order below: a `condition` is evaluated whenever it is present.
        val isCall =
            if (conditionElem != null)
                (conditionElem as? JsonObject)?.let {
                    (it["@path"] as? JsonPrimitive)?.takeIf { p -> p.isString } == null &&
                        (it["@call"] as? JsonPrimitive)?.takeIf { c -> c.isString } != null
                } == true
            else callVal != null
        val passes = scope.requiringAgentAnswers {
            result =
                when {
                    // Branch 1: Standard CheckRule with "condition"
                    conditionElem != null -> conditionResult(conditionElem, node, scope)
                    // Branch 2: Direct function call check rule with "@call"
                    callVal != null -> {
                        val catalogId =
                            (ruleObj["catalogId"] as? JsonPrimitive)
                                ?.takeIf { it.isString }
                                ?.content
                        evaluateFunctionCall(
                            callVal,
                            ruleObj["args"] as? JsonObject,
                            catalogId,
                            node,
                            scope,
                        )
                    }
                    // A `@call` that is not a string names no function, and the rule does not fall
                    // through to `valid`.
                    ruleObj.containsKey("@call") -> unnamedCall(node)
                    // Branch 3: Fallback check with "valid"
                    validElem != null ->
                        when (val valid = scope.resolveValue(validElem)) {
                            is JsonObject -> validationResult(valid)
                            is JsonPrimitive ->
                                CheckResult(!valid.isString && valid.content == "true")
                            else -> FAILED
                        }
                    else -> FAILED
                }
            result.isValid
        }
        if (passes) return CheckResult(isValid = true)
        // A valid result that still failed was stopped by a failed agent call: a plain error.
        val failed = if (result.isValid) FAILED else result
        // A message over the text bound is not shown (#511): the next one applies.
        // L5 (#1583): a `@call` check shows the rule's message first; a `@path` or `valid` result
        // keeps its own.
        val ordered =
            if (isCall) listOfNotNull(ruleMessage, failed.message)
            else listOfNotNull(failed.message, ruleMessage)
        val message = ordered.firstOrNull { !scope.refusesText(it) }
        return CheckResult(false, message ?: "Invalid value", failed.code, failed.severity)
    }

    private val FAILED = CheckResult(isValid = false)

    /**
     * Evaluates a [DynamicBoolean] condition expression.
     *
     * [Invariant] Resolves literal booleans, RFC 6901 data model paths, and function calls; a call
     * that names its own `catalogId` is resolved in that catalog (see [evaluateFunctionCall]).
     * [Invariant] A literal passes only as the JSON boolean `true`; a literal number or text fails,
     * `"true"` included. A value read through a path passes by truthiness.
     */
    fun evaluateCondition(condition: JsonElement, node: ComponentNode, scope: CheckScope): Boolean =
        scope.requiringAgentAnswers {
            conditionResult(condition, node, scope).isValid
        }

    private fun conditionResult(
        condition: JsonElement,
        node: ComponentNode,
        scope: CheckScope,
    ): CheckResult {
        return when (condition) {
            // A literal passes only as the JSON boolean `true`; truthiness is for values read
            // through a path (#751).
            // The content is compared, not `booleanOrNull`, which reads a bare `TRUE` as true.
            is JsonPrimitive -> CheckResult(!condition.isString && condition.content == "true")
            is JsonObject -> {
                // Data binding path: {"@path": "..."}
                // As `resolveValue` reads it: a `@path` that is not a string is no path, so a call
                // beside it is judged as a call.
                val path = (condition["@path"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                if (path != null) return resultOf(scope.resolveValue(condition))

                // Function call: {"@call": "...", "args": ...}
                val call = (condition["@call"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                if (call != null) {
                    val catalogId =
                        (condition["catalogId"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    return evaluateFunctionCall(
                        call,
                        condition["args"] as? JsonObject,
                        catalogId,
                        node,
                        scope,
                    )
                }
                if (condition.containsKey("@call")) return unnamedCall(node)

                FAILED
            }
            else -> FAILED
        }
    }

    /**
     * Reads a value resolved through a path as a check result: an object is a ValidationResult and
     * fails closed unless `valid` is a boolean; any other value passes by truthiness. A literal
     * condition is not read here.
     */
    private fun resultOf(resolved: JsonElement?): CheckResult =
        when (resolved) {
            null,
            JsonNull -> FAILED
            is JsonPrimitive ->
                CheckResult(
                    resolved.booleanOrNull
                        ?: (resolved.content.isNotBlank() && resolved.content != "false")
                )
            is JsonArray -> CheckResult(resolved.isNotEmpty())
            is JsonObject -> validationResult(resolved)
        }

    private fun validationResult(obj: JsonObject): CheckResult {
        val valid =
            (obj["valid"] as? JsonPrimitive)
                ?.takeIf { !it.isString && (it.content == "true" || it.content == "false") }
                ?.content
                ?.let { it == "true" } ?: return FAILED
        fun string(key: String) = (obj[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val severity =
            when (string("severity")) {
                "warning" -> CheckSeverity.WARNING
                "info" -> CheckSeverity.INFO
                else -> CheckSeverity.ERROR
            }
        return CheckResult(valid, string("message"), string("code"), severity)
    }

    /** Fails a check whose `@call` is not a JSON string, with one diagnostic. */
    private fun unnamedCall(node: ComponentNode): CheckResult {
        SduiDiagnostics.reportOnce(
            "AnySDUI: a check on component '${ExpressionEvaluator.sanitize(node.id, 64)}' names its function with a value that is not a string."
        )
        return FAILED
    }

    /**
     * Evaluates a synchronous check function by name (`required`, `regex`, `length`, `numeric`,
     * `email`).
     *
     * [Invariant] Purely synchronous, non-suspending, safe for invocation within Compose layout and
     * recomposition passes. [Invariant] Any other name is evaluated as a dynamic value through
     * [CheckScope.resolveValue]: an expression function (`and`, `or`, `not`, …) is computed, and a
     * function the surface's held catalog declares, not as `agentOnly`, is routed to the agent. It
     * passes only on the JSON literal `true` (a bare `TRUE` fails), or an object with `valid:
     * true`, for the current arguments; a name nothing implements fails. While a routed call the
     * check evaluates, itself or in its arguments, waits for its answer, the check passes; once it
     * failed or was refused, the check fails. [Invariant] `regex` fails closed: a pattern
     * [SafeRegex] rejects, a value longer than 4,096 code points, or an error thrown while matching
     * fails the check. [Invariant] `email` fails a value longer than 1,024 characters, counted
     * before trimming. [Invariant] `length` and `numeric` fail closed on a bound they cannot read:
     * a `min` or `max` that is present, not a literal JSON `null`, and resolves to no finite number
     * (for `length`, no whole number) fails the check. The rules are in
     * `docs/reference/protocol/actions-and-checks.md`, in the `regex` and `email` check functions.
     */
    fun evaluateFunctionCall(
        call: String,
        args: JsonObject?,
        node: ComponentNode,
        scope: CheckScope,
    ): Boolean = scope.requiringAgentAnswers {
        evaluateFunctionCall(call, args, null, node, scope).isValid
    }

    /**
     * As the public overload, for a condition or a shorthand rule that names its own [catalogId]
     * (RFC-0004 A.4), inside [CheckScope.requiringAgentAnswers].
     */
    internal fun evaluateFunctionCall(
        call: String,
        args: JsonObject?,
        catalogId: String?,
        node: ComponentNode,
        scope: CheckScope,
    ): CheckResult {
        if (call !in FUNCTION_NAMES) {
            // Read as a dynamic value, before any argument is resolved here: the scope's evaluator
            // runs an expression function, asks the agent for a routed one, and has no value for
            // an unknown name, which fails the check.
            val routed = buildJsonObject {
                put("@call", call)
                if (args != null) put("args", args)
                if (catalogId != null) put("catalogId", catalogId)
            }
            return when (val answer = scope.resolveValue(routed)) {
                is JsonObject -> validationResult(answer)
                is JsonPrimitive -> CheckResult(!answer.isString && answer.content == "true")
                else -> FAILED
            }
        }
        // Resolve target value: args["value"], or fall back to node["value"] / node["text"] /
        // node["checked"]
        val targetElem =
            if (args != null && args.containsKey("value")) {
                scope.resolveValue(args["value"])
            } else {
                scope.resolveValue(node["value"] ?: node["text"] ?: node["checked"])
            }

        return when (call) {
            "required" -> CheckResult(evaluateRequired(targetElem))
            "regex" ->
                CheckResult(
                    (evaluateRegex(targetElem, scope.regexBudget) {
                            (scope.resolveValue(args?.get("pattern")) as? JsonPrimitive)?.content
                        }
                            as? RegexOutcome.Evaluated)
                        ?.matches == true
                )
            "length" ->
                CheckResult(
                    evaluateLength(targetElem) { key -> bound(args?.get(key), scope, whole = true) }
                )
            "numeric" ->
                CheckResult(
                    evaluateNumeric(targetElem) { key ->
                        bound(args?.get(key), scope, whole = false)
                    }
                )
            // The only code upstream pins; the other four check rules carry no code.
            "email" ->
                if (evaluateEmail(targetElem)) CheckResult(true)
                else CheckResult(false, EMAIL_MESSAGE, "INVALID_EMAIL", CheckSeverity.ERROR)
            else -> FAILED
        }
    }

    /**
     * The check functions evaluated here; any other name in a check is routed to the agent or
     * unknown.
     */
    @AnysduiInternalApi
    val FUNCTION_NAMES: Set<String> = setOf("required", "regex", "length", "numeric", "email")

    /**
     * `required`: false for no value, blank text and an empty array; true for any other, an empty
     * object included (D20).
     */
    internal fun evaluateRequired(value: JsonElement?): Boolean {
        if (value == null || value is JsonNull) return false
        return when (value) {
            is JsonPrimitive -> {
                if (value.isString) value.content.isNotBlank() else true
            }
            is JsonArray -> value.isNotEmpty()
            is JsonObject -> true
        }
    }

    /**
     * `regex`: whether [value] matches [pattern] in the A2UI regex dialect, or why it could not be
     * decided: the rejection [SafeRegex] gave the pattern, or a failure of the run.
     *
     * [Invariant] [pattern] is read after the value, and checked before the value's length: a
     * rejected pattern is [RegexOutcome.Rejected] for any value. No value, an unreadable pattern
     * and a value over 4,096 code points (the spec: valid false, no error, also when the bucket is
     * empty; a rejected pattern still wins when it is cached or can be paid for) are
     * `Evaluated(false)`. A run [budget] cannot pay for (its upper bound, with the build while the
     * programs are not built, exceeds what is left; nothing is spent), and a pattern whose analysis
     * it cannot pay for, a run that hits its step limit and an error thrown while matching are
     * [RegexOutcome.Failed], so a caller can fail closed or raise; the first two report one
     * diagnostic per second, the last one per exception class, never the pattern. A run is stopped
     * at the steps [budget] has left and spends what it took.
     */
    internal fun evaluateRegex(
        value: JsonElement?,
        budget: RegexStepBudget? = null,
        pattern: () -> String?,
    ): RegexOutcome {
        if (value == null || value is JsonNull) return RegexOutcome.Evaluated(false)
        val str = (value as? JsonPrimitive)?.content ?: return RegexOutcome.Evaluated(false)
        val pattern = pattern() ?: return RegexOutcome.Evaluated(false)
        // The spec answers a value over the cap with valid false, whatever the bucket holds.
        val overCap = SafeRegex.exceedsValueCap(str)
        val entry =
            cachedPattern(pattern, budget)
                ?: run {
                    if (overCap) return RegexOutcome.Evaluated(false)
                    budget?.reportExhausted()
                    return RegexOutcome.Failed
                }
        return when (val cached = entry) {
            is CachedPattern.Rejected -> RegexOutcome.Rejected(cached.rejection)
            is CachedPattern.Compiled -> {
                if (overCap) return RegexOutcome.Evaluated(false)
                val available = budget?.available() ?: Int.MAX_VALUE
                // A run the bucket cannot finish is not started, nor is a build it cannot pay
                // for, so a partial run cannot drain the bucket and starve the checks that would
                // fit.
                if (
                    available <= 0 ||
                        (budget != null && available < cached.regex.requiredSteps(str))
                ) {
                    budget?.reportExhausted()
                    return RegexOutcome.Failed
                }
                val used = IntArray(1)
                try {
                    RegexOutcome.Evaluated(
                        cached.regex.containsMatchIn(
                            str,
                            minOf(SafeRegex.MAX_STEPS, available.toLong()),
                            used,
                        )
                    )
                } catch (e: Throwable) {
                    // The matcher's work is bounded and never recurses, so a throw is a spent
                    // budget or a defect (RegexStepLimitException at MAX_STEPS); the caller fails
                    // closed.
                    if (
                        budget != null &&
                            e is RegexStepLimitException &&
                            available < SafeRegex.MAX_STEPS
                    ) {
                        budget.reportExhausted()
                    } else {
                        SduiDiagnostics.reportOnce(
                            "AnySDUI: regex matching failed (${e::class.simpleName ?: "error"}). The check fails closed."
                        )
                    }
                    RegexOutcome.Failed
                } finally {
                    budget?.spend(used[0])
                    regexWorkObserver?.invoke(used[0].toLong())
                }
            }
        }
    }

    /**
     * Returns the cached verdict for [pattern], analysing it with [SafeRegex] on a miss.
     *
     * [Invariant] A rejected pattern is cached as rejected and reported through
     * [SduiDiagnostics.reportOnce], once per token however many patterns the cache turns over; the
     * report never echoes the pattern. A throwable while analysing is cached as
     * [RegexRejection.PATTERN_TOO_COMPLEX]. [Invariant] The cache holds at most
     * [MAX_CACHED_PATTERNS] entries, each the parsed pattern (up to 256 nodes) and, once matched,
     * its program (up to 8,192 instructions in five int arrays and the code point sets): at most
     * about 230 KB an entry, so about 15 MB. [Invariant] With a budget, a miss costs
     * [SafeRegex.analysisSteps] before the analysis; null means the budget could not pay.
     */
    internal fun cachedPattern(pattern: String, budget: RegexStepBudget?): CachedPattern? {
        val key =
            if (pattern.length > MAX_CACHED_KEY_UNITS) pattern.take(MAX_CACHED_KEY_UNITS + 1)
            else pattern
        patternCache[key]?.let {
            return it
        }
        // A miss analyses the pattern, which a cache that churns (more than MAX_CACHED_PATTERNS
        // patterns in rotation) would repeat on every evaluation, so the analysis is paid for
        // first; one that cannot be paid for is not started and not cached.
        if (budget != null) {
            val cost = SafeRegex.analysisSteps(pattern)
            if (budget.available() < cost) return null
            budget.spend(cost)
            regexWorkObserver?.invoke(cost.toLong())
        }
        compileCount++
        val entry =
            try {
                when (val verdict = SafeRegex.compile(pattern)) {
                    is SafeRegex.Verdict.Rejected -> CachedPattern.Rejected(verdict.rejection)
                    is SafeRegex.Verdict.Accepted -> CachedPattern.Compiled(verdict.regex)
                }
            } catch (_: Throwable) {
                CachedPattern.Rejected(RegexRejection.PATTERN_TOO_COMPLEX)
            }
        if (entry is CachedPattern.Rejected) {
            SduiDiagnostics.reportOnce(
                "AnySDUI: a regex pattern was rejected: ${entry.rejection.name}. Checks with it fail closed."
            )
        }
        val next = LinkedHashMap(patternCache)
        next[key] = entry
        while (next.size > MAX_CACHED_PATTERNS) next.remove(next.keys.first())
        patternCache = next
        return entry
    }

    /**
     * `length`: [value]'s text length, or its element count when it is an array (D24), within the
     * bounds [bound] gives for `min` and `max`, read only for a value that has a length.
     */
    internal fun evaluateLength(value: JsonElement?, bound: (String) -> Double?): Boolean {
        if (value == null || value is JsonNull) return false
        val len =
            when (value) {
                is JsonArray -> value.size
                is JsonPrimitive -> value.content.length
                is JsonObject -> return false
            }
        val min = bound("min")
        val max = bound("max")
        // Written so that an unusable bound (NaN) fails: no comparison with NaN holds.
        if (min != null && !(len.toDouble() >= min)) return false
        if (max != null && !(len.toDouble() <= max)) return false
        return true
    }

    /**
     * The bound of a `length` or `numeric` check from its argument [element]: null when it is
     * absent or a literal JSON `null`; else the number it resolves to, or NaN when it resolves to
     * none (an array, an object, text that is no number, a path with no value, a number that is not
     * finite, or, with [whole], a fraction). A bound that is named and cannot be read fails the
     * check instead of not applying.
     */
    private fun bound(element: JsonElement?, scope: CheckScope, whole: Boolean): Double? {
        if (element == null || element is JsonNull) return null
        return boundOfResolved(scope.resolveValue(element), whole)
    }

    /** As [bound] for an argument that is already evaluated. */
    internal fun boundOfResolved(resolved: JsonElement?, whole: Boolean): Double =
        (resolved as? JsonPrimitive)?.let { checkBoundOrNull(it, whole) } ?: Double.NaN

    /**
     * `numeric`: [value] as a number within the bounds [bound] gives for `min` and `max`. [value]
     * is read as a bound is, by [checkBoundOrNull]: one grammar, finite, at most
     * [MAX_CHECK_NUMBER_CHARS] characters; the `numeric` expression function reads it the same.
     */
    internal fun evaluateNumeric(value: JsonElement?, bound: (String) -> Double?): Boolean {
        if (value == null || value is JsonNull) return false
        val num =
            (value as? JsonPrimitive)?.let { checkBoundOrNull(it, whole = false) } ?: return false

        val min = bound("min")
        val max = bound("max")
        if (min != null && !(num >= min)) return false
        if (max != null && !(num <= max)) return false
        return true
    }

    internal fun evaluateEmail(value: JsonElement?): Boolean {
        if (value == null || value is JsonNull) return false
        val str = (value as? JsonPrimitive)?.content ?: return false
        if (str.length > MAX_EMAIL_INPUT_LENGTH) return false
        return EMAIL_REGEX.matches(str.trim())
    }
}

/** The result of [ChecksEvaluator.evaluateRegex]. */
internal sealed interface RegexOutcome {
    data class Evaluated(val matches: Boolean) : RegexOutcome

    data class Rejected(val rejection: RegexRejection) : RegexOutcome

    /** The run could not be paid for or failed; the value was neither matched nor rejected. */
    data object Failed : RegexOutcome
}

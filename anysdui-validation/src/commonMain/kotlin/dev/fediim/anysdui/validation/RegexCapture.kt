package dev.fediim.anysdui.validation

/** The result of [captureFirstMatch]. */
@AnysduiInternalApi
sealed interface RegexCaptureOutcome {
    /**
     * The first match; [groups] are the capture groups 1..k, null for a group that did not take
     * part.
     */
    @AnysduiInternalApi class Matched(val groups: List<String?>) : RegexCaptureOutcome

    /** No match, or a value over [SafeRegex.MAX_INPUT_CODE_POINTS] code points, or no pattern. */
    @AnysduiInternalApi data object NoMatch : RegexCaptureOutcome

    /** [SafeRegex] refused the pattern. */
    @AnysduiInternalApi class Rejected(val rejection: RegexRejection) : RegexCaptureOutcome

    /** The run could not be paid for or failed; nothing was matched. */
    @AnysduiInternalApi data object Failed : RegexCaptureOutcome
}

/**
 * The capture groups of the first match of a pattern in [value], in the A2UI regex dialect.
 *
 * [Invariant] The pattern is read after the value and cached as `regex` does, and the run is
 * charged to [budget] as `regex` is: a run whose [CaptureEngine.requiredCaptureSteps] the bucket
 * cannot pay (or which exceeds [SafeRegex.MAX_STEPS]) is [RegexCaptureOutcome.Failed] and spends
 * nothing; a run spends the steps it took. A value over the cap is [RegexCaptureOutcome.NoMatch]
 * and costs no run. The match is leftmost-first (the groups ECMAScript gives), linear in the value:
 * a repeated group keeps the last iteration it took part in, and a capture inside a lookahead is
 * null.
 */
@AnysduiInternalApi
fun SafeRegex.captureFirstMatch(
    value: String,
    budget: RegexStepBudget?,
    pattern: () -> String?,
): RegexCaptureOutcome {
    val text = pattern() ?: return RegexCaptureOutcome.NoMatch
    val overCap = exceedsValueCap(value)
    val entry =
        ChecksEvaluator.cachedPattern(text, budget)
            ?: run {
                if (overCap) return RegexCaptureOutcome.NoMatch
                budget?.reportExhausted()
                return RegexCaptureOutcome.Failed
            }
    val regex =
        when (entry) {
            is ChecksEvaluator.CachedPattern.Rejected ->
                return RegexCaptureOutcome.Rejected(entry.rejection)
            is ChecksEvaluator.CachedPattern.Compiled -> entry.regex
        }
    if (overCap) return RegexCaptureOutcome.NoMatch
    val engine = CaptureEngine(regex)
    val required = engine.requiredCaptureSteps(value)
    val available = budget?.available() ?: Int.MAX_VALUE
    if (required > MAX_STEPS || available <= 0 || (budget != null && available < required)) {
        budget?.reportExhausted()
        return RegexCaptureOutcome.Failed
    }
    val used = IntArray(1)
    return try {
        val groups = engine.capture(value, minOf(MAX_STEPS, available.toLong()).toInt(), used)
        if (groups == null) RegexCaptureOutcome.NoMatch else RegexCaptureOutcome.Matched(groups)
    } catch (e: Throwable) {
        SduiDiagnostics.reportOnce(
            "AnySDUI: regex capture failed (${e::class.simpleName ?: "error"}). The call fails closed."
        )
        RegexCaptureOutcome.Failed
    } finally {
        budget?.spend(used[0])
        ChecksEvaluator.regexWorkObserver?.invoke(used[0].toLong())
    }
}

package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The capture engine behind `regexCapture`. */
class RegexCaptureTest {

    private fun engine(pattern: String): CaptureEngine =
        CaptureEngine(A2uiRegex(RegexParser(pattern.map { it.code }.toIntArray()).parse()))

    /** Runs the engine directly, so patterns [SafeRegex] rejects can be tried too. */
    private fun run(pattern: String, value: String): List<String?>? =
        engine(pattern).capture(value, Int.MAX_VALUE, IntArray(1))

    private fun safe(pattern: String, value: String, budget: RegexStepBudget? = null) =
        SafeRegex.captureFirstMatch(value, budget) { pattern }

    @Test
    fun leftmostFirstAlternationTakesTheFirstBranch() {
        assertEquals(listOf("a"), run("(a|ab)", "ab"))
    }

    @Test
    fun greedyStarGivesBackToTheNextGroup() {
        assertEquals(listOf("aa", "a"), run("(a*)(a)", "aaa"))
    }

    @Test
    fun lazyStarTakesTheFewest() {
        assertEquals(listOf("", "aaa"), run("(a*?)(a*)", "aaa"))
    }

    @Test
    fun countedRepeatCapturesTheGreedySpan() {
        assertEquals(listOf("1234"), run("(\\d{2,4})", "x123456"))
        assertEquals(listOf("12"), run("(\\d{2,4}?)", "123456"))
    }

    @Test
    fun noMatchIsNull() {
        assertEquals(null, run("(a)b", "ac"))
    }

    @Test
    fun anUnmatchedGroupIsNull() {
        assertEquals(listOf("a", null), run("(a)(b)?", "ac"))
    }

    @Test
    fun aRepeatedGroupKeepsTheLastIteration() {
        assertEquals(listOf("c"), run("(a|b|c){3}", "abc"))
        assertEquals(listOf("ab"), run("(ab)+", "ababab").let { listOf(it!![0]!!.take(2)) })
    }

    @Test
    fun aNonCapturingGroupIsNotNumbered() {
        assertEquals(listOf("b"), run("(?:a)(b)", "ab"))
    }

    @Test
    fun aCaptureInsideALookaheadIsEmptyOrAbsent() {
        val groups = run("(?=(a))a", "a")!!
        assertEquals(1, groups.size)
        assertTrue(groups[0] == null || groups[0] == "")
    }

    @Test
    fun codePointsAreOneUnit() {
        assertEquals(listOf("😀"), run("(.)", "😀x"))
    }

    @Test
    fun nestedStarOverTheCapOfInputStaysWithinItsRequirement() {
        val e = engine("(a*)*b")
        val value = "a".repeat(SafeRegex.MAX_INPUT_CODE_POINTS)
        val required = e.requiredCaptureSteps(value)
        assertTrue(required in 1..SafeRegex.MAX_STEPS)
        val used = IntArray(1)
        assertEquals(null, e.capture(value, Int.MAX_VALUE, used))
        assertTrue(used[0] <= required, "used ${used[0]} > required $required")
    }

    @Test
    fun aValueOverTheCapIsNoMatchWithoutARun() {
        val value = "a".repeat(SafeRegex.MAX_INPUT_CODE_POINTS + 1)
        assertEquals(0L, engine("(a)").requiredCaptureSteps(value))
        assertEquals(RegexCaptureOutcome.NoMatch, safe("(a)", value))
    }

    @Test
    fun aValueOverTheCapIsNoMatchEvenWithASpentBudget() {
        safe("(a)", "a")
        val budget = RegexStepBudget(burst = 1, stepsPerSecond = 1)
        budget.spend(1)
        val value = "a".repeat(SafeRegex.MAX_INPUT_CODE_POINTS + 1)
        assertEquals(RegexCaptureOutcome.NoMatch, safe("(a)", value, budget))
    }

    @Test
    fun aMatchIsReportedThroughTheOutcome() {
        val outcome = assertIs<RegexCaptureOutcome.Matched>(safe("(\\d+)-(x)?", "ab12-"))
        assertEquals(listOf("12", null), outcome.groups)
    }

    @Test
    fun aRejectedPatternIsRejected() {
        val outcome = assertIs<RegexCaptureOutcome.Rejected>(safe("(a*)*b", "aaa"))
        assertEquals(RegexRejection.NESTED_QUANTIFIER, outcome.rejection)
    }

    @Test
    fun aBudgetBelowTheRequirementFailsAndSpendsNothing() {
        // Compiled and cached first, so the bucket pays for no compile and only the run is refused.
        safe("(a|b)+c", "c")
        val budget = RegexStepBudget(burst = 100, stepsPerSecond = 1)
        val before = budget.available()
        assertEquals(RegexCaptureOutcome.Failed, safe("(a|b)+c", "ab".repeat(200), budget))
        assertTrue(budget.available() <= before)
        assertTrue(before - budget.available() <= 1)
    }

    @Test
    fun aRunSpendsAtMostItsRequirement() {
        val budget = RegexStepBudget(burst = 1_000_000, stepsPerSecond = 1)
        val before = budget.available()
        val value = "xx12-34"
        assertIs<RegexCaptureOutcome.Matched>(safe("(\\d+)-(\\d+)", value, budget))
        val regex = (SafeRegex.compile("(\\d+)-(\\d+)") as SafeRegex.Verdict.Accepted).regex
        val required = CaptureEngine(regex).requiredCaptureSteps(value)
        assertTrue(before - budget.available() in 1..required.toInt())
    }

    @Test
    fun nestedCapturingGroupsInARepeatStayWithinTheRequirement() {
        val e = engine("(?:((((a))))b){0,50}")
        val used = IntArray(1)
        assertEquals(listOf("a", "a", "a", "a"), e.capture("ab", Int.MAX_VALUE, used))
        assertTrue(used[0] <= e.requiredCaptureSteps("ab"), "used ${used[0]}")
    }

    @Test
    fun deeplyNestedGroupsRunWithinTheirRequirementAsTheStepLimit() {
        val e = engine("((((((((((a))))))))))")
        val required = e.requiredCaptureSteps("a")
        val used = IntArray(1)
        assertEquals(List(10) { "a" }, e.capture("a", required.toInt(), used))
        assertTrue(used[0] <= required, "used ${used[0]} of $required")
    }

    @Test
    fun aPatternOverTheCaptureSlotCapIsRefusedBeforeARun() {
        val pattern = "(?:" + "(".repeat(120) + "a" + ")".repeat(120) + "b){0,1000}"
        assertEquals(Long.MAX_VALUE, engine(pattern).requiredCaptureSteps("ab"))
        val outcome = safe(pattern, "ab")
        assertTrue(
            outcome == RegexCaptureOutcome.Failed || outcome is RegexCaptureOutcome.Rejected,
            "got $outcome",
        )
    }
}

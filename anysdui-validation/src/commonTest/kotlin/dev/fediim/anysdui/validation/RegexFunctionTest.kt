package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// Built at run time: an astral or lone-surrogate literal in a test source changes how the JS test
// bundle encodes other tests' surrogates (their echoed text turns into "?").
private val SMILE = charArrayOf(0xD83D.toChar(), 0xDE00.toChar()).concatToString()
private val GRIN = charArrayOf(0xD83D.toChar(), 0xDE01.toChar()).concatToString()

/**
 * The `regex` function as a value (A2UI v1.0 `a2ui_protocol.md` "The `regex` function") and the
 * evaluator's pattern cache.
 */
class RegexFunctionTest {

    private fun regex(value: String, pattern: String): JsonElement =
        ExpressionFunctions.DEFAULT.getValue("regex")
            .invoke(
                mapOf("value" to JsonPrimitive(value), "pattern" to JsonPrimitive(pattern)),
                EvalContext(resolvePath = { null }),
            )

    private fun valid(matches: Boolean): JsonObject = buildJsonObject { put("valid", matches) }

    @Test
    fun testReturnsAValidationResult() {
        assertEquals(valid(true), regex("12345", "^[0-9]+$"))
        assertEquals(valid(false), regex("abc", "^[0-9]+$"))
    }

    @Test
    fun testARejectionThrowsAnExpressionErrorNamingTheTokenNeverThePattern() {
        val failure = assertFailsWith<EvaluationFailure> { regex("a", "(?<PLANTED_MARKER>a)") }
        assertEquals(EvaluationFailureKind.EXPRESSION, failure.kind)
        assertEquals("regex pattern is rejected: UNSUPPORTED_SYNTAX", failure.message)
        assertFalse("PLANTED_MARKER" in failure.message)
        assertEquals(
            "regex pattern is rejected: NESTED_QUANTIFIER",
            assertFailsWith<EvaluationFailure> { regex("a", "(a+)+$") }.message,
        )
        assertEquals(
            "regex pattern is rejected: PATTERN_TOO_LONG",
            assertFailsWith<EvaluationFailure> { regex("a", "a".repeat(257)) }.message,
        )
    }

    @Test
    fun testAValueOver4096CodePointsIsInvalidWithoutAnError() {
        assertEquals(valid(true), regex("a".repeat(4096), "^a+$"))
        assertEquals(valid(false), regex("a".repeat(4097), "^a+$"))
    }

    @Test
    fun testTheRejectionIsRaisedBeforeTheValueCap() {
        assertFailsWith<EvaluationFailure> { regex("a".repeat(5000), "[invalid(") }
    }

    @Test
    fun testTheStepLimitOverloadThrows() {
        val verdict = SafeRegex.compile("b")
        assertIs<SafeRegex.Verdict.Accepted>(verdict)
        assertFailsWith<RegexStepLimitException> { verdict.regex.containsMatchIn("abc", 1L) }
        assertTrue(verdict.regex.containsMatchIn("abc", SafeRegex.MAX_STEPS))
    }

    @Test
    fun testARejectionFailsClosedWithOneDiagnostic() {
        ChecksEvaluator.resetPatternCacheForTests()
        val lines = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { lines += it }
        try {
            repeat(3) {
                val outcome = ChecksEvaluator.evaluateRegex(JsonPrimitive("aaa")) { "(a+)+$" }
                assertEquals(RegexOutcome.Rejected(RegexRejection.NESTED_QUANTIFIER), outcome)
            }
        } finally {
            SduiDiagnostics.handler = original
        }
        assertEquals(1, lines.size, "diagnostics: $lines")
        assertTrue("NESTED_QUANTIFIER" in lines.single())
        assertFalse("(a+)+" in lines.single(), "the pattern is not echoed")
    }

    @Test
    fun testTwoLongAstralPatternsGetSeparateVerdicts() {
        ChecksEvaluator.resetPatternCacheForTests()
        val first = SMILE.repeat(150)
        val second = GRIN.repeat(150)
        assertEquals(300, first.length)
        assertEquals(
            RegexOutcome.Evaluated(true),
            ChecksEvaluator.evaluateRegex(JsonPrimitive(first)) { first },
        )
        assertEquals(
            RegexOutcome.Evaluated(false),
            ChecksEvaluator.evaluateRegex(JsonPrimitive(first)) { second },
        )
        assertEquals(
            RegexOutcome.Evaluated(true),
            ChecksEvaluator.evaluateRegex(JsonPrimitive(second)) { second },
        )
        assertEquals(2, ChecksEvaluator.compileCount)
    }

    @Test
    fun testHundredEvaluationsCompileOnce() {
        ChecksEvaluator.resetPatternCacheForTests()
        repeat(100) {
            assertEquals(
                RegexOutcome.Evaluated(true),
                ChecksEvaluator.evaluateRegex(JsonPrimitive("12345")) { "^[0-9]{5}$" },
            )
        }
        assertEquals(1, ChecksEvaluator.compileCount)
    }

    /** A clock that moves only when a test says so. */
    private class FakeClock : kotlin.time.TimeSource {
        var nowMillis = 0L

        override fun markNow(): kotlin.time.TimeMark = FakeMark(this, nowMillis)
    }

    private class FakeMark(private val clock: FakeClock, private val at: Long) :
        kotlin.time.TimeMark {
        override fun elapsedNow() = (clock.nowMillis - at).milliseconds
    }

    // #1575: a surface's regex work is a token bucket. 6,400 heavy checks in one pass stop after
    // one burst: the earlier ones are evaluated, the later ones fail closed with one diagnostic.
    @Test
    fun testSixThousandFourHundredHeavyChecksStopAfterOneBurst() {
        ChecksEvaluator.resetPatternCacheForTests()
        val pattern = "^a+$"
        val text = "a".repeat(2000)
        val value = JsonPrimitive(text)
        val regex = (SafeRegex.compile(pattern) as SafeRegex.Verdict.Accepted).regex
        val probe = IntArray(1)
        regex.containsMatchIn(text, SafeRegex.MAX_STEPS, probe) // builds
        regex.containsMatchIn(text, SafeRegex.MAX_STEPS, probe)
        val actual = probe[0]
        val bound = regex.stepBound(text).toInt()
        assertTrue(actual in 1..bound, "actual $actual, bound $bound")

        val clock = FakeClock()
        val burst = 4 * bound + bound / 2
        val budget = RegexStepBudget(burst = burst, stepsPerSecond = bound, clock = clock)
        val lines = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { lines += it }
        try {
            val results = List(6400) { ChecksEvaluator.evaluateRegex(value, budget) { pattern } }
            val evaluated = results.count { it == RegexOutcome.Evaluated(true) }
            // A run starts only when its upper bound fits: at least four fit, never more than the
            // burst pays for.
            assertTrue(evaluated in 4..9, "evaluated $evaluated")
            assertTrue(results.drop(evaluated).all { it == RegexOutcome.Failed })
            assertTrue(burst - budget.available() <= burst)
            assertEquals(1, lines.size, "diagnostics: $lines")

            // Time, and only time, pays for more: one second buys one run's bound.
            budget.spend(Int.MAX_VALUE)
            clock.nowMillis += 1000
            assertEquals(
                RegexOutcome.Evaluated(true),
                ChecksEvaluator.evaluateRegex(value, budget) { pattern },
            )
            assertEquals(
                RegexOutcome.Failed,
                ChecksEvaluator.evaluateRegex(value, budget) { pattern },
            )
        } finally {
            SduiDiagnostics.handler = original
        }
    }

    @Test
    fun testTheBucketRefillsWithTimeUpToItsBurstAndNeverFasterThanItsRate() {
        val clock = FakeClock()
        val budget = RegexStepBudget(burst = 1000, stepsPerSecond = 100, clock = clock)
        assertEquals(1000, budget.available())
        budget.spend(Int.MAX_VALUE)
        assertEquals(0, budget.available())
        for (i in 1..50) {
            // Repeated reads without time passing add nothing.
            assertEquals(0, budget.available())
        }
        clock.nowMillis = 500
        assertEquals(50, budget.available())
        clock.nowMillis = 1000
        assertEquals(100, budget.available())
        clock.nowMillis = 3_600_000
        assertEquals(1000, budget.available())
    }

    // A run whose upper bound exceeds what is left is not started and spends nothing, so a
    // heavy check cannot drain the bucket for the cheap ones; a cheap one still runs.
    @Test
    fun testARunThatCannotFinishIsNotStartedAndSpendsNothing() {
        ChecksEvaluator.resetPatternCacheForTests()
        val clock = FakeClock()
        val budget = RegexStepBudget(burst = 5000, stepsPerSecond = 1, clock = clock)
        val heavy =
            ChecksEvaluator.evaluateRegex(JsonPrimitive("a".repeat(4000)), budget) { "^a+$" }
        assertEquals(RegexOutcome.Failed, heavy)
        // Only the analysis of the pattern was paid for.
        assertEquals(
            5000 - SafeRegex.analysisSteps("^a+\$"),
            budget.available(),
            "the run spent nothing",
        )
        val cheap = ChecksEvaluator.evaluateRegex(JsonPrimitive("ab"), budget) { "^a" }
        assertEquals(RegexOutcome.Evaluated(true), cheap)
        assertTrue(budget.available() in 1..4999)
    }

    @Test
    fun testTheRegexFunctionRaisesInsteadOfAnsweringInvalidWhenTheBudgetIsSpent() {
        val budget = RegexStepBudget(burst = 1, stepsPerSecond = 1, clock = FakeClock())
        budget.spend(1)
        val failure =
            assertFailsWith<EvaluationFailure> {
                ExpressionFunctions.DEFAULT.getValue("regex")
                    .invoke(
                        mapOf("value" to JsonPrimitive("abc"), "pattern" to JsonPrimitive("b")),
                        EvalContext(resolvePath = { null }, regexBudget = budget),
                    )
            }
        assertEquals(EvaluationFailureKind.EXPRESSION, failure.kind)
        // The spec keeps an over-long value a plain valid:false.
        assertEquals(valid(false), regex("a".repeat(4097), "^a+$"))
    }

    // Building a program and setting a run up are charged, so they cannot be free work.
    @Test
    fun testBuildingAndSettingUpARunIsCharged() {
        val zeros = "(?=)" + "()".repeat(120)
        val patterns = listOf("(?:$zeros){8190}", "(".repeat(127) + "a" + ")".repeat(127))
        for (pattern in patterns) {
            val regex = (SafeRegex.compile(pattern) as SafeRegex.Verdict.Accepted).regex
            val used = IntArray(1)
            val elapsed =
                kotlin.time.measureTime { regex.containsMatchIn("a", SafeRegex.MAX_STEPS, used) }
            assertTrue(elapsed < 500.milliseconds, "'${pattern.take(20)}' took $elapsed")
            assertTrue(used[0] >= 120, "'${pattern.take(20)}' charged ${used[0]}")
            if (pattern.startsWith("(?:")) assertTrue(used[0] > 900_000, "charged ${used[0]}")
        }
        val heavy = (SafeRegex.compile("(?:a|b|c){900}") as SafeRegex.Verdict.Accepted).regex
        val used = IntArray(1)
        heavy.containsMatchIn("", SafeRegex.MAX_STEPS, used)
        assertTrue(used[0] > 6000, "an empty value still pays for the program: ${used[0]}")
    }

    // #1575: the cache holds 64 patterns, so more than 64 in rotation re-analyse and rebuild on
    // every evaluation. Analysis, build and run are all charged, so 6,400 evaluations over 70
    // build-heavy patterns do at most a burst of work plus what the clock refills.
    @Test
    fun testCacheChurnOverBuildHeavyPatternsStaysWithinTheBucket() {
        ChecksEvaluator.resetPatternCacheForTests()
        val patterns = (0 until 70).map { "(?:(?=)" + "()".repeat(120) + "){${8000 + it}}" }
        val value = JsonPrimitive("a")
        // A build visits about a million nodes, far more than the weight: all of it is charged.
        val probe = (SafeRegex.compile(patterns[0]) as SafeRegex.Verdict.Accepted).regex
        val first = IntArray(1)
        val second = IntArray(1)
        probe.containsMatchIn("a", SafeRegex.MAX_STEPS, first)
        probe.containsMatchIn("a", SafeRegex.MAX_STEPS, second)
        val build = first[0] - second[0]
        assertTrue(build > 900_000, "build charged $build")
        assertTrue(build <= probe.buildVisits, "build $build, announced ${probe.buildVisits}")

        val clock = FakeClock()
        val budget = RegexStepBudget(clock = clock)
        val burst = RegexStepBudget.DEFAULT_BURST.toLong()
        val rate = RegexStepBudget.DEFAULT_STEPS_PER_SECOND.toLong()
        var work = 0L
        val original = ChecksEvaluator.regexWorkObserver
        ChecksEvaluator.regexWorkObserver = { work += it }
        val lines = mutableListOf<String>()
        val handler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { lines += it }
        try {
            var evaluated = 0
            for (round in 0 until 3) {
                repeat(2133) { i ->
                    val outcome = ChecksEvaluator.evaluateRegex(value, budget) { patterns[i % 70] }
                    if (outcome is RegexOutcome.Evaluated) evaluated++
                }
                assertTrue(
                    work <= burst + rate * round,
                    "round $round: work $work, allowed ${burst + rate * round}",
                )
                clock.nowMillis += 1000
            }
            assertTrue(evaluated in 1 until 6400, "evaluated $evaluated")
            assertTrue(lines.size <= 3, "diagnostics: ${lines.size}")
        } finally {
            ChecksEvaluator.regexWorkObserver = original
            SduiDiagnostics.handler = handler
        }
    }

    // The announced bound and build cost are never below what a run and a build take.
    @Test
    fun testChargedStepsNeverExceedTheAnnouncedBounds() {
        val patterns =
            listOf(
                "^a+$",
                "(?=a)b|c",
                "(?:" + "(?=)".repeat(60) + "a){5000}",
                "(?:(?=)(?=)a){0}b",
                "(?:(?=)" + "()".repeat(120) + "){8000}",
                "(?:(?:(?=a)b){3}c){4}",
                "(?=(?:[ab]?){1364})".repeat(3) + "c",
                "(?:a|b|c){900}",
                // A repeat that has weight but repeats a weight-0 body emits no copy.
                "(){0,4096}",
                "a(){0,1000}b",
            )
        val inputs = listOf("", "a", "ab".repeat(40), "a".repeat(4096))
        for (pattern in patterns) {
            for (input in inputs) {
                val verdict = SafeRegex.compile(pattern)
                val regex =
                    (verdict as? SafeRegex.Verdict.Accepted)?.regex
                        ?: kotlin.test.fail("'$pattern' is not accepted: $verdict")
                val first = IntArray(1)
                val second = IntArray(1)
                val required = regex.requiredSteps(input)
                regex.containsMatchIn(input, SafeRegex.MAX_STEPS, first)
                regex.containsMatchIn(input, SafeRegex.MAX_STEPS, second)
                val name = "'${pattern.take(30)}' on ${input.length} chars"
                assertTrue(
                    second[0] <= regex.stepBound(input),
                    "$name: run ${second[0]} > ${regex.stepBound(input)}",
                )
                assertTrue(first[0] <= required, "$name: first ${first[0]} > required $required")
                assertTrue(first[0] - second[0] <= regex.buildVisits, "$name: build")
            }
        }
    }
}

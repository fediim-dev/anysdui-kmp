package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import dev.fediim.anysdui.validation.ChecksEvaluator
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.RegexStepBudget
import dev.fediim.anysdui.validation.SafeRegex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlin.time.measureTimedValue
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #381, #1575: evaluation time of `regex` and `email` checks. `regex` runs on AnySDUI's own engine,
 * so each worst case of a pattern bound below must evaluate to its exact result in under a second
 * at a 4,096-code-point value, except the two weight-bound cases, which use [weightBoundCaseLimit].
 * In commonTest so the same cases run on the JDK, on V8 (Kotlin/JS) and on Kotlin/Wasm; one test
 * per case, because the browser runner allows a test about two seconds.
 */
class SafeRegexBudgetTimingTest {

    private val renderer =
        object : CatalogRenderer {
            override val catalogId: String = "urn:test:catalog:1.0.0"
            override val supportedCatalogIds: List<String> = listOf("urn:test:catalog:1.0.0")
            override val supportedComponentNames: Set<String> = setOf("TextField")

            override fun canRender(componentName: String): Boolean = true

            @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
        }

    // The cases time the matcher itself, so the surface's step budget must not stop them.
    private val state =
        SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0").also {
            it.regexBudget = RegexStepBudget(burst = Int.MAX_VALUE, stepsPerSecond = Int.MAX_VALUE)
        }
    private val scope = RenderScope(state, renderer)

    /** A check whose value and, for `regex`, pattern are both bound to the data model. */
    private fun boundCheck(call: String) =
        ComponentNode(
            id = "code_input",
            component = "TextField",
            props =
                buildJsonObject {
                    put(
                        "@checks",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put(
                                        "condition",
                                        buildJsonObject {
                                            put("@call", call)
                                            put(
                                                "args",
                                                buildJsonObject {
                                                    put(
                                                        "value",
                                                        buildJsonObject {
                                                            put("@path", "/form/code")
                                                        },
                                                    )
                                                    if (call == "regex")
                                                        put(
                                                            "pattern",
                                                            buildJsonObject {
                                                                put("@path", "/rules/pattern")
                                                            },
                                                        )
                                                },
                                            )
                                        },
                                    )
                                    put("message", "Invalid")
                                }
                            )
                        },
                    )
                },
        )

    private fun warmUp() {
        state.dataModel["/rules/pattern"] = JsonPrimitive("^[0-9]+$")
        state.dataModel["/form/code"] = JsonPrimitive("123")
        scope.isNodeError(boundCheck("regex"))
        scope.isNodeError(boundCheck("email"))
    }

    // Fail closed, quickly: a pattern the safety check rejects is never run.
    @Test
    fun testRejectedPatternsFailClosedWithin250MsOnAFullLengthValue() {
        warmUp()
        val value = "a".repeat(4095) + "!"
        for (pattern in listOf("a*a*a*b", "a*a*a*a*b", ".*.*.*.*x")) {
            state.dataModel["/rules/pattern"] = JsonPrimitive(pattern)
            state.dataModel["/form/code"] = JsonPrimitive(value)
            val (isError, elapsed) = measureTimedValue { scope.isNodeError(boundCheck("regex")) }
            assertTrue(isError, "'$pattern' must fail the check (fail closed)")
            assertTrue(
                elapsed < 250.milliseconds,
                "'$pattern' took $elapsed, expected under 250 ms",
            )
        }
    }

    /**
     * Evaluates [pattern] against [value] through a bound check: the pattern must be accepted, the
     * result exactly [matches], and the time under [limit].
     */
    private fun assertEvaluates(
        pattern: String,
        value: String,
        matches: Boolean,
        limit: Duration = 1.seconds,
    ) {
        assertTrue(
            SafeRegex.compile(pattern) is SafeRegex.Verdict.Accepted,
            "'${pattern.take(40)}' must be accepted for this test to mean anything",
        )
        warmUp()
        state.dataModel["/rules/pattern"] = JsonPrimitive(pattern)
        state.dataModel["/form/code"] = JsonPrimitive(value)
        val (isError, elapsed) = measureTimedValue { scope.isNodeError(boundCheck("regex")) }
        assertEquals(!matches, isError, "'${pattern.take(40)}' result")
        assertTrue(elapsed < limit, "'${pattern.take(40)}' took $elapsed, expected under $limit")
    }

    private val full = "a".repeat(4096)

    @Test fun testOptionalChain() = assertEvaluates("^" + "a?".repeat(22) + "b", full, false)

    @Test fun testRepeatedEqualAlternation() = assertEvaluates("^(?:a|a){22}b", full, false)

    @Test fun testThreeBoundedRuns() = assertEvaluates("a{0,50}a{0,50}a{0,50}b", full, false)

    // The most a program can weigh: (?:[ab]?){n}c with the largest n under the cap.
    @Test
    fun testHeaviestForwardProgram() {
        assertTrue(SafeRegex.compile("(?:[ab]?){4096}c") is SafeRegex.Verdict.Rejected)
        assertEvaluates("(?:[ab]?){4095}c", "ab".repeat(2048), false, weightBoundCaseLimit)
    }

    // About 30 full count bitsets.
    @Test fun testThirtyFullCountBitsets() = assertEvaluates("(?:a{0,4096}){30}b", full, false)

    @Test
    fun testSixtyThreeEmptyLookaheads() = assertEvaluates("(?=)".repeat(63) + "b", full, false)

    // Three equal lookaheads with the largest body whose summed weight is under the cap.
    @Test
    fun testThreeHeavyLookaheads() {
        val look = "(?=(?:[ab]?){1364})"
        assertTrue(
            SafeRegex.compile("(?=(?:[ab]?){1365})".repeat(3) + "c") is SafeRegex.Verdict.Rejected
        )
        assertEvaluates(look.repeat(3) + "c", "ab".repeat(2048), false, weightBoundCaseLimit)
    }

    @Test
    fun testLookaheadsNested63Deep() =
        assertEvaluates("(?=".repeat(63) + "b" + ")".repeat(63), full, false)

    @Test fun testLookaheadScanningToAFarSuffixFails() = assertEvaluates("(?=[ab]*c)", full, false)

    @Test
    fun testLookaheadScanningToAFarSuffixMatches() =
        assertEvaluates("(?=[ab]*c)", "a".repeat(4095) + "c", true)

    // Analysis cost: the deepest, widest and longest forms a 256-code-point pattern can take.
    @Test
    fun testNestedGroups128Deep() = assertEvaluates("(".repeat(128) + ")".repeat(128), full, true)

    @Test
    fun testClassOf84Ranges() {
        val ranges =
            (0 until 84).joinToString("") {
                "${(0x100 + 4 * it).toChar()}-${(0x101 + 4 * it).toChar()}"
            }
        assertEvaluates("[$ranges]", full, false)
    }

    @Test
    fun testAlternationOf127Branches() {
        val branches = (0 until 127).joinToString("|") { (0x100 + it).toChar().toString() }
        assertEvaluates(branches, full, false)
    }

    @Test fun testSequenceOf128Items() = assertEvaluates("a".repeat(128) + "b", full, false)

    // The built-in email pattern still runs on the platform engine, at its 1,024-character limit.
    @Test
    fun testEmailAtItsLimitEvaluatesWithinOneSecond() {
        warmUp()
        state.dataModel["/form/code"] =
            JsonPrimitive("a@" + ".".repeat(ChecksEvaluator.MAX_EMAIL_INPUT_LENGTH - 3) + "@")
        val elapsed = measureTime { scope.isNodeError(boundCheck("email")) }
        assertTrue(elapsed < 1.seconds, "email took $elapsed")
    }
}

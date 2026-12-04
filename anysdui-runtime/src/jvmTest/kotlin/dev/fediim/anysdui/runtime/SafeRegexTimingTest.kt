package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.RegexStepBudget
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTimedValue
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class SafeRegexTimingTest {

    private val renderer =
        object : CatalogRenderer {
            override val catalogId: String = "urn:test:catalog:1.0.0"
            override val supportedCatalogIds: List<String> = listOf("urn:test:catalog:1.0.0")
            override val supportedComponentNames: Set<String> = setOf("TextField")

            override fun canRender(componentName: String): Boolean = true

            @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
        }

    private fun boundRegexNode(patternPath: String) =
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
                                            put("@call", "regex")
                                            put(
                                                "args",
                                                buildJsonObject {
                                                    put(
                                                        "value",
                                                        buildJsonObject {
                                                            put("@path", "/form/code")
                                                        },
                                                    )
                                                    put(
                                                        "pattern",
                                                        buildJsonObject {
                                                            put("@path", patternPath)
                                                        },
                                                    )
                                                },
                                            )
                                        },
                                    )
                                    put("message", "Invalid code")
                                }
                            )
                        },
                    )
                },
        )

    // Test specification item 3: a bound unsafe pattern fails closed, and evaluation returns within
    // 50 ms on JVM.
    @Test
    fun testBoundUnsafePatternFailsClosedWithin50Ms() {
        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        val scope = RenderScope(state, renderer)

        // Warm the evaluation path with a benign bound pattern so the measurement excludes class
        // loading.
        state.dataModel["/rules/benign"] = JsonPrimitive("^[0-9]+$")
        state.dataModel["/form/code"] = JsonPrimitive("123")
        scope.isNodeError(boundRegexNode("/rules/benign"))

        state.dataModel["/rules/pattern"] = JsonPrimitive("(a+)+$")
        state.dataModel["/form/code"] = JsonPrimitive("a".repeat(28) + "!")

        val (isError, elapsed) =
            measureTimedValue { scope.isNodeError(boundRegexNode("/rules/pattern")) }

        assertTrue(isError, "An unsafe bound pattern must fail the check (fail closed)")
        assertTrue(elapsed < 50.milliseconds, "Evaluation took $elapsed, expected under 50 ms")
    }

    // Accepted repeated fixed-width groups at their value limit must evaluate correctly on a 512 KB
    // thread stack.
    // The evaluator catches Throwable, so an overflow would surface as a wrong (fail-closed)
    // result, not an
    // exception: the test therefore asserts each exact outcome. A repeated group containing
    // alternation
    // overflowed here, which is why SafeRegex rejects it.
    // Every pattern, anchored or not, takes values up to 4,096 code points.
    @Test
    fun testAcceptedRepeatedGroupsEvaluateCorrectlyOnSmallStackAtInputCap() {
        val atFullLimit = listOf("ab".repeat(2048), "a".repeat(4096), "a".repeat(4095) + "!")
        val expectedIsError =
            mapOf(
                "^(ab)*" to (atFullLimit to listOf(false, false, false)),
                "^((ab)c)*" to (atFullLimit to listOf(false, false, false)),
                "^(a)+$" to (atFullLimit to listOf(true, false, true)),
                "(ab)*" to (atFullLimit to listOf(false, false, false)),
                "((ab)c)*" to (atFullLimit to listOf(false, false, false)),
                "(a)+$" to (atFullLimit to listOf(true, false, true)),
            )
        val mismatches = mutableListOf<String>()
        val worker =
            Thread(
                null,
                {
                    val state =
                        SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
                    val scope = RenderScope(state, renderer)
                    for ((pattern, case) in expectedIsError) {
                        val (inputs, expected) = case
                        state.dataModel["/rules/pattern"] = JsonPrimitive(pattern)
                        inputs.forEachIndexed { i, value ->
                            state.dataModel["/form/code"] = JsonPrimitive(value)
                            val actual =
                                try {
                                    scope.isNodeError(boundRegexNode("/rules/pattern"))
                                } catch (t: Throwable) {
                                    null
                                }
                            if (actual != expected[i])
                                mismatches +=
                                    "$pattern on input $i: expected ${expected[i]}, got $actual"
                        }
                    }
                },
                "regex-small-stack",
                512L * 1024,
            )
        worker.start()
        worker.join()
        assertTrue(
            mismatches.isEmpty(),
            "Accepted patterns misbehaved on a 512 KB stack: $mismatches",
        )
    }

    // #1575: the engine never recurses, so the deepest accepted forms and the worst cases at the
    // 4,096-code-point cap give their exact outcomes on a 512 KB thread. An overflow would surface
    // as a wrong (fail-closed) result, so each outcome is asserted.
    @Test
    fun testWorstCasesAndDeepestNestingEvaluateCorrectlyOnSmallStack() {
        val full = "a".repeat(4096)
        // pattern, value, whether the check is expected to fail
        val cases =
            listOf(
                Triple("^" + "a?".repeat(22) + "b", full, true),
                Triple("^(?:a|a){22}b", full, true),
                Triple("a{0,50}a{0,50}a{0,50}b", full, true),
                Triple("(?:[ab]?){4095}c", "ab".repeat(2048), true),
                Triple("(?:a{0,4096}){30}b", full, true),
                Triple("(?=)".repeat(63) + "b", full, true),
                Triple("(".repeat(128) + ")".repeat(128), full, false),
                Triple("(?=".repeat(63) + "b" + ")".repeat(63), full, true),
                Triple("(?=".repeat(63) + "a" + ")".repeat(63), full, false),
            )
        val mismatches = mutableListOf<String>()
        val worker =
            Thread(
                null,
                {
                    val state =
                        SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
                    // The worst cases are far above a surface's budget; this test is about stack
                    // depth, not the budget.
                    state.regexBudget =
                        RegexStepBudget(burst = Int.MAX_VALUE, stepsPerSecond = Int.MAX_VALUE)
                    val scope = RenderScope(state, renderer)
                    for ((pattern, value, expected) in cases) {
                        state.dataModel["/rules/pattern"] = JsonPrimitive(pattern)
                        state.dataModel["/form/code"] = JsonPrimitive(value)
                        val actual =
                            try {
                                scope.isNodeError(boundRegexNode("/rules/pattern"))
                            } catch (t: Throwable) {
                                null
                            }
                        if (actual != expected)
                            mismatches += "${pattern.take(30)}: expected $expected, got $actual"
                    }
                },
                "regex-small-stack-1575",
                512L * 1024,
            )
        worker.start()
        worker.join()
        assertTrue(mismatches.isEmpty(), "Misbehaved on a 512 KB stack: $mismatches")
    }
}

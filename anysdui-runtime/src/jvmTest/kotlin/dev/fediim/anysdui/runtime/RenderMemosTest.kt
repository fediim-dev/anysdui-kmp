package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.EvalContext
import dev.fediim.anysdui.validation.ExpressionFunction
import dev.fediim.anysdui.validation.ExpressionFunctions
import dev.fediim.anysdui.validation.RegexStepBudget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class RenderMemosTest {
    private val ctx = EvalContext(resolvePath = { null })

    private fun args(value: String) = mapOf<String, JsonElement>("value" to JsonPrimitive(value))

    private fun counting(names: List<String>, counts: MutableMap<String, Int>) =
        names.associateWith { name ->
            ExpressionFunction { a, _ ->
                counts[name] = (counts[name] ?: 0) + 1
                JsonPrimitive("r-${a["value"]}")
            }
        }

    @Test
    fun pureFunctionsAreRememberedByNameAndArgs() {
        val counts = mutableMapOf<String, Int>()
        val wrapped =
            PureCallMemo()
                .wrap(counting(listOf("length", "formatNumber", "@index", "mine"), counts))
        wrapped.getValue("length").invoke(args("a"), ctx)
        wrapped.getValue("length").invoke(args("a"), ctx)
        assertEquals(1, counts["length"])
        wrapped.getValue("length").invoke(args("b"), ctx)
        assertEquals(2, counts["length"])
        for (name in listOf("formatNumber", "@index", "mine")) {
            wrapped.getValue(name).invoke(args("a"), ctx)
            wrapped.getValue(name).invoke(args("a"), ctx)
            assertEquals(2, counts[name], name)
        }
    }

    @Test
    fun aThrowIsNotRemembered() {
        var calls = 0
        val wrapped =
            PureCallMemo()
                .wrap(
                    mapOf(
                        "regex" to
                            ExpressionFunction { _, _ ->
                                calls++
                                if (calls == 1) error("spent") else JsonPrimitive(true)
                            }
                    )
                )
        assertFailsWith<IllegalStateException> { wrapped.getValue("regex").invoke(args("a"), ctx) }
        assertEquals(JsonPrimitive(true), wrapped.getValue("regex").invoke(args("a"), ctx))
        assertEquals(2, calls)
    }

    @Test
    fun resultsStayCorrectPastTheCap() {
        val counts = mutableMapOf<String, Int>()
        val wrapped = PureCallMemo().wrap(counting(listOf("length"), counts))
        repeat(200) { n ->
            assertEquals(
                JsonPrimitive("r-${JsonPrimitive("v$n")}"),
                wrapped.getValue("length").invoke(args("v$n"), ctx),
            )
        }
        repeat(200) { n ->
            assertEquals(
                JsonPrimitive("r-${JsonPrimitive("v$n")}"),
                wrapped.getValue("length").invoke(args("v$n"), ctx),
            )
        }
    }

    @Test
    fun theWrapperIsCachedBySourceMapIdentity() {
        val memo = PureCallMemo()
        val source = ExpressionFunctions.DEFAULT
        kotlin.test.assertSame(memo.wrap(source), memo.wrap(source))
    }

    private class FrozenClock : TimeSource {
        override fun markNow(): TimeMark = Mark

        private object Mark : TimeMark {
            override fun elapsedNow() = 0.milliseconds
        }
    }

    private val renderer =
        object : CatalogRenderer {
            override val catalogId: String = "urn:test:catalog:1.0.0"
            override val supportedCatalogIds: List<String> = listOf("urn:test:catalog:1.0.0")
            override val supportedComponentNames: Set<String> = emptySet()

            @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
        }

    private fun regexCall(pattern: String) = buildJsonObject {
        put("@call", "regex")
        put(
            "args",
            buildJsonObject {
                put("value", "a")
                put("pattern", pattern)
            },
        )
    }

    private fun scopeWith(burst: Int, surface: String): Pair<SurfaceHost, RenderScope> {
        val host = SurfaceHost()
        host.regexBudget = RegexStepBudget(burst = burst, stepsPerSecond = 1, clock = FrozenClock())
        val state = SurfaceState(surface, "urn:test:catalog:1.0.0", host = host)
        return host to RenderScope(state, renderer)
    }

    @Test
    fun aRememberedRegexCallResolvesAfterTheBudgetIsSpent() {
        val (host, scope) = scopeWith(1_000_000, "memo-s-1746")
        val call = regexCall("^p1746b\$")
        val other = regexCall("^p1746c\$")
        val expected = buildJsonObject { put("valid", false) }
        assertEquals(expected, scope.resolveValue(call))
        host.regexBudget.spend(Int.MAX_VALUE)
        assertEquals(expected, scope.resolveValue(call))
        // Control: a call never made before fails closed on the spent budget.
        assertEquals(null, scope.resolveValue(other))
    }
}

package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CallRendererFunction
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.FunctionInvocation
import dev.fediim.anysdui.protocol.FunctionResult
import dev.fediim.anysdui.protocol.RendererFunctionResponse
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.RegexStepBudget
import dev.fediim.anysdui.validation.RegisteredFunction
import dev.fediim.anysdui.validation.SafeRegex
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** The per-surface regex step budget: a token bucket that only time refills. */
class RegexBudgetWiringTest {

    private val renderer =
        object : CatalogRenderer {
            override val catalogId: String = "urn:test:catalog:1.0.0"
            override val supportedCatalogIds: List<String> = listOf("urn:test:catalog:1.0.0")
            override val supportedComponentNames: Set<String> = setOf("TextField")

            override fun canRender(componentName: String): Boolean = true

            @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
        }

    private fun regexCall() = buildJsonObject {
        put("@call", "regex")
        put(
            "args",
            buildJsonObject {
                put("value", buildJsonObject { put("@path", "/form/code") })
                put("pattern", "^[0-9]+$")
            },
        )
    }

    private fun nodeWith(condition: kotlinx.serialization.json.JsonObject) =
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
                                    put("condition", condition)
                                    put("message", "Invalid")
                                }
                            )
                        },
                    )
                },
        )

    private val node = nodeWith(regexCall())

    private val notRegexNode =
        nodeWith(
            buildJsonObject {
                put("@call", "not")
                put("args", buildJsonObject { put("value", regexCall()) })
            }
        )

    private class FakeClock : kotlin.time.TimeSource {
        var nowMillis = 0L

        override fun markNow(): kotlin.time.TimeMark {
            val at = nowMillis
            return object : kotlin.time.TimeMark {
                override fun elapsedNow() = (nowMillis - at).milliseconds
            }
        }
    }

    @Test
    fun testASpentBudgetFailsTheCheckClosedAndOnlyTimeRefillsIt() {
        val clock = FakeClock()
        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        state.regexBudget =
            RegexStepBudget(burst = 1 shl 20, stepsPerSecond = 1 shl 20, clock = clock)
        val scope = RenderScope(state, renderer)
        state.dataModel["/form/code"] = JsonPrimitive("123")
        assertFalse(scope.isNodeError(node))

        assertSame(scope.regexBudget, scope.regexBudget)
        scope.regexBudget.spend(Int.MAX_VALUE)
        assertTrue(scope.isNodeError(node), "a spent budget fails the check closed")

        // A stream of data writes, which an agent controls, refills nothing.
        repeat(200) { state.dataModel["/form/code"] = JsonPrimitive("${it}1") }
        assertEquals(0, scope.regexBudget.available())
        assertTrue(scope.isNodeError(node))

        clock.nowMillis += 1000
        assertFalse(scope.isNodeError(node))
    }

    @Test
    fun testNotOfRegexFailsClosedWhenTheBudgetIsSpent() {
        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        state.regexBudget =
            RegexStepBudget(burst = 1 shl 20, stepsPerSecond = 1 shl 20, clock = FakeClock())
        val scope = RenderScope(state, renderer)
        state.dataModel["/form/code"] = JsonPrimitive("abc")
        // abc is not digits, so regex is valid:false and not(...) passes.
        assertFalse(scope.isNodeError(notRegexNode))
        scope.regexBudget.spend(Int.MAX_VALUE)
        assertTrue(scope.isNodeError(notRegexNode), "not(regex) must not pass on a spent budget")
    }

    // #1575: one bucket per host. Deleting and creating a surface buys no new burst, and many
    // surfaces together spend at most one bucket.
    @Test
    fun testASurfaceHostSharesOneBucketAcrossItsSurfaces() {
        val clock = FakeClock()
        val host =
            SurfaceHost(validationMode = ValidationMode.LENIENT, limits = SurfaceHostLimits())
        host.regexBudget =
            RegexStepBudget(burst = 1 shl 20, stepsPerSecond = 1 shl 20, clock = clock)
        fun create(id: String) =
            host.apply(CreateSurface(surfaceId = id, catalogId = "urn:anysdui:sample:1.0.0"))

        create("surf_1")
        val first = host.getSurface("surf_1")!!
        assertSame(host.regexBudget, first.regexBudget)
        first.regexBudget.spend(Int.MAX_VALUE)

        host.apply(DeleteSurface(surfaceId = "surf_1"))
        create("surf_1")
        val again = host.getSurface("surf_1")!!
        assertEquals(0, again.regexBudget.available(), "delete and create refills nothing")

        clock.nowMillis += 1000
        var taken = 0L
        for (i in 0 until 16) {
            create("many_$i")
            val budget = host.getSurface("many_$i")!!.regexBudget
            val available = budget.available()
            taken += available
            budget.spend(available)
        }
        assertEquals((1 shl 20).toLong(), taken, "16 surfaces together spend one bucket")
    }

    @Test
    fun testASurfaceWithoutAHostHasABucketOfItsOwn() {
        val a = SurfaceState(surfaceId = "a", catalogId = "urn:test:catalog:1.0.0")
        val b = SurfaceState(surfaceId = "b", catalogId = "urn:test:catalog:1.0.0")
        a.regexBudget = RegexStepBudget(burst = 100, stepsPerSecond = 1, clock = FakeClock())
        a.regexBudget.spend(Int.MAX_VALUE)
        assertEquals(0, a.regexBudget.available())
        assertTrue(b.regexBudget.available() > 0)
    }

    // #1592: a `callRendererFunction` evaluates its arguments against the host's bucket, with or
    // without a surfaceId.
    private val hostScope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())

    @AfterTest
    fun cancelHostScope() {
        hostScope.cancel()
    }

    private fun hostCall(surfaceId: String?): Pair<RegexStepBudget, FunctionResult> {
        val sent = mutableListOf<A2uiMessage>()
        val transport =
            object : SduiTransport {
                override val incoming: Flow<A2uiMessage> = emptyFlow()

                override fun send(message: A2uiMessage) {
                    sent.add(message)
                }
            }
        val registry =
            FunctionRegistry<SurfaceHost>().apply {
                register(RegisteredFunction("ping", handler = { _, _ -> JsonPrimitive("done") }))
            }
        val host =
            SurfaceHost(
                validationMode = ValidationMode.LENIENT,
                limits = SurfaceHostLimits(),
                transport = transport,
                functionRegistry = registry,
                coroutineScope = hostScope,
            )
        val bucket = RegexStepBudget(burst = 1 shl 20, stepsPerSecond = 1, clock = FakeClock())
        host.regexBudget = bucket
        host.apply(CreateSurface("s", sendDataModel = true))
        val args = buildJsonObject {
            put(
                "url",
                buildJsonObject {
                    put("@call", "regex")
                    put(
                        "args",
                        buildJsonObject {
                            put("value", "abc")
                            put("pattern", "b")
                        },
                    )
                },
            )
        }
        host.apply(
            CallRendererFunction(
                "f1",
                FunctionInvocation("ping", "urn:test:catalog:1.0.0", args),
                surfaceId,
            )
        )
        return bucket to sent.filterIsInstance<RendererFunctionResponse>().single().result
    }

    @Test
    fun testACallWithoutASurfaceIdChargesTheHostBucket() {
        val (bucket, result) = hostCall(null)
        assertEquals(FunctionResult.Value(JsonPrimitive("done")), result)
        assertTrue(bucket.available() < (1 shl 20), "the host bucket paid for the regex")
    }

    @Test
    fun testACallWithASurfaceIdChargesTheHostBucket() {
        val (bucket, result) = hostCall("s")
        assertEquals(FunctionResult.Value(JsonPrimitive("done")), result)
        assertTrue(bucket.available() < (1 shl 20), "the host bucket paid for the regex")
    }

    // #1592: an over-cap value is answered valid:false before any budget check.
    @Test
    fun testAnOverCapValueIsFalseEvenOnASpentBudget() {
        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        state.regexBudget =
            RegexStepBudget(burst = 1 shl 20, stepsPerSecond = 1 shl 20, clock = FakeClock())
        val scope = RenderScope(state, renderer)
        state.dataModel["/form/code"] = JsonPrimitive("1".repeat(5000))
        scope.regexBudget.spend(Int.MAX_VALUE)
        assertTrue(scope.isNodeError(node), "valid:false, so the check fails by its own result")
        assertTrue(scope.isNodeError(notRegexNode).not(), "not(regex) passes: false, not a failure")
    }

    // --- #1577: ingress leaf `pattern` tests draw on the host's bucket

    private fun leafCatalog(patterns: List<String>): CatalogValidator {
        val defs =
            patterns.indices.joinToString(",") {
                """"L$it": {"type": "string", "pattern": ${JsonPrimitive(patterns[it])}}"""
            }
        val props = patterns.indices.joinToString(",") { """"p$it": {"§ref": "#/§defs/L$it"}""" }
        return CatalogValidator.fromJsonObject(
            Json.parseToJsonElement(
                    """{"catalogId": "c", "components": {"Box": {"type": "object",
                        "properties": {"id": {"type": "string"}, "component": {"const": "Box"}, $props},
                        "required": ["id", "component"]}}, "§defs": {$defs}}"""
                        .replace('§', '$')
                )
                .jsonObject
        )
    }

    private fun box(values: Map<String, String>) = buildJsonObject {
        put("id", "root")
        put("component", "Box")
        values.forEach { (name, value) -> put(name, value) }
    }

    private val guardPolicy = ModelSourcePolicy(allowedOrigins = setOf("models.example.com"))

    private fun bucket(burst: Int = 1 shl 20) =
        RegexStepBudget(burst = burst, stepsPerSecond = 1, clock = FakeClock())

    private fun leafErrors(host: SurfaceHost) =
        host.emittedErrors.filter { "does not match its catalog definition" in it.toString() }

    // Patterns below are unique to this test, so the process-wide pattern cache misses.
    private val uniquePatterns =
        listOf("^t11-alpha-[0-9]+$", "^t11-beta-[0-9]+$", "^t11-gamma-[0-9]+$")
    private val uniqueValues =
        mapOf("p0" to "t11-alpha-1", "p1" to "t11-beta-22", "p2" to "t11-gamma-333")

    @Test
    fun testIngressLeafPatternsSpendTheHostBucket() {
        val host =
            SurfaceHost(
                validator = leafCatalog(uniquePatterns),
                validationMode = ValidationMode.STRICT,
            )
        host.regexBudget = bucket()
        host.apply(CreateSurface("s", catalogId = "c", components = listOf(box(uniqueValues))))
        assertEquals(emptyList(), host.emittedErrors.toList())
        val spent = (1 shl 20) - host.regexBudget.available()
        val analysis = uniquePatterns.sumOf { SafeRegex.analysisSteps(it) }
        val scan = uniqueValues.values.sumOf { it.length }
        // The analyses and scans are spent as charged; each run adds the steps it took.
        assertTrue(spent > analysis + scan, "spent $spent, analysis+scan ${analysis + scan}")
        assertTrue(spent < analysis + scan + 3 * 10_000, "spent $spent")
    }

    @Test
    fun testASpentBucketRefusesAnIngressLeafPatternButNotAnotherProperty() {
        val host =
            SurfaceHost(
                validator = leafCatalog(uniquePatterns),
                validationMode = ValidationMode.STRICT,
            )
        host.regexBudget = bucket()
        host.regexBudget.spend(Int.MAX_VALUE)
        host.apply(CreateSurface("s", catalogId = "c", components = listOf(box(uniqueValues))))
        assertEquals(3, leafErrors(host).size, "${host.emittedErrors.toList()}")
        assertNull(host.surfaces["s"])
        host.apply(CreateSurface("t", catalogId = "c", components = listOf(box(emptyMap()))))
        assertNotNull(host.surfaces["t"], "${host.emittedErrors.toList()}")
    }

    private fun worstPattern(): String {
        var low = 1
        var high = SafeRegex.MAX_PROGRAM_WEIGHT
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (SafeRegex.compile("(?:[ab]?){$middle}c") is SafeRegex.Verdict.Accepted) low = middle
            else high = middle - 1
        }
        return "(?:[ab]?){$low}c"
    }

    @Test
    fun testAMessageChargingMoreThanItsAllowanceFailsClosedAtTheAllowance() {
        val pattern = worstPattern()
        val names = (0 until 200).map { "p$it" }
        val host =
            SurfaceHost(
                validator = leafCatalog(names.map { pattern }),
                validationMode = ValidationMode.STRICT,
            )
        host.regexBudget = bucket(burst = 1 shl 26)
        host.apply(
            CreateSurface(
                "s",
                catalogId = "c",
                components = listOf(box(names.associateWith { "abababababababababab" + "c" })),
            )
        )
        assertTrue(leafErrors(host).isNotEmpty(), "past 2^25 steps the properties fail closed")
        assertTrue(host.regexBudget.available() >= 1 shl 25, "${host.regexBudget.available()}")
    }

    private fun drawsOn(host: SurfaceHost, update: Boolean) {
        host.regexBudget = bucket()
        val message =
            if (update) UpdateComponents("s", listOf(box(uniqueValues)))
            else CreateSurface("s", catalogId = "c", components = listOf(box(uniqueValues)))
        if (update) host.apply(CreateSurface("s", catalogId = "c"))
        host.apply(message)
        assertEquals(emptyList(), host.emittedErrors.toList())
        assertTrue(host.regexBudget.available() < (1 shl 20), "the bucket paid for the patterns")
    }

    @Test
    fun testTheSameDrawHoldsBehindModelSourceGuardsAndOnUpdateComponents() {
        val validator = leafCatalog(uniquePatterns.map { it + "x?" })
        drawsOn(SurfaceHost(validator = validator, validationMode = ValidationMode.STRICT), false)
        val guard = ModelSourceGuard(validator, guardPolicy)
        drawsOn(SurfaceHost(validator = guard, validationMode = ValidationMode.STRICT), false)
        drawsOn(
            SurfaceHost(
                validator = ModelSourceGuard(guard, guardPolicy),
                validationMode = ValidationMode.STRICT,
            ),
            false,
        )
        drawsOn(SurfaceHost(validator = validator, validationMode = ValidationMode.STRICT), true)
    }
}

package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.protocol.AgentFunctionResponse
import dev.fediim.anysdui.protocol.CallAgentFunction
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.FunctionInvocation
import dev.fediim.anysdui.protocol.FunctionResult
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.CheckResult
import dev.fediim.anysdui.validation.CheckSeverity
import dev.fediim.anysdui.validation.ChecksEvaluator
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.CompositeCatalogValidator
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.SduiValidator
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * UI function calls routed to the agent (RFC-0004 A.4, A.5): a function the renderer does not
 * implement, declared by the held catalog and not `agentOnly`, becomes one `callAgentFunction`;
 * everything else stays local.
 */
class AgentFunctionRoutingTest {

    private class RecordingTransport : SduiTransport {
        val sent = mutableListOf<A2uiMessage>()
        override val incoming: Flow<A2uiMessage> = emptyFlow()

        override fun send(message: A2uiMessage) {
            sent.add(message)
        }
    }

    private val main = "urn:test:route:1.0.0"
    private val other = "urn:test:route-other:1.0.0"

    private fun declared(name: String, returnType: String, allowedCallers: String? = null) =
        """"$name": { "returnType": "$returnType"${allowedCallers?.let { """, "allowedCallers": "$it"""" } ?: ""}, "properties": { "@call": { "const": "$name" }, "args": { "type": "object" } } }"""

    private fun catalog(catalogId: String, vararg functions: String) =
        CatalogValidator.fromJsonString(
            """{ "catalogId": "$catalogId", "components": { "Label": { "type": "object", "properties": {}, "required": [] } }, "functions": { ${functions.joinToString(", ")} } }"""
        )

    private val validator =
        CompositeCatalogValidator.of(
            catalog(
                main,
                declared("lookup", "string"),
                declared("isOpen", "boolean"),
                declared("track", "void"),
                declared("secret", "string", "agentOnly"),
                declared("required", "boolean"),
                declared("openUrl", "void"),
                declared("setThemeMode", "void"),
                declared("not", "boolean"),
                declared("formatString", "string"),
            ),
            catalog(other, declared("isOpen", "boolean")),
        )

    private val renderer =
        object : CatalogRenderer {
            override val catalogId: String = main
            override val supportedCatalogIds: List<String> = listOf(main, other)
            override val supportedComponentNames: Set<String> = setOf("Label")

            override fun canRender(componentName: String): Boolean = true

            @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
        }

    private val coroutineScope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
    private val transport = RecordingTransport()
    private val opened = mutableListOf<String>()
    private val host =
        SurfaceHost(
            transport = transport,
            validator = validator,
            functionRegistry = FunctionRegistry.default(urlOpener = { opened += it }),
            coroutineScope = coroutineScope,
        )
    private val diagnostics = mutableListOf<String>()
    private val originalHandler = SduiDiagnostics.handler

    init {
        SduiDiagnostics.handler = { diagnostics.add(it) }
    }

    @AfterTest
    fun tearDown() {
        SduiDiagnostics.handler = originalHandler
        coroutineScope.cancel()
    }

    /** A scope over a fresh surface `main` of [onHost], with `/q` set to "a". */
    private fun scope(onHost: SurfaceHost = host, catalogId: String = main): RenderScope {
        onHost.apply(CreateSurface("main", catalogId))
        onHost.apply(UpdateDataModel("main", "/q", JsonPrimitive("a")))
        return RenderScope(
            assertNotNull(onHost.surfaces["main"], "the surface should exist"),
            renderer,
        )
    }

    private fun setQ(value: String) =
        host.apply(UpdateDataModel("main", "/q", JsonPrimitive(value)))

    private fun path(path: String) = buildJsonObject { put("@path", path) }

    private fun call(
        name: String,
        vararg args: Pair<String, JsonElement>,
        catalogId: String? = null,
    ) = buildJsonObject {
        put("@call", name)
        put("args", JsonObject(args.toMap()))
        if (catalogId != null) put("catalogId", catalogId)
    }

    private fun label(id: String, vararg props: Pair<String, JsonElement>) =
        ComponentNode(id, "Label", JsonObject(props.toMap()))

    private fun lookupLabel(id: String = "l", q: JsonElement = path("/q")) =
        label(id, "text" to call("lookup", "q" to q))

    private fun calls() = transport.sent.filterIsInstance<CallAgentFunction>()

    private fun answer(call: CallAgentFunction, result: FunctionResult) =
        host.apply(AgentFunctionResponse(call.functionCallId, result))

    private fun value(text: String) = FunctionResult.Value(JsonPrimitive(text))

    private fun q(value: String) = buildJsonObject { put("q", value) }

    private val failure = FunctionResult.Failure("AGENT_BUSY", "try later")

    @Test
    fun testABoundAgentFunctionIsCalledOnceAndResolvesToItsAnswer() {
        val scope = scope()
        val label = lookupLabel()

        assertNull(scope.string(label, "text"))
        assertEquals(FunctionInvocation("lookup", main, q("a")), calls().single().callFunction)
        assertEquals("main", calls().single().surfaceId)

        assertNull(scope.string(label, "text"))
        assertEquals(1, calls().size, "a pending call is not repeated")

        answer(calls().single(), value("A"))
        assertEquals("A", scope.string(label, "text"))
        assertEquals("A", scope.string(label, "text"))
        assertEquals(1, calls().size, "an answered call is not repeated")
        assertTrue(diagnostics.isEmpty(), "Got $diagnostics")
    }

    @Test
    fun testThePreviousAnswerShowsWhileACallWithChangedArgumentsIsPending() {
        val scope = scope()
        val label = lookupLabel()
        scope.string(label, "text")
        answer(calls().single(), value("A"))

        setQ("b")
        assertEquals("A", scope.string(label, "text"))
        assertEquals(q("b"), calls()[1].callFunction.args)

        setQ("c")
        assertEquals("A", scope.string(label, "text"))
        assertEquals(q("c"), calls()[2].callFunction.args)

        answer(calls()[1], value("B"))
        assertEquals("A", scope.string(label, "text"), "the answer to a superseded call is dropped")

        answer(calls()[2], value("C"))
        assertEquals("C", scope.string(label, "text"))
        assertEquals(3, calls().size)
    }

    @Test
    fun testAFailedCallResolvesToNullAndIsNotRetried() {
        val scope = scope()
        val label = lookupLabel()
        scope.string(label, "text")
        answer(calls().single(), value("A"))
        setQ("b")
        scope.string(label, "text")

        answer(calls()[1], failure)

        repeat(3) { assertNull(scope.string(label, "text")) }
        assertEquals(2, calls().size)
    }

    @Test
    fun testACallPastThePendingCapResolvesToNullAndIsNotRetried() {
        val scope = scope()
        val labels = (0..16).map { lookupLabel("l$it", JsonPrimitive("k$it")) }

        for (label in labels.take(16)) assertNull(scope.string(label, "text"))
        assertEquals(16, calls().size)

        assertNull(scope.string(labels[16], "text"))
        assertEquals(16, calls().size, "the 17th pending call is refused, not sent")

        for (call in calls()) answer(call, value("ok"))
        assertEquals("ok", scope.string(labels[0], "text"))
        assertNull(scope.string(labels[16], "text"))
        assertEquals(16, calls().size, "a refused call is not retried")
    }

    @Test
    fun testTwoComponentsWithTheSameCallShareOneCall() {
        val scope = scope()
        val first = lookupLabel("first")
        val second = lookupLabel("second")

        assertNull(scope.string(first, "text"))
        assertNull(scope.string(second, "text"))
        assertEquals(1, calls().size)

        answer(calls().single(), value("A"))
        assertEquals("A", scope.string(first, "text"))
        assertEquals("A", scope.string(second, "text"))
    }

    @Test
    fun testARecreatedOrDeletedSurfaceForgetsItsAnswers() {
        val scope = scope()
        val label = lookupLabel()
        scope.string(label, "text")
        answer(calls().single(), value("A"))

        scope.state.apply(CreateSurface("main", main, dataModel = q("a")))
        assertNull(scope.string(label, "text"))
        assertEquals(2, calls().size)
        answer(calls()[1], value("A"))
        assertEquals("A", scope.string(label, "text"))

        // A literal argument: the delete also empties the data model, which alone would change a
        // bound argument.
        val constant = lookupLabel(q = JsonPrimitive("k"))
        scope.string(constant, "text")
        answer(calls()[2], value("K"))
        assertEquals("K", scope.string(constant, "text"))

        host.apply(DeleteSurface("main"))
        assertNull(scope.string(constant, "text"))
        assertEquals(3, calls().size, "a deleted surface sends nothing")
    }

    private fun lookup(q: String) = FunctionInvocation("lookup", null, q(q))

    private val answeredA: (FunctionInvocation) -> Deferred<FunctionResult> = {
        CompletableDeferred(value("A"))
    }

    private val notStarted: (FunctionInvocation) -> Deferred<FunctionResult> = {
        error("the call must not start again")
    }

    /**
     * A site is never evicted: its reader, still composed, would create it again and call again
     * (PR #523 review 1).
     */
    @Test
    fun testAFullTableRefusesANewSiteAndKeepsTheOthers() {
        val values = AgentCallValues(maxSites = 2)
        val one = CompletableDeferred<FunctionResult>()
        assertNull(values.read("one", lookup("a")) { one })
        assertEquals(JsonPrimitive("A"), values.read("two", lookup("a"), start = answeredA))

        repeat(2) { assertNull(values.read("three", lookup("a"), start = notStarted)) }
        assertEquals(1, diagnostics.size, "the first refusal is reported, once: $diagnostics")

        one.complete(value("ONE"))
        assertEquals(JsonPrimitive("ONE"), values.read("one", lookup("a"), start = notStarted))
        assertEquals(JsonPrimitive("A"), values.read("two", lookup("a"), start = notStarted))

        values.clear()
        assertEquals(JsonPrimitive("A"), values.read("three", lookup("a"), start = answeredA))
        assertEquals(JsonPrimitive("A"), values.read("four", lookup("a"), start = answeredA))
        assertNull(values.read("five", lookup("a"), start = notStarted))
        assertEquals(2, diagnostics.size, "a table that fills again reports again: $diagnostics")
    }

    /**
     * #524: a site is freed when the last reader that claimed it is released; one created with no
     * reader is kept.
     */
    @Test
    fun testASiteIsFreedWhenItsLastReaderIsReleased() {
        val values = AgentCallValues(maxSites = 2)
        val first = Any()
        val second = Any()
        val a = JsonPrimitive("A")
        assertEquals(a, values.read("shared", lookup("a"), first, start = answeredA))
        assertEquals(a, values.read("shared", lookup("a"), second, start = notStarted))
        assertEquals(a, values.read("bare", lookup("a"), start = answeredA))
        assertNull(
            values.read("third", lookup("a"), first, start = notStarted),
            "the table is full",
        )

        values.release(first)
        assertEquals(
            a,
            values.read("shared", lookup("a"), second, start = notStarted),
            "another reader still claims the site",
        )
        assertNull(
            values.read("third", lookup("a"), second, start = notStarted),
            "so the table is still full",
        )

        assertEquals(a, values.read("bare", lookup("a"), second, start = notStarted))
        values.release(second)
        assertEquals(
            a,
            values.read("third", lookup("a"), first, start = answeredA),
            "the freed site's place is taken",
        )
        assertEquals(
            a,
            values.read("bare", lookup("a"), start = notStarted),
            "a site created with no reader outlives a reader that claimed it later",
        )
        assertNull(
            values.read("shared", lookup("a"), second, start = notStarted),
            "the freed site is gone, and the table is full again",
        )
    }

    /**
     * #524: an answer in flight when its site is freed reaches nothing, and a read with no reader
     * does not keep a reader's site.
     */
    @Test
    fun testAnAnswerInFlightForAFreedSiteIsDropped() {
        val values = AgentCallValues()
        val reader = Any()
        val pending = CompletableDeferred<FunctionResult>()
        assertNull(values.read("site", lookup("a"), reader) { pending })
        assertNull(values.read("site", lookup("a"), start = notStarted))

        values.release(reader)
        pending.complete(value("LATE"))

        var started = 0
        assertEquals(
            JsonPrimitive("A"),
            values.read("site", lookup("a"), Any()) {
                started++
                CompletableDeferred(value("A"))
            },
        )
        assertEquals(
            1,
            started,
            "the site was freed, so the next reader calls again and does not see the late answer",
        )
    }

    /**
     * #524: the reader of a pass that is discarded, like one that leaves the composition, gives its
     * sites back.
     */
    @Test
    fun testAReaderThatIsAbandonedOrForgottenGivesItsSitesBack() {
        for (end in listOf<(AgentCallReader) -> Unit>({ it.onAbandoned() }, { it.onForgotten() })) {
            val values = AgentCallValues(maxSites = 1)
            val reader = AgentCallReader(values)
            assertEquals(
                JsonPrimitive("A"),
                values.read("site", lookup("a"), reader, start = answeredA),
            )
            assertNull(
                values.read("other", lookup("a"), Any(), start = notStarted),
                "the table is full",
            )

            end(reader)

            assertEquals(
                JsonPrimitive("A"),
                values.read("other", lookup("a"), Any(), start = answeredA),
            )
        }
    }

    /**
     * A composition pass that is thrown away must not take the answer, or the call's bookkeeping,
     * with it.
     */
    @Test
    fun testAnAnswerThatLandsInADiscardedSnapshotIsKept() {
        val values = AgentCallValues()
        val pending = CompletableDeferred<FunctionResult>()

        val discarded = Snapshot.takeMutableSnapshot()
        try {
            discarded.enter {
                values.read("site", lookup("a")) { pending }
                pending.complete(value("A"))
            }
            assertFalse(
                discarded.hasPendingChanges(),
                "the answer is announced in the global snapshot, not in the pass",
            )
        } finally {
            discarded.dispose()
        }

        assertEquals(JsonPrimitive("A"), values.read("site", lookup("a"), start = notStarted))
    }

    /**
     * A site first read by a click handler, or by another composition, while a pass is under way.
     */
    @Test
    fun testASnapshotOlderThanTheSiteCanReadIt() {
        val values = AgentCallValues()

        val older = Snapshot.takeMutableSnapshot()
        try {
            assertEquals(JsonPrimitive("A"), values.read("site", lookup("a"), start = answeredA))
            assertEquals(
                JsonPrimitive("A"),
                older.enter { values.read("site", lookup("a"), start = notStarted) },
            )
        } finally {
            older.dispose()
        }
    }

    /**
     * A check reads with `keepPrevious = false`: every read of the pass that starts the new call
     * has no value.
     */
    @Test
    fun testAPendingCallHasNoValueForAReaderThatDoesNotKeepThePreviousAnswer() {
        val values = AgentCallValues()
        values.read("site", lookup("a"), keepPrevious = false, start = answeredA)
        assertEquals(
            JsonPrimitive("A"),
            values.read("site", lookup("a"), keepPrevious = false, start = notStarted),
        )
        val pending = CompletableDeferred<FunctionResult>()

        val pass = Snapshot.takeMutableSnapshot()
        try {
            pass.enter {
                assertNull(values.read("site", lookup("b"), keepPrevious = false) { pending })
                assertNull(
                    values.read("site", lookup("b"), keepPrevious = false, start = notStarted)
                )
                assertEquals(
                    JsonPrimitive("A"),
                    values.read("site", lookup("b"), start = notStarted),
                )

                pending.complete(value("B"))
                assertEquals(
                    JsonPrimitive("B"),
                    values.read("site", lookup("b"), keepPrevious = false, start = notStarted),
                )
            }
        } finally {
            pass.dispose()
        }
    }

    /**
     * An answer given inside `start` (a refusal at the cap) is returned by that read, so it
     * recomposes nobody.
     */
    @Test
    fun testOnlyAnAnswerAfterTheReadIsAnnouncedToTheReaders() {
        val values = AgentCallValues()
        var announced = 0
        val observer = Snapshot.registerGlobalWriteObserver { announced++ }
        try {
            assertEquals(JsonPrimitive("A"), values.read("site", lookup("a"), start = answeredA))
            assertEquals(0, announced)

            val later = CompletableDeferred<FunctionResult>()
            values.read("site", lookup("b")) { later }
            later.complete(value("B"))
            assertEquals(1, announced)

            val superseded = CompletableDeferred<FunctionResult>()
            values.read("site", lookup("c")) { superseded }
            values.read("site", lookup("d")) { CompletableDeferred() }
            superseded.complete(value("C"))
            assertEquals(1, announced, "a superseded answer is dropped silently")
        } finally {
            observer.dispose()
        }
    }

    @Test
    fun testACallThatCannotBeStartedCountsAsFailed() {
        val values = AgentCallValues()
        values.read("site", lookup("a"), start = answeredA)

        assertFailsWith<IllegalStateException> {
            values.read("site", lookup("b")) { error("the transport is closed") }
        }

        assertNull(
            values.read("site", lookup("b"), start = notStarted),
            "not the previous answer, and not pending for good",
        )
    }

    /**
     * List items share one call object: without the scope in the site, they would restart each
     * other's call forever.
     */
    @Test
    fun testEachTemplateItemHasItsOwnCall() {
        val state = scope().state
        host.apply(UpdateDataModel("main", "/items", JsonArray(listOf(q("a0"), q("a1")))))
        val byPath = lookupLabel(q = path("q"))
        val byIndex = lookupLabel(q = path("@index"))
        val items = listOf(0, 1).map { RenderScope(state, renderer, pathPrefix = "/items/$it") }
        val indexed = listOf(0, 1).map { RenderScope(state, renderer, index = it) }

        repeat(2) {
            items.forEach { assertNull(it.string(byPath, "text")) }
            indexed.forEach { assertNull(it.string(byIndex, "text")) }
        }
        assertEquals(
            listOf(
                q("a0"),
                q("a1"),
                buildJsonObject { put("q", 0) },
                buildJsonObject { put("q", 1) },
            ),
            calls().map { it.callFunction.args },
        )

        calls().forEachIndexed { number, call -> answer(call, value("A$number")) }
        assertEquals(listOf("A0", "A1"), items.map { it.string(byPath, "text") })
        assertEquals(listOf("A2", "A3"), indexed.map { it.string(byIndex, "text") })
        assertEquals(4, calls().size)
    }

    private fun checked(condition: JsonObject) =
        label(
            "l",
            "@checks" to
                JsonArray(
                    listOf(
                        buildJsonObject {
                            put("condition", condition)
                            put("message", "Closed")
                        }
                    )
                ),
        )

    @Test
    fun testACheckOnAnAgentFunctionPassesOnlyOnAnAnswerOfTrue() {
        val scope = scope()
        val node = checked(call("isOpen", "q" to path("/q")))

        assertEquals(emptyList(), scope.evaluateChecks(node), "a pending check passes")
        assertEquals(FunctionInvocation("isOpen", main, q("a")), calls().single().callFunction)

        answer(calls()[0], FunctionResult.Value(JsonPrimitive(true)))
        assertEquals(emptyList(), scope.evaluateChecks(node))

        setQ("b")
        repeat(2) {
            assertEquals(
                emptyList(),
                scope.evaluateChecks(node),
                "pending again: the check waits, and the answer to other arguments is not read",
            )
        }
        answer(calls()[1], FunctionResult.Value(JsonPrimitive(true)))
        assertEquals(emptyList(), scope.evaluateChecks(node))

        setQ("c")
        scope.evaluateChecks(node)
        answer(calls()[2], FunctionResult.Value(JsonPrimitive("true")))
        assertEquals(
            listOf("Closed"),
            scope.evaluateChecks(node),
            "the string \"true\" is not a pass",
        )

        setQ("d")
        scope.evaluateChecks(node)
        answer(calls()[3], FunctionResult.Value(JsonPrimitive(false)))
        assertEquals(listOf("Closed"), scope.evaluateChecks(node))

        setQ("e")
        scope.evaluateChecks(node)
        answer(calls()[4], failure)
        assertEquals(listOf("Closed"), scope.evaluateChecks(node))

        setQ("f")
        scope.evaluateChecks(node)
        answer(calls()[5], FunctionResult.Value(JsonNull))
        assertEquals(
            listOf("Closed"),
            scope.evaluateChecks(node),
            "an answer of null is not a pass",
        )
        assertEquals(6, calls().size)
    }

    /**
     * #336: an object answer is read as a ValidationResult, so it passes or fails by its boolean
     * `valid`.
     */
    @Test
    fun testACheckOnAnAgentFunctionReadsAnObjectAnswerAsAValidationResult() {
        val scope = scope()
        val node = checked(call("isOpen", "q" to path("/q")))

        scope.evaluateChecks(node)
        answer(calls()[0], FunctionResult.Value(buildJsonObject { put("valid", true) }))
        assertEquals(emptyList(), scope.checkResults(node))

        setQ("b")
        scope.evaluateChecks(node)
        answer(
            calls()[1],
            FunctionResult.Value(
                buildJsonObject {
                    put("valid", false)
                    put("code", "SHUT")
                    put("message", "Shut today")
                }
            ),
        )
        assertEquals(
            listOf(CheckResult(false, "Closed", "SHUT", CheckSeverity.ERROR)),
            scope.checkResults(node),
            "the rule's message wins over the answer's (#1583 L5)",
        )

        setQ("c")
        scope.evaluateChecks(node)
        answer(calls()[2], FunctionResult.Value(buildJsonObject { put("open", true) }))
        assertEquals(
            listOf(CheckResult(false, "Closed")),
            scope.checkResults(node),
            "an object without a boolean valid fails closed",
        )
    }

    /**
     * The property keeps showing its previous answer while the check on the same call waits and
     * passes; both use one call.
     */
    @Test
    fun testACheckPassesWhileThePropertyWithTheSameCallShowsItsPreviousAnswer() {
        val scope = scope()
        val same = call("lookup", "q" to path("/q"))
        val node =
            label(
                "l",
                "text" to same,
                "@checks" to
                    JsonArray(
                        listOf(
                            buildJsonObject {
                                put("condition", same)
                                put("message", "Closed")
                            }
                        )
                    ),
            )
        scope.string(node, "text")
        scope.evaluateChecks(node)
        answer(calls().single(), value("A"))

        setQ("b")
        assertEquals(emptyList(), scope.evaluateChecks(node))
        assertEquals("A", scope.string(node, "text"))
        assertEquals(emptyList(), scope.evaluateChecks(node))
        assertEquals(2, calls().size)
    }

    private fun rule(vararg entries: Pair<String, JsonElement>) =
        label(
            "l",
            "@checks" to
                JsonArray(
                    listOf(JsonObject(entries.toMap() + ("message" to JsonPrimitive("Closed"))))
                ),
        )

    /**
     * A routed call nested in a check, at any depth and in every rule shape, lets the rule pass
     * while it waits and fails the rule once it failed.
     */
    @Test
    fun testACheckPassesWhileAnAgentCallNestedInItWaitsAndFailsOnceItFailed() {
        val scope = scope()
        val lookup = call("lookup", "q" to path("/q"))
        val rules =
            listOf(
                rule("condition" to call("required", "value" to lookup)),
                rule(
                    "@call" to JsonPrimitive("required"),
                    "args" to buildJsonObject { put("value", lookup) },
                ),
                // `min` is optional: with no value for it the check would pass unconstrained.
                rule(
                    "condition" to
                        call(
                            "length",
                            "value" to JsonPrimitive("abc"),
                            "min" to call("lookup", "q" to JsonPrimitive("min")),
                        )
                ),
                // `valid` passes only on boolean true, and `not` of no value is true.
                rule("valid" to lookup),
                rule("valid" to call("not", "value" to call("isOpen", "q" to path("/q")))),
            )
        fun failing() = rules.map { scope.evaluateChecks(it).isNotEmpty() }
        fun answerAll() =
            calls().takeLast(3).forEach { call ->
                answer(
                    call,
                    if (call.callFunction.call == "isOpen")
                        FunctionResult.Value(JsonPrimitive(false))
                    else if (call.callFunction.args == q("min"))
                        FunctionResult.Value(JsonPrimitive(1))
                    else FunctionResult.Value(JsonPrimitive(true)),
                )
            }

        assertEquals(List(5) { false }, failing(), "pending")
        assertEquals(3, calls().size)
        answerAll()
        assertEquals(List(5) { false }, failing(), "answered")

        setQ("b")
        assertEquals(
            List(5) { false },
            failing(),
            "pending again: the rules wait, and the previous answers are not read",
        )
        calls().takeLast(2).forEach { answer(it, failure) }
        assertEquals(listOf(true, true, false, true, true), failing(), "failed")
        assertEquals(5, calls().size)
    }

    /**
     * Security review 2 of PR #523: the evaluator turns a throw into "no value", which must not
     * pass a check.
     */
    @Test
    fun testACheckFailsWhenReadingItsAgentCallThrows() {
        val rules = { lookup: JsonObject ->
            listOf(
                rule(
                    "condition" to call("length", "value" to JsonPrimitive("abc"), "min" to lookup)
                ),
                rule("valid" to lookup),
            )
        }
        // The transport cannot send.
        val closed =
            SurfaceHost(
                transport =
                    object : SduiTransport {
                        override val incoming: Flow<A2uiMessage> = emptyFlow()

                        override fun send(message: A2uiMessage) = error("the connection is closed")
                    },
                validator = validator,
                coroutineScope = coroutineScope,
            )
        val unsent = scope(closed)
        repeat(2) { round ->
            for (rule in rules(call("lookup", "q" to path("/q")))) assertEquals(
                listOf("Closed"),
                unsent.evaluateChecks(rule),
                "round $round",
            )
        }

        // The agent nests the call's argument past the evaluator's depth limit, so the call is
        // never read.
        var deep: JsonElement = path("/q")
        repeat(60) { deep = call("not", "value" to deep) }
        val scope = scope()
        repeat(2) { round ->
            for (rule in rules(call("lookup", "q" to deep))) assertEquals(
                listOf("Closed"),
                scope.evaluateChecks(rule),
                "round $round",
            )
        }
        assertTrue(transport.sent.isEmpty(), "Got ${transport.sent}")
    }

    /**
     * Security review 3 of PR #523: a limit that stops an evaluation leaves no value, which must
     * not read as "no constraint".
     */
    @Test
    fun testACheckFailsWhenALimitStopsItsEvaluation() {
        val scope = scope()
        val tooMany = List(1001) { JsonPrimitive(true) }
        fun and(vararg more: JsonElement, first: Boolean = false) =
            call(
                "and",
                "values" to
                    JsonArray(if (first) more.toList() + tooMany else tooMany + more.toList()),
            )
        val isOpen = call("isOpen", "q" to JsonPrimitive("k"))
        val rules =
            listOf(
                // The step limit is reached before the routed call: nothing is sent.
                rule(
                    "condition" to
                        call(
                            "length",
                            "value" to JsonPrimitive("abc"),
                            "min" to and(call("lookup", "q" to path("/q"))),
                        )
                ),
                rule("valid" to and(isOpen)),
                // No routed call at all: stricter than before #421, where the missing `min` meant
                // no lower bound.
                rule(
                    "condition" to call("length", "value" to JsonPrimitive("abc"), "min" to and())
                ),
                // The limit is reached after the routed call, so its answer is thrown away.
                rule("valid" to and(isOpen, first = true)),
            )

        repeat(2) {
            for ((number, rule) in rules.withIndex()) assertEquals(
                listOf("Closed"),
                scope.evaluateChecks(rule),
                "rule $number",
            )
        }
        calls().forEach { answer(it, FunctionResult.Value(JsonPrimitive(true))) }
        for ((number, rule) in rules.withIndex()) assertEquals(
            listOf("Closed"),
            scope.evaluateChecks(rule),
            "rule $number, answered",
        )
        assertEquals(listOf("isOpen"), calls().map { it.callFunction.call })
        // Outside a check a stopped evaluation is just no value, as before, and it does not put the
        // scope in
        // check mode: a property read after it still shows its previous answer while a new call is
        // pending.
        val label = lookupLabel()
        scope.string(label, "text")
        answer(calls().last(), value("A"))
        assertNull(scope.resolveValue(and()))
        setQ("b")
        assertEquals("A", scope.string(label, "text"))
    }

    /**
     * Security review 2 of PR #523: a `path` that is not a string is not a path, so the routed-call
     * rule applies.
     */
    @Test
    fun testARoutedConditionWithAMalformedPathStillPassesOnlyOnTrue() {
        val scope = scope()
        val condition =
            JsonObject(call("isOpen", "q" to path("/q")) + ("@path" to JsonPrimitive(5)))
        val node = checked(condition)

        assertEquals(emptyList(), scope.evaluateChecks(node), "pending")
        answer(calls().single(), value("no"))
        assertEquals(
            listOf("Closed"),
            scope.evaluateChecks(node),
            "the string \"no\" is not a pass",
        )

        setQ("b")
        scope.evaluateChecks(node)
        answer(calls()[1], FunctionResult.Value(JsonPrimitive(true)))
        assertEquals(emptyList(), scope.evaluateChecks(node))
        // A malformed path with no call is no condition at all.
        assertEquals(
            listOf("Closed"),
            scope.evaluateChecks(checked(buildJsonObject { put("@path", 5) })),
        )
    }

    /** Security review 2 of PR #523: a name is a string; `5` does not name the function "5". */
    @Test
    fun testACallWhoseNameIsNotAStringIsNoCall() {
        val numeric =
            SurfaceHost(
                transport = transport,
                validator = CompositeCatalogValidator.of(catalog(main, declared("5", "boolean"))),
                coroutineScope = coroutineScope,
            )
        val scope = scope(numeric)
        val five = buildJsonObject { put("@call", 5) }

        scope.action(label("l", "onClick" to functionAction(five)), "onClick").invoke()
        assertEquals(listOf("Closed"), scope.evaluateChecks(checked(five)))
        hearRepeats()
        assertEquals(listOf("Closed"), scope.evaluateChecks(rule("@call" to JsonPrimitive(5))))
        // The shorthand does not fall through to `valid` past a name it cannot read.
        hearRepeats()
        assertEquals(
            listOf("Closed"),
            scope.evaluateChecks(rule("@call" to JsonPrimitive(5), "valid" to JsonPrimitive(true))),
        )
        assertEquals(
            4,
            diagnostics.size,
            "one diagnostic for the action and one per check: $diagnostics",
        )
        assertNull(scope.string(label("l", "text" to five), "text"))

        assertTrue(transport.sent.isEmpty(), "Got ${transport.sent}")
    }

    @Test
    fun testTheDirectCheckEntryPointsPassWhilePendingAndFailOnAFailedAgentCallToo() {
        val scope = scope()
        val node = label("l")
        val min = call("lookup", "q" to path("/q"))
        val args = buildJsonObject {
            put("value", JsonPrimitive("abc"))
            put("min", min)
        }

        assertNull(scope.resolveValue(min))
        assertEquals(true, ChecksEvaluator.evaluateFunctionCall("length", args, node, scope))
        assertEquals(
            true,
            ChecksEvaluator.evaluateCondition(
                call("length", "value" to JsonPrimitive("abc"), "min" to min),
                node,
                scope,
            ),
        )
        // One check evaluated inside another still waits with the outer one.
        assertEquals(
            true,
            scope.requiringAgentAnswers {
                ChecksEvaluator.evaluateFunctionCall("length", args, node, scope)
                false
            },
        )
        answer(calls().single(), FunctionResult.Value(JsonPrimitive(1)))
        assertEquals(true, ChecksEvaluator.evaluateFunctionCall("length", args, node, scope))

        // Outside a check the same scope resolves the call to its answer, and to the previous one
        // while pending.
        setQ("b")
        assertEquals(JsonPrimitive(1), scope.resolveValue(min))
        assertEquals(true, ChecksEvaluator.evaluateFunctionCall("length", args, node, scope))
        assertEquals(2, calls().size, "the property and the check share the call in flight")

        // A failed call fails the check, nested in another one too.
        answer(calls()[1], failure)
        assertEquals(false, ChecksEvaluator.evaluateFunctionCall("length", args, node, scope))
        assertEquals(
            false,
            scope.requiringAgentAnswers {
                ChecksEvaluator.evaluateFunctionCall("length", args, node, scope)
                true
            },
        )
    }

    @Test
    fun testARoutedCallInAnEventContextIsAwaitedAndNeverCached() {
        val scope = scope()
        val event = buildJsonObject {
            put(
                "event",
                buildJsonObject {
                    put("name", "go")
                    put(
                        "context",
                        buildJsonObject { put("found", call("lookup", "q" to path("/q"))) },
                    )
                },
            )
        }
        val click = scope.action(label("l", "onClick" to event), "onClick")

        click()
        assertEquals(1, calls().size)
        assertTrue(transport.sent.filterIsInstance<Action>().isEmpty(), "the action waits")
        answer(calls().single(), value("A"))
        click()

        val contexts = transport.sent.filterIsInstance<Action>().map { it.context["found"] }
        assertEquals(listOf(JsonPrimitive("A")), contexts)
        assertEquals(2, calls().size, "the second invocation asks again: an action reads no cache")
        answer(calls()[1], value("B"))
        assertEquals(
            listOf(JsonPrimitive("A"), JsonPrimitive("B")),
            transport.sent.filterIsInstance<Action>().map { it.context["found"] },
        )
    }

    @Test
    fun testACheckThatNamesItsOwnCatalogIsSentWithThatCatalog() {
        val scope = scope()

        scope.evaluateChecks(checked(call("isOpen", catalogId = other)))

        assertEquals(
            FunctionInvocation("isOpen", other, JsonObject(emptyMap())),
            calls().single().callFunction,
        )
    }

    /** #527: the shorthand rule's own `catalogId` is honoured, as a condition's is. */
    @Test
    fun testAShorthandCheckThatNamesItsOwnCatalogIsSentWithThatCatalog() {
        val scope = scope()

        scope.evaluateChecks(
            rule("@call" to JsonPrimitive("isOpen"), "catalogId" to JsonPrimitive(other))
        )

        assertEquals(
            FunctionInvocation("isOpen", other, JsonObject(emptyMap())),
            calls().single().callFunction,
        )
    }

    private fun functionAction(call: JsonObject) = buildJsonObject { put("functionCall", call) }

    @Test
    fun testAnActionOnAnAgentFunctionIsSentAndItsFailureIsReportedOnce() {
        val scope = scope()
        val node = label("l", "onClick" to functionAction(call("track", "q" to path("/q"))))

        scope.action(node, "onClick").invoke()

        assertEquals(FunctionInvocation("track", main, q("a")), calls().single().callFunction)
        assertTrue(diagnostics.isEmpty(), "Got $diagnostics")

        answer(calls().single(), failure)

        assertTrue(diagnostics.single().contains("AGENT_BUSY"), "Got $diagnostics")
        assertEquals(
            listOf<A2uiMessage>(
                calls().single(),
                A2uiError.FunctionCall(
                    A2uiError.EXPRESSION_ERROR,
                    "try later",
                    calls().single().functionCallId,
                ),
            ),
            transport.sent.toList(),
            "a failed action call sends its one error and nothing more",
        )
    }

    @Test
    fun testAnActionThatNamesItsOwnCatalogIsSentWithThatCatalog() {
        val scope = scope()

        scope
            .action(
                label("l", "onClick" to functionAction(call("isOpen", catalogId = other))),
                "onClick",
            )
            .invoke()

        assertEquals(
            FunctionInvocation("isOpen", other, JsonObject(emptyMap())),
            calls().single().callFunction,
        )
    }

    @Test
    fun testAnActionOnAnAgentFunctionThatSucceedsReportsNothing() {
        val scope = scope()

        scope
            .action(
                label("l", "onClick" to functionAction(call("track", "q" to path("/q")))),
                "onClick",
            )
            .invoke()
        answer(calls().single(), FunctionResult.Value(JsonPrimitive(true)))

        assertTrue(diagnostics.isEmpty(), "Got $diagnostics")
    }

    @Test
    fun testAnActionNeverRunsALocalOrAgentOnlyFunction() {
        val scope = scope()
        val url = "url" to JsonPrimitive("https://example.com")
        val nested = "q" to call("lookup", "q" to path("/q"))

        scope
            .action(
                label("l", "onClick" to functionAction(call("openUrl", url, nested))),
                "onClick",
            )
            .invoke()
        assertEquals(1, diagnostics.size, "Got $diagnostics")
        assertTrue(diagnostics.single().contains("openUrl"), "Got $diagnostics")

        fun invoke(name: String, vararg args: Pair<String, JsonElement>, on: RenderScope = scope) =
            on.action(label("l", "onClick" to functionAction(call(name, *args))), "onClick")
                .invoke()

        invoke("setThemeMode", "mode" to JsonPrimitive("dark"))
        assertEquals(2, diagnostics.size, "Got $diagnostics")

        invoke("secret", nested)
        assertEquals(3, diagnostics.size, "Got $diagnostics")

        // An expression function, and `formatString` on a host whose registry does not hold it, are
        // the renderer's own: they run in an action and say nothing.
        invoke("not")
        val emptyRegistry =
            SurfaceHost(
                transport = transport,
                validator = validator,
                functionRegistry = FunctionRegistry(),
                coroutineScope = coroutineScope,
            )
        invoke("formatString", "value" to JsonPrimitive("x"), on = scope(emptyRegistry))
        assertEquals(3, diagnostics.size, "Got $diagnostics")

        assertTrue(opened.isEmpty(), "openUrl must not run from an action")
        assertNull(assertNotNull(host.surfaces["main"]).modeOverride)
        // The refusal for a missing user activation is reported to the agent, and so is
        // each agentOnly function, with the renderer-side text; nothing else is sent.
        assertEquals<List<A2uiMessage>>(
            listOf(
                A2uiError.Surface(
                    A2uiError.EXPRESSION_ERROR,
                    "Function 'openUrl' requires a user activation; nothing ran.",
                    "main",
                ),
                refusal("setThemeMode"),
                refusal("secret"),
            ),
            transport.sent,
        )
    }

    @Test
    fun testAnActionWithoutAHostRunsNothing() {
        val scope = RenderScope(SurfaceState("main", main), renderer)

        scope.action(label("l", "onClick" to functionAction(call("track"))), "onClick").invoke()

        assertEquals(1, diagnostics.size, "Got $diagnostics")
    }

    /**
     * Installs the sink again: an evaluator diagnostic is reported once per sink, and these
     * cases repeat one message.
     */
    private fun hearRepeats() {
        SduiDiagnostics.handler = { diagnostics.add(it) }
    }

    /**
     * Asserts that reading `text` of [label] in [scope] sends nothing and is null, with [count]
     * diagnostics.
     */
    private fun assertNotRouted(
        scope: RenderScope,
        sentBy: RecordingTransport,
        label: ComponentNode,
        count: Int = 1,
    ) {
        diagnostics.clear()
        hearRepeats()
        assertNull(scope.string(label, "text"))
        assertTrue(sentBy.sent.isEmpty(), "Got ${sentBy.sent}")
        assertEquals(count, diagnostics.size, "Got $diagnostics")
    }

    @Test
    fun testAHostWithoutFunctionMetadataSendsAnUndeclaredNameToTheAgent() {
        val guard =
            ModelSourceGuard(
                delegate = null,
                policy = ModelSourcePolicy(),
                declaredCatalogIds = listOf(main),
            )
        for (validator in listOf<SduiValidator?>(null, guard, CatalogValidator(main, emptyMap()))) {
            val sentBy = RecordingTransport()
            val bare =
                SurfaceHost(
                    transport = sentBy,
                    validator = validator,
                    coroutineScope = coroutineScope,
                )

            assertNull(scope(bare).string(lookupLabel(), "text"))
            assertEquals(
                listOf(FunctionInvocation("lookup", main, q("a"))),
                sentBy.sent.filterIsInstance<CallAgentFunction>().map { it.callFunction },
                "$validator",
            )
        }
    }

    @Test
    fun testAFunctionTheNamedCatalogDoesNotDeclareIsSentToTheAgent() {
        val scope = scope()
        val routable = call("lookup", "q" to path("/q"))

        // The nested call is sent; the outer one has no value to go on.
        assertNull(scope.string(label("l", "text" to call("mystery", "q" to routable)), "text"))
        assertEquals(listOf("lookup"), calls().map { it.callFunction.call })
        // A held catalog that does not declare the name: sent, naming that catalog.
        assertNull(
            scope.string(
                label("l", "text" to call("lookup", "q" to path("/q"), catalogId = other)),
                "text",
            )
        )
        assertEquals(
            listOf(
                FunctionInvocation("lookup", main, q("a")),
                FunctionInvocation("lookup", other, q("a")),
            ),
            calls().map { it.callFunction },
        )
        // A name no held catalog has is a CatalogError, sent once and never routed (v1.0).
        assertNull(
            scope.string(
                label(
                    "l",
                    "text" to call("lookup", "q" to path("/q"), catalogId = "urn:test:unheld"),
                ),
                "text",
            )
        )
        assertEquals(
            A2uiError.Surface(
                A2uiError.CATALOG_ERROR,
                "Catalog not found: urn:test:unheld. Catalog 'urn:test:unheld' is not supported by surface 'main'.",
                "main",
            ),
            transport.sent.filterIsInstance<A2uiError>().single(),
        )
        assertEquals(2, calls().size)
    }

    @Test
    fun testANameTheRendererKnowsIsNeverRouted() {
        val scope = scope()

        // `required` is a check function: declared by the catalog, but local, so it is computed
        // here and never sent.
        diagnostics.clear()
        assertEquals(
            buildJsonObject { put("valid", true) },
            scope.resolveValue(call("required", "value" to path("/q"))),
        )
        assertTrue(transport.sent.isEmpty(), "Got ${transport.sent}")
        // A registered function is local even when the catalog declares it: in a value position
        // `openUrl` only validates its URL and has no value, and opens nothing.
        assertNull(
            scope.string(
                label(
                    "l",
                    "text" to call("openUrl", "url" to JsonPrimitive("https://example.com")),
                ),
                "text",
            )
        )
        assertTrue(transport.sent.isEmpty(), "Got ${transport.sent}")
        assertTrue(opened.isEmpty())
    }

    @Test
    fun testAnUnknownCheckWaitsForItsNestedArgumentBeforeItIsSent() {
        val scope = scope()

        val errors =
            scope.evaluateChecks(
                checked(call("mystery", "value" to call("lookup", "q" to path("/q"))))
            )

        assertEquals(emptyList(), errors, "pending")
        assertEquals(
            listOf("lookup"),
            calls().map { it.callFunction.call },
            "the nested call is sent; the outer one waits for its answer",
        )
        assertEquals(0, diagnostics.size, "Got $diagnostics")

        answer(calls().single(), value("A"))
        scope.evaluateChecks(checked(call("mystery", "value" to call("lookup", "q" to path("/q")))))
        assertEquals(
            listOf("lookup", "mystery"),
            calls().map { it.callFunction.call },
            "answered, the outer call is sent with the answer",
        )
        assertEquals(
            JsonPrimitive("A"),
            calls().last().callFunction.args["value"],
        )
    }

    private fun refusal(name: String) =
        A2uiError.Surface(
            A2uiError.EXPRESSION_ERROR,
            "Function '$name' cannot be called by renderer (allowedCallers is agentOnly).",
            "main",
        )

    /** Applies a root Label whose `text` is [text], past the host's validator. */
    private fun applyRoot(scope: RenderScope, text: JsonElement): ComponentNode {
        scope.state.apply(
            UpdateComponents(
                "main",
                listOf(
                    buildJsonObject {
                        put("id", "root")
                        put("component", "Label")
                        put("text", text)
                    }
                ),
            )
        )
        return assertNotNull(scope.state.components["root"])
    }

    @Test
    fun testAnAgentOnlyFunctionThatReachesRenderIsRefusedOnce() {
        val scope = scope()
        val root = applyRoot(scope, call("secret", "q" to call("lookup", "q" to path("/q"))))

        assertNull(scope.string(root, "text"))
        assertNull(scope.string(root, "text"))

        assertEquals(listOf<A2uiMessage>(refusal("secret")), transport.sent.toList())
    }

    @Test
    fun testAnAgentOnlyFunctionInATemplateIsRefused() {
        val scope = scope()

        val root =
            applyRoot(scope, call("formatString", "value" to JsonPrimitive("a \${secret()} b")))

        assertNull(scope.string(root, "text"))
        assertEquals(listOf<A2uiMessage>(refusal("secret")), transport.sent.toList())
    }

    @Test
    fun testAnAgentOnlyFunctionAsACheckConditionFailsTheCheckWithOneError() {
        val scope = scope()

        assertEquals(listOf("Closed"), scope.evaluateChecks(checked(call("secret"))))
        scope.evaluateChecks(checked(call("secret")))

        assertEquals(listOf<A2uiMessage>(refusal("secret")), transport.sent.toList())
    }

    @Test
    fun testARegistryAgentOnlyFunctionBoundInAPropertyIsRefused() {
        val scope = scope()

        val root = applyRoot(scope, call("setThemeMode", "mode" to JsonPrimitive("dark")))

        assertNull(scope.string(root, "text"))
        assertEquals(listOf<A2uiMessage>(refusal("setThemeMode")), transport.sent.toList())
    }

    @Test
    fun testARegistryAgentOnlyFunctionIsRefusedWhenTheCallNamesAnotherHeldCatalog() {
        val scope = scope()

        val root =
            applyRoot(
                scope,
                call("setThemeMode", "mode" to JsonPrimitive("dark"), catalogId = other),
            )

        assertNull(scope.string(root, "text"))
        assertEquals(listOf<A2uiMessage>(refusal("setThemeMode")), transport.sent.toList())
    }

    @Test
    fun testALocalFunctionTheHeldCatalogDeclaresAgentOnlyIsRefused() {
        val fdCatalog = "urn:test:route-fd:1.0.0"
        val fdTransport = RecordingTransport()
        val fdHost =
            SurfaceHost(
                transport = fdTransport,
                validator =
                    CompositeCatalogValidator.of(
                        catalog(fdCatalog, declared("formatDate", "string", "agentOnly"))
                    ),
                functionRegistry = FunctionRegistry.default(urlOpener = { opened += it }),
                coroutineScope = coroutineScope,
            )
        val scope = scope(fdHost, fdCatalog)

        val root =
            applyRoot(
                scope,
                call(
                    "formatDate",
                    "value" to JsonPrimitive("2026-09-04T12:00:00Z"),
                    "format" to JsonPrimitive("yyyy"),
                ),
            )

        assertNull(scope.string(root, "text"))
        assertEquals(listOf<A2uiMessage>(refusal("formatDate")), fdTransport.sent.toList())
    }

    @Test
    fun testARoutableFunctionStillRoutesWhenAnotherIsRefused() {
        val scope = scope()

        assertNull(scope.string(lookupLabel(), "text"))

        assertEquals(1, calls().size)
        assertTrue(transport.sent.none { it is A2uiError }, "Got ${transport.sent}")
    }

    @Test
    fun testAScopeWithoutAHostRoutesNothing() {
        val scope = RenderScope(SurfaceState("main", main), renderer)

        assertNull(scope.string(lookupLabel(), "text"))
        assertEquals(1, diagnostics.size, "Got $diagnostics")
    }

    /** #480: a readiness gate reads a routed call through `isResolved`. */
    @Test
    fun testIsResolvedWaitsForAFirstAgentAnswerAndStaysFalseAfterAFailure() {
        val scope = scope()
        val label = lookupLabel()

        assertFalse(scope.isResolved(label, "text"), "a first call not yet answered")
        answer(calls().single(), value("A"))
        assertTrue(scope.isResolved(label, "text"))

        val failing = lookupLabel("f", JsonPrimitive("z"))
        assertFalse(scope.isResolved(failing, "text"))
        answer(calls().last(), failure)
        assertFalse(scope.isResolved(failing, "text"), "a failed call has no value")

        assertFalse(
            RenderScope(SurfaceState("main", main), renderer).isResolved(lookupLabel(), "text"),
            "no host to ask",
        )
    }

    // --- #1582: one reader per binding, the settled cache, `@` names, templates, cancellation ---

    /** A scope over [scope]'s surface whose reads belong to a reader of their own. */
    private fun bindingOf(scope: RenderScope): RenderScope =
        RenderScope(
            scope.state,
            renderer,
            readerSlot = ReaderSlot(AgentCallReader(scope.state.agentCallValues)),
        )

    @Test
    fun testAnAtNameAndATemplatePartAreNeverSent() {
        val scope = scope()

        assertNull(scope.string(label("l", "text" to call("@nowhere")), "text"))
        assertEquals(
            "a  b",
            scope.string(
                label(
                    "l",
                    "text" to
                        call("formatString", "value" to JsonPrimitive("a \${mystery(x: 1)} b")),
                ),
                "text",
            ),
        )

        assertTrue(calls().isEmpty(), "Got ${transport.sent}")
        assertEquals(
            2,
            transport.sent.filterIsInstance<A2uiError.Surface>().count {
                it.code == A2uiError.EXPRESSION_ERROR
            },
            "Got ${transport.sent}",
        )
    }

    @Test
    fun testAFailedNestedArgumentBlocksTheOuterCall() {
        val scope = scope()
        val outer = label("l", "text" to call("outer", "x" to call("lookup", "q" to path("/q"))))

        assertNull(scope.string(outer, "text"))
        assertEquals(listOf("lookup"), calls().map { it.callFunction.call }, "pending")
        answer(calls().single(), failure)
        assertNull(scope.string(outer, "text"))

        assertEquals(listOf("lookup"), calls().map { it.callFunction.call }, "failed")
    }

    @Test
    fun testANewBindingAfterAFailureSendsAgainAndTheSameBindingDoesNot() {
        val scope = scope()
        val label = lookupLabel()

        assertNull(scope.string(label, "text"))
        answer(calls().single(), failure)
        assertNull(scope.string(label, "text"))
        assertEquals(1, calls().size, "the same binding does not ask again")

        assertNull(bindingOf(scope).string(label, "text"))
        assertEquals(2, calls().size, "a new binding does")
    }

    @Test
    fun testASettledAnswerIsReadFromTheCacheAndAnEvictedOrLargeOneIsNot() {
        val scope = scope()
        val label = lookupLabel()
        assertNull(scope.string(label, "text"))
        answer(calls().single(), value("A"))

        assertEquals("A", bindingOf(scope).string(label, "text"))
        assertEquals(1, calls().size, "a hit sends nothing")

        // 256 more entries push the first out; each binding leaves once answered, so the table of
        // sites is never full.
        repeat(AgentCallValues.MAX_CACHED) { n ->
            val reader = AgentCallReader(scope.state.agentCallValues)
            val binding = RenderScope(scope.state, renderer, readerSlot = ReaderSlot(reader))
            binding.string(lookupLabel("l$n", JsonPrimitive("k$n")), "text")
            answer(calls().last(), value("v$n"))
            reader.onForgotten()
        }
        assertEquals(1 + AgentCallValues.MAX_CACHED, calls().size)
        assertNull(bindingOf(scope).string(label, "text"))
        assertEquals(2 + AgentCallValues.MAX_CACHED, calls().size, "evicted: asked again")

        // An answer of more than 64 KiB reaches its site and is not kept.
        val big = lookupLabel("big", JsonPrimitive("big"))
        assertNull(bindingOf(scope).string(big, "text"))
        answer(calls().last(), value("é".repeat(40_000)))
        val before = calls().size
        assertNull(bindingOf(scope).string(big, "text"))
        assertEquals(before + 1, calls().size, "a large answer is not cached")
    }

    @Test
    fun testACancelledSiteSendsAgain() {
        val scope = scope()
        val label = lookupLabel()
        assertNull(scope.string(label, "text"))

        host.cancelSurfaceCalls("main")
        assertNull(scope.string(label, "text"))

        assertEquals(2, calls().size)
        assertTrue(transport.sent.none { it is A2uiError }, "a cancellation is not reported")
    }

    @Test
    fun testALocalNameAHeldCatalogDeclaresAgentOnlyIsRefusedBeforeItRuns() {
        val agentOnlyLocal =
            CatalogValidator.fromJsonString(
                """{ "catalogId": "urn:test:audit:1.0.0", "components": { "Label": { "type": "object", "properties": {}, "required": [] } },
                  "functions": { "required": { "returnType": "boolean", "allowedCallers": "agentOnly",
                    "properties": { "@call": { "const": "required" }, "args": { "type": "object" } } } } }"""
            )
        val guarded =
            SurfaceHost(
                transport = transport,
                validator = agentOnlyLocal,
                coroutineScope = coroutineScope,
            )
        val guardedScope = scope(guarded, "urn:test:audit:1.0.0")

        // The nested `lookup` would be routed if `required`'s arguments were resolved first.
        assertNull(
            guardedScope.string(
                label("l", "text" to call("required", "value" to call("lookup"))),
                "text",
            )
        )

        assertTrue(calls().isEmpty(), "nothing is routed: the refusal comes before the arguments")
        assertTrue(
            transport.sent.filterIsInstance<A2uiError>().single().message.contains("agentOnly"),
            "Got ${transport.sent}",
        )
    }
}

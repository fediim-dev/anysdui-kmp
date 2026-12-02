package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.AgentFunctionResponse
import dev.fediim.anysdui.protocol.CallAgentFunction
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.FunctionInvocation
import dev.fediim.anysdui.protocol.FunctionResult
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Renderer → agent function calls through [SurfaceHost.callAgentFunction] (RFC-0004 A.5). */
@OptIn(ExperimentalCoroutinesApi::class)
class AgentFunctionCallTest {

    private class RecordingTransport : SduiTransport {
        val sent = mutableListOf<A2uiMessage>()
        override val incoming: Flow<A2uiMessage> = emptyFlow()

        override fun send(message: A2uiMessage) {
            sent.add(message)
        }
    }

    private val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
    private val transport = RecordingTransport()
    private val host = SurfaceHost(transport = transport, coroutineScope = scope)

    @AfterTest
    fun tearDown() {
        scope.cancel()
    }

    private fun createSurface(surfaceId: String) =
        host.apply(CreateSurface(surfaceId, "urn:anysdui:sample:1.0.0"))

    private fun sku(value: String): JsonObject = buildJsonObject { put("sku", value) }

    private fun Deferred<FunctionResult>.completedResult(): FunctionResult {
        assertTrue(isCompleted, "the call should have completed")
        return getCompleted()
    }

    @Test
    fun testCallAgentFunctionSendsMessageAndResolvesOnValue() {
        createSurface("main")

        val result =
            host.callAgentFunction("main", "queryInventory", sku("ITEM-404"), "urn:store:1.0.0")

        val sent = assertIs<CallAgentFunction>(transport.sent.single())
        assertEquals("main", sent.surfaceId)
        assertEquals(
            FunctionInvocation("queryInventory", "urn:store:1.0.0", sku("ITEM-404")),
            sent.callFunction,
        )
        assertFalse(result.isCompleted)

        val value = buildJsonObject { put("inStock", 12) }
        host.apply(AgentFunctionResponse(sent.functionCallId, FunctionResult.Value(value)))

        assertEquals(FunctionResult.Value(value), result.completedResult())
    }

    @Test
    fun testAgentFunctionErrorResponseResolvesAsFailure() {
        createSurface("main")
        val result = host.callAgentFunction("main", "queryInventory", sku("X"), null)
        val sent = assertIs<CallAgentFunction>(transport.sent.single())

        val failure =
            FunctionResult.Failure(
                A2uiError.INVALID_FUNCTION_CALL,
                "Function not found: queryInventory",
            )
        host.apply(AgentFunctionResponse(sent.functionCallId, failure))

        assertEquals(failure, result.completedResult())
        assertTrue(host.emittedErrors.isEmpty())
    }

    @Test
    fun testResponseForUnknownFunctionCallIdIsDroppedAndLogged() {
        val diagnostics = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics.add(it) }
        try {
            host.apply(
                AgentFunctionResponse("call-201", FunctionResult.Value(JsonPrimitive("verified")))
            )
        } finally {
            SduiDiagnostics.handler = original
        }

        assertTrue(transport.sent.isEmpty(), "an unknown response is never answered")
        assertTrue(host.emittedErrors.isEmpty())
        assertTrue(diagnostics.single().contains("call-201"), "Got $diagnostics")
    }

    @Test
    fun testDeleteSurfaceFailsOnlyThatSurfacesCalls() {
        createSurface("a")
        createSurface("a_b")
        val onA = host.callAgentFunction("a", "fetch", sku("1"), null)
        val onAB = host.callAgentFunction("a_b", "fetch", sku("1"), null)

        host.apply(DeleteSurface("a"))

        val failure = assertIs<FunctionResult.Failure>(onA.completedResult())
        assertEquals(SurfaceHost.SURFACE_DELETED, failure.code)
        assertFalse(onAB.isCompleted, "a call on 'a_b' must survive deleting 'a'")
    }

    @Test
    fun testSeventeenthInFlightCallFailsWithCallLimitExceeded() {
        createSurface("main")
        val calls =
            (1..SurfaceHost.MAX_PENDING_AGENT_CALLS_PER_SURFACE).map {
                host.callAgentFunction("main", "fetch", sku("item-$it"), null)
            }
        assertTrue(calls.none { it.isCompleted })

        val extra = host.callAgentFunction("main", "fetch", sku("item-17"), null)

        val failure = assertIs<FunctionResult.Failure>(extra.completedResult())
        assertEquals(SurfaceHost.CALL_LIMIT_EXCEEDED, failure.code)
        assertEquals(
            SurfaceHost.MAX_PENDING_AGENT_CALLS_PER_SURFACE,
            transport.sent.size,
            "the refused call sends nothing",
        )
    }

    @Test
    fun testIdenticalInFlightCallsShareOneMessage() {
        createSurface("main")

        val first = host.callAgentFunction("main", "fetch", sku("1"), "urn:store:1.0.0")
        val second = host.callAgentFunction("main", "fetch", sku("1"), "urn:store:1.0.0")

        assertSame(first, second)
        val sent = assertIs<CallAgentFunction>(transport.sent.single())
        host.apply(
            AgentFunctionResponse(sent.functionCallId, FunctionResult.Value(JsonPrimitive(1)))
        )
        assertEquals(FunctionResult.Value(JsonPrimitive(1)), second.completedResult())
    }

    @Test
    fun testCallForUnknownSurfaceFailsWithSurfaceNotFound() {
        val result = host.callAgentFunction("missing", "fetch", sku("1"), null)

        val failure = assertIs<FunctionResult.Failure>(result.completedResult())
        assertEquals(SurfaceHost.SURFACE_NOT_FOUND, failure.code)
        assertTrue(transport.sent.isEmpty())
    }

    /**
     * #423: the dropped-response diagnostic cuts the agent's `functionCallId` and replaces its
     * control characters.
     */
    @Test
    fun testDroppedResponseDiagnosticBoundsTheFunctionCallId() {
        val diagnostics = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics.add(it) }
        try {
            host.apply(
                AgentFunctionResponse(
                    "id\nforged " + "x".repeat(100_000),
                    FunctionResult.Value(JsonPrimitive("v")),
                )
            )
        } finally {
            SduiDiagnostics.handler = original
        }
        val line = diagnostics.single()
        assertTrue(line.length < 200, "${line.length} characters")
        assertTrue("\n" !in line && "'id\uFFFDforged " in line && line.endsWith("…'"), line)
    }

    /**
     * #423: a call that finds its surface gone under the table's lock is refused and leaves no
     * entry.
     */
    @Test
    fun testACallWhoseSurfaceIsGoneUnderTheLockLeavesNoEntry() {
        val calls = PendingAgentCalls(scope, maxPerSurface = 16)
        val invocation = FunctionInvocation(call = "fetch", catalogId = null, args = sku("1"))
        var sent = 0

        val refused =
            calls.start("a", invocation, timeoutMs = 0, surfaceExists = { false }) { sent++ }
        val failure = assertIs<FunctionResult.Failure>(refused.completedResult())
        assertEquals(SurfaceHost.SURFACE_NOT_FOUND, failure.code)
        assertEquals(0, sent, "a refused call is not sent")
        assertEquals(0, calls.pendingCount)

        // The other order: the call sees the surface, so the sweep that follows the removal sees
        // the call.
        val started =
            calls.start("a", invocation, timeoutMs = 0, surfaceExists = { true }) { sent++ }
        assertEquals(1, calls.pendingCount)
        calls.failSurface("a", SurfaceHost.SURFACE_DELETED, "deleted")
        assertEquals(
            SurfaceHost.SURFACE_DELETED,
            assertIs<FunctionResult.Failure>(started.completedResult()).code,
        )
        assertEquals(0, calls.pendingCount)
        assertEquals(1, sent)
    }

    /**
     * #423: the host asks for the surface under that lock, so no order of a delete and a call
     * leaves an entry.
     */
    @Test
    fun testCallAfterDeleteSurfaceLeavesNoEntryAndBoundsTheId() {
        createSurface("a")
        host.callAgentFunction("a", "fetch", sku("1"), null, timeoutMs = 0)
        assertEquals(1, host.pendingAgentCallCount)
        host.apply(DeleteSurface("a"))
        assertEquals(0, host.pendingAgentCallCount)

        val late = host.callAgentFunction("a", "fetch", sku("2"), null, timeoutMs = 0)
        assertEquals(
            SurfaceHost.SURFACE_NOT_FOUND,
            assertIs<FunctionResult.Failure>(late.completedResult()).code,
        )
        assertEquals(0, host.pendingAgentCallCount)

        val long =
            assertIs<FunctionResult.Failure>(
                host
                    .callAgentFunction("s".repeat(100_000), "fetch", sku("1"), null)
                    .completedResult()
            )
        assertTrue(long.message.length < 200, "${long.message.length} characters")
    }

    /**
     * #423: a caller whose snapshot is older than the delete, as a composition's can be, still
     * finds the surface gone.
     */
    @Test
    fun testACallFromASnapshotOlderThanTheDeleteIsRefused() {
        createSurface("a")
        val older = androidx.compose.runtime.snapshots.Snapshot.takeSnapshot()
        try {
            host.apply(DeleteSurface("a"))
            val late = older.enter {
                assertTrue(
                    host.surfaces.containsKey("a"),
                    "the older snapshot still holds the surface",
                )
                host.callAgentFunction("a", "fetch", sku("1"), null, timeoutMs = 0)
            }
            assertEquals(
                SurfaceHost.SURFACE_NOT_FOUND,
                assertIs<FunctionResult.Failure>(late.completedResult()).code,
            )
        } finally {
            older.dispose()
        }
        assertEquals(0, host.pendingAgentCallCount)
        assertTrue(transport.sent.isEmpty(), "nothing is sent for a deleted surface")
    }

    /**
     * #423 part 2: the call-limit and the deleted-surface failures cut the surface id they name.
     */
    @Test
    fun testCallLimitAndDeletedSurfaceFailuresCutTheSurfaceId() {
        val longId = "s\n" + "x".repeat(100_000)
        createSurface(longId)
        val calls =
            (0 until SurfaceHost.MAX_PENDING_AGENT_CALLS_PER_SURFACE).map {
                host.callAgentFunction(longId, "fetch", sku("$it"), null, timeoutMs = 0)
            }
        val overLimit =
            assertIs<FunctionResult.Failure>(
                host
                    .callAgentFunction(longId, "fetch", sku("over"), null, timeoutMs = 0)
                    .completedResult()
            )
        assertEquals(SurfaceHost.CALL_LIMIT_EXCEEDED, overLimit.code)
        assertTrue(
            overLimit.message.length < 200 && "\n" !in overLimit.message,
            "${overLimit.message.length} characters",
        )

        host.apply(DeleteSurface(longId))
        val deleted = assertIs<FunctionResult.Failure>(calls.first().completedResult())
        assertEquals(SurfaceHost.SURFACE_DELETED, deleted.code)
        assertTrue(
            deleted.message.length < 200 && "\n" !in deleted.message,
            "${deleted.message.length} characters",
        )
    }

    /** #423 part 3: the TIMEOUT failure cuts the agent function's name. */
    @Test
    fun testTheTimeoutFailureCutsTheCallName() = runTest {
        createSurface("a")
        val failure =
            assertIs<FunctionResult.Failure>(
                host
                    .callAgentFunction(
                        "a",
                        "f\n" + "x".repeat(100_000),
                        sku("1"),
                        null,
                        timeoutMs = 1,
                    )
                    .await()
            )
        assertEquals(SurfaceHost.TIMEOUT, failure.code)
        assertTrue(failure.message.length < 200, "${failure.message.length} characters")
        assertFalse('\n' in failure.message)
    }

    // --- #1582: caller ids, NO_LISTENER, cancellation, dispose, sharing and the failure echo ---

    private fun failureOf(call: Deferred<FunctionResult>) =
        assertIs<FunctionResult.Failure>(call.completedResult())

    private fun sentCalls() = transport.sent.filterIsInstance<CallAgentFunction>()

    @Test
    fun testACallerIdIsSentAsGiven() {
        createSurface("main")

        host.callAgentFunction("main", "fetch", sku("1"), null, functionCallId = "call-201")

        assertEquals("call-201", sentCalls().single().functionCallId)
    }

    @Test
    fun testTheSameCallerIdOnASecondSurfaceIsADuplicateAndMakesNoEntry() {
        createSurface("a")
        createSurface("b")
        host.callAgentFunction("a", "fetch", sku("1"), null, functionCallId = "dup")

        val second = host.callAgentFunction("b", "fetch", sku("2"), null, functionCallId = "dup")

        assertEquals(SurfaceHost.DUPLICATE, failureOf(second).code)
        assertEquals(1, host.pendingAgentCallCount)
        assertEquals(1, sentCalls().size)
    }

    @Test
    fun testAGeneratedIdSkipsAHeldCallerIdAndBothCompleteOnTheirOwn() {
        createSurface("main")
        val caller =
            host.callAgentFunction("main", "fetch", sku("1"), null, functionCallId = "agent_call_0")

        val generated = host.callAgentFunction("main", "fetch", sku("2"), null)

        val ids = sentCalls().map { it.functionCallId }
        assertEquals(2, ids.toSet().size, "Got $ids")
        assertEquals("agent_call_0", ids[0])
        host.apply(AgentFunctionResponse(ids[1], FunctionResult.Value(JsonPrimitive("g"))))
        assertEquals(FunctionResult.Value(JsonPrimitive("g")), generated.completedResult())
        assertFalse(caller.isCompleted, "the generated call's answer is not the caller's")
        host.apply(AgentFunctionResponse(ids[0], FunctionResult.Value(JsonPrimitive("c"))))
        assertEquals(FunctionResult.Value(JsonPrimitive("c")), caller.completedResult())
    }

    @Test
    fun testAHostWithNoTransportAnswersNoListenerAtOnce() {
        val bare = SurfaceHost(transport = null, coroutineScope = scope)
        bare.apply(CreateSurface("main", "urn:anysdui:sample:1.0.0"))

        val call = bare.callAgentFunction("main", "fetch", sku("1"), null)

        assertEquals(SurfaceHost.NO_LISTENER, failureOf(call).code)
        assertEquals(0, bare.pendingAgentCallCount)
    }

    @Test
    fun testCancelSurfaceCallsCancelsOnlyThatSurface() {
        createSurface("a")
        createSurface("b")
        val first = host.callAgentFunction("a", "fetch", sku("1"), null, timeoutMs = 0)
        val other = host.callAgentFunction("b", "fetch", sku("1"), null, timeoutMs = 0)

        host.cancelSurfaceCalls("a")

        assertEquals(SurfaceHost.CANCELLED, failureOf(first).code)
        assertFalse(other.isCompleted)
        assertTrue(host.surfaces.containsKey("a"), "the surface stays live")
        assertTrue(host.emittedErrors.isEmpty() && transport.sent.none { it is A2uiError })
    }

    @Test
    fun testACancelledScopeCancelsCallsInFlightAndRefusesLaterOnes() {
        val own = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        val owned = SurfaceHost(transport = transport, coroutineScope = own)
        owned.apply(CreateSurface("main", "urn:anysdui:sample:1.0.0"))
        val inFlight = owned.callAgentFunction("main", "fetch", sku("1"), null, timeoutMs = 0)

        own.cancel()

        assertEquals(SurfaceHost.CANCELLED, failureOf(inFlight).code)
        val later = owned.callAgentFunction("main", "fetch", sku("2"), null)
        assertEquals(SurfaceHost.DISPOSED, failureOf(later).code)
        assertEquals(0, owned.pendingAgentCallCount)
    }

    @Test
    fun testALateResponseIsDroppedAndChangesNothing() {
        createSurface("main")
        val call = host.callAgentFunction("main", "fetch", sku("1"), null, timeoutMs = 0)
        host.cancelSurfaceCalls("main")
        val before = transport.sent.size

        host.apply(AgentFunctionResponse("agent_call_0", FunctionResult.Value(JsonPrimitive("x"))))

        assertEquals(SurfaceHost.CANCELLED, failureOf(call).code)
        assertEquals(before, transport.sent.size)
        assertEquals(0, host.pendingAgentCallCount)
    }

    @Test
    fun testACallThatDoesNotShareIsSentTwice() {
        createSurface("main")
        val calls = PendingAgentCalls(scope, maxPerSurface = 16)
        val invocation = FunctionInvocation("fetch", null, sku("1"))
        var sent = 0

        calls.start("main", invocation, 0, { true }, share = false) { sent++ }
        calls.start("main", invocation, 0, { true }, share = false) { sent++ }
        val shared = calls.start("main", invocation, 0, { true }) { sent++ }
        val joined = calls.start("main", invocation, 0, { true }) { sent++ }

        assertEquals(3, sent, "two that do not share, one that does")
        assertSame(shared, joined, "a call that shares joins the one that shares, not the others")
        assertEquals(3, calls.pendingCount)
    }

    @Test
    fun testAHundredThousandCharacterAgentMessageIsCutAndReportedOnce() {
        createSurface("main")
        val failures = mutableListOf<A2uiError>()
        val call =
            host.startAgentCall("main", "fetch", sku("1"), null, 0, null, true) { id, result ->
                if (result is FunctionResult.Failure) {
                    host.reportRoutedFailure("main", "fetch", id, result)
                }
            }
        val sent = sentCalls().single()

        host.apply(
            AgentFunctionResponse(
                sent.functionCallId,
                FunctionResult.Failure("EXECUTION_ERROR", "x".repeat(100_000)),
            )
        )

        failures += transport.sent.filterIsInstance<A2uiError>()
        val error = assertIs<A2uiError.FunctionCall>(failures.single())
        assertEquals(A2uiError.EXPRESSION_ERROR, error.code)
        assertEquals(sent.functionCallId, error.functionCallId)
        assertEquals(MAX_DIAGNOSTIC_ERROR_CHARS + 1, error.message.length, "512 characters and …")
        assertIs<FunctionResult.Failure>(call.completedResult())
    }

    @Test
    fun testTwoHundredFailuresGiveTwoHundredErrorsAndNothingMore() {
        createSurface("main")
        repeat(200) { n ->
            val id = "call-$n"
            val call =
                host.startAgentCall(
                    "main",
                    "fetch",
                    sku("$n"),
                    null,
                    0,
                    id,
                    false,
                ) { callId, result ->
                    if (result is FunctionResult.Failure) {
                        host.reportRoutedFailure("main", "fetch", callId, result)
                    }
                }
            host.apply(
                AgentFunctionResponse(id, FunctionResult.Failure("EXECUTION_ERROR", "no $n"))
            )
            assertIs<FunctionResult.Failure>(call.completedResult())
        }

        val errors = transport.sent.filterIsInstance<A2uiError>()
        assertEquals(200, errors.size, "one error per failed call")
        assertEquals(200, errors.map { (it as A2uiError.FunctionCall).functionCallId }.toSet().size)
        assertEquals(200, sentCalls().size, "no message beyond the calls themselves")
    }
}

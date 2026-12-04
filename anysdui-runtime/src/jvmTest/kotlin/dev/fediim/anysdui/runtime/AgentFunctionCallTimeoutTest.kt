package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.AgentFunctionResponse
import dev.fediim.anysdui.protocol.CallAgentFunction
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.FunctionInvocation
import dev.fediim.anysdui.protocol.FunctionResult
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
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
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * [SurfaceHost.callAgentFunction] timeout on real time: commonTest has no coroutines-test, and
 * adding it would be a new test dependency.
 */
class AgentFunctionCallTimeoutTest {

    private class RecordingTransport : SduiTransport {
        val sent = mutableListOf<A2uiMessage>()
        override val incoming: Flow<A2uiMessage> = emptyFlow()

        override fun send(message: A2uiMessage) {
            synchronized(sent) { sent.add(message) }
        }
    }

    @Test
    fun testPendingCallTimesOutWithTimeoutFailure() {
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val transport = RecordingTransport()
        val host = SurfaceHost(transport = transport, coroutineScope = scope)
        val diagnostics = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        try {
            host.apply(CreateSurface("main", "urn:anysdui:sample:1.0.0"))

            val result =
                host.callAgentFunction(
                    "main",
                    "longRunningTask",
                    JsonObject(emptyMap()),
                    null,
                    timeoutMs = 50,
                )
            val failure = runBlocking { withTimeout(5_000) { result.await() } }

            assertIs<FunctionResult.Failure>(failure)
            assertEquals(SurfaceHost.TIMEOUT, failure.code)

            // The timed-out call is evicted, so a late answer is dropped rather than delivered.
            SduiDiagnostics.handler = { synchronized(diagnostics) { diagnostics.add(it) } }
            val sent =
                assertIs<CallAgentFunction>(
                    synchronized(transport.sent) { transport.sent.single() }
                )
            host.apply(
                AgentFunctionResponse(
                    sent.functionCallId,
                    FunctionResult.Value(JsonPrimitive("late")),
                )
            )
            assertTrue(diagnostics.single().contains(sent.functionCallId), "Got $diagnostics")
        } finally {
            SduiDiagnostics.handler = original
            scope.cancel()
        }
    }

    private fun lookup(q: String) =
        FunctionInvocation("lookup", null, JsonObject(mapOf("q" to JsonPrimitive(q))))

    private val answeredA: (FunctionInvocation) -> Deferred<FunctionResult> = {
        CompletableDeferred(FunctionResult.Value(JsonPrimitive("A")))
    }

    private val notStarted: (FunctionInvocation) -> Deferred<FunctionResult> = {
        error("the call must not start again")
    }

    @Test
    fun testARoutedValueKeepsItsPreviousAnswerUntilTheNewCallTimesOut() {
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val host = SurfaceHost(transport = RecordingTransport(), coroutineScope = scope)
        try {
            host.apply(CreateSurface("main", "urn:anysdui:sample:1.0.0"))
            val values = AgentCallValues()
            assertEquals(JsonPrimitive("A"), values.read("site", lookup("a"), start = answeredA))

            var pending: Deferred<FunctionResult>? = null
            val whilePending =
                values.read("site", lookup("b")) {
                    host
                        .callAgentFunction("main", it.call, it.args, it.catalogId, timeoutMs = 50)
                        .also { call -> pending = call }
                }
            assertEquals(JsonPrimitive("A"), whilePending)

            val failure = runBlocking { withTimeout(5_000) { pending!!.await() } }
            assertEquals(SurfaceHost.TIMEOUT, assertIs<FunctionResult.Failure>(failure).code)
            assertNull(values.read("site", lookup("b"), start = notStarted))
        } finally {
            scope.cancel()
        }
    }

    /**
     * #423: the delete's sweep racing a call. The sweep starts while the call is asking for its
     * surface: it has to wait for the table's lock, so it runs after the call is stored and fails
     * it. Asked outside the lock, the sweep would pass first and the call would be left pending
     * with no surface.
     */
    @Test
    fun testASweepThatRacesACallWaitsForItAndLeavesNoEntry() {
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val calls = PendingAgentCalls(scope, maxPerSurface = 16)
            val sweeper = Thread { calls.failSurface("a", SurfaceHost.SURFACE_DELETED, "deleted") }
            var sweptWhileAsking = false
            val call =
                calls.start(
                    "a",
                    lookup("1"),
                    timeoutMs = 0,
                    surfaceExists = {
                        // The surface is still there for this call; the delete's sweep begins now.
                        sweeper.start()
                        sweeper.join(300)
                        sweptWhileAsking = !sweeper.isAlive
                        true
                    },
                ) {}
            sweeper.join(5_000)

            assertTrue(
                !sweptWhileAsking,
                "the sweep must wait for the call that is asking for its surface",
            )
            assertEquals(0, calls.pendingCount, "the sweep sees the call")
            assertEquals(
                SurfaceHost.SURFACE_DELETED,
                assertIs<FunctionResult.Failure>(
                        runBlocking { withTimeout(5_000) { call.await() } }
                    )
                    .code,
            )
        } finally {
            scope.cancel()
        }
    }
}

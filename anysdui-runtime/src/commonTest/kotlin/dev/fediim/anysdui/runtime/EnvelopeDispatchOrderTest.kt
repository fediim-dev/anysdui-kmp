package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.AgentFunctionResponse
import dev.fediim.anysdui.protocol.CallAgentFunction
import dev.fediim.anysdui.protocol.CallRendererFunction
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.FunctionInvocation
import dev.fediim.anysdui.protocol.FunctionResult
import dev.fediim.anysdui.protocol.RendererFunctionResponse
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.RegisteredFunction
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #1207: envelopes of one batch are applied in arrival order. An RPC envelope sees every mutation
 * before it, and does not hold the mutations after it.
 *
 * A2UI v1.0 `a2ui_protocol.md` §Envelope message structure › `callRendererFunction` › Evaluation
 * Scope and Ordering (ba4c47ba)
 */
class EnvelopeDispatchOrderTest {

    private class RecordingTransport : SduiTransport {
        val sent = mutableListOf<A2uiMessage>()
        override val incoming: Flow<A2uiMessage> = emptyFlow()

        override fun send(message: A2uiMessage) {
            sent.add(message)
        }
    }

    private val coroutineScope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
    private val wire = RecordingTransport()
    private val seen = mutableListOf<JsonObject>()
    private val gate = CompletableDeferred<Unit>()

    @AfterTest
    fun cancelScope() {
        coroutineScope.cancel()
    }

    private fun host(limits: SurfaceHostLimits = SurfaceHostLimits()): SurfaceHost {
        val registry =
            FunctionRegistry<SurfaceHost>().apply {
                register(
                    RegisteredFunction(
                        "wait",
                        handler = { args, _ ->
                            seen += args
                            gate.await()
                            JsonPrimitive("done")
                        },
                    )
                )
            }
        return SurfaceHost(
            transport = wire,
            functionRegistry = registry,
            coroutineScope = coroutineScope,
            limits = limits,
        )
    }

    private fun path(p: String) = buildJsonObject { put("@path", p) }

    private fun responses() = wire.sent.filterIsInstance<RendererFunctionResponse>()

    /** A batch whose RPC envelope sits among writes, a delete and a create. */
    private fun SurfaceHost.applyBatch() {
        apply(CreateSurface("s", sendDataModel = true, dataModel = buildJsonObject { put("a", 1) }))
        apply(UpdateDataModel("s", "/a", JsonPrimitive(2)))
        apply(
            CallRendererFunction(
                "f1",
                FunctionInvocation(
                    "wait",
                    "urn:test:order:1.0.0",
                    buildJsonObject { put("x", path("/a")) },
                ),
                "s",
            )
        )
        apply(UpdateDataModel("s", "/a", JsonPrimitive(3)))
        apply(DeleteSurface("s"))
        apply(CreateSurface("t"))
    }

    private fun assertArgumentsSawTheEarlierWrite() {
        assertEquals(JsonPrimitive(2), seen.single()["x"])
    }

    @Test
    fun aRendererFunctionCallSeesEarlierEnvelopesAndDoesNotHoldLaterOnes() {
        val host = host()
        host.applyBatch()

        assertArgumentsSawTheEarlierWrite()
        assertNull(host.getSurface("s"), "the later deleteSurface was applied")
        assertNotNull(host.getSurface("t"), "the later createSurface was applied")
        assertTrue(responses().isEmpty(), "the handler has not answered yet: ${wire.sent}")

        gate.complete(Unit)
        assertEquals(
            listOf(RendererFunctionResponse("f1", FunctionResult.Value(JsonPrimitive("done")))),
            responses(),
        )
    }

    @Test
    fun aThrottledHostShowsTheCallItsEarlierWritesToo() {
        val host = host(SurfaceHostLimits(maxRepaintsPerSecond = 10))
        host.applyBatch()

        assertArgumentsSawTheEarlierWrite()
        assertNull(host.getSurface("s"))
        assertNotNull(host.getSurface("t"))
        assertTrue(responses().isEmpty(), "the handler has not answered yet: ${wire.sent}")
    }

    /** A refused path read publishes nothing: the staged write stays off screen. */
    @Test
    fun aThrottledHostPublishesNothingForAPathReadItRefuses() {
        val host = host(SurfaceHostLimits(maxRepaintsPerSecond = 10))
        host.apply(CreateSurface("p", dataModel = buildJsonObject { put("a", 1) }))
        host.apply(UpdateDataModel("p", "/a", JsonPrimitive(2)))
        host.apply(
            CallRendererFunction(
                "f2",
                FunctionInvocation(
                    "wait",
                    "urn:test:order:1.0.0",
                    buildJsonObject { put("x", path("/a")) },
                ),
                "p",
            )
        )

        assertTrue(seen.isEmpty(), "the handler never ran: $seen")
        val failure = assertIs<FunctionResult.Failure>(responses().single().result)
        assertEquals("INVALID_FUNCTION_CALL", failure.code)
        assertEquals(JsonPrimitive(1), host.getSurface("p")?.resolvePointer("/a"))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun anAgentFunctionResponseCompletesItsCallAmongLaterEnvelopes() {
        val host = host()
        host.apply(CreateSurface("s", sendDataModel = true))
        val pending = host.callAgentFunction("s", "lookup", buildJsonObject {}, null)
        val id = wire.sent.filterIsInstance<CallAgentFunction>().single().functionCallId

        host.apply(UpdateDataModel("s", "/b", JsonPrimitive(1)))
        host.apply(AgentFunctionResponse(id, FunctionResult.Value(JsonPrimitive("ok"))))

        assertTrue(pending.isCompleted)
        assertEquals(FunctionResult.Value(JsonPrimitive("ok")), pending.getCompleted())
        assertEquals(JsonPrimitive(1), host.getSurface("s")?.resolvePointer("/b"))
    }
}

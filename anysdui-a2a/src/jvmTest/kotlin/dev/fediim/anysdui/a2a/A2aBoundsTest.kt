package dev.fediim.anysdui.a2a

import dev.fediim.anysdui.a2a.model.A2aJson
import dev.fediim.anysdui.a2a.model.PartV10
import dev.fediim.anysdui.a2a.model.a2uiPartV10
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.DeleteSurface
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respondText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonPrimitive

/** RFC-0004 B.8 bounds, each at its limit and one over, on an A2A 1.0 session. */
class A2aBoundsTest {

    /** Every request id is a UUID string, so envelope sizes are fixed. */
    private val anyId = JsonPrimitive("00000000-0000-0000-0000-000000000000")
    private val completed =
        """{"statusUpdate":{"taskId":"t","status":{"state":"TASK_STATE_COMPLETED"}}}"""

    private fun agent(script: suspend ApplicationCall.(FakeA2aAgent.Recorded) -> Unit) =
        FakeA2aAgent().apply {
            card = { origin ->
                respondText(specCardV10("$origin/rpc"), ContentType.Application.Json)
            }
            rpc = script
        }

    private fun turn(
        agent: FakeA2aAgent,
        limits: A2aLimits,
        until: (A2aSessionEvent) -> Boolean = { it.endsTurn() },
    ): List<A2aSessionEvent> {
        val session = connectTo(agent, limits)
        session.sendText("go")
        return session.eventsUntil(last = until).also { session.close() }
    }

    private fun failure(events: List<A2aSessionEvent>): A2aErrorKind =
        assertIs<A2aSessionEvent.Failed>(events.last()).error.kind

    private fun artifact(parts: List<String>) =
        """{"artifactUpdate":{"taskId":"t","artifact":{"parts":[${parts.joinToString(",")}]}}}"""

    private fun a2uiPart(messages: List<A2uiMessage>) =
        A2aJson.encodeToString(PartV10.serializer(), a2uiPartV10(messages))

    private fun size(message: A2uiMessage) =
        A2uiJson.encodeToJsonElement(A2uiMessageSerializer, message)
            .toString()
            .encodeToByteArray()
            .size

    @Test
    fun oneSseEvent() {
        val event = rpcResult(anyId, completed)
        val size = event.encodeToByteArray().size
        agent { request -> respondSse(listOf(rpcResult(request.id, completed))) }
            .use { agent ->
                assertEquals(
                    A2aSessionEvent.TaskState("t", A2aTaskState.COMPLETED),
                    turn(agent, A2aLimits(maxEventBytes = size)).last(),
                )
                assertEquals(
                    A2aErrorKind.TOO_LARGE,
                    failure(turn(agent, A2aLimits(maxEventBytes = size - 1))),
                )
            }
    }

    @Test
    fun partsPerMessage() {
        for ((count, ok) in listOf(64 to true, 65 to false)) {
            agent { request ->
                respondSse(
                    listOf(artifact(List(count) { """{"text":"p$it"}""" }), completed).map {
                        rpcResult(request.id, it)
                    }
                )
            }
                .use { agent ->
                    val events = turn(agent, A2aLimits())
                    if (ok) {
                        assertEquals(64, events.count { it is A2aSessionEvent.Text })
                    } else {
                        assertEquals(A2aErrorKind.TOO_MANY_PARTS, failure(events))
                    }
                }
        }
    }

    @Test
    fun oneA2uiMessageOverTheCapIsSkippedAlone() {
        val big = CreateSurface("big", BASIC_CATALOG)
        val small = DeleteSurface("x")
        assertTrue(size(big) > size(small))
        agent { request ->
            respondSse(
                listOf(artifact(listOf(a2uiPart(listOf(big, small)))), completed).map {
                    rpcResult(request.id, it)
                }
            )
        }
            .use { agent ->
                val atLimit = turn(agent, A2aLimits(maxA2uiMessageBytes = size(big)))
                assertEquals(
                    listOf(big, small),
                    atLimit.filterIsInstance<A2aSessionEvent.A2ui>().flatMap { it.messages },
                )

                val over =
                    turn(agent, A2aLimits(maxA2uiMessageBytes = size(big) - 1)) {
                        it is A2aSessionEvent.TaskState && it.state == A2aTaskState.COMPLETED
                    }
                assertEquals(
                    listOf<A2uiMessage>(small),
                    over.filterIsInstance<A2aSessionEvent.A2ui>().flatMap { it.messages },
                )
                assertEquals(
                    A2aErrorKind.TOO_LARGE,
                    over.filterIsInstance<A2aSessionEvent.Failed>().single().error.kind,
                )
                assertEquals(
                    A2aTaskState.COMPLETED,
                    (over.last() as A2aSessionEvent.TaskState).state,
                    "the stream goes on",
                )
            }
    }

    @Test
    fun outboundBodyFailsLocallyOverTheCap() {
        agent { request -> respondSse(listOf(rpcResult(request.id, completed))) }
            .use { agent ->
                turn(agent, A2aLimits())
                val size = agent.requests.single().rawBytes
                turn(agent, A2aLimits(maxOutboundBytes = size))
                assertEquals(2, agent.requests.size)
                assertEquals(
                    A2aErrorKind.OUTBOUND_TOO_LARGE,
                    failure(turn(agent, A2aLimits(maxOutboundBytes = size - 1))),
                )
                assertEquals(2, agent.requests.size, "the agent received no request")
            }
    }

    @Test
    fun messageAndByteRatePerStream() {
        val messages = listOf(DeleteSurface("a"), DeleteSurface("b"), DeleteSurface("c"))
        agent { request ->
            respondSse(
                listOf(artifact(listOf(a2uiPart(messages))), completed).map {
                    rpcResult(request.id, it)
                }
            )
        }
            .use { agent ->
                assertEquals(
                    3,
                    turn(agent, A2aLimits(maxMessagesPerSecond = 3))
                        .filterIsInstance<A2aSessionEvent.A2ui>()
                        .single()
                        .messages
                        .size,
                )
                assertEquals(
                    A2aErrorKind.RATE_EXCEEDED,
                    failure(turn(agent, A2aLimits(maxMessagesPerSecond = 2))),
                )

                val bytes = messages.sumOf(::size)
                assertEquals(
                    3,
                    turn(agent, A2aLimits(maxBytesPerSecond = bytes))
                        .filterIsInstance<A2aSessionEvent.A2ui>()
                        .single()
                        .messages
                        .size,
                )
                assertEquals(
                    A2aErrorKind.RATE_EXCEEDED,
                    failure(turn(agent, A2aLimits(maxBytesPerSecond = bytes - 1))),
                )
            }
    }

    @Test
    fun nonStreamingErrorBodyIsBoundedToo() {
        val body = rpcError(anyId, -32603, "internal")
        val size = body.encodeToByteArray().size
        agent { request ->
            respondText(rpcError(request.id, -32603, "internal"), ContentType.Application.Json)
        }
            .use { agent ->
                assertEquals(
                    A2aErrorKind.RPC_ERROR,
                    failure(turn(agent, A2aLimits(maxBodyBytes = size))),
                )
                assertEquals(
                    A2aErrorKind.TOO_LARGE,
                    failure(turn(agent, A2aLimits(maxBodyBytes = size - 1))),
                )
            }
    }

    @Test
    fun httpStatusNamesTheCodeButNeverEchoesTheBody() {
        agent { respondText("secret stack trace", status = HttpStatusCode.InternalServerError) }
            .use { agent ->
                val failed = assertIs<A2aSessionEvent.Failed>(turn(agent, A2aLimits()).last()).error
                assertEquals(A2aErrorKind.HTTP_STATUS, failed.kind)
                assertEquals("agent answered HTTP 500", failed.message)
                assertNotEquals(true, "secret" in failed.message)
            }
    }

    @Test
    fun streamSilenceIsBoundedByTheSseIdleTimeoutNotTheReadTimeout() {
        agent { request ->
            respondSse(
                listOf("""{"task":{"id":"t","status":{"state":"TASK_STATE_WORKING"}}}""", completed)
                    .map { rpcResult(request.id, it) },
                pauseMs = 600,
            )
        }
            .use { agent ->
                val survives = turn(agent, A2aLimits(readTimeoutMs = 200, sseIdleTimeoutMs = 3_000))
                assertEquals(
                    A2aSessionEvent.TaskState("t", A2aTaskState.COMPLETED),
                    survives.last(),
                )
                assertEquals(
                    A2aErrorKind.TIMEOUT,
                    failure(turn(agent, A2aLimits(readTimeoutMs = 5_000, sseIdleTimeoutMs = 200))),
                )
            }
    }

    @Test
    fun deepPayloadFailsBeforeParsing() {
        val deep = "[".repeat(40) + "]".repeat(40)
        agent { request ->
            respondSse(listOf("""{"jsonrpc":"2.0","id":${request.id},"result":$deep}"""))
        }
            .use { agent ->
                assertEquals(A2aErrorKind.TOO_DEEP, failure(turn(agent, A2aLimits())))
            }
    }
}

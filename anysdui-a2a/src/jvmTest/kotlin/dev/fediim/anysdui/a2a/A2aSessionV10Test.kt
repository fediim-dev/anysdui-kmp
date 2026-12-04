package dev.fediim.anysdui.a2a

import dev.fediim.anysdui.a2a.model.A2aJson
import dev.fediim.anysdui.a2a.model.PartV03
import dev.fediim.anysdui.a2a.model.PartV10
import dev.fediim.anysdui.a2a.model.ResultV03
import dev.fediim.anysdui.a2a.model.SPEC_ERROR_V10
import dev.fediim.anysdui.a2a.model.SPEC_STREAM_RESPONSES_V10
import dev.fediim.anysdui.a2a.model.TaskArtifactUpdateEventV03
import dev.fediim.anysdui.a2a.model.a2uiPartV10
import dev.fediim.anysdui.a2a.model.decodeA2uiPayload
import dev.fediim.anysdui.a2a.model.isA2uiPart
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.toList
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * A2A 1.0 sessions over the spec's own §6 and §9.5 examples, with A2UI parts built from SPIKE-00's
 * messages.
 */
class A2aSessionV10Test {

    /**
     * The ADK recording's createSurface and updateComponents, the first two A2UI parts of the
     * recorded artifact, read as recorded.
     */
    private val spikeMessages: List<A2uiMessage> =
        File(adkSdk010Dir, "01-user-text.sse.jsonl")
            .readLines()
            .filter { it.isNotBlank() }
            .drop(1)
            .map {
                A2aJson.decodeFromJsonElement(
                    ResultV03.serializer(),
                    A2aJson.parseToJsonElement(it).jsonObject.getValue("result"),
                )
            }
            .filterIsInstance<TaskArtifactUpdateEventV03>()
            .flatMap { it.artifact.parts }
            .filter { it.isA2uiPart() }
            .flatMap {
                decodeA2uiPayload((it as PartV03.Data).data).map(Result<A2uiMessage>::getOrThrow)
            }
            .take(2)

    private fun a2uiPartJson(): String =
        A2aJson.encodeToString(PartV10.serializer(), a2uiPartV10(spikeMessages))

    private fun statusUpdate(state: String, parts: String? = null) =
        """{"statusUpdate":{"taskId":"task-uuid","status":{"state":"$state"${parts?.let { ""","message":{"role":"ROLE_AGENT","parts":[$it]}""" } ?: ""}}}}"""

    private fun artifactUpdate(parts: String) =
        """{"artifactUpdate":{"taskId":"task-uuid","artifact":{"parts":[$parts]}}}"""

    private fun agent(script: suspend ApplicationCall.(FakeA2aAgent.Recorded) -> Unit) =
        FakeA2aAgent().apply {
            card = { origin ->
                respondText(specCardV10("$origin/rpc"), ContentType.Application.Json)
            }
            rpc = script
        }

    private fun turn(agent: FakeA2aAgent): List<A2aSessionEvent> {
        val session = connectTo(agent)
        session.sendText("go")
        return session.eventsUntil { it.endsTurn() }.also { session.close() }
    }

    @Test
    fun specStreamAppliesA2uiPartsInOrderAndSendsVersionExtensionAndTenant() {
        agent { request ->
            respondSse(
                listOf(
                        SPEC_STREAM_RESPONSES_V10[0],
                        statusUpdate("TASK_STATE_WORKING", a2uiPartJson()),
                        SPEC_STREAM_RESPONSES_V10[1],
                        SPEC_STREAM_RESPONSES_V10[2],
                    )
                    .map { rpcResult(request.id, it) }
            )
        }
            .use { agent ->
                val events = turn(agent)
                assertEquals(
                    listOf(CreateSurface::class, UpdateComponents::class),
                    events
                        .filterIsInstance<A2aSessionEvent.A2ui>()
                        .flatMap { it.messages }
                        .map { it::class },
                )
                assertEquals(
                    listOf("# Climate Change Report\n\n"),
                    events.filterIsInstance<A2aSessionEvent.Text>().map { it.text },
                )
                assertEquals(
                    listOf(A2aTaskState.WORKING, A2aTaskState.COMPLETED),
                    events.filterIsInstance<A2aSessionEvent.TaskState>().map { it.state },
                )
                val request = agent.requests.single()
                assertEquals("SendStreamingMessage", request.method)
                assertEquals("1.0", request.headers["a2a-version"])
                assertEquals(
                    "https://a2ui.org/a2a-extension/a2ui/v1.0",
                    request.headers["a2a-extensions"],
                )
                assertEquals("tenant-1", request.params.getValue("tenant").jsonPrimitive.content)
                assertEquals(
                    "ROLE_USER",
                    request.params
                        .getValue("message")
                        .jsonObject
                        .getValue("role")
                        .jsonPrimitive
                        .content,
                )
            }
    }

    @Test
    fun agentMessagesWithoutMessageIdAreAllApplied() {
        agent { request ->
            respondSse(
                listOf(
                        statusUpdate("TASK_STATE_WORKING", """{"text":"one"}"""),
                        statusUpdate("TASK_STATE_WORKING", """{"text":"two"}"""),
                        statusUpdate("TASK_STATE_COMPLETED"),
                    )
                    .map { rpcResult(request.id, it) }
            )
        }
            .use { agent ->
                assertEquals(
                    listOf("one", "two"),
                    turn(agent).filterIsInstance<A2aSessionEvent.Text>().map { it.text },
                )
            }
    }

    @Test
    fun authRequiredKeepsReadingUntilTheTaskCompletes() {
        agent { request ->
            respondSse(
                listOf("TASK_STATE_AUTH_REQUIRED", "TASK_STATE_WORKING", "TASK_STATE_COMPLETED")
                    .map { rpcResult(request.id, statusUpdate(it)) }
            )
        }
            .use { agent ->
                assertEquals(
                    listOf(
                        A2aTaskState.AUTH_REQUIRED,
                        A2aTaskState.WORKING,
                        A2aTaskState.COMPLETED,
                    ),
                    turn(agent).filterIsInstance<A2aSessionEvent.TaskState>().map { it.state },
                )
                assertEquals(1, agent.requests.size, "no resubscribe while the stream is open")
            }
    }

    @Test
    fun textOnlyStatusThenA2uiArtifactStillAppliesTheArtifact() {
        agent { request ->
            respondSse(
                listOf(
                        statusUpdate("TASK_STATE_WORKING", """{"text":"Thinking…"}"""),
                        artifactUpdate(a2uiPartJson()),
                        statusUpdate("TASK_STATE_COMPLETED"),
                    )
                    .map { rpcResult(request.id, it) }
            )
        }
            .use { agent ->
                val events = turn(agent)
                assertEquals(
                    2,
                    events.filterIsInstance<A2aSessionEvent.A2ui>().flatMap { it.messages }.size,
                )
                assertEquals(
                    listOf("Thinking…"),
                    events.filterIsInstance<A2aSessionEvent.Text>().map { it.text },
                )
            }
    }

    @Test
    fun nonObjectA2uiElementIsReportedAndSkippedWithoutADrop() {
        val valid = A2aJson.encodeToString(PartV10.serializer(), a2uiPartV10(spikeMessages.take(1)))
        val nested = valid.replace("\"data\":[", "\"data\":[[],")
        agent { request ->
            respondSse(
                listOf(artifactUpdate(nested), statusUpdate("TASK_STATE_COMPLETED")).map {
                    rpcResult(request.id, it)
                }
            )
        }
            .use { agent ->
                val session = connectTo(agent)
                session.sendText("go")
                val events = session.eventsUntil {
                    it is A2aSessionEvent.TaskState && it.state == A2aTaskState.COMPLETED
                }
                session.close()
                assertEquals(
                    1,
                    events.filterIsInstance<A2aSessionEvent.A2ui>().single().messages.size,
                )
                assertEquals(
                    A2aErrorKind.INVALID_A2UI_MESSAGE,
                    events.filterIsInstance<A2aSessionEvent.Failed>().single().error.kind,
                )
                assertEquals(1, agent.requests.size, "agent data is never a drop")
            }
    }

    @Test
    fun overlongTaskIdIsMalformed() {
        agent { request ->
            respondSse(
                listOf(
                    rpcResult(
                        request.id,
                        """{"statusUpdate":{"taskId":"${"t".repeat(1025)}","status":{"state":"TASK_STATE_WORKING"}}}""",
                    )
                )
            )
        }
            .use { agent ->
                assertEquals(
                    A2aErrorKind.MALFORMED,
                    assertIs<A2aSessionEvent.Failed>(turn(agent).last()).error.kind,
                )
            }
    }

    @Test
    fun redirectOnTheStreamingSendFailsAndTheTargetIsNeverRequested() {
        FakeA2aAgent().use { agent ->
            agent.card = { origin ->
                respondText(specCardV10("$origin/rpc"), ContentType.Application.Json)
            }
            agent.rpc = {
                response.header(HttpHeaders.Location, "/elsewhere")
                respondText("", status = HttpStatusCode.TemporaryRedirect)
            }
            val failed = turn(agent).last()
            assertEquals(A2aErrorKind.REDIRECT, assertIs<A2aSessionEvent.Failed>(failed).error.kind)
            assertEquals(0, agent.redirectHits.get())
        }
    }

    @Test
    fun oneofAndResultErrorExclusivityAreEnforced() {
        val bodies =
            listOf(
                { id: String -> rpcResult(JsonPrimitive(id), "{}") },
                { id: String ->
                    rpcResult(
                        JsonPrimitive(id),
                        """{"task":{"id":"t","status":{"state":"TASK_STATE_WORKING"}},"statusUpdate":{"taskId":"t","status":{"state":"TASK_STATE_WORKING"}}}""",
                    )
                },
                { id: String ->
                    """{"jsonrpc":"2.0","id":"$id","result":${statusUpdate("TASK_STATE_WORKING")},"error":{"code":-32603,"message":"x"}}"""
                },
            )
        for (body in bodies) {
            agent { request -> respondSse(listOf(body(request.id.jsonPrimitive.content))) }
                .use { agent ->
                    val failed = assertIs<A2aSessionEvent.Failed>(turn(agent).last())
                    assertEquals(A2aErrorKind.MALFORMED, failed.error.kind, failed.error.message)
                }
        }
    }

    @Test
    fun specErrorArrivesAsRpcErrorWithItsMessageEchoedBounded() {
        agent { request ->
            val error =
                JsonObject(
                    A2aJson.parseToJsonElement(SPEC_ERROR_V10).jsonObject + ("id" to request.id)
                )
            respondSse(listOf(error.toString()))
        }
            .use { agent ->
                val failed = assertIs<A2aSessionEvent.Failed>(turn(agent).last()).error
                assertEquals(A2aErrorKind.RPC_ERROR, failed.kind)
                assertEquals(-32001, failed.rpcCode)
                assertTrue("Task not found" in failed.message, failed.message)
            }
        agent { request ->
            respondSse(
                listOf(rpcError(request.id, -32603, "\u202espoof\nnext line " + "x".repeat(500)))
            )
        }
            .use { agent ->
                val failed = assertIs<A2aSessionEvent.Failed>(turn(agent).last()).error
                assertFalse('\n' in failed.message || '\u202e' in failed.message, failed.message)
                assertTrue(failed.message.length < 120, failed.message)
            }
    }

    @Test
    fun a2uiPartsOfTheOutboundMessageAreOneArray() {
        agent { request ->
            respondSse(listOf(rpcResult(request.id, statusUpdate("TASK_STATE_COMPLETED"))))
        }
            .use { agent ->
                val session = connectTo(agent)
                session.sendA2ui(spikeMessages)
                session.eventsUntil { it.endsTurn() }
                session.close()
                val part =
                    agent.requests
                        .single()
                        .params
                        .getValue("message")
                        .jsonObject
                        .getValue("parts")
                        .jsonArray
                        .single()
                        .jsonObject
                assertEquals(
                    "application/a2ui+json",
                    part.getValue("mediaType").jsonPrimitive.content,
                )
                assertEquals(2, part.getValue("data").jsonArray.size)
            }
    }

    /** One turn that ends in [last]; nothing may follow [A2aSessionEvent.TurnEnded]. */
    private fun assertTurnEndsOnce(agent: FakeA2aAgent, last: (List<A2aSessionEvent>) -> Unit) {
        val session = connectTo(agent)
        session.sendText("go")
        val events = session.eventsUntil { it is A2aSessionEvent.TurnEnded }
        assertEquals(1, events.count { it is A2aSessionEvent.TurnEnded })
        last(events.dropLast(1))
        val after =
            kotlinx.coroutines.runBlocking {
                kotlinx.coroutines.withTimeoutOrNull(300) { session.events.toList() } ?: emptyList()
            }
        assertEquals(emptyList(), after, "nothing follows TurnEnded")
        session.close()
    }

    @Test
    fun turnEndedIsTheLastEventOfEveryKindOfTurn() {
        agent { request ->
            respondSse(listOf(rpcResult(request.id, statusUpdate("TASK_STATE_COMPLETED"))))
        }
            .use {
                assertTurnEndsOnce(it) { rest -> assertIs<A2aSessionEvent.TaskState>(rest.last()) }
            }
        agent { request ->
            respondSse(listOf(rpcResult(request.id, statusUpdate("TASK_STATE_INPUT_REQUIRED"))))
        }
            .use {
                assertTurnEndsOnce(it) { rest -> assertIs<A2aSessionEvent.TaskState>(rest.last()) }
            }
        agent { request ->
            respondSse(
                listOf(
                    rpcResult(
                        request.id,
                        """{"message":{"role":"ROLE_AGENT","parts":[{"text":"hi"}]}}""",
                    )
                )
            )
        }
            .use { assertTurnEndsOnce(it) { rest -> assertIs<A2aSessionEvent.Text>(rest.last()) } }
        agent { request -> respondSse(listOf(rpcResult(request.id, "{}"))) }
            .use {
                assertTurnEndsOnce(it) { rest ->
                    assertEquals(
                        A2aErrorKind.MALFORMED,
                        assertIs<A2aSessionEvent.Failed>(rest.last()).error.kind,
                    )
                }
            }
        agent { request ->
            if (request.method == "SendStreamingMessage")
                respondSse(
                    listOf(
                        rpcResult(
                            request.id,
                            """{"task":{"id":"task-uuid","contextId":"ctx","status":{"state":"TASK_STATE_WORKING"}}}""",
                        )
                    )
                )
            else respondSse(emptyList())
        }
            .use {
                assertTurnEndsOnce(it) { rest ->
                    assertEquals(
                        A2aErrorKind.STREAM_LOST,
                        assertIs<A2aSessionEvent.Failed>(rest.last()).error.kind,
                    )
                }
            }
    }

    @Test
    fun turnEndedIsNotEmittedAfterClose() {
        agent { _ -> kotlinx.coroutines.delay(5_000) }
            .use { agent ->
                val session = connectTo(agent)
                session.sendText("go")
                Thread.sleep(200)
                session.close()
                val after =
                    kotlinx.coroutines.runBlocking {
                        kotlinx.coroutines.withTimeoutOrNull(300) { session.events.toList() }
                            ?: emptyList()
                    }
                assertEquals(emptyList(), after)
            }
    }
}

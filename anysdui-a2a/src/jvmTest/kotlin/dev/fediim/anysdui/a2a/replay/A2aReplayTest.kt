package dev.fediim.anysdui.a2a.replay

import dev.fediim.anysdui.a2a.A2aErrorKind
import dev.fediim.anysdui.a2a.A2aSessionEvent
import dev.fediim.anysdui.a2a.A2aTaskState
import dev.fediim.anysdui.a2a.A2aVersion
import dev.fediim.anysdui.a2a.BASIC_CATALOG
import dev.fediim.anysdui.a2a.FakeA2aAgent
import dev.fediim.anysdui.a2a.connectTo
import dev.fediim.anysdui.a2a.endsTurn
import dev.fediim.anysdui.a2a.eventsUntil
import dev.fediim.anysdui.a2a.model.A2aJson
import dev.fediim.anysdui.a2a.model.MessageV03
import dev.fediim.anysdui.a2a.model.MessageV10
import dev.fediim.anysdui.a2a.model.PartV03
import dev.fediim.anysdui.a2a.model.PartV10
import dev.fediim.anysdui.a2a.model.ResultV03
import dev.fediim.anysdui.a2a.model.RoleV03
import dev.fediim.anysdui.a2a.model.RoleV10
import dev.fediim.anysdui.a2a.model.StreamResponseV10
import dev.fediim.anysdui.a2a.model.TaskArtifactUpdateEventV03
import dev.fediim.anysdui.a2a.model.TaskStatusUpdateEventV03
import dev.fediim.anysdui.a2a.model.TaskV03
import dev.fediim.anysdui.a2a.model.a2uiPartV10
import dev.fediim.anysdui.a2a.model.a2uiPartsV03
import dev.fediim.anysdui.a2a.model.decodeA2uiPayload
import dev.fediim.anysdui.a2a.model.isA2uiPart
import dev.fediim.anysdui.a2a.respondSse
import dev.fediim.anysdui.a2a.rpcResult
import dev.fediim.anysdui.a2a.specCardV10
import dev.fediim.anysdui.a2a.spikeCardV03
import dev.fediim.anysdui.a2a.spikeDir
import dev.fediim.anysdui.contract.A2uiSchemas
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.CreateSurface
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.response.respondText
import io.ktor.utils.io.writeStringUtf8
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/**
 * Replays recorded A2A conversations against the client (A2A-04, RFC-0004 B.10): SPIKE-00's ADK
 * recording for 0.3, and for 1.0 the spec-derived conversation and the AnySDUI server's recordings
 *, plus its `methods/04` and `05` through cancel and resubscribe. Assertions are on
 * schema-valid messages; rendering is in `A2aReplayRenderTest`.
 */
class A2aReplayTest {

    /**
     * The 0.6.0 recording is a historical record, verbatim at "v1.0", and stays refused (L5
     * of #1584); the current ADK recording is `adkSdk010Dir`, drawn by `A2aReplayRenderTest`.
     */
    @Test
    fun adk03RecordedConversationIsRefusedAsV10() {
        val failure =
            assertFailsWith<SerializationException> { replayAll(spikeDir, A2aVersion.V0_3) }
        assertTrue(
            "Unsupported protocol version 'v1.0'" in failure.message.orEmpty(),
            failure.message,
        )
    }

    @Test fun specDerived10ConversationReplays() = replayAll(specDerived10Dir, A2aVersion.V1_0)

    /**
     * A2A-05's recordings of the AnySDUI server as an agent: the counter, `form` and
     * `layout` conversations.
     */
    @Test
    fun anysduiServer10ConversationReplays() {
        val selection = loadReplay(anysduiServer10Dir)
        assertEquals(listOf("", "form", "layout"), selection.included.map { it.variant })
        assertEquals(emptyMap(), selection.excluded)
        assertEveryRecordingReplayed(selection)
        replayAll(anysduiServer10Dir, A2aVersion.V1_0)
    }

    /**
     * `methods/05`: the session resubscribes after a drop and replays the recorded SubscribeToTask
     * stream.
     */
    @Test
    fun subscribeToTaskRecordingReplays() {
        val recorded = methodsExchange("05-subscribe-to-task")
        // The recording has no client turn before 05: a synthetic stream names its task, then drops
        // (plan L3).
        val drop =
            A2aJson.parseToJsonElement(
                    rpcResult(
                        JsonPrimitive(0),
                        """{"task":{"id":"task-uuid-2","contextId":"context-uuid-2","status":{"state":"TASK_STATE_WORKING"}}}""",
                    )
                )
                .jsonObject
        val conversation =
            ReplayConversation(
                "methods",
                "05",
                serverCard(),
                listOf(
                    ReplayExchange(
                        "synthetic-drop",
                        JsonObject(emptyMap()),
                        ReplayResponse.Sse(listOf(drop)),
                    ),
                    recorded,
                ),
            )
        FakeA2aAgent().use { agent ->
            conversation.serveOn(agent)
            val session = connectTo(agent)
            session.sendText("a greeting")
            val events = session.eventsUntil { it.endsTurn() }
            session.close()

            assertEquals(
                listOf("SendStreamingMessage", "SubscribeToTask"),
                agent.requests.map { it.method },
            )
            assertEquals(
                JsonObject(recorded.request - "id"),
                JsonObject(agent.requests[1].body - "id"),
            )
            assertTrue(
                events.none { it is A2aSessionEvent.Failed },
                "${events.filterIsInstance<A2aSessionEvent.Failed>()}",
            )
            val expected = ExpectedA2ui(A2aVersion.V1_0).of(recorded.response)
            assertEquals(2, expected.size, "05 carries createSurface and updateComponents")
            assertEquals(
                expected,
                events.filterIsInstance<A2aSessionEvent.A2ui>().flatMap { it.messages },
            )
            assertEquals(
                A2aTaskState.COMPLETED,
                events.filterIsInstance<A2aSessionEvent.TaskState>().last().state,
            )
        }
    }

    /**
     * `methods/04`: `cancel()` on a held turn sends the recorded CancelTask and reports its -32002
     * as a failure.
     */
    @Test
    fun cancelTaskRecordingReplays() {
        val recorded = methodsExchange("04-cancel-task")
        val answer = (recorded.response as ReplayResponse.Json).body
        FakeA2aAgent().use { agent ->
            ReplayConversation("methods", "04", serverCard(), emptyList())
                .serveOn(agent) // the card, pointed at the agent
            agent.rpc = { request ->
                if (request.method == "SendStreamingMessage") {
                    respondBytesWriter(ContentType.Text.EventStream) {
                        writeStringUtf8(
                            "data: ${rpcResult(request.id, """{"task":{"id":"task-uuid","contextId":"context-uuid","status":{"state":"TASK_STATE_WORKING"}}}""")}\n\n"
                        )
                        flush()
                        delay(3_000)
                    }
                } else if (request.method == "CancelTask") {
                    respondText(
                        JsonObject(answer + ("id" to request.id)).toString(),
                        ContentType.Application.Json,
                    )
                } else {
                    respondText("unscripted", status = HttpStatusCode.InternalServerError)
                }
            }
            val session = connectTo(agent)
            session.sendText("counter")
            session.eventsUntil {
                it is A2aSessionEvent.TaskState && it.state == A2aTaskState.WORKING
            }
            runBlocking { session.cancel() }
            // Within the held stream's 3 s, so the failure is cancel()'s own, not a later drop's.
            val failed =
                session.eventsUntil(timeoutMs = 2_000) { it is A2aSessionEvent.Failed }.last()
                    as A2aSessionEvent.Failed
            session.close()
            assertEquals(
                listOf("SendStreamingMessage", "CancelTask"),
                agent.requests.map { it.method },
            )

            assertEquals(
                JsonObject(recorded.request - "id"),
                JsonObject(agent.requests.single { it.method == "CancelTask" }.body - "id"),
            )
            assertEquals(A2aErrorKind.RPC_ERROR, failed.error.kind)
            assertEquals(-32002, failed.error.rpcCode)
        }
    }

    /**
     * A turn ending in INPUT_REQUIRED keeps its task, yet the next turn starts with fresh part
     * kinds (defect 1).
     */
    @Test
    fun oracleStateIsPerTurnLikeTheSession() {
        val a = partV10(CreateSurface("a", BASIC_CATALOG))
        val b = partV10(CreateSurface("b", BASIC_CATALOG))
        val turns =
            listOf(
                listOf(
                    """{"statusUpdate":{"taskId":"t1","contextId":"c","status":{"state":"TASK_STATE_WORKING","message":{"messageId":"m1","role":"ROLE_AGENT","parts":[$a]}}}}""",
                    // A state is reported before its event's parts, so the turn-ending state comes
                    // alone.
                    """{"statusUpdate":{"taskId":"t1","contextId":"c","status":{"state":"TASK_STATE_INPUT_REQUIRED"}}}""",
                ),
                listOf(
                    """{"artifactUpdate":{"taskId":"t1","contextId":"c","artifact":{"artifactId":"x","parts":[$b]}}}""",
                    """{"statusUpdate":{"taskId":"t1","contextId":"c","status":{"state":"TASK_STATE_COMPLETED"}}}""",
                ),
            )
        val oracle =
            ExpectedA2ui(A2aVersion.V1_0) // one instance for both turns, as replay() uses it
        val emitted = playTurns(A2aVersion.V1_0, turns)
        assertEquals(listOf(CreateSurface("b", BASIC_CATALOG)), emitted[1])
        assertEquals(
            listOf(listOf(CreateSurface("a", BASIC_CATALOG)), emitted[1]),
            turns.map { oracle.of(sse(it)) },
        )
        assertEquals(emitted, turns.map { ExpectedA2ui(A2aVersion.V1_0).of(sse(it)) })
    }

    /**
     * A user-role message with another task id neither switches task nor resets the duplicate rule
     * (defect 2).
     */
    @Test
    fun oracleSkipsUserRoleMessagesLikeTheSession() {
        val a = CreateSurface("a", BASIC_CATALOG)
        val b = CreateSurface("b", BASIC_CATALOG)
        val v10 =
            listOf(
                """{"statusUpdate":{"taskId":"t1","contextId":"c","status":{"state":"TASK_STATE_WORKING","message":{"messageId":"m1","role":"ROLE_AGENT","parts":[${partV10(a)}]}}}}""",
                """{"message":{"messageId":"u1","role":"ROLE_USER","taskId":"t2","contextId":"c","parts":[{"text":"echo"}]}}""",
                """{"artifactUpdate":{"taskId":"t1","contextId":"c","artifact":{"artifactId":"x","parts":[${partV10(b)}]}}}""",
                """{"statusUpdate":{"taskId":"t1","contextId":"c","status":{"state":"TASK_STATE_COMPLETED"}}}""",
            )
        val v03 =
            listOf(
                """{"kind":"status-update","taskId":"t1","contextId":"c","final":false,"status":{"state":"working","message":{"kind":"message","messageId":"m1","role":"agent","parts":[${partV03(a)}]}}}""",
                """{"kind":"message","messageId":"u1","role":"user","taskId":"t2","contextId":"c","parts":[{"kind":"text","text":"echo"}]}""",
                """{"kind":"artifact-update","taskId":"t1","contextId":"c","artifact":{"artifactId":"x","parts":[${partV03(b)}]}}""",
                """{"kind":"status-update","taskId":"t1","contextId":"c","final":true,"status":{"state":"completed"}}""",
            )
        for ((version, turn) in listOf(A2aVersion.V1_0 to v10, A2aVersion.V0_3 to v03)) {
            val emitted = playTurns(version, listOf(turn)).single()
            assertEquals(listOf<A2uiMessage>(a), emitted, "$version: session")
            assertEquals(emitted, ExpectedA2ui(version).of(sse(turn)), "$version: oracle")
        }
    }

    /**
     * Plays one synthetic stream per turn through a fresh session; returns each turn's emitted A2UI
     * messages.
     */
    private fun playTurns(version: A2aVersion, turns: List<List<String>>): List<List<A2uiMessage>> =
        FakeA2aAgent().use { agent ->
            agent.card = { origin ->
                respondText(
                    if (version == A2aVersion.V1_0) specCardV10("$origin/rpc")
                    else spikeCardV03("$origin/rpc"),
                    ContentType.Application.Json,
                )
            }
            agent.rpc = { request ->
                respondSse(turns[agent.requests.size - 1].map { rpcResult(request.id, it) })
            }
            val session = connectTo(agent)
            try {
                turns.map {
                    session.sendText("go")
                    val events = session.eventsUntil { it.endsTurn() }
                    assertTrue(
                        events.none { it is A2aSessionEvent.Failed },
                        "$version: ${events.filterIsInstance<A2aSessionEvent.Failed>()}",
                    )
                    events.filterIsInstance<A2aSessionEvent.A2ui>().flatMap { it.messages }
                }
            } finally {
                session.close()
            }
        }

    private fun sse(results: List<String>) =
        ReplayResponse.Sse(
            results.map { A2aJson.parseToJsonElement(rpcResult(JsonPrimitive(1), it)).jsonObject }
        )

    private fun partV10(message: A2uiMessage) =
        A2aJson.encodeToString(PartV10.serializer(), a2uiPartV10(listOf(message)))

    private fun partV03(message: A2uiMessage) =
        A2aJson.encodeToString(PartV03.serializer(), a2uiPartsV03(listOf(message)).single())

    /**
     * Fails on any file in [anysduiServer10Dir] or its `methods/` that no replay consumes and
     * [serverOnlyMethods] does not name, so a misnamed or new recording can never drop out silently
     * (AC2).
     */
    private fun assertEveryRecordingReplayed(selection: ReplaySelection) {
        val topLevel =
            setOf("00-agent-card.json", "README.md", "methods") +
                selection.included
                    .flatMap { it.exchanges }
                    .flatMap { exchange ->
                        val response =
                            when (exchange.response) {
                                is ReplayResponse.Sse -> "sse.jsonl"
                                is ReplayResponse.Json -> "response.json"
                            }
                        listOf(
                            "${exchange.fileStem}.request.json",
                            "${exchange.fileStem}.$response",
                        )
                    }
        assertEquals(
            emptyList(),
            anysduiServer10Dir.list().orEmpty().sorted().filterNot { it in topLevel },
            "top-level files no replay consumes",
        )
        val methodStems = replayedMethods + serverOnlyMethods.keys
        val stray =
            methodsDir.list().orEmpty().sorted().filterNot { name ->
                name == "00-agent-card.json" ||
                    methodStems.any { stem ->
                        name in
                            listOf("$stem.request.json", "$stem.response.json", "$stem.sse.jsonl")
                    }
            }
        assertEquals(emptyList(), stray, "methods/ files neither replayed nor named server-only")
    }

    private fun methodsExchange(stem: String): ReplayExchange {
        require(stem in replayedMethods)
        return loadReplay(methodsDir).included.single().exchanges.single { it.fileStem == stem }
    }

    /**
     * The top-level DEV_LOOPBACK card: `methods/`' own card is BEARER, and the replay connects with
     * no credentials.
     */
    private fun serverCard(): JsonObject = loadReplay(anysduiServer10Dir).included.first().card

    private fun replayAll(dir: File, version: A2aVersion) {
        val selection = loadReplay(dir)
        assertTrue(
            selection.included.isNotEmpty(),
            "no replayable conversation in $dir: ${selection.excluded}",
        )
        selection.included.forEach { replay(it, version) }
    }

    private fun replay(conversation: ReplayConversation, version: A2aVersion) {
        val label = "${conversation.dir}[${conversation.variant}]"
        FakeA2aAgent().use { agent ->
            conversation.serveOn(agent)
            val session = connectTo(agent)
            assertEquals(version, session.negotiatedVersion, label)
            val oracle = ExpectedA2ui(version)
            try {
                conversation.exchanges.forEachIndexed { index, exchange ->
                    val step = "$label ${exchange.fileStem}"
                    exchange.drive(session)
                    val events = session.eventsUntil { it.endsTurn() }

                    val sent = agent.requests[index]
                    assertEquals(
                        normalisedRequest(exchange.request),
                        normalisedRequest(sent.body),
                        "$step: request",
                    )
                    assertHeaders(version, sent.headers, step)
                    val metadata =
                        sent.params.getValue("message").jsonObject.getValue("metadata").jsonObject
                    assertEquals(
                        emptyList(),
                        A2uiSchemas.validateAgainst(
                            "renderer_capabilities.json",
                            metadata.getValue("a2uiRendererCapabilities").toString(),
                        ),
                        step,
                    )
                    for (part in
                        sent.params.getValue("message").jsonObject.getValue("parts").jsonArray) {
                        val data = part.jsonObject["data"] ?: continue
                        for (message in if (data is JsonArray) data else listOf(data)) {
                            assertEquals(
                                emptyList(),
                                A2uiSchemas.validateEnvelope(message.toString()),
                                "$step: sent action",
                            )
                        }
                    }

                    val emitted =
                        events.filterIsInstance<A2aSessionEvent.A2ui>().flatMap { it.messages }
                    emitted.forEach {
                        assertEquals(
                            emptyList(),
                            A2uiSchemas.validateEnvelope(encode(it)),
                            "$step: emitted $it",
                        )
                    }
                    val expected = oracle.of(exchange.response)
                    assertTrue(
                        expected.isNotEmpty(),
                        "$step: the recording carries no A2UI message",
                    )
                    assertEquals(expected, emitted, "$step: A2UI messages")
                    assertTrue(
                        events.none { it is A2aSessionEvent.Failed },
                        "$step: ${events.filterIsInstance<A2aSessionEvent.Failed>()}",
                    )
                    assertEquals(
                        A2aTaskState.COMPLETED,
                        events.filterIsInstance<A2aSessionEvent.TaskState>().last().state,
                        step,
                    )
                }
            } finally {
                session.close()
            }
            assertEquals(conversation.exchanges.size, agent.requests.size, "$label: request count")
        }
    }

    private fun assertHeaders(version: A2aVersion, headers: Map<String, String>, step: String) {
        val extension = "https://a2ui.org/a2a-extension/a2ui/v1.0"
        when (version) {
            A2aVersion.V0_3 -> {
                assertEquals(extension, headers["x-a2a-extensions"], step)
                assertNull(headers["a2a-version"], step)
            }
            A2aVersion.V1_0 -> {
                assertEquals("1.0", headers["a2a-version"], step)
                assertEquals(extension, headers["a2a-extensions"], step)
                assertNull(headers["x-a2a-extensions"], step)
            }
        }
    }

    private fun encode(message: A2uiMessage): String =
        A2uiJson.encodeToString(A2uiMessageSerializer, message)
}

val specDerived10Dir = File(spikeDir.parentFile, "spec-derived-1.0")

val anysduiServer10Dir = File(spikeDir.parentFile, "anysdui-server-1.0")

private val methodsDir = File(anysduiServer10Dir, "methods")

/**
 * `methods/` exchanges the client really sends, replayed through the session's cancel and
 * resubscribe paths.
 */
private val replayedMethods = setOf("04-cancel-task", "05-subscribe-to-task")

/**
 * `methods/` recordings the client can never send; they stay server-side coverage in
 * `A2aFixtureRecordingTest` (plan L4).
 */
private val serverOnlyMethods =
    mapOf(
        "01-unauthorized" to "a 401 on GetTask, and the client has no GetTask",
        "02-send-message" to "a non-streaming SendMessage, and the client always streams",
        "03-get-task" to "the client has no GetTask",
        "06-version-error" to "an A2A-Version 0.3 request, and the client always sends 1.0",
        "07-list-tasks" to "the client has no ListTasks",
    )

/**
 * The A2UI messages a recorded stream should make the session emit, in arrival order: agent-role
 * status and message parts, and artifact parts only when no earlier non-artifact A2UI part of the
 * same task came first. User-role messages and task history are never read; nothing else
 * is deduplicated. State spans one call, one turn, as `A2aSession.runTurn` resets it.
 */
private class ExpectedA2ui(private val version: A2aVersion) {
    private class Source(
        val taskId: String?,
        val artifact: Boolean,
        val a2uiData: List<JsonElement>,
    )

    fun of(response: ReplayResponse): List<A2uiMessage> {
        var kindsTaskId: String? = null
        var sawNonArtifactA2ui = false
        val results =
            when (response) {
                is ReplayResponse.Sse -> response.events.map { it.getValue("result") }
                is ReplayResponse.Json -> listOf(response.body.getValue("result"))
            }
        return results.flatMap(::sources).flatMap { source ->
            val task = source.taskId ?: ""
            if (task != kindsTaskId) {
                kindsTaskId = task
                sawNonArtifactA2ui = false
            }
            if (source.a2uiData.isNotEmpty() && !source.artifact) sawNonArtifactA2ui = true
            if (source.artifact && sawNonArtifactA2ui) emptyList()
            else source.a2uiData.flatMap { data -> decodeA2uiPayload(data).map { it.getOrThrow() } }
        }
    }

    private fun sources(result: JsonElement): List<Source> =
        when (version) {
            A2aVersion.V0_3 ->
                when (val r = A2aJson.decodeFromJsonElement(ResultV03.serializer(), result)) {
                    // The session drops a user-role message before it can switch task
                    // (A2aWire.messageItem).
                    is MessageV03 ->
                        if (r.role == RoleV03.USER) emptyList()
                        else listOf(Source(r.taskId, false, r.agentA2ui()))
                    is TaskV03 ->
                        listOf(Source(r.id, false, r.status.message?.agentA2ui().orEmpty())) +
                            r.artifacts.orEmpty().map { Source(r.id, true, it.parts.a2uiV03()) }
                    is TaskStatusUpdateEventV03 ->
                        listOf(Source(r.taskId, false, r.status.message?.agentA2ui().orEmpty()))
                    is TaskArtifactUpdateEventV03 ->
                        listOf(Source(r.taskId, true, r.artifact.parts.a2uiV03()))
                }
            A2aVersion.V1_0 -> {
                val r = A2aJson.decodeFromJsonElement(StreamResponseV10.serializer(), result)
                listOfNotNull(
                    r.message
                        ?.takeUnless { it.role == RoleV10.ROLE_USER }
                        ?.let { Source(it.taskId, false, it.agentA2ui()) },
                    r.task?.let { Source(it.id, false, it.status.message?.agentA2ui().orEmpty()) },
                    r.statusUpdate?.let {
                        Source(it.taskId, false, it.status.message?.agentA2ui().orEmpty())
                    },
                    r.artifactUpdate?.let { Source(it.taskId, true, it.artifact.parts.a2uiV10()) },
                ) +
                    r.task?.artifacts.orEmpty().map {
                        Source(r.task!!.id, true, it.parts.a2uiV10())
                    }
            }
        }

    private fun MessageV03.agentA2ui() = if (role == RoleV03.USER) emptyList() else parts.a2uiV03()

    private fun MessageV10.agentA2ui() =
        if (role == RoleV10.ROLE_USER) emptyList() else parts.a2uiV10()

    private fun List<PartV03>.a2uiV03() = filter {
        it.isA2uiPart()
    }
        .map { (it as PartV03.Data).data }

    private fun List<PartV10>.a2uiV10() = filter { it.isA2uiPart() }.mapNotNull { it.data }
}

package dev.fediim.anysdui.a2a

import dev.fediim.anysdui.a2a.model.A2aJson
import dev.fediim.anysdui.a2a.model.PartV10
import dev.fediim.anysdui.a2a.model.a2uiPartV10
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.header
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.response.respondText
import io.ktor.utils.io.writeStringUtf8
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.ClosedSendChannelException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class A2aResubscribeCancelTest {

    private val agentTurns = java.util.concurrent.atomic.AtomicInteger()

    private val surface =
        A2aJson.encodeToString(
            PartV10.serializer(),
            a2uiPartV10(listOf(CreateSurface("s", BASIC_CATALOG))),
        )
    private val taskWorking =
        """{"task":{"id":"task-uuid","contextId":"ctx","status":{"state":"TASK_STATE_WORKING"}}}"""

    private fun v10Agent(script: suspend ApplicationCall.(FakeA2aAgent.Recorded) -> Unit) =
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
    fun dropMidTaskResubscribesAndSkipsTheSnapshotsParts() {
        v10Agent { request ->
            when (request.method) {
                // The surface arrives as an artifact, so only the snapshot rule (L14), not the
                // status/artifact rule
                // (L6), keeps the snapshot's copy from being applied again.
                "SendStreamingMessage" ->
                    respondSse(
                        listOf(
                                taskWorking,
                                """{"artifactUpdate":{"taskId":"task-uuid","artifact":{"parts":[$surface]}}}""",
                            )
                            .map { rpcResult(request.id, it) }
                    ) // ends without a terminal state: a drop
                else ->
                    respondSse(
                        listOf(
                                // The snapshot repeats the surface as an artifact; it must not be
                                // applied again.
                                """{"task":{"id":"task-uuid","contextId":"ctx","status":{"state":"TASK_STATE_WORKING"},"artifacts":[{"parts":[$surface]}]}}""",
                                """{"statusUpdate":{"taskId":"task-uuid","status":{"state":"TASK_STATE_WORKING","message":{"role":"ROLE_AGENT","parts":[{"text":"after"}]}}}}""",
                                """{"statusUpdate":{"taskId":"task-uuid","status":{"state":"TASK_STATE_COMPLETED"}}}""",
                            )
                            .map { rpcResult(request.id, it) }
                    )
            }
        }
            .use { agent ->
                val events = turn(agent)
                assertEquals(1, events.filterIsInstance<A2aSessionEvent.A2ui>().size)
                assertEquals(
                    listOf("after"),
                    events.filterIsInstance<A2aSessionEvent.Text>().map { it.text },
                )
                assertEquals(
                    A2aTaskState.COMPLETED,
                    (events.last() as A2aSessionEvent.TaskState).state,
                )
                val resubscribe = agent.requests[1]
                assertEquals("SubscribeToTask", resubscribe.method)
                assertEquals("task-uuid", resubscribe.params.getValue("id").jsonPrimitive.content)
                assertEquals(
                    "tenant-1",
                    resubscribe.params.getValue("tenant").jsonPrimitive.content,
                )
            }
    }

    @Test
    fun a2a03DropResubscribesWithTasksResubscribeAndKeepsTheArtifactDuplicateRule() {
        FakeA2aAgent().use { agent ->
            agent.card = { origin ->
                respondText(spikeCardV03("$origin/rpc"), ContentType.Application.Json)
            }
            agent.rpc = { request ->
                val events = spikeEvents("01-user-text.sse.jsonl", request.id)
                // First call: the events before the first artifact update; then the connection
                // ends.
                // Resubscribe: the rest.
                val split = events.indexOfFirst { "\"artifact-update\"" in it }
                respondSse(
                    if (request.method == "message/stream") events.take(split)
                    else events.drop(split)
                )
            }
            val events = turn(agent)
            assertEquals(
                listOf(CreateSurface::class, UpdateComponents::class, UpdateDataModel::class),
                events
                    .filterIsInstance<A2aSessionEvent.A2ui>()
                    .flatMap { it.messages }
                    .map { it::class },
            )
            assertEquals(A2aTaskState.COMPLETED, (events.last() as A2aSessionEvent.TaskState).state)
            assertEquals("tasks/resubscribe", agent.requests[1].method)
            assertEquals(
                spikeResult("01-user-text.sse.jsonl").getValue("taskId").jsonPrimitive.content,
                agent.requests[1].params.getValue("id").jsonPrimitive.content,
            )
        }
    }

    @Test
    fun threeFailedResubscribesLoseTheStream() {
        v10Agent { request ->
            if (request.method == "SendStreamingMessage")
                respondSse(listOf(rpcResult(request.id, taskWorking)))
            else respondSse(emptyList())
        }
            .use { agent ->
                val failed = assertIs<A2aSessionEvent.Failed>(turn(agent).last())
                assertEquals(A2aErrorKind.STREAM_LOST, failed.error.kind)
                assertEquals(
                    listOf(
                        "SendStreamingMessage",
                        "SubscribeToTask",
                        "SubscribeToTask",
                        "SubscribeToTask",
                    ),
                    agent.requests.map { it.method },
                )
            }
    }

    @Test
    fun dropBeforeAnyTaskIsLostWithoutResendingTheMessage() {
        v10Agent { respondSse(emptyList()) }
            .use { agent ->
                assertEquals(
                    A2aErrorKind.STREAM_LOST,
                    assertIs<A2aSessionEvent.Failed>(turn(agent).last()).error.kind,
                )
                assertEquals(1, agent.requests.size)
            }
    }

    @Test
    fun laterTurnDropBeforeANewTaskIsLostAndNeverReachesTheFinishedTask() {
        v10Agent { request ->
            if (agentTurns.incrementAndGet() == 1) {
                respondSse(
                    listOf(
                            """{"statusUpdate":{"taskId":"t1","status":{"state":"TASK_STATE_COMPLETED"}}}"""
                        )
                        .map { rpcResult(request.id, it) }
                )
            } else {
                respondSse(emptyList())
            }
        }
            .use { agent ->
                val session = connectTo(agent)
                session.sendText("one")
                session.eventsUntil { it.endsTurn() }
                runBlocking { session.cancel() } // the task is finished: nothing to cancel
                session.sendText("two")
                val failed =
                    assertIs<A2aSessionEvent.Failed>(session.eventsUntil { it.endsTurn() }.last())
                session.close()
                assertEquals(A2aErrorKind.STREAM_LOST, failed.error.kind)
                assertEquals(
                    listOf("SendStreamingMessage", "SendStreamingMessage"),
                    agent.requests.map { it.method },
                )
            }
    }

    @Test
    fun httpStatusOnResubscribeFailsAtOnce() {
        v10Agent { request ->
            if (request.method == "SendStreamingMessage") {
                respondSse(listOf(rpcResult(request.id, taskWorking)))
            } else {
                respondText("busy", status = HttpStatusCode.ServiceUnavailable)
            }
        }
            .use { agent ->
                assertEquals(
                    A2aErrorKind.HTTP_STATUS,
                    assertIs<A2aSessionEvent.Failed>(turn(agent).last()).error.kind,
                )
                assertEquals(2, agent.requests.size)
            }
    }

    @Test
    fun responseHeadersMustArriveWithinTheReadTimeout() {
        v10Agent { request ->
            delay(2_000)
            respondSse(listOf(rpcResult(request.id, taskWorking)))
        }
            .use { agent ->
                val session = connectTo(agent, A2aLimits(readTimeoutMs = 300))
                session.sendText("go")
                val failed =
                    assertIs<A2aSessionEvent.Failed>(session.eventsUntil { it.endsTurn() }.last())
                session.close()
                assertEquals(A2aErrorKind.TIMEOUT, failed.error.kind)
            }
    }

    @Test
    fun silenceLongerThanOkHttpsDefaultReadTimeoutKeepsTheStream() {
        v10Agent { request ->
            respondBytesWriter(ContentType.Text.EventStream) {
                writeStringUtf8("data: ${rpcResult(request.id, taskWorking)}\n\n")
                flush()
                delay(11_000)
                writeStringUtf8(
                    "data: ${rpcResult(request.id, """{"statusUpdate":{"taskId":"task-uuid","status":{"state":"TASK_STATE_COMPLETED"}}}""")}\n\n"
                )
                flush()
            }
        }
            .use { agent ->
                val session = connectTo(agent)
                session.sendText("go")
                val events = session.eventsUntil(timeoutMs = 20_000) { it.endsTurn() }
                session.close()
                assertEquals(
                    A2aTaskState.COMPLETED,
                    (events.last() as A2aSessionEvent.TaskState).state,
                )
                assertEquals(
                    1,
                    agent.requests.size,
                    "no resubscribe: the socket timeout is the SSE idle bound",
                )
            }
    }

    @Test
    fun redirectOnA2a03MessageStreamFails() {
        FakeA2aAgent().use { agent ->
            agent.card = { origin ->
                respondText(spikeCardV03("$origin/rpc"), ContentType.Application.Json)
            }
            agent.rpc = {
                response.header(HttpHeaders.Location, "/elsewhere")
                respondText("", status = HttpStatusCode.PermanentRedirect)
            }
            assertEquals(
                A2aErrorKind.REDIRECT,
                assertIs<A2aSessionEvent.Failed>(turn(agent).last()).error.kind,
            )
            assertEquals(0, agent.redirectHits.get())
        }
    }

    @Test
    fun cancelSendsCancelTaskWithTheTenantAndReportsCanceled() {
        v10Agent { request ->
            when (request.method) {
                "SendStreamingMessage" ->
                    respondBytesWriter(ContentType.Text.EventStream) {
                        writeStringUtf8("data: ${rpcResult(request.id, taskWorking)}\n\n")
                        flush()
                        delay(3_000)
                    }
                else ->
                    respondText(
                        rpcResult(
                            request.id,
                            """{"id":"task-uuid","status":{"state":"TASK_STATE_CANCELED"}}""",
                        ),
                        ContentType.Application.Json,
                    )
            }
        }
            .use { agent ->
                val session = connectTo(agent)
                session.sendText("go")
                session.eventsUntil {
                    it is A2aSessionEvent.TaskState && it.state == A2aTaskState.WORKING
                }
                runBlocking { session.cancel() }
                val canceled = session.eventsUntil {
                    it is A2aSessionEvent.TaskState && it.state == A2aTaskState.CANCELED
                }
                assertEquals(
                    A2aSessionEvent.TaskState("task-uuid", A2aTaskState.CANCELED),
                    canceled.last(),
                )
                session.close()
                val cancel = agent.requests.single { it.method == "CancelTask" }
                assertEquals("task-uuid", cancel.params.getValue("id").jsonPrimitive.content)
                assertEquals("tenant-1", cancel.params.getValue("tenant").jsonPrimitive.content)
            }
    }

    /**
     * A status message with more text parts than `events` buffers (64 unread), so the worker is
     * held mid-turn.
     */
    private val parts = 72

    @Test
    fun cancelAfterTheTurnsTerminalStateSendsNothing() {
        val texts = (0 until parts).joinToString(",") { """{"text":"p$it"}""" }
        v10Agent { request ->
            when (request.method) {
                "SendStreamingMessage" ->
                    respondSse(
                        listOf(
                            rpcResult(
                                request.id,
                                """{"statusUpdate":{"taskId":"t1","status":{"state":"TASK_STATE_COMPLETED","message":{"role":"ROLE_AGENT","parts":[$texts]}}}}""",
                            )
                        )
                    )
                else ->
                    respondText(
                        rpcError(request.id, -32002, "The task is not cancelable"),
                        ContentType.Application.Json,
                    )
            }
        }
            .use { agent ->
                val session = connectTo(agent, A2aLimits(maxPartsPerMessage = parts))
                session.sendText("go")
                session.eventsUntil { it.endsTurn() }
                // The worker is now suspended emitting the 65th text, with the finished task's id
                // still set.
                val rest = runBlocking {
                    withTimeout(10_000) {
                        val cancel =
                            launch(start = CoroutineStart.UNDISPATCHED) { session.cancel() }
                        val drained =
                            session.events
                                .transformWhile {
                                    emit(it)
                                    !(it is A2aSessionEvent.Text && it.text == "p${parts - 1}")
                                }
                                .toList()
                        cancel.join()
                        drained
                    }
                }
                session.close()
                assertEquals(parts, rest.size, "$rest")
                assertTrue(rest.none { it is A2aSessionEvent.Failed }, "$rest")
                assertEquals(listOf("SendStreamingMessage"), agent.requests.map { it.method })
            }
    }

    @Test
    fun cancelWhileInputRequiredStillCancelsTheTask() {
        v10Agent { request ->
            when (request.method) {
                "SendStreamingMessage" ->
                    respondSse(
                        listOf(
                            rpcResult(
                                request.id,
                                """{"statusUpdate":{"taskId":"t1","status":{"state":"TASK_STATE_INPUT_REQUIRED"}}}""",
                            )
                        )
                    )
                else ->
                    respondText(
                        rpcResult(
                            request.id,
                            """{"id":"t1","status":{"state":"TASK_STATE_CANCELED"}}""",
                        ),
                        ContentType.Application.Json,
                    )
            }
        }
            .use { agent ->
                val session = connectTo(agent)
                session.sendText("go")
                session.eventsUntil { it.endsTurn() }
                runBlocking { session.cancel() }
                val canceled = session.eventsUntil {
                    it is A2aSessionEvent.TaskState && it.state == A2aTaskState.CANCELED
                }
                session.close()
                assertEquals(
                    A2aSessionEvent.TaskState("t1", A2aTaskState.CANCELED),
                    canceled.last(),
                )
                assertEquals(
                    listOf("SendStreamingMessage", "CancelTask"),
                    agent.requests.map { it.method },
                )
            }
    }

    @Test
    fun a2a03CancelUsesTasksCancel() {
        val recordedTaskId =
            spikeResult("01-user-text.sse.jsonl").getValue("taskId").jsonPrimitive.content
        FakeA2aAgent().use { agent ->
            agent.card = { origin ->
                respondText(spikeCardV03("$origin/rpc"), ContentType.Application.Json)
            }
            agent.rpc = { request ->
                if (request.method == "message/stream") {
                    respondBytesWriter(ContentType.Text.EventStream) {
                        writeStringUtf8(
                            "data: ${spikeEvents("01-user-text.sse.jsonl", request.id).first()}\n\n"
                        )
                        flush()
                        delay(3_000)
                    }
                } else {
                    respondText(
                        rpcResult(
                            request.id,
                            """{"kind":"task","id":"$recordedTaskId","contextId":"c","status":{"state":"canceled"}}""",
                        ),
                        ContentType.Application.Json,
                    )
                }
            }
            val session = connectTo(agent)
            session.sendText("go")
            session.eventsUntil {
                it is A2aSessionEvent.TaskState && it.state == A2aTaskState.SUBMITTED
            }
            runBlocking { session.cancel() }
            session.eventsUntil {
                it is A2aSessionEvent.TaskState && it.state == A2aTaskState.CANCELED
            }
            session.close()
            assertEquals("tasks/cancel", agent.requests.last().method)
        }
    }

    @Test
    fun closeWhileACancelIsInFlightLetsNoExceptionEscape() {
        // WORKING, then as many texts as `events` buffers, then a new state: with only WORKING
        // read, the worker parks
        // reporting that state, so the cancel's own report waits behind it with its request already
        // answered.
        val texts = (0 until 64).joinToString(",") { """{"text":"p$it"}""" }
        v10Agent { request ->
            when (request.method) {
                "SendStreamingMessage" ->
                    respondSse(
                        listOf(
                                taskWorking,
                                """{"statusUpdate":{"taskId":"task-uuid","status":{"state":"TASK_STATE_WORKING","message":{"role":"ROLE_AGENT","parts":[$texts]}}}}""",
                                """{"statusUpdate":{"taskId":"task-uuid","status":{"state":"TASK_STATE_INPUT_REQUIRED"}}}""",
                            )
                            .map { rpcResult(request.id, it) }
                    )
                else ->
                    respondText(
                        rpcResult(
                            request.id,
                            """{"id":"task-uuid","status":{"state":"TASK_STATE_CANCELED"}}""",
                        ),
                        ContentType.Application.Json,
                    )
            }
        }
            .use { agent ->
                val session = connectTo(agent)
                session.sendText("go")
                session.eventsUntil {
                    it is A2aSessionEvent.TaskState && it.state == A2aTaskState.WORKING
                }
                // cancel() reports on the caller's coroutine, which close() does not cancel: its
                // event meets a closed stream.
                val outcome =
                    runBlocking(Dispatchers.Default) {
                        withTimeout(10_000) {
                            val cancel = async { runCatching { session.cancel() } }
                            while (agent.requests.none { it.method == "CancelTask" }) delay(10)
                            delay(
                                500
                            ) // the answer is read and the cancel waits to report; an early close
                            // only weakens the test
                            session.close()
                            cancel.await()
                        }
                    }
                // Whether close() finds the cancel reporting or still asking, it returns.
                assertTrue(outcome.isSuccess, "$outcome")
            }
    }

    /**
     * An agent whose turn stays `WORKING` and whose `CancelTask` answer waits for [release];
     * [cancelArrived] completes when the `CancelTask` request has reached it.
     */
    private fun workingAgent(
        release: CompletableDeferred<Unit>,
        cancelArrived: CompletableDeferred<Unit> = CompletableDeferred(),
    ) = v10Agent { request ->
        when (request.method) {
            "SendStreamingMessage" ->
                respondBytesWriter(ContentType.Text.EventStream) {
                    writeStringUtf8("data: ${rpcResult(request.id, taskWorking)}\n\n")
                    flush()
                    release.await()
                }
            else -> {
                cancelArrived.complete(Unit)
                release.await()
                respondText(
                    rpcResult(
                        request.id,
                        """{"id":"task-uuid","status":{"state":"TASK_STATE_CANCELED"}}""",
                    ),
                    ContentType.Application.Json,
                )
            }
        }
    }

    @Test
    fun cancelAfterCloseReturnsWithoutARequestAndLeavesTheCallerRunning() {
        val release = CompletableDeferred<Unit>()
        workingAgent(release).use { agent ->
            try {
                val session = connectTo(agent)
                session.sendText("go")
                session.eventsUntil {
                    it is A2aSessionEvent.TaskState && it.state == A2aTaskState.WORKING
                }
                session.close()
                // The task is still WORKING for the session, so nothing but the closed session
                // stops this cancel.
                val after =
                    runBlocking(Dispatchers.Default) {
                        withTimeout(10_000) {
                            async {
                                session.cancel()
                                "the caller went on"
                            }
                                .await()
                        }
                    }
                assertEquals("the caller went on", after)
                assertEquals(emptyList(), agent.requests.filter { it.method == "CancelTask" })
            } finally {
                release.complete(Unit)
            }
        }
    }

    @Test
    fun closeWhileTheCancelRequestIsInFlightReturnsAndLeavesTheCallerRunning() {
        val release = CompletableDeferred<Unit>()
        val cancelArrived = CompletableDeferred<Unit>()
        workingAgent(release, cancelArrived).use { agent ->
            try {
                val session = connectTo(agent)
                session.sendText("go")
                session.eventsUntil {
                    it is A2aSessionEvent.TaskState && it.state == A2aTaskState.WORKING
                }
                val after =
                    runBlocking(Dispatchers.Default) {
                        withTimeout(10_000) {
                            val cancel = async {
                                session.cancel()
                                "the caller went on"
                            }
                            // The agent holds the answer until `release`, so the request is in
                            // flight when close() runs.
                            cancelArrived.await()
                            session.close()
                            cancel.await()
                        }
                    }
                assertEquals("the caller went on", after)
            } finally {
                release.complete(Unit)
            }
        }
    }

    @Test
    fun aCallerCancelledDuringCancelStillSeesItsOwnCancellation() {
        val release = CompletableDeferred<Unit>()
        val cancelArrived = CompletableDeferred<Unit>()
        workingAgent(release, cancelArrived).use { agent ->
            val session = connectTo(agent)
            try {
                session.sendText("go")
                session.eventsUntil {
                    it is A2aSessionEvent.TaskState && it.state == A2aTaskState.WORKING
                }
                // What cancel() itself gave its caller, read apart from the caller's job, which is
                // cancelled either way.
                val seen = CompletableDeferred<Result<Unit>>()
                val outcome =
                    runBlocking(Dispatchers.Default) {
                        withTimeout(10_000) {
                            val caller = launch { seen.complete(runCatching { session.cancel() }) }
                            cancelArrived.await()
                            caller.cancel()
                            seen.await()
                        }
                    }
                assertIs<CancellationException>(outcome.exceptionOrNull(), "$outcome")
            } finally {
                release.complete(Unit)
                session.close()
            }
        }
    }

    @Test
    fun closeWhileTheWorkerIsStillEmittingLetsNoExceptionEscape() {
        // One A2UI part of undecodable messages: the worker reports each as its own event without
        // suspending (fewer
        // than `events` buffers), so a close() on the first event finds it running, not parked
        // where cancellation ends it.
        val junk = JsonArray(List(60) { buildJsonObject { put("junk", "x".repeat(200 * 1024)) } })
        val part =
            A2aJson.encodeToString(PartV10.serializer(), a2uiPartV10(emptyList()).copy(data = junk))
        val escaped = CopyOnWriteArrayList<Throwable>()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        // The handler is process-wide, so only the exception this test is about is collected.
        Thread.setDefaultUncaughtExceptionHandler { _, e ->
            if (e is ClosedSendChannelException) escaped += e
        }
        try {
            v10Agent { request ->
                respondSse(
                    listOf(
                        rpcResult(
                            request.id,
                            """{"artifactUpdate":{"taskId":"task-uuid","artifact":{"parts":[$part]}}}""",
                        )
                    )
                )
            }
                .use { agent ->
                    val big = 16 * 1024 * 1024
                    val session =
                        connectTo(
                            agent,
                            A2aLimits(
                                maxEventBytes = big,
                                maxLineBytes = big,
                                maxBytesPerSecond = big,
                            ),
                        )
                    session.sendText("go")
                    session.eventsUntil { it is A2aSessionEvent.Failed }
                    session.close()
                    Thread.sleep(
                        300
                    ) // the worker has no handle to join; what is left of its loop takes
                    // milliseconds
                }
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }
        assertEquals(emptyList(), escaped.map { it.toString() })
    }
}

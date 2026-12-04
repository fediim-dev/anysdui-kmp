package dev.fediim.anysdui.a2a

import dev.fediim.anysdui.a2a.model.JsonRpcRequest
import dev.fediim.anysdui.a2a.model.decodeA2uiPayload
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.AnysduiPlatform
import io.ktor.client.HttpClient
import io.ktor.client.request.preparePost
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.Url
import io.ktor.http.contentType
import kotlin.concurrent.Volatile
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedSendChannelException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The A2A protocol version a session speaks, chosen from the agent card (RFC-0004 B.1). */
enum class A2aVersion {
    V0_3,
    V1_0,
}

/** A task's state as the session reports it, the same for both A2A versions. */
enum class A2aTaskState {
    SUBMITTED,
    WORKING,
    INPUT_REQUIRED,
    AUTH_REQUIRED,
    COMPLETED,
    CANCELED,
    FAILED,
    REJECTED,
    UNKNOWN,
}

/** What an [A2aSession] reports, in the order the agent sent it. */
sealed interface A2aSessionEvent {
    /**
     * The A2UI messages of one agent part, in order; apply each to the session's own `SurfaceHost`.
     * [A2aTransport] also uses it to hand a local `A2uiError` to the app.
     */
    data class A2ui(val messages: List<A2uiMessage>) : A2aSessionEvent

    /** One agent text part, verbatim and untrusted; the SDK never logs it. */
    data class Text(val text: String) : A2aSessionEvent

    /** The task [taskId] entered [state]; `AUTH_REQUIRED` keeps the stream open (RFC-0004 B.4). */
    data class TaskState(val taskId: String, val state: A2aTaskState) : A2aSessionEvent

    /**
     * A failure; it ends at most the current turn, and the session stays usable until `close()`.
     */
    data class Failed(val error: A2aError) : A2aSessionEvent

    /**
     * The agent's turn is over, whatever ended it (a terminal or `INPUT_REQUIRED` state, a
     * task-less message, a failure or a drop). [Invariant] Emitted once per turn, after every other
     * event of that turn; not emitted when the turn is cancelled or the session is closed. A
     * `SurfaceHost` uses it to tell a child that did not arrive from one still to come.
     */
    data object TurnEnded : A2aSessionEvent
}

/** Why an A2A call or stream failed. */
enum class A2aErrorKind {
    INVALID_ORIGIN,
    INSECURE_TRANSPORT,
    INVALID_HEADER,
    REDIRECT,
    HTTP_STATUS,
    TOO_LARGE,
    TOO_DEEP,
    TOO_MANY_PARTS,
    RATE_EXCEEDED,
    TIMEOUT,
    MALFORMED,
    RPC_ERROR,
    UNSUPPORTED_AGENT,
    UNREACHABLE,
    STREAM_LOST,
    OUTBOUND_TOO_LARGE,
    QUEUE_FULL,
    INVALID_A2UI_MESSAGE,
    CREDENTIALS,
}

/**
 * A failure with its [kind]; [rpcCode] is the agent's JSON-RPC error code for `RPC_ERROR`.
 *
 * [Invariant] [message] never carries credentials, and quotes agent text only through a bounded,
 * sanitised echo in which an agent's echo of the request's own secret is redacted. `CREDENTIALS`
 * means the app's [A2aCredentials] gave no secret for any requirement of the card, or failed.
 */
data class A2aError(val kind: A2aErrorKind, val message: String, val rpcCode: Int? = null)

/**
 * Thrown by [A2aAgentConnection.connect]; a session reports failures as [A2aSessionEvent.Failed]
 * instead.
 */
class A2aException(val error: A2aError) : Exception(error.message) {
    internal constructor(
        kind: A2aErrorKind,
        message: String,
        rpcCode: Int? = null,
    ) : this(A2aError(kind, message, rpcCode))
}

/**
 * One conversation with an A2A agent over JSON-RPC and SSE, created by
 * [A2aAgentConnection.connect]. Turns run one at a time, and sends queued during a turn go out
 * together as the next; ids are the agent's, in memory only (C3). [Invariant] Every agent payload
 * is bounded by [A2aLimits] before it is parsed; one oversized or undecodable A2UI message is
 * reported and skipped, while a protocol violation fails the turn (RFC-0004 B.8). [Invariant]
 * Incoming messages are never deduplicated or correlated by `messageId`, which an agent may omit.
 * [Anti-Pattern] Do not feed two sessions into one `SurfaceHost`: a surface host belongs to one
 * agent (B.4).
 */
@OptIn(ExperimentalUuidApi::class)
class A2aSession
internal constructor(
    private val client: HttpClient,
    private val endpoint: Url,
    private val wire: A2aWire,
    private val extensionUri: String?,
    private val extensionCatalogIds: List<String>,
    private val rendererCapabilities: JsonObject,
    private val platform: AnysduiPlatform?,
    private val limits: A2aLimits,
    private val retryBaseDelayMs: Long,
    private val auth: A2aAuth?,
) {
    val negotiatedVersion: A2aVersion
        get() = wire.version

    /**
     * The A2UI extension this session activates; null when the card advertises none that the SDK
     * requests.
     *
     * [Invariant] Taken, like [agentCatalogIds], from the card the session selected (an extended
     * card included).
     */
    val a2uiExtensionUri: String?
        get() = extensionUri

    /**
     * `supportedCatalogIds` of the extension in [a2uiExtensionUri], in card order; empty when that
     * is null.
     *
     * [Invariant] The ids are the agent's untrusted strings: a caller sanitises them before
     * display.
     */
    val agentCatalogIds: List<String>
        get() = extensionCatalogIds

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val eventChannel = Channel<A2aSessionEvent>(EVENT_BUFFER)
    private val outbound = Channel<Outbound>(limits.maxQueuedOutbound)

    /**
     * The session's single ordered event stream; collect it once. It applies backpressure: a turn
     * waits while 64 events are unread.
     */
    val events: Flow<A2aSessionEvent> = eventChannel.receiveAsFlow()

    // Turn state, written only by the turn worker; [cancel] reads the state, then the task id.
    // [reported] is guarded by reportLock.
    private var contextId: String? = null
    @Volatile private var taskId: String? = null
    @Volatile private var state: A2aTaskState? = null
    private var reported: Pair<String, A2aTaskState>? = null
    private val reportLock = Mutex()

    // Part kinds already taken from the current task's status messages (plan L6); one task at a
    // time, so an agent
    // cycling task ids cannot grow it.
    private var kindsTaskId: String? = null
    private val statusKinds = mutableSetOf<PartKind>()

    init {
        scope.launch {
            for (first in outbound) {
                val batch = mutableListOf(first)
                while (true) batch += outbound.tryReceive().getOrNull() ?: break
                try {
                    runTurn(batch)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: A2aException) {
                    emit(A2aSessionEvent.Failed(e.error))
                } catch (e: Exception) {
                    emit(
                        A2aSessionEvent.Failed(
                            A2aError(A2aErrorKind.MALFORMED, "turn failed: ${e::class.simpleName}")
                        )
                    )
                }
                emit(A2aSessionEvent.TurnEnded)
            }
        }
    }

    /**
     * Queues [text] as a user message; [dataModel] maps each `sendDataModel` surface id to its data
     * model.
     */
    fun sendText(text: String, dataModel: Map<String, JsonObject> = emptyMap()) =
        enqueue(Outbound(listOf(text), emptyList(), dataModel))

    /**
     * Queues renderer [messages] (actions, function calls and responses) as one A2UI part set in
     * the same context.
     */
    fun sendA2ui(messages: List<A2uiMessage>, dataModel: Map<String, JsonObject> = emptyMap()) =
        enqueue(Outbound(emptyList(), messages, dataModel))

    /**
     * Asks the agent to cancel the current turn's task and reports the state it returns; a no-op
     * before the turn has a task or after its stream reports a terminal state (`INPUT_REQUIRED`
     * stays cancellable). Failures are [A2aSessionEvent.Failed].
     *
     * [Invariant] On a closed session it returns without effect: no request, no event, no throw. A
     * [close] during its request ends the request, and it returns the same way. Any cancellation of
     * its request other than the caller's own ends it without an event. The state is reported on
     * the caller's coroutine, so a caller cancelled before the answer reports none.
     *
     * @throws kotlinx.coroutines.CancellationException when the caller's coroutine is cancelled.
     */
    suspend fun cancel() {
        // The worker clears the task id only after the turn's last event is out, so a terminal
        // state is checked first.
        if (state?.let { it.endsTurn() && it != A2aTaskState.INPUT_REQUIRED } == true) return
        val id = taskId ?: return
        try {
            val request =
                JsonRpcRequest(JsonPrimitive(newId()), wire.cancelMethod, wire.cancelParams(id))
            // In the session's scope, so that close() ends a request in flight and a closed session
            // starts none.
            val call = scope.async {
                val credentials = auth?.headers()
                withReadTimeout {
                    client
                        .preparePost(endpoint) {
                            a2aRequest(
                                request,
                                streaming = false,
                                wire,
                                extensionUri,
                                credentials?.headers.orEmpty(),
                            )
                        }
                        .execute { response ->
                            requireSuccess(response)
                            parseRpcResult(
                                readBounded(response.bodyAsChannel(), limits.maxBodyBytes)
                                    .decodeToString(),
                                request.id,
                                limits.maxJsonDepth,
                                credentials?.secrets.orEmpty(),
                            )
                        }
                }
            }
            val result =
                try {
                    call.await()
                } finally {
                    call.cancel()
                }
            val cancelled =
                try {
                    wire.decodeCancelled(result)
                } catch (_: SerializationException) {
                    throw A2aException(A2aErrorKind.MALFORMED, "cancel result is not a task")
                }
            report(id, cancelled)
        } catch (e: CancellationException) {
            // The caller's own cancellation goes on; any other is the closed session's, which is
            // not the caller's to end on.
            currentCoroutineContext().ensureActive()
        } catch (e: A2aException) {
            emit(A2aSessionEvent.Failed(e.error))
        } catch (e: Exception) {
            emit(
                A2aSessionEvent.Failed(
                    A2aError(A2aErrorKind.UNREACHABLE, "cancel failed: ${e::class.simpleName}")
                )
            )
        }
    }

    /**
     * Ends the session: stops the current turn and a [cancel] in flight, drops queued sends and
     * closes the SDK's client, not the engine.
     */
    fun close() {
        scope.cancel()
        outbound.close()
        eventChannel.close()
        client.close()
    }

    private fun enqueue(item: Outbound) {
        if (outbound.trySend(item).isFailure) {
            eventChannel.trySend(
                A2aSessionEvent.Failed(
                    A2aError(
                        A2aErrorKind.QUEUE_FULL,
                        "more than ${limits.maxQueuedOutbound} queued sends",
                    )
                )
            )
        }
    }

    /**
     * Sends [event]; a no-op once [close] has closed the stream, since an event that races it has
     * no reader left.
     */
    private suspend fun emit(event: A2aSessionEvent) {
        try {
            eventChannel.send(event)
        } catch (_: ClosedSendChannelException) {}
    }

    /** Emits a task state once per change, whether the stream or [cancel] saw it first. */
    private suspend fun report(taskId: String, newState: A2aTaskState) = reportLock.withLock {
        val key = taskId to newState
        if (key != reported) {
            reported = key
            emit(A2aSessionEvent.TaskState(taskId, newState))
        }
    }

    private suspend fun runTurn(batch: List<Outbound>) {
        // A turn continues the previous task only when the agent asked for input; otherwise it
        // starts fresh, so a
        // drop or a cancel never reaches a finished task.
        if (state != A2aTaskState.INPUT_REQUIRED) {
            taskId = null
            state = null
        }
        kindsTaskId = null
        statusKinds.clear()
        val dataModel = batch.last().dataModel
        val metadata = turnMetadata(rendererCapabilities, platform, dataModel)
        val params =
            wire.sendParams(
                messageId = newId(),
                contextId = contextId,
                taskId = taskId,
                texts = batch.flatMap { it.texts },
                a2ui = batch.flatMap { it.a2ui },
                metadata = metadata,
            )
        val request = JsonRpcRequest(JsonPrimitive(newId()), wire.streamMethod, params)
        if (encodeRequest(request).encodeToByteArray().size > limits.maxOutboundBytes) {
            throw A2aException(
                A2aErrorKind.OUTBOUND_TOO_LARGE,
                "message over ${limits.maxOutboundBytes} bytes",
            )
        }
        if (stream(request, resubscribing = false) == StreamEnd.DROPPED) resubscribe()
        // A turn that ended normally keeps its task only while the agent waits for input.
        if (state != A2aTaskState.INPUT_REQUIRED) taskId = null
    }

    /**
     * Resubscribes to the current task after a drop (plan L13), up to `maxResubscribeAttempts`
     * times.
     */
    private suspend fun resubscribe() {
        val id =
            taskId
                ?: throw A2aException(
                    A2aErrorKind.STREAM_LOST,
                    "stream dropped before the agent named a task",
                )
        repeat(limits.maxResubscribeAttempts) { attempt ->
            delay(retryBaseDelayMs shl attempt)
            val request =
                JsonRpcRequest(
                    JsonPrimitive(newId()),
                    wire.resubscribeMethod,
                    wire.resubscribeParams(id),
                )
            if (stream(request, resubscribing = true) == StreamEnd.COMPLETE) return
        }
        throw A2aException(
            A2aErrorKind.STREAM_LOST,
            "stream lost after ${limits.maxResubscribeAttempts} resubscribe attempts",
        )
    }

    /**
     * Runs one streaming call. Returns `COMPLETE` when the turn ended (a terminal or
     * `INPUT_REQUIRED` state, 0.3 `final`, or a task-less message) and `DROPPED` when the
     * connection ended or failed first. The response headers must arrive within `readTimeoutMs`
     * (`TIMEOUT`); agent data never counts as a drop (plan L29).
     */
    private suspend fun stream(request: JsonRpcRequest, resubscribing: Boolean): StreamEnd {
        return try {
            // Asked before the headers watchdog starts, so a slow provider is not agent silence.
            val credentials = auth?.headers()
            val turn =
                TurnReader(
                    request.id,
                    RateWindow(limits.maxMessagesPerSecond, limits.maxBytesPerSecond),
                    resubscribing,
                    credentials?.secrets.orEmpty(),
                )
            coroutineScope {
                val headersWatchdog = launch {
                    delay(limits.readTimeoutMs)
                    throw A2aException(
                        A2aErrorKind.TIMEOUT,
                        "no response within ${limits.readTimeoutMs} ms",
                    )
                }
                try {
                    streamResponse(request, turn, credentials?.headers.orEmpty()) {
                        headersWatchdog.cancel()
                    }
                } finally {
                    headersWatchdog.cancel()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: A2aException) {
            throw e
        } catch (_: Exception) {
            // Transport failures only: each engine has its own types (IOException on JVM, JsError
            // on web).
            StreamEnd.DROPPED
        }
    }

    private suspend fun streamResponse(
        request: JsonRpcRequest,
        turn: TurnReader,
        authHeaders: Map<String, String>,
        onHeaders: () -> Unit,
    ): StreamEnd =
        client
            .preparePost(endpoint) {
                a2aRequest(request, streaming = true, wire, extensionUri, authHeaders)
            }
            .execute { response ->
                onHeaders()
                requireSuccess(response)
                val channel = response.bodyAsChannel()
                if (response.contentType()?.match(ContentType.Text.EventStream) == true) {
                    val reader =
                        A2aSseReader(
                            channel,
                            limits.maxEventBytes,
                            limits.maxLineBytes,
                            limits.sseIdleTimeoutMs,
                        )
                    while (true) {
                        val data = reader.next() ?: break
                        if (turn.accept(data)) return@execute StreamEnd.COMPLETE
                    }
                    StreamEnd.DROPPED
                } else {
                    val body = withReadTimeout { readBounded(channel, limits.maxBodyBytes) }
                    if (turn.accept(body.decodeToString())) StreamEnd.COMPLETE
                    else StreamEnd.DROPPED
                }
            }

    private inner class TurnReader(
        val requestId: JsonPrimitive,
        val rate: RateWindow,
        var snapshotPending: Boolean,
        val secrets: List<String>,
    ) {
        /**
         * Applies one JSON-RPC response; true when the turn is over. Any failure is an
         * [A2aException], never a drop.
         */
        suspend fun accept(text: String): Boolean =
            try {
                acceptChecked(text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: A2aException) {
                throw e
            } catch (e: Exception) {
                throw A2aException(
                    A2aErrorKind.MALFORMED,
                    "result does not match the A2A ${wire.version} schema",
                )
            }

        private suspend fun acceptChecked(text: String): Boolean {
            val items =
                wire.decodeResult(parseRpcResult(text, requestId, limits.maxJsonDepth, secrets))
            // After a resubscribe, the first Task snapshot supplies ids and state only (plan L14).
            val skipParts = snapshotPending && items.any { it.snapshot }
            snapshotPending = false
            var over = false
            for (item in items) {
                over = apply(item, skipParts) || over
            }
            return over
        }

        private suspend fun apply(item: StreamItem, skipParts: Boolean): Boolean {
            for (id in listOfNotNull(item.contextId, item.taskId)) {
                if (id.length > MAX_ID_CHARS)
                    throw A2aException(
                        A2aErrorKind.MALFORMED,
                        "id longer than $MAX_ID_CHARS characters",
                    )
            }
            item.contextId?.takeIf { it.isNotEmpty() }?.let { contextId = it }
            item.taskId?.takeIf { it.isNotEmpty() }?.let { taskId = it }
            item.state?.let { newState ->
                state = newState
                report(taskId ?: "", newState)
            }
            if (!skipParts) applyParts(item)
            return item.final ||
                item.state?.endsTurn() == true ||
                (item.source == PartSource.MESSAGE && item.taskId.isNullOrEmpty())
        }

        private suspend fun applyParts(item: StreamItem) {
            val task = item.taskId ?: ""
            if (task != kindsTaskId) {
                kindsTaskId = task
                statusKinds.clear()
            }
            for (part in item.parts) {
                if (item.source == PartSource.ARTIFACT && part.kind in statusKinds) continue
                if (item.source != PartSource.ARTIFACT) statusKinds += part.kind
                when (part.kind) {
                    PartKind.TEXT -> emit(A2aSessionEvent.Text(part.text.orEmpty()))
                    PartKind.A2UI -> applyA2ui(part.data)
                }
            }
        }

        private suspend fun applyA2ui(data: JsonElement?) {
            val elements = if (data is JsonArray) data.toList() else listOfNotNull(data)
            val messages = mutableListOf<A2uiMessage>()
            for (element in elements) {
                val size = element.toString().encodeToByteArray().size
                if (!rate.admit(size)) {
                    throw A2aException(
                        A2aErrorKind.RATE_EXCEEDED,
                        "stream over ${limits.maxMessagesPerSecond} messages or ${limits.maxBytesPerSecond} bytes per second",
                    )
                }
                if (size > limits.maxA2uiMessageBytes) {
                    emit(
                        A2aSessionEvent.Failed(
                            A2aError(
                                A2aErrorKind.TOO_LARGE,
                                "A2UI message over ${limits.maxA2uiMessageBytes} bytes skipped",
                            )
                        )
                    )
                    continue
                }
                val decoded =
                    if (element is JsonObject) decodeA2uiPayload(element).single() else null
                if (decoded?.isSuccess == true) {
                    messages += decoded.getOrThrow()
                } else {
                    emit(
                        A2aSessionEvent.Failed(
                            A2aError(
                                A2aErrorKind.INVALID_A2UI_MESSAGE,
                                "undecodable A2UI message skipped",
                            )
                        )
                    )
                }
            }
            if (messages.isNotEmpty()) emit(A2aSessionEvent.A2ui(messages))
        }
    }

    private suspend fun <T> withReadTimeout(block: suspend () -> T): T =
        try {
            withTimeout(limits.readTimeoutMs) { block() }
        } catch (_: TimeoutCancellationException) {
            throw A2aException(
                A2aErrorKind.TIMEOUT,
                "no complete answer within ${limits.readTimeoutMs} ms",
            )
        }

    private fun newId(): String = Uuid.random().toString()

    private class Outbound(
        val texts: List<String>,
        val a2ui: List<A2uiMessage>,
        val dataModel: Map<String, JsonObject>,
    )

    private enum class StreamEnd {
        COMPLETE,
        DROPPED,
    }

    private companion object {
        const val EVENT_BUFFER = 64
        const val MAX_ID_CHARS = 1024
    }
}

private fun A2aTaskState.endsTurn(): Boolean =
    when (this) {
        A2aTaskState.COMPLETED,
        A2aTaskState.CANCELED,
        A2aTaskState.FAILED,
        A2aTaskState.REJECTED,
        A2aTaskState.INPUT_REQUIRED -> true
        else -> false
    }

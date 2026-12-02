package dev.fediim.anysdui.transport.ktor

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.AnysduiPlatform
import dev.fediim.anysdui.runtime.SduiTransport
import dev.fediim.anysdui.runtime.SentMessageLog
import dev.fediim.anysdui.runtime.detectedAnysduiPlatform
import dev.fediim.anysdui.runtime.diagnosticText
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.exceedsJsonDepth
import io.ktor.client.*
import io.ktor.client.plugins.HttpRedirect
import io.ktor.client.plugins.pluginOrNull
import io.ktor.client.plugins.websocket.*
import io.ktor.websocket.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*

/**
 * Connection lifecycle states for [WebSocketTransport].
 *
 * Emitted sequentially across connection attempts, handshakes, and transport teardown.
 *
 * [Invariant] [Connected] is only emitted after the A2UI C3 `helloAck` handshake frame has been
 * successfully received and validated, never upon raw socket establishment.
 */
sealed class WebSocketConnectionState {
    /** Client is not connected to a remote server. */
    data object Disconnected : WebSocketConnectionState()

    /** Socket connection attempt or protocol handshake is in progress. */
    data object Connecting : WebSocketConnectionState()

    /** Socket is established and C3 `helloAck` handshake succeeded. */
    data object Connected : WebSocketConnectionState()

    /**
     * Connection attempt or session failed with [error].
     *
     * @param error Human-readable description of the network or protocol failure; for a server
     *   `helloErr`, the server's message.
     */
    data class Failed(val error: String) : WebSocketConnectionState()
}

/**
 * Real WebSocket client transport implementing [SduiTransport]. Connects to `/a2ui`, performs the
 * C3 handshake (hello -> helloAck), and pipes messages. The `hello` carries
 * `a2uiRendererCapabilities: {"1.0": {supportedCatalogIds}}` (the spec capabilities object) with
 * [assetFormats] and `anysduiPlatform` ([platform]) as top-level siblings.
 *
 * Reconnection: a failed attempt is retried after a random wait of half to all of the backoff (1 s,
 * doubling to 30 s) until [close] or more than [maxConsecutiveDecodeFailures] violations in a row.
 * A well-formed `helloErr` first frame (a JSON string `message`) stops it: no retry, [incoming]
 * completes and [connectionState] stays [WebSocketConnectionState.Failed] until [close], with the
 * text [helloErrFailureMessage] gives for the server's message. A `helloErr` is not a violation.
 *
 * @param assetFormats Preferred 3D asset format extensions (e.g. `listOf("usdz")`).
 * @param maxConsecutiveDecodeFailures Violations tolerated before terminating connection.
 * @param maxFrameSizeBytes Maximum inbound frame size in bytes (defaults to 1 MB per CONSTRAINTS.md
 *   C6).
 * @param maxPayloadSizeBytes Maximum inbound message payload size in bytes (defaults to 256 KB per
 *   CONSTRAINTS.md C6).
 * @param path The request path. It must not carry credentials: an engine message passed on can
 *   repeat the request URL with its query (Ktor timeouts print `[url=…]`); put credentials in
 *   [headers].
 * @param isSecure When true, connects over secure WebSocket (`wss://`) instead of `ws://`.
 * @param headers Custom HTTP request headers attached to the initial WebSocket upgrade request
 *   (e.g. Cloudflare Service Tokens). In a browser (JS or Wasm target) they are not sent: the
 *   browser's WebSocket API takes no request headers, and Ktor passes it only the
 *   `Sec-WebSocket-Protocol` values, as subprotocols. A carriage return or line feed is removed
 *   from a name or value. A header whose name is then not an HTTP token, or whose value holds
 *   anything but visible ASCII, spaces and tabs, is not sent: each connection attempt fails at once
 *   with a fixed [WebSocketConnectionState.Failed] text that repeats neither the name nor the
 *   value, and the transport keeps retrying as for any other connect failure until it is closed. A
 *   name Ktor reserves for the engine (`Upgrade`, `Transfer-Encoding`) fails with Ktor's own text,
 *   which names that header and not its value. A failure text that would be passed on and contains
 *   a configured value of 8 or more characters, as sent, is replaced by a fixed text.
 * @param platform Sent as the hello's `anysduiPlatform` hint to every server; defaults to
 *   [detectedAnysduiPlatform], and null sends no hint.
 * @param client Optional pre-configured [HttpClient], used as it is: when [headers] carry
 *   credentials, neither the client nor its engine may follow redirects, because the transport
 *   cannot turn them off on an injected client. Headers set on an injected client (such as
 *   `DefaultRequest` or engine interceptors) are neither pre-checked nor guarded.
 * @param onMessageSent Optional listener invoked whenever an outbound message is queued, on the
 *   thread that called [send], which can be any thread; never for a refused message.
 * @param onStateChanged Optional listener invoked on connection lifecycle state transitions.
 *
 * [Invariant] Frame decode failures emit a renderer->agent [A2uiError] message without immediate
 * teardown. [Invariant] The client this transport builds never follows a redirect, so [headers]
 * reach only the configured host and port. [Anti-Pattern] Do not inject a client that follows
 * redirects (Ktor `followRedirects`, or an engine setting that follows by itself) when [headers]
 * carry credentials: Ktor re-sends every custom header to the redirect target, and drops
 * `Authorization` only when the target's authority (user info, host, and a port other than the
 * scheme's default) differs. A transport constructed with [headers] that are not empty and an
 * injected client that has Ktor's `HttpRedirect` plugin reports a warning through [SduiDiagnostics]
 * and uses the client all the same; a warning the diagnostics still remember is not repeated, and
 * an engine that follows by itself is not detected.
 */
class WebSocketTransport(
    private val host: String,
    private val port: Int,
    private val path: String = "/a2ui",
    private val supportedCatalogIds: List<String>,
    val assetFormats: List<String> = emptyList(),
    val maxConsecutiveDecodeFailures: Int = DEFAULT_MAX_CONSECUTIVE_DECODE_FAILURES,
    val maxFrameSizeBytes: Long = DEFAULT_MAX_FRAME_SIZE_BYTES,
    val maxPayloadSizeBytes: Int =
        minOf(
            DEFAULT_MAX_PAYLOAD_SIZE_BYTES,
            maxFrameSizeBytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
        ),
    val isSecure: Boolean = false,
    val headers: Map<String, String> = emptyMap(),
    private val platform: AnysduiPlatform? = detectedAnysduiPlatform(),
    client: HttpClient? = null,
    private val onMessageSent: ((A2uiMessage) -> Unit)? = null,
    private val onStateChanged: ((WebSocketConnectionState) -> Unit)? = null,
) : SduiTransport, AutoCloseable {

    init {
        require(maxFrameSizeBytes > 0) {
            "maxFrameSizeBytes must be positive, was $maxFrameSizeBytes"
        }
        require(maxPayloadSizeBytes in 1..maxFrameSizeBytes) {
            "maxPayloadSizeBytes ($maxPayloadSizeBytes) must be between 1 and maxFrameSizeBytes ($maxFrameSizeBytes)"
        }
        require(maxConsecutiveDecodeFailures >= 0) {
            "maxConsecutiveDecodeFailures cannot be negative, was $maxConsecutiveDecodeFailures"
        }
    }

    private val _connectionState =
        MutableStateFlow<WebSocketConnectionState>(WebSocketConnectionState.Disconnected)

    /**
     * Observable stream of connection lifecycle transitions.
     *
     * [Invariant] Always initialised to [WebSocketConnectionState.Disconnected] prior to
     * collection.
     */
    val connectionState: StateFlow<WebSocketConnectionState> = _connectionState.asStateFlow()

    private fun updateState(newState: WebSocketConnectionState) {
        _connectionState.value = newState
        onStateChanged?.invoke(newState)
    }

    @kotlin.concurrent.Volatile private var isClosed = false

    private val ownsClient = client == null
    val client: HttpClient =
        client
            ?: HttpClient {
                followRedirects = false
                install(WebSockets)
            }

    init {
        if (headers.isNotEmpty() && this.client.pluginOrNull(HttpRedirect) != null) {
            SduiDiagnostics.reportOnce(REDIRECTING_CLIENT_WARNING)
        }
    }

    private val _sentMessages = SentMessageLog()
    /** The newest 256 messages [send] queued, oldest first; each read returns a copy. */
    val sentMessages: List<A2uiMessage>
        get() = _sentMessages.toList()

    private val outboundChannel = Channel<A2uiMessage>(MAX_QUEUED_OUTBOUND)

    /**
     * Queues [message] for the socket and returns.
     *
     * [Invariant] The queue holds 256 messages while it waits for a connection or a slow socket.
     * One more is refused: it is kept nowhere (not in [sentMessages], no `onMessageSent`) and
     * [SduiDiagnostics] gets one fixed line without the message. A message being written when a
     * connection ends is not sent again. A [close] from any thread before the connect starts no new
     * connection, so a message still queued is never sent, and a send after [close] queues up to
     * the bound and is never sent; nor is anything sent while [incoming] is not collected. A
     * [close] after that check, while `hello` and its ack run, lets that one connection finish its
     * handshake; with an injected client [close] stops the reconnect loop but does not end a live
     * session (the current one).
     */
    override fun send(message: A2uiMessage) {
        if (outboundChannel.trySend(message).isSuccess) {
            _sentMessages.add(message)
            onMessageSent?.invoke(message)
        } else {
            SduiDiagnostics.reportOnce(OUTBOUND_QUEUE_FULL)
        }
    }

    override fun close() {
        isClosed = true
        updateState(WebSocketConnectionState.Disconnected)
        if (ownsClient) {
            client.close()
        }
    }

    override val incoming: Flow<A2uiMessage> = channelFlow {
        var backoff = 1000L
        val json = A2uiJson
        var shouldReconnect = true
        var consecutiveDecodeFailures = 0
        var refusedByServer = false
        val httpClient = this@WebSocketTransport.client

        try {
            while (isActive && shouldReconnect && !isClosed) {
                var wireFrameViolationRecorded = false
                updateState(WebSocketConnectionState.Connecting)
                try {
                    val scheme = if (isSecure) "wss" else "ws"
                    val normalizedPath = if (path.startsWith("/")) path else "/$path"
                    val urlString = "$scheme://$host:$port$normalizedPath"
                    val customHeaders = this@WebSocketTransport.headers
                    httpClient.webSocket(
                        urlString = urlString,
                        request = {
                            for ((headerKey, headerValue) in customHeaders) {
                                if (headerKey.isNotBlank() && headerValue.isNotBlank()) {
                                    val sanitizedKey = cleanHeaderText(headerKey)
                                    val sanitizedValue = cleanHeaderText(headerValue)
                                    if (sanitizedKey.isNotBlank() && sanitizedValue.isNotBlank()) {
                                        // Before any engine sees it: Ktor and OkHttp each quote a
                                        // refused name or value in their error.
                                        if (!isSendableHeader(sanitizedKey, sanitizedValue))
                                            throw RefusedHeaderException()
                                        this.headers.append(sanitizedKey, sanitizedValue)
                                    }
                                }
                            }
                        },
                    ) {
                        // A close() after the loop's check but before this connect would otherwise
                        // still send hello and start the sender (check-then-connect window).
                        if (isClosed) return@webSocket
                        runCatching {
                            this.maxFrameSize =
                                if (this.maxFrameSize > 0)
                                    minOf(this.maxFrameSize, maxFrameSizeBytes)
                                else maxFrameSizeBytes
                        }

                        // 1. Perform C3 handshake
                        try {
                            val helloMsg = helloFrame(supportedCatalogIds, assetFormats, platform)
                            this@webSocket.send(Frame.Text(helloMsg.toString()))

                            val firstFrame = incoming.receive()
                            if (firstFrame !is Frame.Text) {
                                wireFrameViolationRecorded = true
                                consecutiveDecodeFailures++
                                if (consecutiveDecodeFailures > maxConsecutiveDecodeFailures) {
                                    shouldReconnect = false
                                }
                                close(
                                    CloseReason(
                                        CloseReason.Codes.VIOLATED_POLICY,
                                        "Handshake must be a text frame",
                                    )
                                )
                                throw IllegalStateException(
                                    "Expected text frame for helloAck, got $firstFrame"
                                )
                            }
                            if (firstFrame.data.size > maxFrameSizeBytes) {
                                wireFrameViolationRecorded = true
                                consecutiveDecodeFailures++
                                if (consecutiveDecodeFailures > maxConsecutiveDecodeFailures) {
                                    shouldReconnect = false
                                }
                                close(
                                    CloseReason(
                                        CloseReason.Codes.TOO_BIG,
                                        "Handshake frame size exceeds maximum allowed frame size of $maxFrameSizeBytes bytes",
                                    )
                                )
                                throw IllegalStateException(
                                    "Handshake frame size ${firstFrame.data.size} exceeds maxFrameSizeBytes $maxFrameSizeBytes"
                                )
                            }
                            if (firstFrame.data.size > maxPayloadSizeBytes) {
                                wireFrameViolationRecorded = true
                                consecutiveDecodeFailures++
                                if (consecutiveDecodeFailures > maxConsecutiveDecodeFailures) {
                                    shouldReconnect = false
                                }
                                close(
                                    CloseReason(
                                        CloseReason.Codes.VIOLATED_POLICY,
                                        "Handshake payload exceeds maximum allowed size of $maxPayloadSizeBytes bytes",
                                    )
                                )
                                throw IllegalStateException(
                                    "Handshake payload size ${firstFrame.data.size} exceeds maxPayloadSizeBytes $maxPayloadSizeBytes"
                                )
                            }
                            val ackText = firstFrame.readText()
                            // The depth check first: runCatching cannot catch a stack overflow on
                            // Kotlin/Native (#387).
                            val ackObj =
                                if (exceedsJsonDepth(ackText)) null
                                else
                                    runCatching { json.parseToJsonElement(ackText) as? JsonObject }
                                        .getOrNull()
                            val helloErrMessage =
                                if ((ackObj?.get("type") as? JsonPrimitive)?.content == "helloErr")
                                    (ackObj["message"] as? JsonPrimitive)
                                        ?.takeIf { it.isString }
                                        ?.content
                                else null
                            if (helloErrMessage != null) {
                                shouldReconnect = false
                                withTimeoutOrNull(500L) { closeReason.await() }
                                throw HelloErrException(helloErrMessage)
                            }
                            if (
                                ackObj == null ||
                                    ackObj["type"]?.jsonPrimitive?.content != "helloAck"
                            ) {
                                wireFrameViolationRecorded = true
                                consecutiveDecodeFailures++
                                if (consecutiveDecodeFailures > maxConsecutiveDecodeFailures) {
                                    shouldReconnect = false
                                }
                                close(
                                    CloseReason(
                                        CloseReason.Codes.VIOLATED_POLICY,
                                        "Expected valid helloAck payload",
                                    )
                                )
                                throw IllegalStateException("Expected helloAck, got: $ackText")
                            }
                        } catch (e: HelloErrException) {
                            throw e
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            val serverClose = withTimeoutOrNull(500L) { closeReason.await() }
                            if (serverClose != null && serverClose.message.isNotBlank()) {
                                throw IllegalStateException(serverClose.message, e)
                            }
                            throw e
                        }

                        // Handshake verified: client is now Connected
                        updateState(WebSocketConnectionState.Connected)

                        // 2. Start sender job to pipe outbound messages
                        val senderJob = launch {
                            for (msg in outboundChannel) {
                                val jsonStr = json.encodeToString(A2uiMessageSerializer, msg)
                                this@webSocket.send(Frame.Text(jsonStr))
                            }
                        }

                        try {
                            // 3. Pipe inbound messages with isolated per-frame decoding
                            for (frame in incoming) {
                                if (frame.data.size > maxFrameSizeBytes) {
                                    wireFrameViolationRecorded = true
                                    consecutiveDecodeFailures++
                                    if (consecutiveDecodeFailures > maxConsecutiveDecodeFailures) {
                                        shouldReconnect = false
                                    }
                                    close(
                                        CloseReason(
                                            CloseReason.Codes.TOO_BIG,
                                            "Frame size ${frame.data.size} exceeds maximum allowed frame size of $maxFrameSizeBytes bytes",
                                        )
                                    )
                                    break
                                }

                                if (frame !is Frame.Text) {
                                    wireFrameViolationRecorded = true
                                    consecutiveDecodeFailures++
                                    if (consecutiveDecodeFailures > maxConsecutiveDecodeFailures) {
                                        shouldReconnect = false
                                    }
                                    close(
                                        CloseReason(
                                            CloseReason.Codes.VIOLATED_POLICY,
                                            "A2UI protocol requires text frames; received ${frame.frameType.name}",
                                        )
                                    )
                                    break
                                }

                                if (frame.data.size > maxPayloadSizeBytes) {
                                    consecutiveDecodeFailures++
                                    val errorMsg =
                                        A2uiError.Surface(
                                            code = "PAYLOAD_TOO_LARGE",
                                            message =
                                                "Payload size ${frame.data.size} exceeds maximum allowed size of $maxPayloadSizeBytes bytes",
                                            surfaceId = "global",
                                        )
                                    this@WebSocketTransport.send(errorMsg)

                                    if (consecutiveDecodeFailures > maxConsecutiveDecodeFailures) {
                                        wireFrameViolationRecorded = true
                                        shouldReconnect = false
                                        close(
                                            CloseReason(
                                                CloseReason.Codes.VIOLATED_POLICY,
                                                "Exceeded maximum consecutive decode failures threshold ($maxConsecutiveDecodeFailures)",
                                            )
                                        )
                                        break
                                    }
                                    continue
                                }

                                var text = ""
                                val a2uiMsg =
                                    try {
                                        text = frame.readText()
                                        // Refused before any decoder sees it, the error's own
                                        // parse included (#387).
                                        if (exceedsJsonDepth(text)) throw FrameTooDeepException()
                                        json.decodeFromString(A2uiMessageSerializer, text)
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        consecutiveDecodeFailures++
                                        this@WebSocketTransport.send(decodeFailureError(text, e))

                                        if (
                                            consecutiveDecodeFailures > maxConsecutiveDecodeFailures
                                        ) {
                                            wireFrameViolationRecorded = true
                                            shouldReconnect = false
                                            close(
                                                CloseReason(
                                                    CloseReason.Codes.VIOLATED_POLICY,
                                                    "Exceeded maximum consecutive decode failures threshold ($maxConsecutiveDecodeFailures)",
                                                )
                                            )
                                            break
                                        }
                                        null
                                    } ?: continue
                                consecutiveDecodeFailures = 0
                                backoff = 1000L
                                this@channelFlow.send(a2uiMsg)
                            }
                        } finally {
                            senderJob.cancel()
                            val reason = withTimeoutOrNull(1000L) { closeReason.await() }
                            if (
                                reason?.code == CloseReason.Codes.TOO_BIG.code ||
                                    reason?.code == CloseReason.Codes.VIOLATED_POLICY.code
                            ) {
                                if (!wireFrameViolationRecorded) {
                                    wireFrameViolationRecorded = true
                                    consecutiveDecodeFailures++
                                    if (consecutiveDecodeFailures > maxConsecutiveDecodeFailures) {
                                        shouldReconnect = false
                                    }
                                }
                            }
                        }
                    }
                    if (!isClosed) {
                        updateState(WebSocketConnectionState.Failed("Connection closed by server"))
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    val helloErr = e as? HelloErrException ?: e.cause as? HelloErrException
                    if (helloErr != null) refusedByServer = true
                    if (e is FrameTooBigException || e.cause is FrameTooBigException) {
                        if (!wireFrameViolationRecorded) {
                            wireFrameViolationRecorded = true
                            consecutiveDecodeFailures++
                            if (consecutiveDecodeFailures > maxConsecutiveDecodeFailures) {
                                shouldReconnect = false
                            }
                        }
                    }
                    updateState(
                        WebSocketConnectionState.Failed(
                            if (helloErr != null)
                                helloErrFailureMessage(
                                    helloErr.serverMessage,
                                    headers.values.map { cleanHeaderText(it) },
                                )
                            else
                                connectFailureMessage(
                                    e.message,
                                    e::class.simpleName,
                                    host,
                                    port,
                                    headers.containsKey("CF-Access-Client-Id"),
                                    headers.values.map { cleanHeaderText(it) },
                                )
                        )
                    )
                }

                if (!isActive || !shouldReconnect || isClosed) break
                delay(reconnectDelay(backoff))
                backoff = (backoff * 2).coerceAtMost(30000L)
            }
        } finally {
            if (!refusedByServer || isClosed) updateState(WebSocketConnectionState.Disconnected)
        }
    }

    companion object {
        const val DEFAULT_MAX_CONSECUTIVE_DECODE_FAILURES = 10
        const val DEFAULT_MAX_FRAME_SIZE_BYTES = 1024 * 1024L
        const val DEFAULT_MAX_PAYLOAD_SIZE_BYTES = 256 * 1024
    }
}

/**
 * A custom header refused by [isSendableHeader]; its message is [REFUSED_HEADER] and names neither
 * the header nor its value.
 */
private class RefusedHeaderException : Exception(REFUSED_HEADER)

/** The text of [WebSocketConnectionState.Failed] for a custom header that cannot be sent. */
internal const val REFUSED_HEADER: String =
    "A custom header was not sent: its name or value holds a character an HTTP header cannot carry. Check the configured headers."

/** A header name or value as sent: carriage returns and line feeds removed, then trimmed. */
private fun cleanHeaderText(text: String): String = text.replace("\r", "").replace("\n", "").trim()

/** How many messages [WebSocketTransport] queues before it refuses the next one. */
internal const val MAX_QUEUED_OUTBOUND: Int = 256

/** The [SduiDiagnostics] line for a message [WebSocketTransport.send] refused; no content. */
internal const val OUTBOUND_QUEUE_FULL: String =
    "AnySDUI: WebSocketTransport's outbound queue is full (256 messages); a message was refused and not sent."

/** A well-formed `helloErr` first frame; [serverMessage] is the server's raw text. */
private class HelloErrException(val serverMessage: String) : Exception(serverMessage)

/** The shortest configured header value [connectFailureMessage] looks for in a failure text. */
internal const val MIN_GUARDED_HEADER_VALUE_CHARS: Int = 8

/** The text of [WebSocketConnectionState.Failed] replacing one that repeated a header value. */
internal const val HEADER_VALUE_IN_FAILURE: String =
    "The connection failed; the failure text repeated a configured header value and is not shown."

private const val HEADER_NAME_SEPARATORS = "\"(),/:;<=>?@[\\]{}"

/**
 * Whether a header can be sent by every client engine: [name] is an RFC 9110 token (visible ASCII
 * without separators) and [value] is visible ASCII, spaces and tabs. The value rule is OkHttp's,
 * which is RFC 9110's without the bytes above 0x7F.
 */
internal fun isSendableHeader(name: String, value: String): Boolean =
    name.all { it in '!'..'~' && it !in HEADER_NAME_SEPARATORS } &&
        value.all { it == '\t' || it in ' '..'~' }

/**
 * The warning [WebSocketTransport] reports for custom headers with a client that has Ktor's
 * redirect plugin.
 */
internal const val REDIRECTING_CLIENT_WARNING: String =
    "AnySDUI: WebSocketTransport was given custom headers and a client that follows redirects, so a redirect " +
        "target can receive those headers. Build the client with followRedirects = false."

/** The handshake status as OkHttp ("but was '302 Found'") and Ktor ("but was 302") word it. */
private val HANDSHAKE_STATUS_302 = Regex("but was '?302(?!\\d)")

/**
 * The text of [WebSocketConnectionState.Failed] for a connection attempt that threw: [rawMessage]
 * is the exception's message and [exceptionName] its class name, used when the message is blank. A
 * message it passes on is cut after 512 characters and ends in `…` then, with control and format
 * characters replaced. A message that would be passed on and contains any of [headerValues] (as
 * sent: cleaned like the request's) of at least [MIN_GUARDED_HEADER_VALUE_CHARS] characters gives
 * [HEADER_VALUE_IN_FAILURE] instead; the whole raw text is searched, before the cut. Exact matches
 * only.
 *
 * [Invariant] The redirect diagnostic is given only for a message that holds `but was 302` or `but
 * was '302` with no digit after it, as the Ktor and OkHttp handshake errors do; a 302 elsewhere in
 * the message, such as in a port number, is not one.
 */
internal fun connectFailureMessage(
    rawMessage: String?,
    exceptionName: String?,
    host: String,
    port: Int,
    hasCloudflareClientId: Boolean,
    headerValues: Collection<String> = emptyList(),
): String {
    val rawMsg = rawMessage?.trim()
    return when {
        rawMsg != null && rawMsg.contains("Connection refused", ignoreCase = true) ->
            "Connection refused (server not reachable on $host:$port)"
        rawMsg != null && HANDSHAKE_STATUS_302.containsMatchIn(rawMsg) ->
            if (hasCloudflareClientId) {
                "HTTP 302 redirect: Cloudflare Access rejected credentials. Verify CF-Access-Client-Id and Client Secret."
            } else {
                "HTTP 302 redirect: Cloudflare Access or proxy intercepted the connection. Provide Service Token credentials or ensure /a2ui is bypassed."
            }
        !rawMsg.isNullOrBlank() ->
            if (repeatsHeaderValue(rawMsg, headerValues)) HEADER_VALUE_IN_FAILURE
            else diagnosticText(rawMsg)
        else -> exceptionName ?: "Connection failed"
    }
}

/**
 * The text of [WebSocketConnectionState.Failed] for a server `helloErr` whose message is
 * [serverMessage]: `Server refused the connection.` when it is blank; [HEADER_VALUE_IN_FAILURE]
 * when the raw text holds any of [headerValues] of at least [MIN_GUARDED_HEADER_VALUE_CHARS]
 * characters; else `Server refused the connection: ` and the trimmed text, cut as
 * [connectFailureMessage] cuts. [Invariant] Never rewritten into a network diagnostic.
 */
internal fun helloErrFailureMessage(
    serverMessage: String,
    headerValues: Collection<String> = emptyList(),
): String =
    when {
        serverMessage.isBlank() -> "Server refused the connection."
        repeatsHeaderValue(serverMessage, headerValues) -> HEADER_VALUE_IN_FAILURE
        else -> "Server refused the connection: " + diagnosticText(serverMessage.trim())
    }

private fun repeatsHeaderValue(text: String, values: Collection<String>): Boolean = values.any {
    it.length >= MIN_GUARDED_HEADER_VALUE_CHARS && text.contains(it)
}

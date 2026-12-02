# Module Context: anysdui-transport-ktor
Ktor WebSocket transport.

> Compiled automatically — do not edit. (SAKL-JSON schema v2 / AI-First Documentation spec v1.0)

## L1 — Symbol Index
class dev.fediim.anysdui.transport.ktor.WebSocketConnectionState — Connection lifecycle states for [WebSocketTransport]. (anysdui-transport-ktor/src/commonMain/kotlin/dev/fediim/anysdui/transport/ktor/WebSocketTransport.kt:40-57)
class dev.fediim.anysdui.transport.ktor.WebSocketTransport — Real WebSocket client transport implementing [SduiTransport]. (anysdui-transport-ktor/src/commonMain/kotlin/dev/fediim/anysdui/transport/ktor/WebSocketTransport.kt:113)

## L2 — Signatures & Contracts
```kotlin
package dev.fediim.anysdui.transport.ktor

import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.AnysduiPlatform
import dev.fediim.anysdui.runtime.SduiTransport
import io.ktor.client.HttpClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Emitted sequentially across connection attempts, handshakes, and transport teardown.
 * 
 *  successfully received and validated, never upon raw socket establishment.
 */
// [Invariant] [Connected] is only emitted after the A2UI C3 `helloAck` handshake frame has been
sealed class WebSocketConnectionState {
    // [Invariant] [Connected] is only emitted after the A2UI C3 `helloAck` handshake frame has been
    constructor()
}

/**
 * Connects to `/a2ui`, performs the C3 handshake (hello -> helloAck), and pipes messages. The `hello` carries `a2uiRendererCapabilities: {"1.0": {supportedCatalogIds}}` (the spec capabilities object) with [assetFormats] and `anysduiPlatform` ([platform]) as top-level siblings.
 * 
 *  Reconnection: a failed attempt is retried after a random wait of half to all of the backoff (1 s,
 *  doubling to 30 s) until [close] or more than [maxConsecutiveDecodeFailures] violations in a row.
 *  A well-formed `helloErr` first frame (a JSON string `message`) stops it: no retry, [incoming]
 *  completes and [connectionState] stays [WebSocketConnectionState.Failed] until [close], with the
 *  text [helloErrFailureMessage] gives for the server's message. A `helloErr` is not a violation.
 * 
 *  @param assetFormats Preferred 3D asset format extensions (e.g. `listOf("usdz")`).
 *  @param maxConsecutiveDecodeFailures Violations tolerated before terminating connection.
 *  @param maxFrameSizeBytes Maximum inbound frame size in bytes (defaults to 1 MB per CONSTRAINTS.md
 *    C6).
 *  @param maxPayloadSizeBytes Maximum inbound message payload size in bytes (defaults to 256 KB per
 *    CONSTRAINTS.md C6).
 *  @param path The request path. It must not carry credentials: an engine message passed on can
 *    repeat the request URL with its query (Ktor timeouts print `[url=…]`); put credentials in
 *    [headers].
 *  @param isSecure When true, connects over secure WebSocket (`wss://`) instead of `ws://`.
 *  @param headers Custom HTTP request headers attached to the initial WebSocket upgrade request
 *    (e.g. Cloudflare Service Tokens). In a browser (JS or Wasm target) they are not sent: the
 *    browser's WebSocket API takes no request headers, and Ktor passes it only the
 *    `Sec-WebSocket-Protocol` values, as subprotocols. A carriage return or line feed is removed
 *    from a name or value. A header whose name is then not an HTTP token, or whose value holds
 *    anything but visible ASCII, spaces and tabs, is not sent: each connection attempt fails at once
 *    with a fixed [WebSocketConnectionState.Failed] text that repeats neither the name nor the
 *    value, and the transport keeps retrying as for any other connect failure until it is closed. A
 *    name Ktor reserves for the engine (`Upgrade`, `Transfer-Encoding`) fails with Ktor's own text,
 *    which names that header and not its value. A failure text that would be passed on and contains
 *    a configured value of 8 or more characters, as sent, is replaced by a fixed text.
 *  @param platform Sent as the hello's `anysduiPlatform` hint to every server; defaults to
 *    [detectedAnysduiPlatform], and null sends no hint.
 *  @param client Optional pre-configured [HttpClient], used as it is: when [headers] carry
 *    credentials, neither the client nor its engine may follow redirects, because the transport
 *    cannot turn them off on an injected client. Headers set on an injected client (such as
 *    `DefaultRequest` or engine interceptors) are neither pre-checked nor guarded.
 *  @param onMessageSent Optional listener invoked whenever an outbound message is queued, on the
 *    thread that called [send], which can be any thread; never for a refused message.
 *  @param onStateChanged Optional listener invoked on connection lifecycle state transitions.
 * 
 *  teardown. [Invariant] The client this transport builds never follows a redirect, so [headers]
 *  reach only the configured host and port. [Anti-Pattern] Do not inject a client that follows
 *  redirects (Ktor `followRedirects`, or an engine setting that follows by itself) when [headers]
 *  carry credentials: Ktor re-sends every custom header to the redirect target, and drops
 *  `Authorization` only when the target's authority (user info, host, and a port other than the
 *  scheme's default) differs. A transport constructed with [headers] that are not empty and an
 *  injected client that has Ktor's `HttpRedirect` plugin reports a warning through [SduiDiagnostics]
 *  and uses the client all the same; a warning the diagnostics still remember is not repeated, and
 *  an engine that follows by itself is not detected.
 */
// [Invariant] Frame decode failures emit a renderer->agent [A2uiError] message without immediate
class WebSocketTransport : SduiTransport, AutoCloseable {
    val assetFormats: List<String>
    val maxConsecutiveDecodeFailures: Int
    val maxFrameSizeBytes: Long
    val maxPayloadSizeBytes: Int
    val isSecure: Boolean
    val headers: Map<String, String>
    // [Invariant] Always initialised to [WebSocketConnectionState.Disconnected] prior to
    val connectionState: StateFlow<WebSocketConnectionState>
    val client: HttpClient
    val sentMessages: List<A2uiMessage>
    val incoming: Flow<A2uiMessage>
    // [Invariant] The queue holds 256 messages while it waits for a connection or a slow socket.
    override fun send(message: A2uiMessage): Unit
    override fun close(): Unit
    constructor(host: String, port: Int, path: String, supportedCatalogIds: List<String>, assetFormats: List<String>, maxConsecutiveDecodeFailures: Int, maxFrameSizeBytes: Long, maxPayloadSizeBytes: Int, isSecure: Boolean, headers: Map<String, String>, platform: AnysduiPlatform?, client: HttpClient?, onMessageSent: Function1<A2uiMessage, Unit>?, onStateChanged: Function1<WebSocketConnectionState, Unit>?)
}

```

## L3 — Guardrails
None.

## L3 — Design Tokens
None.

## L3 — Recipes
None.

# Module Context: anysdui-transport-ktor
Ktor WebSocket transport.

> Compiled automatically — do not edit. (SAKL-JSON schema v2 / AI-First Documentation spec v1.0)

## L1 — Symbol Index
class dev.fediim.anysdui.transport.ktor.WebSocketConnectionState — Connection lifecycle states for [WebSocketTransport]. (anysdui-transport-ktor/src/commonMain/kotlin/dev/fediim/anysdui/transport/ktor/WebSocketTransport.kt:39-56)
class dev.fediim.anysdui.transport.ktor.WebSocketTransport — Real WebSocket client transport implementing [SduiTransport]. (anysdui-transport-ktor/src/commonMain/kotlin/dev/fediim/anysdui/transport/ktor/WebSocketTransport.kt:112)
fun dev.fediim.anysdui.transport.ktor.pinned — Builds a [WebSocketTransport] over `wss://` whose engine trusts only a server whose TLS key matches [pin], under the same rules as [pinnedHttpEngine]. (anysdui-transport-ktor/src/commonMain/kotlin/dev/fediim/anysdui/transport/ktor/PinnedEngine.kt:46)
fun dev.fediim.anysdui.transport.ktor.pinnedHttpEngine — An HTTP engine that trusts only a server whose TLS key matches [pin], the RFC 7638 SHA-256 thumbprint of its P-256 public key as 43 base64url characters without padding. (anysdui-transport-ktor/src/commonMain/kotlin/dev/fediim/anysdui/transport/ktor/PinnedEngine.kt:35)

## L2 — Signatures & Contracts
```kotlin
package dev.fediim.anysdui.transport.ktor

import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.AnysduiPlatform
import dev.fediim.anysdui.runtime.SduiTransport
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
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

/**
 * which [WebSocketTransport.close] closes. No `isSecure` or `client` parameter exists, so neither
 *  cleartext nor an injected client can weaken the pin. The client never follows redirects. A bad
 *  [pin] throws [IllegalArgumentException] before any connection is made.
 */
// [Invariant] The transport is always secure and always owns a client and engine it builds itself,
fun WebSocketTransport.Companion.pinned(host: String, port: Int, path: String, supportedCatalogIds: List<String>, pin: String, assetFormats: List<String>, maxConsecutiveDecodeFailures: Int, maxFrameSizeBytes: Long, maxPayloadSizeBytes: Int, headers: Map<String, String>, platform: AnysduiPlatform?, onMessageSent: Function1<A2uiMessage, Unit>?, onStateChanged: Function1<WebSocketConnectionState, Unit>?): WebSocketTransport

/**
 * has a SubjectPublicKeyInfo that is exactly the P-256 header and a 65-byte uncompressed point
 *  whose thumbprint equals [pin], and the TLS handshake proved possession of that key. Later chain
 *  elements are ignored. The system trust store is never consulted and there is no fallback to it.
 *  Validity dates are not checked, so an expired or self-signed certificate with the pinned key is
 *  accepted; the host name is not used, only the key. Any failure of the check refuses the
 *  connection with a fixed message that repeats neither the pin nor the certificate. [Invariant] A
 *  [pin] that is not exactly 43 canonical base64url characters throws [IllegalArgumentException]
 *  before any platform code runs. [Invariant] The engine does not follow redirects and does not
 *  retry a connection, and it refuses `http://`. [Recipe] Each call returns a new engine and the
 *  caller closes it. Ktor's `HttpRedirect` plugin lives outside the engine, so build the client with
 *  `followRedirects = false`. [Anti-Pattern] Do not expect pinning in a browser: the JS and Wasm
 *  targets throw [UnsupportedOperationException] because a browser cannot pin a TLS key. On iOS the
 *  call throws [UnsupportedOperationException] until the check is verified on a macOS host.
 */
// [Invariant] A connection succeeds only when the certificate at position 0 of the server's chain
fun pinnedHttpEngine(pin: String): HttpClientEngine

```

## L3 — Guardrails
None.

## L3 — Design Tokens
None.

## L3 — Recipes
None.

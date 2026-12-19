package dev.fediim.anysdui.transport.ktor

import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.AnysduiPlatform
import dev.fediim.anysdui.runtime.detectedAnysduiPlatform
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.websocket.WebSockets
import kotlin.io.encoding.Base64
import kotlinx.coroutines.Job

internal const val PINNED_MODE_UNVERIFIED = "pinned mode is not verified on this platform"

private const val PIN_LENGTH = 43

/**
 * An HTTP engine that trusts only a server whose TLS key matches [pin], the RFC 7638 SHA-256
 * thumbprint of its P-256 public key as 43 base64url characters without padding.
 *
 * [Invariant] A connection succeeds only when the certificate at position 0 of the server's chain
 * has a SubjectPublicKeyInfo that is exactly the P-256 header and a 65-byte uncompressed point
 * whose thumbprint equals [pin], and the TLS handshake proved possession of that key. Later chain
 * elements are ignored. The system trust store is never consulted and there is no fallback to it.
 * Validity dates are not checked, so an expired or self-signed certificate with the pinned key is
 * accepted; the host name is not used, only the key. Any failure of the check refuses the
 * connection with a fixed message that repeats neither the pin nor the certificate. [Invariant] A
 * [pin] that is not exactly 43 canonical base64url characters throws [IllegalArgumentException]
 * before any platform code runs. [Invariant] The engine does not follow redirects and does not
 * retry a connection, and it refuses `http://`. [Recipe] Each call returns a new engine and the
 * caller closes it. Ktor's `HttpRedirect` plugin lives outside the engine, so build the client with
 * `followRedirects = false`. [Anti-Pattern] Do not expect pinning in a browser: the JS and Wasm
 * targets throw [UnsupportedOperationException] because a browser cannot pin a TLS key. On iOS the
 * call throws [UnsupportedOperationException] until the check is verified on a macOS host.
 */
fun pinnedHttpEngine(pin: String): HttpClientEngine = platformPinnedEngine(parsePin(pin))

/**
 * Builds a [WebSocketTransport] over `wss://` whose engine trusts only a server whose TLS key
 * matches [pin], under the same rules as [pinnedHttpEngine].
 *
 * [Invariant] The transport is always secure and always owns a client and engine it builds itself,
 * which [WebSocketTransport.close] closes. No `isSecure` or `client` parameter exists, so neither
 * cleartext nor an injected client can weaken the pin. The client never follows redirects. A bad
 * [pin] throws [IllegalArgumentException] before any connection is made.
 */
fun WebSocketTransport.Companion.pinned(
    host: String,
    port: Int,
    path: String = "/a2ui",
    supportedCatalogIds: List<String>,
    pin: String,
    assetFormats: List<String> = emptyList(),
    maxConsecutiveDecodeFailures: Int = WebSocketTransport.DEFAULT_MAX_CONSECUTIVE_DECODE_FAILURES,
    maxFrameSizeBytes: Long = WebSocketTransport.DEFAULT_MAX_FRAME_SIZE_BYTES,
    maxPayloadSizeBytes: Int =
        minOf(
            WebSocketTransport.DEFAULT_MAX_PAYLOAD_SIZE_BYTES,
            maxFrameSizeBytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
        ),
    headers: Map<String, String> = emptyMap(),
    platform: AnysduiPlatform? = detectedAnysduiPlatform(),
    onMessageSent: ((A2uiMessage) -> Unit)? = null,
    onStateChanged: ((WebSocketConnectionState) -> Unit)? = null,
): WebSocketTransport {
    val engine = pinnedHttpEngine(pin)
    var client: HttpClient? = null
    try {
        client =
            HttpClient(engine) {
                followRedirects = false
                install(WebSockets)
            }
        // HttpClient(engine) does not manage the engine, so close it with the client.
        client.coroutineContext[Job]?.invokeOnCompletion { engine.close() }
        val transport =
            WebSocketTransport(
                host = host,
                port = port,
                path = path,
                supportedCatalogIds = supportedCatalogIds,
                assetFormats = assetFormats,
                maxConsecutiveDecodeFailures = maxConsecutiveDecodeFailures,
                maxFrameSizeBytes = maxFrameSizeBytes,
                maxPayloadSizeBytes = maxPayloadSizeBytes,
                isSecure = true,
                headers = headers,
                platform = platform,
                client = client,
                onMessageSent = onMessageSent,
                onStateChanged = onStateChanged,
            )
        transport.ownsClient = true
        return transport
    } catch (e: Throwable) {
        client?.close()
        engine.close()
        throw e
    }
}

/**
 * The 32-byte digest in [pin], or [IllegalArgumentException] unless [pin] is exactly 43 characters
 * of `[A-Za-z0-9_-]` whose last character has its two spare bits zero.
 */
internal fun parsePin(pin: String): ByteArray {
    require(pin.length == PIN_LENGTH) { "pin must be 43 base64url characters" }
    require(
        pin.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '_' }
    ) {
        "pin must be 43 base64url characters"
    }
    val last = pin[PIN_LENGTH - 1]
    val lastValue =
        when (last) {
            in 'A'..'Z' -> last - 'A'
            in 'a'..'z' -> last - 'a' + 26
            in '0'..'9' -> last - '0' + 52
            '-' -> 62
            else -> 63
        }
    require(lastValue and 0x03 == 0) { "pin must be canonical base64url" }
    return Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).decode(pin)
}

/** The engine of the running platform that trusts only the key whose thumbprint is [pin]. */
internal expect fun platformPinnedEngine(pin: ByteArray): HttpClientEngine

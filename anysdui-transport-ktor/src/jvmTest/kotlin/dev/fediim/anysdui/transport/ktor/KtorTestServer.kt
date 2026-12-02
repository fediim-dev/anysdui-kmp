package dev.fediim.anysdui.transport.ktor

import io.ktor.server.application.*
import io.ktor.server.cio.*
import io.ktor.server.engine.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import java.net.HttpURLConnection

/**
 * Encapsulates a running Ktor test server with its resolved port.
 *
 * Implements [AutoCloseable] to ensure safe teardown via [close] or `use`.
 *
 * [Recipe]
 *
 * ```kotlin
 * startTestServerWithRetry {
 *     routing { ... }
 * }.use { startedServer ->
 *     // Interact with startedServer.port
 * }
 * ```
 */
class StartedServer(
    val server: EmbeddedServer<*, *>,
    val port: Int,
) : AutoCloseable {
    override fun close() {
        try {
            server.stop(250, 500)
        } catch (_: Throwable) {
            // Ignore teardown errors during shutdown
        }
    }
}

/** What [probeReady] found on a port. */
internal sealed class ProbeResult {
    /** `HTTP 200` whose body is this start's readiness token. */
    data object Ready : ProbeResult()

    /**
     * An HTTP answer without this start's token: another listener on the port, or an instance that
     * does not serve its routes.
     */
    data class NotThisServer(val code: Int, val detail: String) : ProbeResult()

    /** No HTTP answer within the timeout. */
    data class NotReady(val detail: String) : ProbeResult()
}

/**
 * Starts a Ktor CIO test server with bounded restart on startup failure.
 *
 * [Anti-Pattern] Starting a bare `embeddedServer(CIO, port = 0)` in tests without readiness probing
 * or retry. Intermittently the port answers `HTTP 400: Bad Request` for the server's whole lifetime
 *. One cause: without a host the server binds the wildcard address, and macOS
 * hands a wildcard bind on port 0 a port that another process already holds on `127.0.0.1` alone;
 * connections to `127.0.0.1:<port>` then reach that process, not the test server.
 *
 * [Invariant] The server listens on `127.0.0.1` only, and a returned [StartedServer] has answered
 * `/__ready` with `HTTP 200` and the token generated for that start, so the answer came from this
 * server. An HTTP answer without the token ends the instance at once, without waiting for a
 * timeout, and the start is retried on a new port up to [maxAttempts] times.
 *
 * @param maxAttempts Maximum attempts to start a healthy server (default 4).
 * @throws IllegalStateException If the server fails to start healthy after [maxAttempts] attempts.
 */
fun startTestServerWithRetry(
    maxAttempts: Int = 4,
    configure: Application.() -> Unit,
): StartedServer {
    var lastError = "no attempt"

    for (attempt in 1..maxAttempts) {
        val token = java.util.UUID.randomUUID().toString()
        val server =
            embeddedServer(CIO, port = 0, host = "127.0.0.1") {
                    routing {
                        get("/__ready") { call.respondText(token) }
                    }
                    configure()
                }
                .start(wait = false)

        val port = resolvePort(server)
        if (port == null || port == 0) {
            runCatching { server.stop(50, 50) }
            lastError = "Ktor server never resolved a connector port"
            continue
        }

        when (val probe = probeReady(port, token)) {
            is ProbeResult.Ready -> {
                return StartedServer(server, port)
            }
            is ProbeResult.NotThisServer -> {
                runCatching { server.stop(50, 50) }
                lastError =
                    "the answer on port $port did not carry this start's readiness token: " +
                        "HTTP ${probe.code} (detail: ${probe.detail.trim()})"
                System.err.println(
                    "Ktor CIO test server: $lastError. Restarting (attempt $attempt of $maxAttempts)..."
                )
            }
            is ProbeResult.NotReady -> {
                runCatching { server.stop(50, 50) }
                lastError = probe.detail
                System.err.println(
                    "Ktor CIO test server on port $port timed out becoming ready ($lastError). Restarting (attempt $attempt of $maxAttempts)..."
                )
            }
        }
    }

    throw IllegalStateException(
        "Ktor test server failed to start healthy after $maxAttempts attempts; last error: $lastError"
    )
}

/**
 * Starts a Ktor CIO test server configured with WebSocket support and bounded restart.
 *
 * [Invariant] As [startTestServerWithRetry], with the Ktor WebSockets feature installed.
 *
 * @param maxAttempts Maximum attempts to start a healthy server (default 4).
 * @throws IllegalStateException If the server fails to start healthy after [maxAttempts] attempts.
 */
fun startTestWebSocketServer(
    maxAttempts: Int = 4,
    configureRouting: Routing.() -> Unit,
): StartedServer {
    return startTestServerWithRetry(maxAttempts) {
        install(io.ktor.server.websocket.WebSockets)
        routing {
            configureRouting()
        }
    }
}

private fun resolvePort(server: EmbeddedServer<*, *>, timeoutMs: Long = 1000): Int? =
    kotlinx.coroutines.runBlocking {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val connectors = runCatching { server.engine.resolvedConnectors() }.getOrNull()
            val port = connectors?.firstOrNull()?.port
            if (port != null && port > 0) {
                return@runBlocking port
            }
            kotlinx.coroutines.delay(10)
        }
        null
    }

/**
 * Asks `http://127.0.0.1:[port]/__ready` until it gets an HTTP answer or [timeoutMs] passes.
 *
 * [Invariant] [ProbeResult.Ready] only for `HTTP 200` whose body is exactly [token]. Any other HTTP
 * answer is [ProbeResult.NotThisServer], whose detail carries the `Server` and `Content-Type`
 * headers and at most 200 characters of the body.
 */
internal fun probeReady(port: Int, token: String, timeoutMs: Long = 1000): ProbeResult {
    val deadline = System.currentTimeMillis() + timeoutMs
    var lastError = "no attempt"

    while (System.currentTimeMillis() < deadline) {
        val probe =
            try {
                val url = java.net.URI("http://127.0.0.1:$port/__ready").toURL()
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 200
                conn.readTimeout = 200
                val code = conn.responseCode
                val body =
                    runCatching {
                        (if (code >= 400) conn.errorStream else conn.inputStream)?.use {
                            it.readBytes().decodeToString()
                        }
                    }
                        .getOrNull() ?: ""
                val headers =
                    "Server=${conn.getHeaderField("Server")}, Content-Type=${conn.getHeaderField("Content-Type")}"
                conn.disconnect()

                // Any HTTP answer is final: waiting does not turn another listener into this
                // server.
                return if (code == 200 && body == token) {
                    ProbeResult.Ready
                } else {
                    ProbeResult.NotThisServer(code, "$headers, body=${body.take(200)}")
                }
            } catch (e: Throwable) {
                (e::class.simpleName ?: "error") + ": " + (e.message ?: "unknown")
            }

        lastError = probe
        Thread.sleep(15)
    }

    return ProbeResult.NotReady(lastError)
}

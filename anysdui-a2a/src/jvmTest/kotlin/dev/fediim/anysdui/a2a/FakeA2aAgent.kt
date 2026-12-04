package dev.fediim.anysdui.a2a

import dev.fediim.anysdui.a2a.model.A2aJson
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.utils.io.writeStringUtf8
import java.net.HttpURLConnection
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * A scripted A2A agent on Ktor CIO for the client tests: it serves [card] at the well-known path,
 * records every JSON-RPC POST to `/rpc`, and answers it with [rpc]. `/elsewhere` counts hits, as a
 * redirect target.
 *
 * [Invariant] Listens on `127.0.0.1` only and has answered `/__ready` with the token generated for
 * its start, so the answer came from this server and not from another process on the port
 *. A trimmed copy of the probe and bounded restart of `anysdui-transport-ktor`'s
 * `KtorTestServer.kt`: `contract/testing/kotlin` is also compiled by
 * `anysdui-protocol`, which has no Ktor server.
 */
class FakeA2aAgent(
    @Volatile
    var card: suspend ApplicationCall.(origin: String) -> Unit = {
        respondText("{}", ContentType.Application.Json)
    }
) : AutoCloseable {
    /** One recorded JSON-RPC request. */
    class Recorded(val headers: Map<String, String>, val body: JsonObject, val rawBytes: Int) {
        val id: JsonElement
            get() = body.getValue("id")

        val method: String
            get() = body.getValue("method").jsonPrimitive.content

        val params: JsonObject
            get() = body.getValue("params").jsonObject
    }

    val requests = CopyOnWriteArrayList<Recorded>()
    val redirectHits = AtomicInteger()

    @Volatile
    var rpc: suspend ApplicationCall.(Recorded) -> Unit = {
        respondText("unscripted", status = HttpStatusCode.InternalServerError)
    }

    internal val server: EmbeddedServer<*, *>
    val port: Int
    val origin: String
        get() = "http://127.0.0.1:$port"

    val rpcUrl: String
        get() = "$origin/rpc"

    init {
        var started: Pair<EmbeddedServer<*, *>, Int>? = null
        var lastError = "no attempt"
        for (attempt in 1..4) {
            val token = java.util.UUID.randomUUID().toString()
            val candidate =
                embeddedServer(CIO, port = 0, host = "127.0.0.1") {
                        routing {
                            get("/__ready") { call.respondText(token) }
                            get("/.well-known/agent-card.json") { call.card(origin) }
                            post("/rpc") {
                                val text = call.receiveText()
                                val recorded =
                                    Recorded(
                                        call.request.headers.entries().associate { (k, v) ->
                                            k.lowercase() to v.joinToString(",")
                                        },
                                        A2aJson.parseToJsonElement(text).jsonObject,
                                        text.encodeToByteArray().size,
                                    )
                                requests += recorded
                                call.rpc(recorded)
                            }
                            route("/elsewhere") {
                                handle {
                                    redirectHits.incrementAndGet()
                                    call.respondText("moved")
                                }
                            }
                        }
                    }
                    .start(wait = false)
            val candidatePort = runBlocking { candidate.engine.resolvedConnectors().first().port }
            val failure = readinessFailure(candidatePort, token)
            if (failure == null) {
                started = candidate to candidatePort
                break
            }
            runCatching { candidate.stop(50, 50) }
            lastError = "attempt $attempt: $failure"
            System.err.println("Fake A2A agent: $failure. Restarting (attempt $attempt of 4)...")
        }
        val (s, p) = started ?: error("fake agent failed to start: $lastError")
        server = s
        port = p
    }

    override fun close() {
        runCatching { server.stop(100, 200) }
    }
}

/**
 * Asks `http://127.0.0.1:[port]/__ready` until it gets an HTTP answer or [timeoutMs] passes.
 *
 * [Invariant] `null` only for `HTTP 200` whose body is exactly [token]. Any other HTTP answer is
 * final, without waiting: it came from another listener on the port, or from an instance that does
 * not serve its routes.
 *
 * @return `null` when this start's server answered; otherwise why not, with [port], and for an HTTP
 *   answer its status, `Server` and `Content-Type` headers and at most 200 characters of its body.
 */
internal fun readinessFailure(port: Int, token: String, timeoutMs: Long = 1_000): String? {
    val deadline = System.currentTimeMillis() + timeoutMs
    var lastError = "no attempt"
    while (System.currentTimeMillis() < deadline) {
        try {
            val conn =
                java.net.URI("http://127.0.0.1:$port/__ready").toURL().openConnection()
                    as HttpURLConnection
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
            if (code == 200 && body == token) return null
            return "the answer on port $port did not carry this start's readiness token: " +
                "HTTP $code ($headers, body=${body.take(200).trim()})"
        } catch (e: Exception) {
            lastError = (e::class.simpleName ?: "error") + ": " + (e.message ?: "unknown")
        }
        Thread.sleep(15)
    }
    return "port $port did not answer /__ready within $timeoutMs ms ($lastError)"
}

/** Streams [events] as SSE `data:` events, pausing [pauseMs] before each, then ends the body. */
suspend fun ApplicationCall.respondSse(events: List<String>, pauseMs: Long = 0) {
    respondBytesWriter(ContentType.Text.EventStream) {
        for (event in events) {
            if (pauseMs > 0) delay(pauseMs)
            writeStringUtf8("data: $event\n\n")
            flush()
        }
    }
}

/** A JSON-RPC success envelope for [id]. */
fun rpcResult(id: JsonElement, result: String): String =
    """{"jsonrpc":"2.0","id":$id,"result":$result}"""

/** A JSON-RPC error envelope for [id]. */
fun rpcError(id: JsonElement, code: Int, message: String): String =
    """{"jsonrpc":"2.0","id":$id,"error":{"code":$code,"message":${A2aJson.encodeToString(kotlinx.serialization.serializer<String>(), message)}}}"""

/** Connects to [agent] over OkHttp with loopback http allowed and short retry delays. */
fun connectTo(
    agent: FakeA2aAgent,
    limits: A2aLimits = A2aLimits(),
    catalogIds: List<String> = listOf(BASIC_CATALOG),
    credentials: A2aCredentials? = null,
    inlineCatalogs: Map<String, JsonObject> = emptyMap(),
): A2aSession = runBlocking {
    A2aAgentConnection(
            agent.origin,
            catalogIds,
            OkHttp.create(),
            limits,
            allowInsecureLoopback = true,
            credentials = credentials,
            inlineCatalogs = inlineCatalogs,
        )
        .apply { retryBaseDelayMs = 10 }
        .connect()
}

/** Collects events until one matches [last] (inclusive), failing after [timeoutMs]. */
fun A2aSession.eventsUntil(
    timeoutMs: Long = 10_000,
    last: (A2aSessionEvent) -> Boolean,
): List<A2aSessionEvent> = runBlocking {
    withTimeout(timeoutMs) {
        events
            .transformWhile {
                emit(it)
                !last(it)
            }
            .toList()
    }
}

/** True for a `TaskState` event in a state that ends a turn, or any `Failed`. */
fun A2aSessionEvent.endsTurn(): Boolean =
    this is A2aSessionEvent.Failed ||
        (this is A2aSessionEvent.TaskState &&
            state in
                setOf(
                    A2aTaskState.COMPLETED,
                    A2aTaskState.CANCELED,
                    A2aTaskState.FAILED,
                    A2aTaskState.REJECTED,
                    A2aTaskState.INPUT_REQUIRED,
                ))

const val BASIC_CATALOG = "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json"

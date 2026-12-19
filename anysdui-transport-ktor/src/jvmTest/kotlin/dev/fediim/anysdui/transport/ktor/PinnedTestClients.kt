package dev.fediim.anysdui.transport.ktor

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertTrue
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** Runs [block] on `HttpClient(pinnedHttpEngine(pin)) { followRedirects = false }`. */
internal fun <T> withPinnedClient(pin: String, block: suspend (HttpClient) -> T): T = runBlocking {
    val engine = pinnedHttpEngine(pin)
    val client = HttpClient(engine) { followRedirects = false }
    try {
        withTimeout(10_000) { block(client) }
    } finally {
        client.close()
        engine.close()
    }
}

/** The failure of a GET on [url]; a hang (timeout) does not count as a failure. */
internal fun pinnedGetFailure(url: String, pin: String): Throwable {
    val failure =
        try {
            withPinnedClient(pin) { it.get(url) }
            null
        } catch (e: Throwable) {
            e
        }
    assertTrue(failure != null, "GET $url succeeded")
    assertTrue(failure !is TimeoutCancellationException, "GET $url hung: $failure")
    return failure
}

internal fun pinnedGet(url: String, pin: String): HttpResponse =
    withPinnedClient(pin) { it.get(url) }

/** Every state a pinned [WebSocketTransport] reports until it first fails or connects. */
internal fun pinnedWebSocketStates(port: Int, pin: String): List<WebSocketConnectionState> =
    runBlocking {
        val states = CopyOnWriteArrayList<WebSocketConnectionState>()
        val transport =
            WebSocketTransport.pinned(
                host = "127.0.0.1",
                port = port,
                supportedCatalogIds = emptyList(),
                pin = pin,
                onStateChanged = { states.add(it) },
            )
        val collector = launch { transport.incoming.collect {} }
        try {
            withTimeout(10_000) {
                transport.connectionState.first {
                    it is WebSocketConnectionState.Failed ||
                        it is WebSocketConnectionState.Connected
                }
            }
        } finally {
            transport.close()
            collector.cancel()
        }
        states.toList()
    }

internal fun Throwable.causeTexts(): List<String> =
    generateSequence(this) { it.cause?.takeIf { cause -> cause !== it } }
        .take(20)
        .map { "${it::class.java.name}: ${it.message}" }
        .toList()

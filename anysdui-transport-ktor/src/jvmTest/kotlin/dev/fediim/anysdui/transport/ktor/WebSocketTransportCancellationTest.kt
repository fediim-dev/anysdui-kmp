package dev.fediim.anysdui.transport.ktor

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.DeleteSurface
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * A collector cancelled while the transport waits to hand over a frame is not a decode failure
 *.
 */
class WebSocketTransportCancellationTest {
    private fun deleteFrame(id: String) =
        Frame.Text("""{"version":"1.0","deleteSurface":{"surfaceId":"$id"}}""")

    @Test
    fun cancelledHandOverSendsNoDecodeError() = runBlocking {
        val bothSent = CompletableDeferred<Unit>()
        val server = startTestWebSocketServer {
            webSocket("/a2ui") {
                incoming.receive()
                send(Frame.Text(buildJsonObject { put("type", "helloAck") }.toString()))
                send(deleteFrame("one"))
                send(deleteFrame("two"))
                bothSent.complete(Unit)
                for (ignored in incoming) {}
            }
        }
        val transport =
            WebSocketTransport(
                host = "127.0.0.1",
                port = server.port,
                supportedCatalogIds = emptyList(),
            )
        try {
            val first = CompletableDeferred<Unit>()
            val job = launch {
                // A rendezvous buffer: the second frame's send waits for a receiver.
                transport.incoming.buffer(Channel.RENDEZVOUS).collect {
                    assertTrue(it is DeleteSurface)
                    first.complete(Unit)
                    awaitCancellation()
                }
            }
            withTimeout(5_000) {
                first.await()
                bothSent.await()
            }
            // Nothing outside the transport shows the producer parked in its send of frame two,
            // so it gets a short settle. Too short only lets the test pass vacuously; it never
            // fails a correct transport.
            delay(300)
            // The producer is a child of the collector: the join waits for its catch blocks.
            job.cancelAndJoin()
            val errors = transport.sentMessages.filterIsInstance<A2uiError>()
            assertEquals(emptyList(), errors, "a cancelled send is not a decode failure")
        } finally {
            transport.close()
            server.close()
        }
    }
}

/**
 * Ktor can report a server close during the hello handshake as a CancellationException; that is a
 * connection failure, not the transport's own cancellation.
 */
class WebSocketTransportServerCloseTest {
    @Test
    fun aServerCloseDuringHelloIsAFailure() = runBlocking {
        val server = startTestWebSocketServer {
            webSocket("/a2ui") { close(CloseReason(4004, "go away")) }
        }
        val transport =
            WebSocketTransport(
                host = "127.0.0.1",
                port = server.port,
                supportedCatalogIds = emptyList(),
            )
        try {
            val failed = async {
                withTimeoutOrNull(5_000) {
                    transport.connectionState.first { it is WebSocketConnectionState.Failed }
                }
            }
            val job = launch { transport.incoming.collect {} }
            val state = failed.await()
            job.cancel()
            assertTrue(state is WebSocketConnectionState.Failed, "state was $state")
        } finally {
            transport.close()
            server.close()
        }
    }
}

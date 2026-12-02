package dev.fediim.anysdui.transport.ktor

import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.validation.SduiDiagnostics
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * The WebSocketTransport half of the runtime's
 * `SurfaceHostConcurrencyTest.sendsFromManyThreadsAre…`.
 */
class WebSocketTransportConcurrencyTest {
    private val callers = 16

    /**
     * Runs [block] on [callers] threads of `Dispatchers.IO`, released together. Each caller blocks
     * until all have arrived, which `Dispatchers.Default` cannot serve with fewer threads than
     * [callers].
     */
    private fun concurrently(block: (caller: Int) -> Unit) = runBlocking {
        val barrier = CyclicBarrier(callers)
        (0 until callers)
            .map { caller ->
                launch(Dispatchers.IO) {
                    barrier.await()
                    block(caller)
                }
            }
            .joinAll()
    }

    @Test
    fun sendsFromManyThreadsQueueExactly256() {
        val sent = AtomicInteger(0)
        val diagnostics = ConcurrentLinkedQueue<String>()
        val originalHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics.add(it) }
        val socket =
            WebSocketTransport(
                host = "localhost",
                port = 1,
                supportedCatalogIds = emptyList(),
                onMessageSent = { sent.incrementAndGet() },
            )
        try {
            concurrently { caller ->
                repeat(500) { n -> socket.send(DeleteSurface("w$caller-$n")) }
            }
            val kept = socket.sentMessages.map { (it as DeleteSurface).surfaceId }
            assertEquals(256, kept.size)
            assertEquals(256, kept.toSet().size)
            assertEquals(256, sent.get())
            assertTrue(diagnostics.isNotEmpty())
            assertTrue(diagnostics.all { it == OUTBOUND_QUEUE_FULL }, diagnostics.toString())
        } finally {
            SduiDiagnostics.handler = originalHandler
            socket.close()
        }
    }
}

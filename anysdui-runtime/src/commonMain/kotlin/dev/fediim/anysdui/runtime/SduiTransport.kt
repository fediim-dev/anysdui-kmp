@file:OptIn(ExperimentalAtomicApi::class)

package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.validation.AnysduiInternalApi
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlinx.coroutines.flow.Flow

/**
 * Transport SPI interface defining the network connection between client and server.
 *
 * [Invariant] What [send] does when the peer is slow or gone is the implementation's; see
 * `WebSocketTransport.send` in `anysdui-transport-ktor` (256 queued; one more is refused and
 * reported), `A2aTransport` (a bounded one) and [FixtureTransport.send] (no peer).
 */
public interface SduiTransport {
    /**
     * Sends an outbound message to the server.
     *
     * [Invariant] Callable from any thread and never blocks: a [SurfaceHost] calls it from the UI
     * thread (user actions), from the thread that runs [SurfaceHost.apply] (errors) and from its
     * `coroutineScope` (renderer function answers).
     */
    public fun send(message: A2uiMessage)

    /**
     * Cold flow of inbound messages received from the server.
     *
     * [Anti-Pattern] Do not collect it twice for one host; one collector hands each message to
     * [SurfaceHost.apply].
     */
    public val incoming: Flow<A2uiMessage>
}

/** How many messages a [SentMessageLog] keeps. */
internal const val MAX_SENT_MESSAGES: Int = 256

/**
 * The messages a transport has sent, in order; [add] and [toList] may be called from any thread.
 * For AnySDUI's own transports. It keeps the newest [MAX_SENT_MESSAGES]: [add] drops the oldest
 * beyond that.
 */
@AnysduiInternalApi
public class SentMessageLog {
    private val lock = AtomicInt(0)
    private val messages = ArrayDeque<A2uiMessage>()

    public fun add(message: A2uiMessage): Unit = locked {
        messages.addLast(message)
        if (messages.size > MAX_SENT_MESSAGES) messages.removeFirst()
    }

    public fun toList(): List<A2uiMessage> = locked { messages.toList() }

    private inline fun <T> locked(block: () -> T): T {
        while (!lock.compareAndSet(0, 1)) {
            // Spin: another thread is appending or copying.
        }
        try {
            return block()
        } finally {
            lock.store(0)
        }
    }
}

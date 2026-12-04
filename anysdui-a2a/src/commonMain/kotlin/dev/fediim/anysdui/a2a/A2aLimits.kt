package dev.fediim.anysdui.a2a

import kotlin.time.TimeSource

/**
 * Ingress and egress bounds for one A2A agent connection (RFC-0004 B.8); the defaults are the RFC's
 * values.
 *
 * [Invariant] Every byte cap is enforced while reading, never from `Content-Length`. Sizes are
 * binary units (1 MiB = 1 048 576 bytes), as the WebSocket transport's caps are. [Anti-Pattern] Do
 * not raise these to make a misbehaving agent work: every A2A payload is untrusted (C6).
 */
data class A2aLimits(
    /** One SSE event's `data`, in UTF-8 bytes. */
    val maxEventBytes: Int = MIB,
    /** One SSE line, in UTF-8 bytes, without its line ending. */
    val maxLineBytes: Int = MIB,
    /** A non-streaming response body (a JSON-RPC result or error). */
    val maxBodyBytes: Int = MIB,
    /** The agent card. */
    val maxCardBytes: Int = 64 * KIB,
    /** One A2UI message inside a data part, re-encoded. */
    val maxA2uiMessageBytes: Int = 256 * KIB,
    /** JSON nesting depth of any A2A payload. */
    val maxJsonDepth: Int = 32,
    /** Parts in one A2A message or artifact. */
    val maxPartsPerMessage: Int = 64,
    /** A2UI messages per second on one stream; above it the stream fails. */
    val maxMessagesPerSecond: Int = 100,
    /** A2UI message bytes per second on one stream; above it the stream fails. */
    val maxBytesPerSecond: Int = 4 * MIB,
    /** One outbound request body; a larger one fails locally and is never sent. */
    val maxOutboundBytes: Int = MIB,
    val connectTimeoutMs: Long = 10_000,
    /** Whole-call bound for every non-streaming request, including the card fetch. */
    val readTimeoutMs: Long = 30_000,
    /** Longest silence between two lines of an open stream. */
    val sseIdleTimeoutMs: Long = 60_000,
    /** Attempts to resubscribe after a dropped stream, and to fetch the card. */
    val maxResubscribeAttempts: Int = 3,
    /** Outbound messages waiting for the current turn to end; one more fails with `QUEUE_FULL`. */
    val maxQueuedOutbound: Int = 64,
)

internal const val KIB = 1024
internal const val MIB = 1024 * 1024

/**
 * Whether [text] nests JSON arrays or objects deeper than [max]. A linear scan run before any
 * parse, so a deep payload never reaches the recursive decoder; brackets inside strings are not
 * counted.
 */
internal fun jsonDepthExceeds(text: String, max: Int): Boolean {
    var depth = 0
    var inString = false
    var escaped = false
    for (c in text) {
        if (inString) {
            when {
                escaped -> escaped = false
                c == '\\' -> escaped = true
                c == '"' -> inString = false
            }
            continue
        }
        when (c) {
            '"' -> inString = true
            '{',
            '[' -> if (++depth > max) return true
            '}',
            ']' -> depth--
        }
    }
    return false
}

/**
 * Counts A2UI messages and bytes in consecutive one-second windows for one stream.
 *
 * [admit] returns false once either count in the current window would pass its cap; the caller
 * fails the stream.
 */
internal class RateWindow(
    private val maxMessages: Int,
    private val maxBytes: Int,
    private val clock: TimeSource = TimeSource.Monotonic,
) {
    private var windowStart = clock.markNow()
    private var messages = 0
    private var bytes = 0L

    fun admit(messageBytes: Int): Boolean {
        if (windowStart.elapsedNow().inWholeMilliseconds >= 1_000) {
            windowStart = clock.markNow()
            messages = 0
            bytes = 0
        }
        messages++
        bytes += messageBytes
        return messages <= maxMessages && bytes <= maxBytes
    }
}

package dev.fediim.anysdui.a2a

import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.LineEnding
import io.ktor.utils.io.charsets.TooLongLineException
import io.ktor.utils.io.readLineStrict
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.io.EOFException

/**
 * Reads the `data` of each event from a `text/event-stream` body (WHATWG HTML, "Server-sent
 * events").
 *
 * Handles a leading BOM, `:` comments, one leading space after the colon, multi-line `data` joined
 * with `\n`, and LF, CRLF or bare CR line endings. `event`, `id` and `retry` are ignored: A2A
 * frames every JSON-RPC response as plain `data`, and resubscription is a JSON-RPC call, not an SSE
 * reconnect. [Invariant] A line over [maxLineBytes], an event whose data passes [maxEventBytes], or
 * [idleTimeoutMs] of silence throws [A2aException] (`TOO_LARGE`, `TIMEOUT`) while reading, before
 * the data is buffered (RFC-0004 B.8).
 */
internal class A2aSseReader(
    private val channel: ByteReadChannel,
    private val maxEventBytes: Int,
    private val maxLineBytes: Int,
    private val idleTimeoutMs: Long,
) {
    private var firstLine = true

    /**
     * The next event's data, or null when the stream ends; an unterminated final event is dropped.
     */
    suspend fun next(): String? {
        val data = StringBuilder()
        var dataBytes = 0
        var dataLines = 0
        while (true) {
            var line = readLine() ?: return null
            if (firstLine) {
                firstLine = false
                line = line.removePrefix("\uFEFF")
            }
            if (line.isEmpty()) {
                if (dataLines > 0 && data.isNotEmpty()) return data.toString()
                data.clear()
                dataBytes = 0
                dataLines = 0
                continue
            }
            if (line.startsWith(':')) continue
            val colon = line.indexOf(':')
            if ((if (colon < 0) line else line.substring(0, colon)) != "data") continue
            val value = if (colon < 0) "" else line.substring(colon + 1).removePrefix(" ")
            dataBytes += value.encodeToByteArray().size + (if (dataLines > 0) 1 else 0)
            if (dataBytes > maxEventBytes) {
                throw A2aException(A2aErrorKind.TOO_LARGE, "SSE event over $maxEventBytes bytes")
            }
            if (dataLines > 0) data.append('\n')
            data.append(value)
            dataLines++
        }
    }

    private suspend fun readLine(): String? =
        try {
            withTimeout(idleTimeoutMs) {
                channel.readLineStrict(maxLineBytes.toLong(), LineEnding.Lenient)
            }
        } catch (_: TooLongLineException) {
            throw A2aException(A2aErrorKind.TOO_LARGE, "SSE line over $maxLineBytes bytes")
        } catch (_: TimeoutCancellationException) {
            throw A2aException(A2aErrorKind.TIMEOUT, "stream silent for ${idleTimeoutMs} ms")
        } catch (_: EOFException) {
            null
        }
}

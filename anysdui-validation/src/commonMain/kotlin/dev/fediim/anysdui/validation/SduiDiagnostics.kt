package dev.fediim.anysdui.validation

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Sink for non-fatal renderer diagnostics, such as a theme token that could not be resolved.
 *
 * Generated code reports through this rather than `println`, so warnings are capturable in tests
 * and routable to a real logger on each platform (`println` is invisible in a js/wasm browser
 * test).
 *
 * [Invariant] Reporting must never throw: a diagnostic is emitted mid-composition, where an
 * exception would take down the surface it is describing.
 */
object SduiDiagnostics {

    /**
     * Receives one diagnostic message. Replaceable from any thread; the default drops every line,
     * so set it to see diagnostics. Setting it forgets what [reportOnce] has reported; a set that
     * races a report can repeat or skip one message.
     */
    @kotlin.concurrent.Volatile
    var handler: (String) -> Unit = {}
        set(value) {
            field = value
            reportedOnce = emptySet()
        }

    /**
     * The last [MAX_REMEMBERED] distinct messages [reportOnce] reported; replaced whole, never
     * mutated.
     */
    @kotlin.concurrent.Volatile private var reportedOnce: Set<String> = emptySet()

    /**
     * Reports that [token] could not be resolved as [type], and that [fallback] was used instead.
     *
     * [allowed] is a human-readable list of accepted tokens — include it, since the usual reader is
     * an agent author debugging a rejected value.
     */
    fun unresolvedToken(type: String, token: String, allowed: String, fallback: String) {
        report(
            "AnySDUI: could not resolve $type token '$token'. Expected one of: [$allowed]. " +
                "Falling back to $fallback."
        )
    }

    /**
     * Reports [message] unless it is among the last [MAX_REMEMBERED] distinct messages reported
     * this way since [handler] was last set. For a diagnostic that composition would repeat on
     * every pass.
     *
     * [Invariant] Never throws. Callable from any thread: two racing callers can at worst both
     * report one message. For AnySDUI's own transports (`WebSocketTransport` in
     * `anysdui-transport-ktor`). The remembered messages are one process-wide set shared with the
     * render diagnostics. [Anti-Pattern] Do not pass text a peer supplied as it arrived: run it
     * through [diagnosticText] first.
     */
    @AnysduiInternalApi
    fun reportOnce(message: String) {
        val seen = reportedOnce
        if (message in seen) return
        // ponytail: one process-wide set; more than MAX_REMEMBERED distinct messages in rotation
        // repeat. The per-pass bound of #512 covers the render diagnostics only.
        reportedOnce =
            if (seen.size >= MAX_REMEMBERED) seen.drop(1).toSet() + message else seen + message
        report(message)
    }

    private const val MAX_REMEMBERED = 64

    /**
     * Reports [message] on one line of at most [MAX_DIAGNOSTIC_LINE_CHARS] characters and `…`, with
     * control, format and separator characters, tag characters and lone surrogates replaced by
     * U+FFFD (see [echoedText]), swallowing any failure in the handler itself. [Invariant] Whatever
     * text a caller interpolates is bounded here, so one rule covers the sites that do not cut
     * their own.
     */
    fun report(message: String) {
        try {
            handler(boundedLine(message))
        } catch (_: Throwable) {
            // A broken diagnostic sink must not escalate into a render failure.
        }
    }

    private fun boundedLine(message: String): String =
        echoedText(message, MAX_DIAGNOSTIC_LINE_CHARS)
}

/**
 * Longest agent-supplied id echoed into an error or diagnostic message; longer ids are cut and end
 * in `…`.
 */
@AnysduiInternalApi const val MAX_ECHOED_ID_LENGTH = 64

/**
 * Returns [id] through [echoedText] at [MAX_ECHOED_ID_LENGTH] characters, so an agent-supplied id
 * cannot forge or hide text in a log. Null stays null.
 *
 * [Invariant] [echoedText], or [echoedId] for an id, is the one helper that agent- or model-chosen
 * text in an `A2uiError` message, exception or diagnostic goes through. Documented exceptions: the
 * protocol module's own `echoed` (no path to validation), the agent's prompt sanitisers (a stricter
 * rule for text that reaches a model) and the server's `sanitize` (JVM prompt text).
 *
 * [Invariant] Other supplementary format characters (U+1D173..U+1D17A) are kept: common Kotlin has
 * no category lookup for a code point. Default-ignorable characters outside the format category
 * (U+FE0F, U+034F, U+3164, U+2800, U+E0100) are kept too: they cannot forge a line, only hide
 * characters.
 */
@AnysduiInternalApi
fun echoedId(id: String?): String? = id?.let { echoedText(it, MAX_ECHOED_ID_LENGTH) }

/**
 * Returns [text] cut to at most [maxChars] characters plus `…`, with each of the following replaced
 * by U+FFFD so an agent-supplied text cannot forge or hide text in a log: C0 and C1 controls,
 * U+2028 and U+2029, every BMP format character (bidirectional controls, zero-width characters, the
 * byte-order mark), a surrogate pair in the tag block U+E0000..U+E007F, and any lone surrogate. A
 * cut that would end on the first half of a surrogate pair drops that half.
 *
 * [Invariant] The same rule at every bound: [echoedId] (64), a diagnostics line (1,024) and an
 * error's diagnostics text (512) differ only in [maxChars].
 */
@AnysduiInternalApi
fun echoedText(text: String, maxChars: Int): String {
    val kept = minOf(text.length, maxChars)
    val out = StringBuilder(kept + 1)
    var index = 0
    while (index < kept) {
        val char = text[index]
        val isPair =
            char.isHighSurrogate() && index + 1 < text.length && text[index + 1].isLowSurrogate()
        if (isPair) {
            if (index + 1 >= kept) break
            val inTagBlock = char.code == TAG_BLOCK_HIGH && text[index + 1].code in TAG_BLOCK_LOW
            if (inTagBlock) out.append('\uFFFD') else out.append(char).append(text[index + 1])
            index += 2
        } else {
            out.append(if (char.isSurrogate() || isLineForging(char)) '\uFFFD' else char)
            index++
        }
    }
    return if (text.length > maxChars) out.append('\u2026').toString() else out.toString()
}

/**
 * What an error says it found for [value], bounded: Kotlin null and `JsonNull` give `null`, a
 * string its content through [echoedId] in double quotes, any other primitive its content through
 * [echoedId], and an object or array only its kind (`an object`, `an array`). Never serialises a
 * container, so the cost does not depend on the size of the agent's value.
 */
internal fun echoedValue(value: JsonElement?): String =
    when (value) {
        null,
        JsonNull -> "null"
        is JsonPrimitive ->
            if (value.isString) "\"${echoedId(value.content)}\"" else echoedId(value.content)!!
        is JsonObject -> "an object"
        is JsonArray -> "an array"
    }

/**
 * Most names of a catalog's list (enum values, allowed parents or children) repeated in one error
 * message.
 */
internal const val MAX_ECHOED_LIST_ITEMS = 16

/**
 * The first [MAX_ECHOED_LIST_ITEMS] of [names], each through [echoedId] and joined by `, `, then
 * `and N more` for the rest, so an error repeats a bounded part of a catalog's list however long
 * the list is.
 */
internal fun echoedList(names: Collection<String>, quoted: Boolean = false): String {
    val shown =
        names
            .asSequence()
            .take(MAX_ECHOED_LIST_ITEMS)
            .map { if (quoted) "'" + echoedId(it) + "'" else echoedId(it) }
            .joinToString(", ")
    return if (names.size > MAX_ECHOED_LIST_ITEMS)
        "$shown, and ${names.size - MAX_ECHOED_LIST_ITEMS} more"
    else shown
}

private fun isLineForging(char: Char): Boolean =
    char.isISOControl() ||
        char == '\u2028' ||
        char == '\u2029' ||
        char.category == CharCategory.FORMAT

/** The high surrogate shared by U+E0000..U+E007F, and the low surrogates of that block. */
private const val TAG_BLOCK_HIGH = 0xDB40
private val TAG_BLOCK_LOW = 0xDC00..0xDC7F

/** Longest line [SduiDiagnostics.report] delivers before it adds `…`. */
internal const val MAX_DIAGNOSTIC_LINE_CHARS = 1_024

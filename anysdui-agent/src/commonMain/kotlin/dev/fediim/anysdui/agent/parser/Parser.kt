package dev.fediim.anysdui.agent.parser

import dev.fediim.anysdui.protocol.A2uiMessage

/**
 * Reads one inference format out of a model response: finds its payload blocks and compiles them
 * into messages.
 *
 * A parser knows only its own sentinel tags; anything else in a response, another format's block
 * included, is text. [Invariant] Parts are unvalidated model output, final or not. Send to a
 * renderer only what the request processor returned (RFC-0008 §10.2 row 5). [Invariant] An instance
 * serves one model turn and is not thread-safe: [parseChunk] keeps the unread tail of the stream.
 */
interface Parser {
    /**
     * Whether [content] carries a block of this format, judged from the sentinel tags alone,
     * without compiling.
     *
     * @param complete True to require a closed block; false also matches an opening tag on its own.
     */
    fun hasFormatContent(content: String, complete: Boolean = false): Boolean

    /**
     * Writes [blocks] back as a model would have emitted them: payload blocks inside sentinel tags,
     * text as is.
     */
    fun wrap(blocks: List<RawResponsePart>): String

    /**
     * Tokenizes [content] into text and raw payload blocks, in order, without compiling any block.
     */
    fun unwrap(content: String): List<RawResponsePart>

    /**
     * @throws A2uiParseException when [formatContent] is not a payload of this format or exceeds a
     *   limit.
     */
    fun compile(formatContent: String): List<A2uiMessage>

    /** Writes [a2uiPayload] in this format's notation, without sentinel tags. */
    fun decompile(a2uiPayload: List<A2uiMessage>): String

    /**
     * Parses a whole response into final parts, keeping the model's order.
     *
     * @param wrapped False when the response is one bare payload with no sentinel tags.
     * @throws A2uiParseException as [compile] does.
     */
    fun parseResponse(content: String, wrapped: Boolean = true): List<ResponsePart> {
        if (!wrapped) return listOf(A2uiPart(compile(content)))
        return unwrap(content).map { raw ->
            when (val part = raw.part) {
                is TextPart -> part
                is RawA2uiPart -> A2uiPart(compile(part.a2uiRaw))
            }
        }
    }

    /**
     * Whether a partial block already means something in this format, so that [parseChunk] can be
     * used.
     */
    val supportsStreaming: Boolean
        get() = false

    /**
     * Feeds the next chunk of a streamed response and returns the parts read since the last call.
     *
     * The returned parts are unvalidated and may have `isFinal = false`.
     *
     * @throws UnsupportedOperationException when [supportsStreaming] is false, so that a caller
     *   handed a non-streaming parser fails at the call instead of receiving nothing.
     * @throws A2uiParseException when a block cannot be read or a limit is exceeded; the instance
     *   then refuses every later call. Its [A2uiParseException.partialResults] holds the parts read
     *   by this call before the failure, unvalidated.
     */
    fun parseChunk(chunk: String, wrapped: Boolean = true): List<ResponsePart> =
        throw UnsupportedOperationException(
            "This parser does not support streaming; use parseResponse."
        )

    /**
     * Ends a streamed response: call once after the last [parseChunk]. Returns what was held back
     * (text that could still have become a tag); the instance reads no more chunks afterwards.
     *
     * The default returns nothing. A parser that streams and holds text or an open block between
     * calls must override it, or a response that ends inside a block ends silently.
     *
     * @throws A2uiParseException when the response ends inside a block; its
     *   [A2uiParseException.partialResults] holds what this call read before the failure.
     */
    fun finishChunks(): List<ResponsePart> = emptyList()

    /**
     * Whether the stream is inside a payload block now: from its opening tag to its closing tag,
     * and for an unwrapped stream until it ends.
     *
     * False before the first chunk, while only a possible tag start is held, after the stream has
     * ended or failed, and by default. A caller adding its own text between resumed chunks uses it
     * to tell text from block content.
     */
    val isInBlock: Boolean
        get() = false
}

/**
 * The one refusal a [Parser] raises for model output it cannot read.
 *
 * [Invariant] Takes no cause, because a decoder exception quotes its input; its message quotes
 * untrusted text only sanitised and cut (RFC-0008 §10.2 row 12). [Invariant] [partialResults] is
 * parser output and unvalidated; only the request processor returns validated parts, and its
 * exceptions carry none.
 */
class A2uiParseException(message: String) : IllegalArgumentException(message) {
    /**
     * The parts a streaming [Parser] call read before it failed, in order; empty for any other
     * failure. Never set by a caller.
     */
    var partialResults: List<ResponsePart> = emptyList()
        internal set
}

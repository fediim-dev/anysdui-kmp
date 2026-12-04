package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.Parser
import dev.fediim.anysdui.agent.parser.RawA2uiPart
import dev.fediim.anysdui.agent.parser.RawResponsePart
import dev.fediim.anysdui.agent.parser.ReadPart
import dev.fediim.anysdui.agent.parser.ResponsePart
import dev.fediim.anysdui.agent.parser.StreamPart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.CallRendererFunction
import dev.fediim.anysdui.validation.catalog.RcCatalog
import dev.fediim.anysdui.validation.exceedsJsonDepth
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Reads A2UI v1.0 messages a model wrote as JSON between `<a2ui-json>` tags, and writes them back.
 *
 * `compile` repairs what models commonly get wrong (a trailing comma, one message where a list was
 * asked for, a backtick at each edge of a block, a line break inside a key or an identifier) and
 * then decodes with the strict [A2uiJson]; nothing else is tolerated, curly quotes included.
 * [Invariant] Never validates: its messages are model output until a validator has accepted them.
 * [Invariant] A number in a returned message is spelled as the protocol's encoder writes it, so
 * what a validator reads is what `decompile` and a transport send. [Invariant] Bounded by
 * [AgentLimits]: `maxResponseChars` per call and over all `parseResponse` and `parseChunk` calls,
 * `maxBlockChars` per block, `maxMessagesPerResponse` over all final messages. Once one of the
 * three has refused a call, every later call on the instance throws. [Invariant] A message that is
 * returned final in `parseChunk` is counted once, in the call where it is returned. Turn-scoped and
 * not thread-safe: create one per model response.
 *
 * @param catalogs the active catalogs; unused, since a parser never validates.
 * @param progressiveKeys property names whose string values `parseChunk` may close early in a block
 *   that is still arriving; empty means `parseChunk` returns final parts only.
 */
class DirectJsonParser(
    @Suppress("UNUSED_PARAMETER") catalogs: List<RcCatalog>,
    progressiveKeys: Set<String> = emptySet(),
    private val limits: AgentLimits = AgentLimits(),
) : Parser {
    private var refused = false
    private var acceptedChars = 0L
    private var returnedMessages = 0
    private val reader =
        DirectJsonStreamingReader(
            progressiveKeys,
            limits,
            ::compile,
            ::compileMessage,
            ::compileRest,
            ::decodeHealed,
            ::refuseForGood,
            ::isRefused,
            ::countRejectedBlock,
        )

    /**
     * Characters handed to the decode pipeline so far, closed and healed blocks together; what the
     * cost of a stream is measured in.
     */
    internal var decodedChars = 0L
        private set

    /**
     * Characters a stream copied outside the decoder; with [decodedChars], everything a stream does
     * that is not per character.
     */
    internal val streamCopiedChars: Long
        get() = reader.copiedChars

    override val supportsStreaming: Boolean
        get() = true

    override val isInBlock: Boolean
        get() = !refused && reader.inBlock

    private fun isRefused(): Boolean = refused

    /** A closed block continue mode could not read counts as one message toward the limit. */
    private fun countRejectedBlock() {
        if (returnedMessages.toLong() + 1 > limits.maxMessagesPerResponse) {
            refuseForGood("The response holds more than ${limits.maxMessagesPerResponse} messages")
        }
        returnedMessages += 1
    }

    override fun hasFormatContent(content: String, complete: Boolean): Boolean {
        requireUsable()
        requireResponseLength(content)
        return scan(content).parts.any { it.part is RawA2uiPart && (it.isFinal || !complete) }
    }

    /** A raw part that is not final is written without its closing tag. */
    override fun wrap(blocks: List<RawResponsePart>): String {
        requireUsable()
        return blocks.joinToString("\n") { block ->
            when (val part = block.part) {
                is TextPart -> part.text
                is RawA2uiPart -> "$OPEN_TAG>" + part.a2uiRaw + if (block.isFinal) CLOSE_TAG else ""
            }
        }
    }

    /**
     * Text runs are trimmed and dropped when empty or made only of backticks (inline code in other
     * text is kept); a block loses one markdown fence, or one backtick at each edge, around it; a
     * block the content ends in is a raw part with `isFinal = false`. A closing tag inside a JSON
     * string does not end a block.
     *
     * A content with no opening tag recovers at most one block: from the first line that starts
     * with `[`, `{` or a fence to the first closing tag outside a string that starts its own line.
     * Anything else stays text. Only this one-shot call recovers; a stream needs the opening tag.
     *
     * @throws A2uiParseException when the content or a block is over its limit.
     */
    override fun unwrap(content: String): List<RawResponsePart> {
        requireUsable()
        requireResponseLength(content)
        val scanned = scan(content)
        if (scanned.longestBlock > limits.maxBlockChars) {
            refuseForGood("A block is longer than ${limits.maxBlockChars} characters")
        }
        return scanned.parts
    }

    /**
     * @throws A2uiParseException when the block is over a limit, empty, nested deeper than
     *   `maxJsonDepth`, not JSON (an unquoted word, a number JSON does not allow or one too large
     *   for a double included), not a message or a list of messages, or holds something the
     *   protocol does not decode.
     */
    override fun compile(formatContent: String): List<A2uiMessage> {
        requireUsable()
        return counted(decode(formatContent))
    }

    private fun counted(messages: List<A2uiMessage>): List<A2uiMessage> {
        returnedMessages += messages.size
        return messages
    }

    /**
     * The decode pipeline of a block, closed or healed; checks the message limit and does not add
     * to the count.
     *
     * @param fenced false when a fence was already removed from [formatContent], so that one block
     *   loses one fence.
     * @param maxDepth the nesting allowed in [formatContent]; one less for a list element decoded
     *   alone.
     * @param alreadyReturned how many of the block's messages were returned and counted already;
     *   the message limit counts the others.
     */
    private fun decode(
        formatContent: String,
        fenced: Boolean = true,
        maxDepth: Int = limits.maxJsonDepth,
        alreadyReturned: Int = 0,
    ): List<A2uiMessage> {
        if (formatContent.length > limits.maxBlockChars) {
            refuseForGood("A block is longer than ${limits.maxBlockChars} characters")
        }
        decodedChars += formatContent.length
        val block = if (fenced) stripFence(formatContent) else formatContent
        if (block.isEmpty()) throw A2uiParseException("A block is empty")
        val repaired = dropTrailingCommas(block)
        if (exceedsJsonDepth(repaired, maxDepth)) {
            throw A2uiParseException("A block is nested deeper than ${limits.maxJsonDepth} levels")
        }
        val tree =
            try {
                A2uiJson.parseToJsonElement(repaired)
            } catch (failure: IllegalArgumentException) {
                throw undecodable(failure)
            }
        val envelopes =
            when (tree) {
                is JsonObject -> listOf(tree)
                is JsonArray ->
                    tree.map {
                        it as? JsonObject
                            ?: throw A2uiParseException("A block must hold message objects only")
                    }
                else ->
                    throw A2uiParseException("A block must be a message object or a list of them")
            }
        if (
            returnedMessages.toLong() + envelopes.size - alreadyReturned >
                limits.maxMessagesPerResponse
        ) {
            refuseForGood("The response holds more than ${limits.maxMessagesPerResponse} messages")
        }
        return envelopes.map {
            val envelope = withEncodableNumbers(joinBrokenIdentifiers(it))
            try {
                A2uiJson.decodeFromJsonElement(A2uiMessageSerializer, envelope)
            } catch (failure: IllegalArgumentException) {
                throw undecodable(failure)
            }
        }
    }

    /**
     * The messages of a healed block, or null when it does not decode yet; a limit still refuses
     * the instance. The first [returned] messages are counted already.
     */
    private fun decodeHealed(healed: String, returned: Int): List<A2uiMessage>? =
        try {
            decode(healed, alreadyReturned = returned)
        } catch (failure: A2uiParseException) {
            if (refused) throw failure
            null
        }

    /**
     * One message that closed inside a block, counted; null when it does not decode alone or is a
     * renderer function call, which waits for the block's closing tag. A limit refuses the
     * instance.
     */
    private fun compileMessage(message: String, inList: Boolean): A2uiMessage? {
        requireUsable()
        val maxDepth = if (inList) limits.maxJsonDepth - 1 else limits.maxJsonDepth
        val decoded =
            try {
                decode(message, fenced = false, maxDepth = maxDepth)
            } catch (failure: A2uiParseException) {
                if (refused) throw failure
                return null
            }
        // A renderer function call is judged against the surfaces the whole block creates and
        // deletes, which only its closing tag knows: it is not counted and not returned early.
        if (decoded.singleOrNull() is CallRendererFunction) return null
        return counted(decoded).singleOrNull()
    }

    /** The messages of a closed block after the first [returned], counted. */
    private fun compileRest(block: String, returned: Int): List<A2uiMessage> {
        requireUsable()
        return counted(decode(block, alreadyReturned = returned).drop(returned))
    }

    /**
     * Reads the next piece of a streamed response and returns what it completes: text as it arrives
     * (leading and trailing whitespace of a run, a possible tag start and a trailing run of
     * backticks are held back), and a part with `isFinal = true` for the messages of a block that
     * closed in this call.
     *
     * A message closes when its object does: a top-level object, or an object element of a
     * top-level list whose first non-blank character is `[` or `{`, each element following the `[`
     * or one comma. The messages of one block that close in one call come as one final part, also
     * before the block's closing tag; a block that arrives whole in one call, and one that is
     * fenced, opened with a backtick, not tracked, holds a non-object element, or is unwrapped,
     * comes as one final part at its closing tag. A group of messages stops at a
     * `callRendererFunction`: the call and the rest of the block come at the closing tag. A block
     * whose messages were all returned earlier returns nothing more at its closing tag; one that
     * cannot be read there throws, and the messages returned earlier stay returned.
     *
     * While a block is open and `progressiveKeys` is not empty, it may also return a part with
     * `isFinal = false`: the messages of the block not returned final yet, read from the block with
     * its open string and containers closed. Such a part replaces the block's previous one. Nothing
     * is healed inside a component that is still open, any message body other than
     * `updateComponents` and `updateDataModel`, an `updateDataModel` without its `path`, a key, a
     * number, an escape or a URL; after the first attempt a decode is tried at most once per 4,096
     * characters of a block. [Invariant] Unvalidated, final or not. [Anti-Pattern] Do not apply a
     * non-final part as if it were the message: the closed block may say otherwise (a later
     * duplicate key, an optional property still to come) or never close. Show it; do not act on it.
     * With `wrapped = false` the stream is one payload, final once its top-level value has closed;
     * text that follows it in a later call is refused then, after the final part was returned.
     * [finishChunks] ends the stream and refuses a block left open.
     *
     * @throws A2uiParseException when a limit is passed (the instance then refuses every call),
     *   when a block closes on text `compile` refuses, when `wrapped` changes, or when text follows
     *   an unwrapped payload; after any of these every later `parseChunk` throws. Its
     *   `partialResults` holds the parts this call read before the failure, unvalidated; the
     *   messages that closed in the failing call are not among them.
     */
    override fun parseChunk(chunk: String, wrapped: Boolean): List<ResponsePart> =
        readParts(readChunk(chunk, wrapped, continuing = false))

    /**
     * As [parseChunk] for a wrapped stream, except that a closed block `compile` refuses becomes an
     * `ErrorPart` in place and reading goes on after its closing tag. [Invariant] A limit still
     * refuses the instance and throws; text inside a value never moves where reading resumes,
     * because only a closing tag outside a string ends a block. Mix it with
     * [finishChunksContinuing] only; the two entries share one stream.
     */
    internal fun parseChunkContinuing(chunk: String): List<StreamPart> =
        readChunk(chunk, wrapped = true, continuing = true)

    /**
     * As [parseChunkContinuing], except that [judge] judges each group of messages before it is
     * returned and nothing is healed. A refusal becomes an `ErrorPart` in the group's place; a
     * block still open is then read to its closing tag and returns nothing more, also at
     * [finishChunksContinuing]. A component check counts as one message toward the limit when it
     * refuses. Mix it with [finishChunksContinuing] only.
     */
    internal fun parseChunkJudged(chunk: String, judge: BlockJudge): List<StreamPart> =
        readChunk(chunk, wrapped = true, continuing = true, judge = judge, heals = false)

    /**
     * As [parseChunk] for a wrapped stream that is not healed, with each part marked: whether it
     * holds messages of a block still open. A block that ends with every message returned earlier
     * is marked by an empty final part that is not from a block still open. Mix it with
     * [finishChunks] only.
     */
    internal fun parseChunkMarked(chunk: String): List<MarkedPart> {
        val parts =
            readChunk(chunk, wrapped = true, continuing = false, heals = false, marksEnd = true)
        return parts.mapIndexedNotNull { index, part ->
            (part as? ReadPart)?.let { MarkedPart(it.part, index in reader.openGroupIndexes) }
        }
    }

    private fun readChunk(
        chunk: String,
        wrapped: Boolean,
        continuing: Boolean,
        judge: BlockJudge? = null,
        heals: Boolean = true,
        marksEnd: Boolean = false,
    ): List<StreamPart> {
        requireUsable()
        acceptedChars += chunk.length
        if (acceptedChars > limits.maxResponseChars) {
            refuseForGood(
                "The responses together are longer than ${limits.maxResponseChars} characters"
            )
        }
        return reader.accept(chunk, wrapped, continuing, judge, heals, marksEnd)
    }

    private fun readParts(parts: List<StreamPart>): List<ResponsePart> = parts.mapNotNull {
        (it as? ReadPart)?.part
    }

    /**
     * A held tag start comes back as text, with the whitespace in front of it.
     *
     * @throws A2uiParseException when a block is still open, an unwrapped payload has not closed or
     *   its closing fence is cut off, and as [parseChunk] does on an instance that failed earlier.
     */
    override fun finishChunks(): List<ResponsePart> {
        requireUsable()
        return readParts(reader.end())
    }

    /** As [finishChunks], except that a block still open becomes an `ErrorPart`. */
    internal fun finishChunksContinuing(): List<StreamPart> {
        requireUsable()
        return reader.end(continuing = true)
    }

    /**
     * @throws A2uiParseException when a message holds a value the protocol's encoder refuses, such
     *   as an infinite number.
     */
    override fun decompile(a2uiPayload: List<A2uiMessage>): String {
        requireUsable()
        return try {
            A2uiJson.encodeToString(ListSerializer(A2uiMessageSerializer), a2uiPayload)
        } catch (failure: IllegalArgumentException) {
            throw A2uiParseException(
                "Messages cannot be written as A2UI JSON: " +
                    sanitizeEchoed(failure.message.orEmpty(), limits.maxEchoedValueChars)
            )
        }
    }

    /**
     * Returns final parts only.
     *
     * @throws A2uiParseException as [unwrap] and [compile] do, and when the last block is not
     *   closed: a cut-off block is never compiled as if it were complete.
     */
    override fun parseResponse(content: String, wrapped: Boolean): List<ResponsePart> {
        requireUsable()
        requireResponseLength(content)
        acceptedChars += content.length
        if (acceptedChars > limits.maxResponseChars) {
            refuseForGood(
                "The responses together are longer than ${limits.maxResponseChars} characters"
            )
        }
        if (!wrapped) return listOf(A2uiPart(compile(content)))
        return unwrap(content).map { block ->
            when (val part = block.part) {
                is TextPart -> part
                is RawA2uiPart -> {
                    if (!block.isFinal) throw A2uiParseException("The last block is not closed")
                    // unwrap has already removed the block's fence.
                    A2uiPart(counted(decode(part.a2uiRaw, fenced = false)))
                }
            }
        }
    }

    private fun requireUsable() {
        if (refused)
            throw A2uiParseException("This parser passed a limit earlier and reads nothing more")
    }

    private fun refuseForGood(message: String): Nothing {
        refused = true
        throw A2uiParseException(message)
    }

    private fun requireResponseLength(content: String) {
        if (content.length > limits.maxResponseChars) {
            refuseForGood("A response is longer than ${limits.maxResponseChars} characters")
        }
    }

    // A decoder's message quotes its input, so it is passed on as one echoed value and never as a
    // cause.
    private fun undecodable(failure: IllegalArgumentException) =
        A2uiParseException(
            "A block is not valid A2UI JSON: " +
                sanitizeEchoed(failure.message.orEmpty(), limits.maxEchoedValueChars)
        )
}

/**
 * A part of a marked read: [blockOpen] is true for messages of a block that is still open, which a
 * later part of the same block's closing may be judged together with.
 */
internal data class MarkedPart(val part: ResponsePart, val blockOpen: Boolean)

/**
 * [element] with every number spelled as the protocol's encoder will write it.
 *
 * The strict decoder keeps a number as the model's text and also keeps an unquoted word such as
 * `hello` or `01` as a literal; the encoder then writes a number through `Long` or `Double` (`1e2`
 * as `100.0`, `-0` as `0`) and a word as a string. Respelling here makes the message a validator
 * reads the one that is sent. Recursive, at most `maxJsonDepth` deep: the depth guard has already
 * run.
 *
 * @throws A2uiParseException for an unquoted value that is not `true`, `false`, `null` or an RFC
 *   8259 number, and for a number too large for a double.
 */
private fun withEncodableNumbers(element: JsonElement): JsonElement =
    when (element) {
        is JsonObject -> JsonObject(element.mapValues { withEncodableNumbers(it.value) })
        is JsonArray -> JsonArray(element.map(::withEncodableNumbers))
        is JsonNull -> element
        is JsonPrimitive ->
            when {
                element.isString || element.content == "true" || element.content == "false" ->
                    element
                !isJsonNumber(element.content) ->
                    throw A2uiParseException(
                        "A block holds an unquoted value that is not a JSON number, true, false or null"
                    )
                else -> encodableNumber(element)
            }
    }

private fun encodableNumber(number: JsonPrimitive): JsonPrimitive {
    val token = number.content
    token.toLongOrNull()?.let {
        return JsonPrimitive(it)
    }
    // An integer above Long's range is written digit for digit when it fits an unsigned long.
    if (token.toULongOrNull() != null) return number
    val value = token.toDouble()
    if (!value.isFinite())
        throw A2uiParseException("A block holds a number too large to be written")
    return JsonPrimitive(value)
}

/** Whether [token] is a number as RFC 8259 writes one. */
private fun isJsonNumber(token: String): Boolean {
    var index = if (token.startsWith('-')) 1 else 0
    fun digits(): Int {
        val start = index
        while (index < token.length && token[index] in '0'..'9') index++
        return index - start
    }
    val leadingZero = index < token.length && token[index] == '0'
    val whole = digits()
    if (whole == 0 || (leadingZero && whole > 1)) return false
    if (index < token.length && token[index] == '.') {
        index++
        if (digits() == 0) return false
    }
    if (index < token.length && (token[index] == 'e' || token[index] == 'E')) {
        index++
        if (index < token.length && (token[index] == '+' || token[index] == '-')) index++
        if (digits() == 0) return false
    }
    return index == token.length
}

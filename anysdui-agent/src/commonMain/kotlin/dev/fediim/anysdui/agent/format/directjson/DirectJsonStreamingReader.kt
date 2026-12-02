package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.ErrorPart
import dev.fediim.anysdui.agent.parser.ReadPart
import dev.fediim.anysdui.agent.parser.StreamPart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.protocol.A2uiMessage

/**
 * After its first attempt, a block is healed and decoded again only after this many more of its
 * characters have arrived.
 */
private const val HEAL_INTERVAL_CHARS = 4_096

/** The longest tail of text that can still become an opening tag. */
private const val MAX_HELD_TAG_CHARS = OPEN_TAG.length + MAX_TAG_ATTRIBUTE_CHARS + 2

/**
 * The state of one streamed Direct JSON response: what `DirectJsonParser.parseChunk` has not
 * finished reading.
 *
 * [Invariant] Every character is read once; nothing already read is scanned again. A message of a
 * block is decoded at most once, in the call where it closes (not when the closing tag comes in
 * that call, nor after the block stopped returning messages early, as for a renderer function
 * call), and the block once when it closes; an open block is otherwise decoded at most once per
 * [HEAL_INTERVAL_CHARS] of its characters. A block read whole in one call returns its messages
 * together at its closing tag. [Invariant] Healing appends a quote for one open string and the
 * closers of the open containers, nothing else, and returns only the messages not returned final
 * yet.
 *
 * In continue mode a closed block that cannot be read becomes an [ErrorPart] and reading goes on
 * after its closing tag; so does a block still open at [end], except one being skipped. A limit
 * never does: it refuses the parser and ends the stream. [Invariant] When a call throws, the
 * exception's partial results hold the parts that call read before the failure, with the message
 * kept and no cause; the messages that closed in the failing call are not among them.
 *
 * With a [BlockJudge], each group of messages is judged before it becomes a part; a refusal is an
 * [ErrorPart] in its place, and a block still open is then read to its closing tag and returns
 * nothing more.
 *
 * @param compile decodes a closed payload and counts its messages; throws when it cannot.
 * @param compileMessage decodes one message that closed inside a block and counts it; null when it
 *   does not decode, and a limit throws.
 * @param compileRest decodes a closed block and counts the messages after the first `returned`.
 * @param decodeHealed decodes a healed block without counting, the limit counting only the messages
 *   after the first `returned`; null when it does not decode yet.
 * @param refuseForGood refuses this and every later call on the parser.
 * @param isRefused whether the parser has been refused for good, which tells a limit from a block
 *   that cannot be read.
 */
internal class DirectJsonStreamingReader(
    private val progressiveKeys: Set<String>,
    private val limits: AgentLimits,
    private val compile: (String) -> List<A2uiMessage>,
    private val compileMessage: (String, Boolean) -> A2uiMessage?,
    private val compileRest: (String, Int) -> List<A2uiMessage>,
    private val decodeHealed: (String, Int) -> List<A2uiMessage>?,
    private val refuseForGood: (String) -> Nothing,
    private val isRefused: () -> Boolean,
    private val countRejected: () -> Unit,
) {
    private var wrapped: Boolean? = null
    private var failed = false
    private var ended = false

    // Outside a block: whitespace and a possible tag start that a later chunk decides about.
    private val heldWhitespace = StringBuilder()
    private var heldTagStart = ""
    private var atRunStart = true

    // Backticks at the end of the text so far, held as a count and written before the next other
    // character. While the run is so far only backticks, the whitespace after them is held in
    // tickGap, and the run is dropped at an opening tag or at the end.
    private var heldTicks = 0
    private val tickGap = StringBuilder()

    private var block: OpenBlock? = null
    private var payloadReturned = false
    private var closingFenceTicks = 0
    private var closingFenceEnded = false

    // Per call: who judges, whether an open block is healed, and whether a block that ends with
    // every message returned already is marked by an empty part.
    private var judge: BlockJudge? = null
    private var heals = true
    private var marksEnd = false
    private val openGroups = HashSet<Int>()

    /** The indexes, in the last call's parts, of the groups of messages from a block still open. */
    val openGroupIndexes: Set<Int>
        get() = openGroups

    /**
     * Characters copied outside the decoder (held text joined to a chunk, healed blocks built);
     * what a test bounds.
     */
    var copiedChars = 0L
        private set

    /** Whether the stream is between a block's opening tag and its closing tag, or in a payload. */
    val inBlock: Boolean
        get() = block != null && !ended && !failed

    fun accept(
        chunk: String,
        wrapped: Boolean,
        continuing: Boolean = false,
        judge: BlockJudge? = null,
        heals: Boolean = true,
        marksEnd: Boolean = false,
    ): List<StreamPart> {
        this.judge = judge
        this.heals = heals
        this.marksEnd = marksEnd
        openGroups.clear()
        if (failed) throw A2uiParseException("This stream failed earlier and reads nothing more")
        if (ended) throw A2uiParseException("This stream has ended and reads nothing more")
        val parts = ArrayList<StreamPart>()
        var read = false
        try {
            read(chunk, wrapped, continuing, parts)
            read = true
            return parts
        } catch (failure: A2uiParseException) {
            throw withPartialResults(failure, parts)
        } finally {
            // Whatever was thrown, a half-read stream is not read on.
            if (!read) failed = true
        }
    }

    /**
     * What is still held when the response ends; throws when it ends inside a block, unless
     * [continuing], when that block becomes an [ErrorPart]. Nothing is read afterwards.
     */
    fun end(continuing: Boolean = false): List<StreamPart> {
        if (failed) throw A2uiParseException("This stream failed earlier and reads nothing more")
        if (ended) throw A2uiParseException("This stream has ended and reads nothing more")
        ended = true
        val parts = ArrayList<StreamPart>()
        try {
            finish(continuing, parts)
        } catch (failure: A2uiParseException) {
            throw withPartialResults(failure, parts)
        }
        return parts
    }

    private fun finish(continuing: Boolean, parts: MutableList<StreamPart>) {
        when (wrapped) {
            true -> {
                val open = block
                if (open != null) {
                    val failure = A2uiParseException("The response ends inside a block")
                    if (!continuing) throw failure
                    block = null
                    if (!open.skipping) parts += ErrorPart(failure)
                }
                val held = heldTagStart
                heldTagStart = ""
                writeRun(held, parts)
            }
            false -> {
                if (!payloadReturned) throw A2uiParseException("The payload is not complete")
                if (closingFenceTicks in 1..2)
                    throw A2uiParseException("The payload's closing fence is not complete")
            }
            null -> Unit
        }
    }

    private fun withPartialResults(
        failure: A2uiParseException,
        parts: List<StreamPart>,
    ): A2uiParseException {
        val partial = parts.mapNotNull { (it as? ReadPart)?.part }
        if (partial.isEmpty()) return failure
        return A2uiParseException(failure.message.orEmpty()).also { it.partialResults = partial }
    }

    private fun read(
        chunk: String,
        wrapped: Boolean,
        continuing: Boolean,
        parts: MutableList<StreamPart>,
    ) {
        when (this.wrapped) {
            null -> {
                this.wrapped = wrapped
                if (!wrapped) block = OpenBlock(wrapped = false)
            }
            wrapped -> Unit
            else -> throw A2uiParseException("A stream cannot change between wrapped and unwrapped")
        }
        if (wrapped) {
            var index = 0
            while (index < chunk.length) {
                val open = block
                index =
                    if (open == null) readText(chunk, index, parts)
                    else readBlock(open, chunk, index, continuing, parts)
            }
        } else {
            readPayload(chunk, parts)
        }
        if (!payloadReturned) block?.let { endOfCall(it, parts) }
    }

    /**
     * What an open block yields at the end of a call: the messages that closed in it as one group,
     * the check of its closed components, and its healed rest.
     */
    private fun endOfCall(open: OpenBlock, parts: MutableList<StreamPart>) {
        if (open.skipping) {
            open.clearClosedMessages()
            return
        }
        returnClosedMessages(open, parts)
        if (open.skipping) return
        if (judge != null) judgeClosedComponents(open, parts) else if (heals) heal(open, parts)
    }

    private fun returnClosedMessages(open: OpenBlock, parts: MutableList<StreamPart>) {
        val group = ArrayList<A2uiMessage>()
        for (index in 0 until open.closedMessageCount) {
            val message = compileMessage(open.closedMessage(index), open.listBlock)
            if (message == null) {
                open.stopMessages()
                break
            }
            group += message
        }
        open.clearClosedMessages()
        if (group.isEmpty()) return
        open.returned += group.size
        val refusal = judge?.judge(group, JudgeKind.OPEN_GROUP)
        if (refusal != null) {
            parts += ErrorPart(refusal)
            open.skipping = true
            return
        }
        openGroups += parts.size
        parts += ReadPart(A2uiPart(group))
    }

    private fun judgeClosedComponents(open: OpenBlock, parts: MutableList<StreamPart>) {
        val judge = judge ?: return
        if (!open.componentClosedSinceCheck || !due(open)) return
        val prefix = open.closedComponentsMessage() ?: return
        open.componentsChecked()
        if (prefix.length > limits.maxBlockChars) return
        copiedChars += prefix.length
        val messages = decodeHealed(prefix, 0) ?: return
        val refusal = judge.judge(messages, JudgeKind.CLOSED_COMPONENTS) ?: return
        countRejected()
        parts += ErrorPart(refusal)
        open.skipping = true
    }

    /**
     * Reads text up to the next opening tag; returns the index in [chunk] after that tag, or the
     * chunk's length.
     */
    private fun readText(chunk: String, from: Int, parts: MutableList<StreamPart>): Int {
        // The chunk is scanned in place. Only a held tag start, at most MAX_HELD_TAG_CHARS and only
        // at the start of a call, is joined to it; copying the rest of the chunk after every block
        // would be quadratic.
        val held = heldTagStart
        heldTagStart = ""
        val text = if (held.isEmpty()) chunk else held + chunk.substring(from)
        var start = if (held.isEmpty()) from else 0
        if (held.isNotEmpty()) copiedChars += text.length
        if (held.isEmpty()) {
            start = holdLeadingTicks(text, start, parts)
            if (start >= text.length) return chunk.length
        }
        val tag = findOpenTag(text, start)
        if (tag >= 0) {
            writeRun(text.substring(start, tag), parts)
            heldWhitespace.clear()
            atRunStart = true
            block = OpenBlock(wrapped = true)
            val after = text.indexOf('>', tag) + 1
            return if (held.isEmpty()) after else after + from - held.length
        }
        val hold = possibleTagStart(text, start)
        var runEnd = hold
        while (runEnd > start && text[runEnd - 1] == '`') runEnd--
        if (runEnd > start) writeRun(text.substring(start, runEnd), parts)
        heldTicks += hold - runEnd
        heldTagStart = text.substring(hold)
        return chunk.length
    }

    /**
     * Adds the backticks that start [text] at [from] to the held count; while the run is so far
     * only backticks, the whitespace after them goes to the gap. Returns the index of the first
     * character not taken, which is the text's length when all of it was held.
     */
    private fun holdLeadingTicks(text: String, from: Int, parts: MutableList<StreamPart>): Int {
        if (!atRunStart && heldTicks == 0) return from
        var index = from
        while (index < text.length) {
            val char = text[index]
            if (char == '`' && tickGap.isEmpty()) {
                heldTicks++
            } else if (char == '`') {
                // A run of backticks and whitespace is not only backticks: write what is held.
                addText("`".repeat(heldTicks) + tickGap, parts)
                heldTicks = 0
                tickGap.clear()
                return index
            } else if (atRunStart && char.isWhitespace()) {
                if (heldTicks > 0) tickGap.append(char)
            } else {
                return index
            }
            index++
        }
        return index
    }

    /**
     * Writes the held backticks, then [piece] as the next text. While the run is so far only
     * backticks and [piece] is blank, they are dropped instead.
     */
    private fun writeRun(piece: String, parts: MutableList<StreamPart>) {
        val text =
            if (heldTicks == 0 && tickGap.isEmpty()) piece
            else "`".repeat(heldTicks) + tickGap + piece
        val drop = atRunStart && piece.isBlank()
        heldTicks = 0
        tickGap.clear()
        if (!drop && text.isNotEmpty()) addText(text, parts)
    }

    /**
     * Returns [text] without the whitespace that starts or ends a run; whitespace inside a run
     * comes with what follows it.
     */
    private fun addText(text: String, parts: MutableList<StreamPart>) {
        val start = text.indexOfFirst { !it.isWhitespace() }
        if (start < 0) {
            // Appended, never copied: a long run of whitespace arriving in small chunks stays
            // linear.
            if (!atRunStart) heldWhitespace.append(text)
            return
        }
        val end = text.indexOfLast { !it.isWhitespace() } + 1
        val body =
            if (atRunStart) text.substring(start, end)
            else heldWhitespace.toString() + text.substring(0, end)
        heldWhitespace.clear()
        heldWhitespace.append(text, end, text.length)
        atRunStart = false
        parts += ReadPart(TextPart(body))
    }

    /**
     * The index of a tail of [text] that a later chunk could complete into an opening tag, or the
     * text's length.
     */
    private fun possibleTagStart(text: String, from: Int): Int {
        for (index in maxOf(from, text.length - MAX_HELD_TAG_CHARS) until text.length) {
            if (text[index] != '<') continue
            val rest = text.length - index
            val possible =
                if (rest <= OPEN_TAG.length) {
                    OPEN_TAG.regionMatches(0, text, index, rest)
                } else {
                    val after = index + OPEN_TAG.length
                    text.startsWith(OPEN_TAG, index) &&
                        text[after].isWhitespace() &&
                        attributeRun(text, after) == TagRun.UNDECIDED
                }
            if (possible) return index
        }
        return text.length
    }

    /**
     * Reads block text up to its closing tag; returns the index in [chunk] after that tag, or the
     * chunk's length.
     */
    private fun readBlock(
        open: OpenBlock,
        chunk: String,
        from: Int,
        continuing: Boolean,
        parts: MutableList<StreamPart>,
    ): Int {
        for (index in from until chunk.length) {
            val char = chunk[index]
            open.append(char, matchCloseTag = true)
            if (open.closeMatched == CLOSE_TAG.length) {
                block = null
                if (!open.skipping) closeBlock(open, continuing, parts)
                return index + 1
            }
            // The block as written, without the part of a closing tag matched so far.
            if (open.text.length - open.closeMatched > limits.maxBlockChars) {
                refuseForGood("A block is longer than ${limits.maxBlockChars} characters")
            }
        }
        return chunk.length
    }

    /**
     * Returns the messages of the block that no earlier call returned, as its closing group; the
     * messages that closed in this call are not returned before it.
     */
    private fun closeBlock(open: OpenBlock, continuing: Boolean, parts: MutableList<StreamPart>) {
        val raw = open.text.substring(0, open.text.length - CLOSE_TAG.length)
        val rest =
            try {
                compileRest(raw, open.returned)
            } catch (failure: A2uiParseException) {
                if (!continuing || isRefused()) throw failure
                countRejected()
                parts += ErrorPart(failure)
                // The judge learns that the block ended. Its empty closing call also lints the
                // block's earlier messages and replaces the advisories; its result is ignored.
                judge?.judge(emptyList(), JudgeKind.CLOSING_GROUP)
                return
            }
        val refusal = judge?.judge(rest, JudgeKind.CLOSING_GROUP)
        when {
            refusal != null -> parts += ErrorPart(refusal)
            rest.isEmpty() && open.returned > 0 && !marksEnd -> Unit
            else -> parts += ReadPart(A2uiPart(rest))
        }
    }

    private fun readPayload(chunk: String, parts: MutableList<StreamPart>) {
        val open = block ?: return
        for (char in chunk) {
            if (open.topLevelClosed) {
                // What stripFence tolerates after a payload: whitespace, and one closing fence if
                // the payload opened with one.
                when {
                    char.isWhitespace() -> if (closingFenceTicks > 0) closingFenceEnded = true
                    char == '`' && open.fenced && !closingFenceEnded && closingFenceTicks < 3 ->
                        closingFenceTicks++
                    else -> throw A2uiParseException("Text follows the payload")
                }
                continue
            }
            open.append(char, matchCloseTag = false)
            if (open.untrackable) throw A2uiParseException("The payload is not JSON")
            if (open.text.length > limits.maxBlockChars) {
                refuseForGood("A block is longer than ${limits.maxBlockChars} characters")
            }
        }
        if (!payloadReturned && open.topLevelClosed) {
            payloadReturned = true
            parts += ReadPart(A2uiPart(compile(open.text.toString())))
        }
    }

    /**
     * Whether a check of the open block is due, and if so uses up the interval whether or not the
     * check then decodes: nothing the size of the block is done more often than once per interval.
     */
    private fun due(open: OpenBlock): Boolean {
        if (open.attempted && open.sinceAttempt < HEAL_INTERVAL_CHARS) return false
        open.attempted = true
        open.sinceAttempt = 0
        return true
    }

    private fun heal(open: OpenBlock, parts: MutableList<StreamPart>) {
        if (progressiveKeys.isEmpty() || !open.canBeHealed(progressiveKeys)) return
        if (!due(open)) return
        if (open.healedLength() > limits.maxBlockChars) return
        val healed = open.healedText()
        copiedChars += healed.length
        val messages = decodeHealed(healed, open.returned)?.drop(open.returned) ?: return
        if (messages.isEmpty() || messages == open.lastHealed) return
        open.lastHealed = messages
        parts += ReadPart(A2uiPart(messages, isFinal = false))
    }
}

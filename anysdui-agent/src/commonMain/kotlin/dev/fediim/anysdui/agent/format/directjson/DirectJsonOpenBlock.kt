package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.protocol.A2uiMessage

private const val COMPONENTS_KEY = "components"
private const val PATH_KEY = "path"

/**
 * The message bodies a block may be healed inside; in any other, a key still to come can change
 * what the message means.
 */
private const val UPDATE_COMPONENTS_KEY = "updateComponents"
private const val UPDATE_DATA_MODEL_KEY = "updateDataModel"

/**
 * A string that starts as one of these, after leading whitespace and in any case, is never closed
 * early: a cut-off URL is a different link, not a shorter one. Best effort: other schemes and a URL
 * inside text are not recognised.
 */
private val URL_STARTS = listOf("http://", "https://", "data:", "//")

/**
 * One block that is still arriving: its text, where a closing tag stands, and enough of its JSON
 * structure to know whether it may be closed here and which of its messages have closed.
 *
 * The string state is the tag scan's (a straight quote toggles it, a backslash inside a string
 * skips a character), so a stream and `parseResponse` agree on where a block ends. The structure is
 * tracked, not checked: the decoder decides what is JSON.
 *
 * A message is a top-level object, or an object element of a top-level list whose first non-blank
 * character is `[`, each element following the `[` or one comma. [Invariant] Message boundaries are
 * structural closers outside strings, so text inside a value never ends a message; a fenced or
 * untrackable block, a non-object element, a mismatched closer and an unwrapped payload have none.
 * Everything here costs a constant per character.
 */
internal class OpenBlock(private val wrapped: Boolean) {
    val text = StringBuilder()
    var closeMatched = 0
    var sinceAttempt = 0
    var attempted = false
    var lastHealed: List<A2uiMessage>? = null

    /**
     * The structure was lost (a closer without an opener, a quote on a fence line): nothing is
     * healed any more.
     */
    var untrackable = false
    var topLevelClosed = false

    /** How many messages of this block have been returned, which the reader keeps. */
    var returned = 0

    /** Set by the reader: the rest of the block is read to its closing tag and returns nothing. */
    var skipping = false

    /** Whether the block's first value is a list, so that its messages are list elements. */
    var listBlock = false
        private set

    private var messagesStopped = false
    private var messageStart = -1
    private var messageDepth = 0
    private val closedRanges = ArrayList<Int>()
    private var componentsEnd = -1
    private var componentClosed = false

    /** Whether a component of the open message has closed since [componentsChecked]. */
    val componentClosedSinceCheck: Boolean
        get() = componentClosed

    private val messagesOff: Boolean
        get() = messagesStopped || untrackable || fenced || !wrapped

    private class Frame(val isObject: Boolean, val ownerKey: String?) {
        var key: String? = null

        /**
         * The current key was written with an escape or is too long to compare: it may be any key.
         */
        var keyUnknown = false
        var sawPath = false
    }

    private enum class After {
        NOTHING,
        OPENER,
        VALUE,
        COMMA,
        KEY,
        COLON,
        TOKEN,
    }

    private enum class Preamble {
        BLANK,
        FENCE_LINE,
        BODY,
    }

    private val frames = ArrayList<Frame>()

    /**
     * The index of the outermost open `components` list, or -1; kept so that asking about it costs
     * nothing per call.
     */
    private var componentsListAt = -1

    /** The index of the outermost container opened under a key the reader could not read, or -1. */
    private var unknownKeyAt = -1

    /** Whether the block starts with a markdown fence line. */
    var fenced = false
        private set

    private var after = After.NOTHING
    private var preamble = Preamble.BLANK

    private var inString = false
    private var stringIsKey = false

    /**
     * The index of the open string's first character that is not whitespace, or -1 while it has
     * none.
     */
    private var stringContentAt = -1
    private var stringStartsWithEscape = false
    private var escaped = false
    private var unicodeDigitsLeft = 0
    private var unicodeValue = 0
    private var lastUnitIsHighSurrogate = false
    private val key = StringBuilder()
    private var keyIsPlain = true

    fun append(char: Char, matchCloseTag: Boolean) {
        text.append(char)
        sinceAttempt++
        if (matchCloseTag) {
            closeMatched =
                when {
                    inString -> 0
                    char == CLOSE_TAG[closeMatched] -> closeMatched + 1
                    char == CLOSE_TAG[0] -> 1
                    else -> 0
                }
        }
        if (inString) readStringChar(char) else readStructureChar(char)
    }

    private fun readStringChar(char: Char) {
        if (stringContentAt < 0 && !char.isWhitespace()) {
            stringContentAt = text.length - 1
            stringStartsWithEscape = char == BACKSLASH
        }
        if (escaped) {
            escaped = false
            keyIsPlain = false
            lastUnitIsHighSurrogate = false
            if (char == 'u') {
                unicodeDigitsLeft = 4
                unicodeValue = 0
            }
            return
        }
        if (unicodeDigitsLeft > 0) {
            val digit = char.digitToIntOrNull(16)
            if (digit != null) {
                unicodeValue = unicodeValue * 16 + digit
                unicodeDigitsLeft--
                if (unicodeDigitsLeft == 0) lastUnitIsHighSurrogate = unicodeValue in 0xD800..0xDBFF
                return
            }
            unicodeDigitsLeft = 0
        }
        when (char) {
            BACKSLASH -> escaped = true
            '"' -> {
                inString = false
                if (stringIsKey) {
                    frames.lastOrNull()?.let {
                        it.key = if (keyIsPlain) key.toString() else null
                        it.keyUnknown = !keyIsPlain
                    }
                    after = After.KEY
                } else {
                    valueClosed()
                }
            }
            else -> {
                lastUnitIsHighSurrogate = char.isHighSurrogate()
                // A key too long to be one the reader compares is cut, and then matches nothing.
                // A raw line break is joined away by the repair pass, so the key is not read here.
                if (stringIsKey)
                    if (char != '\n' && char != '\r' && key.length < MAX_KEY_CHARS) key.append(char)
                    else keyIsPlain = false
            }
        }
    }

    private fun readStructureChar(char: Char) {
        if (preamble == Preamble.BLANK) {
            if (char.isWhitespace()) return
            preamble = if (char == '`') Preamble.FENCE_LINE else Preamble.BODY
            fenced = preamble == Preamble.FENCE_LINE
        }
        if (preamble == Preamble.FENCE_LINE) {
            if (char == '\n') preamble = Preamble.BODY
            // Without tags there is no tag scan to agree with, and stripFence drops the line
            // whatever it holds.
            if (char != '"' || !wrapped) return
            // The tag scan toggles on this quote too, but stripFence drops the line: the two views
            // part here.
            untrackable = true
        }
        when {
            char == '"' -> {
                valueStarts(char)
                inString = true
                val top = frames.lastOrNull()
                stringIsKey =
                    top != null && top.isObject && (after == After.OPENER || after == After.COMMA)
                stringContentAt = -1
                stringStartsWithEscape = false
                escaped = false
                unicodeDigitsLeft = 0
                lastUnitIsHighSurrogate = false
                key.clear()
                keyIsPlain = true
            }
            char == '{' || char == '[' -> {
                valueStarts(char)
                val top = frames.lastOrNull()
                val isValue = top != null && top.isObject && after == After.COLON
                val ownerKey = if (isValue) top?.key else null
                if (isValue && top?.keyUnknown == true && unknownKeyAt < 0)
                    unknownKeyAt = frames.size
                if (char == '[' && ownerKey == COMPONENTS_KEY && componentsListAt < 0)
                    componentsListAt = frames.size
                frames += Frame(char == '{', ownerKey)
                after = After.OPENER
            }
            char == '}' || char == ']' -> {
                if (frames.isEmpty()) untrackable = true else containerCloses(char)
                if (frames.size <= componentsListAt) componentsListAt = -1
                if (frames.size <= unknownKeyAt) unknownKeyAt = -1
                valueClosed()
            }
            char == ',' -> {
                if (frames.size == 1 && !frames[0].isObject && after != After.VALUE)
                    messagesStopped = true
                frames.lastOrNull()?.let {
                    it.key = null
                    it.keyUnknown = false
                }
                after = After.COMMA
            }
            char == ':' -> after = After.COLON
            char.isWhitespace() -> Unit
            // A closing fence after the payload is not part of it.
            char == '`' && topLevelClosed -> Unit
            else -> {
                valueStarts(char)
                after = After.TOKEN
            }
        }
    }

    /** A string, container or token starts: the start of a message, or the end of the tracking. */
    private fun valueStarts(char: Char) {
        val atTop = frames.isEmpty() && after == After.NOTHING
        val inList = frames.size == 1 && !frames[0].isObject
        when {
            char == '{' &&
                (atTop || (inList && (after == After.OPENER || after == After.COMMA))) -> {
                messageStart = text.length - 1
                messageDepth = frames.size
            }
            char == '[' && atTop -> listBlock = true
            inList || frames.isEmpty() -> messagesStopped = true
        }
    }

    /** Pops the top frame for [char]; a message that this closes is recorded as closed. */
    private fun containerCloses(char: Char) {
        val top = frames.removeAt(frames.lastIndex)
        if (top.isObject != (char == '}')) {
            messagesStopped = true
            return
        }
        if (messagesOff || messageStart < 0 || !top.isObject) return
        if (frames.size == messageDepth) {
            closedRanges += messageStart
            closedRanges += text.length
            messageStart = -1
            componentClosed = false
        } else if (
            componentsListAt == messageDepth + 2 &&
                frames.size == componentsListAt + 1 &&
                frames[messageDepth + 1].let {
                    it.isObject && it.ownerKey == UPDATE_COMPONENTS_KEY
                }
        ) {
            componentsEnd = text.length
            componentClosed = true
        }
    }

    private fun valueClosed() {
        after = After.VALUE
        val top = frames.lastOrNull()
        if (top == null) topLevelClosed = true
        else if (top.isObject && top.key == PATH_KEY) top.sawPath = true
    }

    /**
     * Whether the block may be closed here. Constant time, with no loop over the block or the stack
     * here or in what it calls (`DirectJsonSourceTest` holds that): it is asked at the end of every
     * call.
     *
     * Never where a key still to come could change what is already written:
     * - inside a component that is still open (its `catalogId` may follow its properties); any key
     *   named `components` counts, also one inside a data model, which errs toward waiting;
     * - inside a message body other than `updateComponents` and `updateDataModel`, and inside
     *   `updateDataModel` before its `path` has been read (without it the message would write to
     *   the root);
     * - beneath a key the reader could not read (written with an escape, or very long), which may
     *   be any of these.
     */
    fun canBeHealed(progressiveKeys: Set<String>): Boolean {
        if (untrackable || closeMatched > 0) return false
        if (unknownKeyAt in 0 until frames.size) return false
        if (componentsListAt in 0 until frames.lastIndex) return false
        // A block is one message or a list of them; the body is the object under the envelope's
        // payload key.
        val bodyAt = if (frames.firstOrNull()?.isObject == true) 1 else 2
        if (frames.size > bodyAt) {
            val body = frames[bodyAt]
            val known =
                body.ownerKey == UPDATE_COMPONENTS_KEY ||
                    (body.ownerKey == UPDATE_DATA_MODEL_KEY && body.sawPath)
            if (!body.isObject || !known) return false
        }
        if (!inString) return after == After.VALUE || after == After.COMMA || after == After.OPENER
        val key = frames.lastOrNull()?.takeIf { it.isObject }?.key ?: return false
        return !stringIsKey &&
            !escaped &&
            unicodeDigitsLeft == 0 &&
            !lastUnitIsHighSurrogate &&
            key in progressiveKeys &&
            !mayBeUrl()
    }

    /**
     * Whether the open string starts with, or is so far a prefix of, one of [URL_STARTS]. A string
     * that is blank so far, or whose content starts with an escape (which may spell a scheme), may
     * still become one.
     */
    private fun mayBeUrl(): Boolean {
        if (stringContentAt < 0 || stringStartsWithEscape) return true
        val length = text.length - stringContentAt
        return URL_STARTS.any {
            text.regionMatches(stringContentAt, it, 0, minOf(length, it.length), ignoreCase = true)
        }
    }

    /** The length [healedText] would have, without building it. */
    fun healedLength(): Int = text.length + frames.size + if (inString) 1 else 0

    fun healedText(): String {
        val healed = StringBuilder(text.length + frames.size + 1).append(text)
        if (inString) healed.append('"')
        for (index in frames.indices.reversed()) healed.append(
            if (frames[index].isObject) '}' else ']'
        )
        return healed.toString()
    }

    /** How many messages have closed since they were last taken. */
    val closedMessageCount: Int
        get() = closedRanges.size / 2

    /** The text of the [index]th message that closed since they were last taken. */
    fun closedMessage(index: Int): String =
        text.substring(closedRanges[2 * index], closedRanges[2 * index + 1])

    fun clearClosedMessages() = closedRanges.clear()

    /** Ends the tracking of messages: the block's rest is read whole at its closing tag. */
    fun stopMessages() {
        messagesStopped = true
    }

    /**
     * The open `updateComponents` message up to its last closed component, with the list and the
     * two objects closed, when a component has closed since [componentsChecked]; null otherwise.
     * Never when a key the reader could not read is open, which may be any key.
     */
    fun closedComponentsMessage(): String? {
        if (messagesOff || messageStart < 0 || !componentClosed) return null
        if (unknownKeyAt in 0 until frames.size) return null
        return text.substring(messageStart, componentsEnd) + "]}}"
    }

    fun componentsChecked() {
        componentClosed = false
    }

    private companion object {
        const val BACKSLASH = '\\'

        const val MAX_KEY_CHARS = 256
    }
}

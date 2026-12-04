package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.agent.parser.RawA2uiPart
import dev.fediim.anysdui.agent.parser.RawResponsePart
import dev.fediim.anysdui.agent.parser.TextPart

internal const val OPEN_TAG = "<a2ui-json"
internal const val CLOSE_TAG = "</a2ui-json>"
private const val FENCE = "```"

/**
 * The longest attribute run an opening tag may carry; a longer one is prose that mentions the tag.
 */
internal const val MAX_TAG_ATTRIBUTE_CHARS = 128

/**
 * @property longestBlock the length of the longest block as the model wrote it, before trimming.
 */
internal class Scanned(val parts: List<RawResponsePart>, val longestBlock: Int)

/**
 * The parts of [content] in order. One forward pass: no pattern matching, and at most a bounded
 * look-ahead per tag.
 */
internal fun scan(content: String): Scanned {
    val parts = ArrayList<RawResponsePart>()
    var longestBlock = 0
    var textStart = 0
    var from = 0
    while (true) {
        val tagStart = findOpenTag(content, from)
        if (tagStart < 0) {
            if (from == 0) return recoverUnopened(content)
            break
        }
        val bodyStart = content.indexOf('>', tagStart) + 1
        addText(parts, content, textStart, tagStart)
        val close = findCloseTag(content, bodyStart)
        val bodyEnd = if (close < 0) content.length else close
        longestBlock = maxOf(longestBlock, bodyEnd - bodyStart)
        parts +=
            RawResponsePart(
                RawA2uiPart(stripFence(content.substring(bodyStart, bodyEnd))),
                isFinal = close >= 0,
            )
        if (close < 0) return Scanned(parts, longestBlock)
        from = close + CLOSE_TAG.length
        textStart = from
    }
    addText(parts, content, textStart, content.length)
    return Scanned(parts, longestBlock)
}

private fun addText(parts: MutableList<RawResponsePart>, content: String, start: Int, end: Int) {
    val text = content.substring(start, end).trim()
    if (text.isNotEmpty() && !text.all { it == '`' }) parts += RawResponsePart(TextPart(text))
}

/**
 * The parts of a [content] that has no opening tag: when a payload line is followed by a closing
 * tag that starts its own line, the text before the payload, the one block, and the text after it;
 * otherwise the content as text.
 *
 * A payload line is the first line whose first non-blank character is `[` or `{`, or that starts a
 * markdown fence. The closing tag is the first one outside a JSON string; a fence's first line is
 * not read for strings, as [stripFence] drops it. One pass, and at most one block.
 */
private fun recoverUnopened(content: String): Scanned {
    val parts = ArrayList<RawResponsePart>()
    val payloadStart = findPayloadLine(content)
    val close = if (payloadStart < 0) -1 else findLineStartCloseTag(content, payloadStart)
    if (close < 0) {
        addText(parts, content, 0, content.length)
        return Scanned(parts, 0)
    }
    addText(parts, content, 0, payloadStart)
    parts += RawResponsePart(RawA2uiPart(stripFence(content.substring(payloadStart, close))), true)
    addText(parts, content, close + CLOSE_TAG.length, content.length)
    return Scanned(parts, close - payloadStart)
}

/** The index of the first line of [content] that can start a payload, or -1. */
private fun findPayloadLine(content: String): Int {
    var lineStart = 0
    while (lineStart < content.length) {
        var index = lineStart
        while (
            index < content.length && content[index] != '\n' && content[index].isWhitespace()
        ) index++
        if (index < content.length) {
            val char = content[index]
            if (char == '[' || char == '{' || content.startsWith(FENCE, index)) return lineStart
        }
        val lineEnd = content.indexOf('\n', index)
        if (lineEnd < 0) return -1
        lineStart = lineEnd + 1
    }
    return -1
}

/**
 * The index of the first closing tag at or after [from] that is outside a JSON string and has only
 * whitespace before it on its line, or -1.
 */
private fun findLineStartCloseTag(content: String, from: Int): Int {
    var index = from
    if (content.startsWith(FENCE, skipBlanks(content, from))) {
        index = content.indexOf('\n', from)
        if (index < 0) return -1
    }
    var inString = false
    var lineBlank = false
    while (index < content.length) {
        val char = content[index]
        when {
            inString && char == '\\' -> index++
            char == '"' -> {
                inString = !inString
                lineBlank = false
            }
            inString -> Unit
            char == '\n' -> lineBlank = true
            char == '<' && lineBlank && content.startsWith(CLOSE_TAG, index) -> return index
            !char.isWhitespace() -> lineBlank = false
        }
        index++
    }
    return -1
}

private fun skipBlanks(content: String, from: Int): Int {
    var index = from
    while (
        index < content.length && content[index] != '\n' && content[index].isWhitespace()
    ) index++
    return index
}

/**
 * The index of the next opening tag at or after [from], or -1: `<a2ui-json>`, or `<a2ui-json`
 * followed by whitespace and attributes up to a `>`.
 *
 * The run before the `>` is at most [MAX_TAG_ATTRIBUTE_CHARS] long and either blank or attributes:
 * on one line, with a `=` and no `<`. Anything else is prose that mentions the tag and stays text.
 */
internal fun findOpenTag(content: String, from: Int): Int {
    var index = content.indexOf(OPEN_TAG, from)
    while (index >= 0) {
        val after = index + OPEN_TAG.length
        if (after >= content.length) return -1
        if (
            content[after] == '>' ||
                (content[after].isWhitespace() && attributeRun(content, after) == TagRun.TAG)
        )
            return index
        index = content.indexOf(OPEN_TAG, after)
    }
    return -1
}

/**
 * Whether the run after an opening tag's name makes it a tag; [UNDECIDED] when the content ends
 * inside the run.
 */
internal enum class TagRun {
    TAG,
    NOT_A_TAG,
    UNDECIDED,
}

internal fun attributeRun(content: String, start: Int): TagRun {
    var sawEquals = false
    var blank = true
    val end = start + MAX_TAG_ATTRIBUTE_CHARS + 1
    for (index in start until minOf(content.length, end)) {
        val char = content[index]
        when {
            char == '>' -> return if (sawEquals || blank) TagRun.TAG else TagRun.NOT_A_TAG
            char == '<' -> return TagRun.NOT_A_TAG
            char == '\n' || char == '\r' -> if (!blank) return TagRun.NOT_A_TAG
            char == '=' -> sawEquals = true
        }
        if (!char.isWhitespace()) blank = false
    }
    return if (content.length < end) TagRun.UNDECIDED else TagRun.NOT_A_TAG
}

/**
 * The index of the first closing tag at or after [from] that is not inside a JSON string, or -1.
 */
internal fun findCloseTag(content: String, from: Int): Int {
    var inString = false
    var index = from
    while (index < content.length) {
        val char = content[index]
        when {
            inString && char == '\\' -> index++
            char == '"' -> inString = !inString
            !inString && char == '<' && content.startsWith(CLOSE_TAG, index) -> return index
        }
        index++
    }
    return -1
}

/**
 * [block] trimmed, without one markdown fence around it, and without the one inline-code backtick
 * at each edge: both edges must be a single backtick, neither doubled nor part of a fence.
 */
internal fun stripFence(block: String): String {
    val trimmed = block.trim()
    val unfenced = if (trimmed.startsWith(FENCE)) removeFence(trimmed) else trimmed
    val single =
        unfenced.length >= 2 &&
            unfenced.startsWith('`') &&
            unfenced.endsWith('`') &&
            !unfenced.startsWith("``") &&
            !unfenced.endsWith("``")
    return if (single) unfenced.substring(1, unfenced.length - 1).trim() else unfenced
}

private fun removeFence(trimmed: String): String {
    val firstLineEnd = trimmed.indexOf('\n')
    if (firstLineEnd < 0) return trimmed
    val body = trimmed.substring(firstLineEnd + 1).trimEnd()
    return (if (body.endsWith(FENCE)) body.substring(0, body.length - FENCE.length) else body)
        .trim()
}

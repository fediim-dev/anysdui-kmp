package dev.fediim.anysdui.compose.foundation

import dev.fediim.anysdui.validation.urlHandOffHost

/** Longest link destination read; a longer one is not a link. */
private const val MAX_DESTINATION_CHARS = 2048

/**
 * Reads the inline syntax of one block's [text]; null when brackets nest deeper than the cap, which
 * fails the whole parse.
 *
 * [Invariant] The pass is linear and never recursive: the `)` and autolink-stop lookups use tables
 * built once per call, a failed backtick scan disables later ones, a link's bracket scan is capped
 * at 32 levels, and a bare address is scanned once plus its trimmed tail at most once more.
 */
internal fun parseInline(text: String): List<MdSpan>? {
    val spans = mutableListOf<MdSpan>()
    val run = StringBuilder()
    var bold = false
    var italic = false
    var strike = false
    // An emphasis that is open: where it began, to undo it if it never closes.
    class Open(val spanIndex: Int, val marker: String, val textIndex: Int)
    var boldOpen: Open? = null
    var italicOpen: Open? = null
    var strikeOpen: Open? = null

    fun flush() {
        if (run.isNotEmpty()) {
            spans.add(MdSpan(run.toString(), bold, italic, strike = strike))
            run.clear()
        }
    }

    // Index of the first `)` at or after each position (or the text length), built once on the
    // first link
    // candidate: a search per `](` would cost up to the destination cap each time.
    var nextClose: IntArray? = null
    fun closeAt(from: Int): Int {
        val table =
            nextClose
                ?: IntArray(text.length + 1).also { table ->
                    table[text.length] = text.length
                    for (k in text.length - 1 downTo 0) table[k] =
                        if (text[k] == ')') k else table[k + 1]
                    nextClose = table
                }
        return table[minOf(from, text.length)]
    }

    // Index of the first `>`, `<` or whitespace at or after each position (or the text length):
    // where an autolink candidate ends.
    var nextStop: IntArray? = null
    fun stopAt(from: Int): Int {
        val table =
            nextStop
                ?: IntArray(text.length + 1).also { table ->
                    table[text.length] = text.length
                    for (k in text.length - 1 downTo 0) table[k] =
                        if (text[k] == '>' || text[k] == '<' || text[k].isWhitespace()) k
                        else table[k + 1]
                    nextStop = table
                }
        return table[minOf(from, text.length)]
    }

    fun bareUrlStartsAt(i: Int): Boolean {
        val before = text.getOrNull(i - 1)
        return (before == null || before.isWhitespace() || before in "*_~(") &&
            (text.regionMatches(i, "http://", 0, 7, ignoreCase = true) ||
                text.regionMatches(i, "https://", 0, 8, ignoreCase = true))
    }

    // Once a scan for a closing backtick fails, no later backtick can close either.
    var codeCanClose = true
    var i = 0
    while (i < text.length) {
        val c = text[i]
        when {
            c == '\\' &&
                i + 1 < text.length &&
                !text[i + 1].isLetterOrDigit() &&
                !text[i + 1].isWhitespace() -> {
                run.append(text[i + 1])
                i += 2
            }
            c == '`' && codeCanClose -> {
                val close = text.indexOf('`', i + 1)
                if (close < 0) {
                    codeCanClose = false
                    run.append(c)
                    i++
                } else {
                    flush()
                    spans.add(
                        MdSpan(
                            text.substring(i + 1, close),
                            bold,
                            italic,
                            code = true,
                            strike = strike,
                        )
                    )
                    i = close + 1
                }
            }
            c == '*' || c == '_' -> {
                var end = i
                while (end < text.length && text[end] == c) end++
                val before = text.getOrNull(i - 1)
                val after = text.getOrNull(end)
                val intraword =
                    c == '_' &&
                        before?.isLetterOrDigit() == true &&
                        after?.isLetterOrDigit() == true
                val canOpen = after != null && !after.isWhitespace()
                val canClose = before != null && !before.isWhitespace()
                var count = end - i
                while (count > 0) {
                    val strong = count >= 2
                    val on = if (strong) bold else italic
                    if (intraword || (on && !canClose) || (!on && !canOpen)) {
                        run.append(text, end - count, end)
                        break
                    }
                    flush()
                    val marker = if (strong) "$c$c" else "$c"
                    if (strong) {
                        bold = !bold
                        boldOpen = if (bold) Open(spans.size, marker, end - count) else null
                    } else {
                        italic = !italic
                        italicOpen = if (italic) Open(spans.size, marker, end - count) else null
                    }
                    count -= if (strong) 2 else 1
                }
                i = end
            }
            c == '~' -> {
                var end = i
                while (end < text.length && text[end] == c) end++
                val before = text.getOrNull(i - 1)
                val after = text.getOrNull(end)
                val canOpen = after != null && !after.isWhitespace()
                val canClose = before != null && !before.isWhitespace()
                if (end - i != 2 || (strike && !canClose) || (!strike && !canOpen)) {
                    run.append(text, i, end)
                } else {
                    flush()
                    strike = !strike
                    strikeOpen = if (strike) Open(spans.size, "~~", i) else null
                }
                i = end
            }
            c == '[' || (c == '!' && text.getOrNull(i + 1) == '[') -> {
                val open = if (c == '!') i + 1 else i
                val link = readLink(text, open, ::closeAt) ?: return null
                if (link.end < 0) {
                    run.append(c)
                    i++
                } else {
                    flush()
                    val target = link.destination.takeIf { c != '!' && urlHandOffHost(it) != null }
                    spans.add(MdSpan(link.label, bold, italic, link = target, strike = strike))
                    i = link.end
                }
            }
            c == '<' -> {
                val stop = stopAt(i + 1)
                val destination =
                    if (
                        stop < text.length &&
                            text[stop] == '>' &&
                            stop - i - 1 <= MAX_DESTINATION_CHARS
                    ) {
                        text.substring(i + 1, stop).takeIf { urlHandOffHost(it) != null }
                    } else null
                if (destination == null) {
                    run.append(c)
                    i++
                } else {
                    flush()
                    spans.add(
                        MdSpan(destination, bold, italic, link = destination, strike = strike)
                    )
                    i = stop + 1
                }
            }
            (c == 'h' || c == 'H') && bareUrlStartsAt(i) -> {
                var end = i
                var opens = 0
                var closes = 0
                while (end < text.length && !text[end].isWhitespace() && text[end] != '<') {
                    if (text[end] == '(') opens++ else if (text[end] == ')') closes++
                    end++
                }
                while (end > i) {
                    val last = text[end - 1]
                    if (last in "?!.,:*_~") {
                        end--
                    } else if (last == ')' && closes > opens) {
                        closes--
                        end--
                    } else break
                }
                val candidate = text.substring(i, end)
                if (
                    candidate.length <= MAX_DESTINATION_CHARS && urlHandOffHost(candidate) != null
                ) {
                    flush()
                    spans.add(MdSpan(candidate, bold, italic, link = candidate, strike = strike))
                } else {
                    run.append(candidate)
                }
                i = end
            }
            else -> {
                run.append(c)
                i++
            }
        }
    }
    flush()
    // An unclosed marker is text: clear its style from where it opened and put the marker back. The
    // marker
    // later in the text is restored first, so the earlier one's span index stays valid and it lands
    // in front.
    for ((open, kind) in
        listOf(boldOpen to 0, italicOpen to 1, strikeOpen to 2).sortedByDescending {
            it.first?.textIndex ?: -1
        }) {
        if (open == null) continue
        for (index in open.spanIndex until spans.size) {
            spans[index] =
                when (kind) {
                    0 -> spans[index].copy(bold = false)
                    1 -> spans[index].copy(italic = false)
                    else -> spans[index].copy(strike = false)
                }
        }
        // The marker takes the remaining style of the text it precedes.
        spans.add(
            open.spanIndex,
            spans.getOrNull(open.spanIndex)?.copy(text = open.marker, code = false, link = null)
                ?: MdSpan(open.marker),
        )
    }
    return spans
}

/**
 * An inline link read at a `[`; [end] is the index after its `)`, or -1 when the bracket starts no
 * link.
 */
private class LinkRead(val label: String, val destination: String, val end: Int)

/**
 * Reads `[label](destination)` at [open]; null when brackets nest deeper than the cap, which fails
 * the whole parse.
 */
private fun readLink(text: String, open: Int, closeAt: (Int) -> Int): LinkRead? {
    val notALink = LinkRead("", "", -1)
    var depth = 0
    var i = open
    while (i < text.length) {
        when (text[i]) {
            '[' -> if (++depth > MAX_MARKDOWN_NESTING) return null
            ']' -> if (--depth == 0) break
            '\n' -> if (text.getOrNull(i + 1) == '\n') return notALink
        }
        i++
    }
    if (i >= text.length || text.getOrNull(i + 1) != '(') return notALink
    val close = closeAt(i + 2)
    if (close >= text.length || close - (i + 2) > MAX_DESTINATION_CHARS) return notALink
    // A destination may be followed by a quoted title; only the destination is kept.
    val destination = text.substring(i + 2, close).trim().substringBefore(' ')
    return LinkRead(text.substring(open + 1, i), destination, close + 1)
}

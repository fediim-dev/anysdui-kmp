package dev.fediim.anysdui.compose.foundation

/**
 * A block of Markdown source before its inline syntax is read: [text] is the block's content with
 * its markers removed.
 *
 * [Invariant] A plain block (no heading, quote, marker or fence) is a maximal run of plain lines
 * joined as flowing text; every other block is exactly one line, or one fence.
 */
internal class RawBlock(
    val text: String,
    val breakBefore: String,
    val heading: Int = 0,
    val quote: Int = 0,
    val listLevel: Int = 0,
    val marker: String? = null,
    val fence: Boolean = false,
)

private const val BULLET = "\u2022"
private const val BOX_OPEN = "\u2610"
private const val BOX_DONE = "\u2611"

/**
 * Splits [input] into blocks in one pass over its lines: headings, list items (bullet, numbered,
 * task), quotes, fences and runs of plain lines. A rule line is dropped; a line empty after its
 * markers is a blank line.
 *
 * [Invariant] Linear in the input, never recursive; each line is scanned a constant number of
 * times. Returns null (show the raw text) when quotes or nested list items exceed
 * [MAX_MARKDOWN_NESTING] levels; a blank line is dropped before that check.
 *
 * [Invariant] [RawBlock.breakBefore] is "" for the first block, "\n\n" after a blank line and "\n"
 * otherwise, so the blocks' text joins into the same line breaks as the flat reader before them. A
 * fence runs to the end of the input when it is not closed, and keeps its lines verbatim.
 */
internal fun readBlocks(input: String): List<RawBlock>? {
    val blocks = ArrayList<RawBlock>()
    val run = StringBuilder()
    var runOpen = false
    var runBreak = ""
    var emitted = false
    var pending = ""
    var fenceChar = ' '
    var fenceLen = 0
    val fenceText = StringBuilder()
    var fenceLines = 0
    // Indents of the open list items, outermost first.
    val indents = IntArray(MAX_MARKDOWN_NESTING)
    var depth = 0

    fun closeRun() {
        if (runOpen) {
            blocks.add(RawBlock(run.toString(), runBreak))
            run.clear()
            runOpen = false
        }
    }

    fun emitFence() {
        if (fenceText.isNotEmpty()) {
            closeRun()
            blocks.add(
                RawBlock(
                    fenceText.toString(),
                    if (emitted) pending.ifEmpty { "\n" } else "",
                    fence = true,
                )
            )
            emitted = true
            pending = "\n"
        }
        fenceText.clear()
        fenceLines = 0
        fenceChar = ' '
    }

    for (rawLine in input.split('\n')) {
        val line = rawLine.trimEnd('\r')
        if (fenceChar != ' ') {
            val closing = line.trim()
            if (closing.length >= fenceLen && closing.all { it == fenceChar }) {
                emitFence()
            } else {
                if (fenceLines > 0) fenceText.append('\n')
                fenceText.append(line)
                fenceLines++
            }
            continue
        }
        val trimmed = line.trimStart()
        val first = trimmed.firstOrNull()
        if (first == '`' || first == '~') {
            val length = trimmed.takeWhile { it == first }.length
            // An info string holding the fence character is not a fence (`~~~a~~~`, ```` ```x```
            // ````).
            if (length >= 3 && trimmed.indexOf(first, length) < 0) {
                fenceChar = first
                fenceLen = length
                depth = 0
                continue
            }
        }
        if (
            trimmed.length >= 3 &&
                trimmed.all { it == '-' || it == '*' || it == '_' || it == ' ' } &&
                trimmed.any { it != ' ' }
        )
            continue
        // One pass: dropping one `>` at a time would copy the line once per marker.
        var p = 0
        var quote = 0
        var space = 0
        while (p < line.length) {
            val ch = line[p]
            if (ch == '>') quote++
            else if (ch == '\t') space += 4 else if (ch.isWhitespace()) space++ else break
            p++
        }
        val indent = maxOf(0, space - quote)
        var content = line.substring(p)
        var heading = 0
        var marker: String? = null
        var numbered: String? = null
        val hashes = content.takeWhile { it == '#' }.length
        if (hashes in 1..6 && content.getOrNull(hashes) == ' ') {
            heading = hashes
            content = content.drop(hashes + 1)
        } else if (content.length >= 2 && content[0] in "-*+" && content[1] == ' ') {
            marker = BULLET
            content = content.drop(2)
        } else {
            val digits = content.takeWhile { it.isDigit() }.length
            if (
                digits in 1..9 &&
                    content.getOrNull(digits) in ".)".toList() &&
                    content.getOrNull(digits + 1) == ' '
            ) {
                numbered = content.substring(0, digits + 1)
                marker = numbered
                content = content.drop(digits + 2)
            }
        }
        if (
            marker != null &&
                content.length >= 4 &&
                content[0] == '[' &&
                content[1] in " xX" &&
                content[2] == ']' &&
                content[3] == ' '
        ) {
            val box = if (content[1] == ' ') BOX_OPEN else BOX_DONE
            marker = if (numbered != null) "$numbered $box" else box
            content = content.drop(4)
        }
        if (content.isBlank()) {
            if (emitted) pending = "\n\n"
            continue
        }
        if (quote > MAX_MARKDOWN_NESTING) return null
        val text = content.trimEnd().removeSuffix("\\")
        if (heading > 0 || quote > 0 || marker != null) {
            var level = 0
            if (marker != null) {
                while (depth > 0 && indents[depth - 1] >= indent) depth--
                if (depth >= MAX_MARKDOWN_NESTING) return null
                level = depth
                indents[depth++] = indent
            } else {
                depth = 0
            }
            closeRun()
            blocks.add(
                RawBlock(
                    text,
                    if (emitted) pending.ifEmpty { "\n" } else "",
                    heading,
                    quote,
                    level,
                    marker,
                )
            )
            emitted = true
            pending = "\n"
        } else {
            depth = 0
            if (runOpen) {
                run.append(pending.ifEmpty { " " }).append(text)
            } else {
                runOpen = true
                runBreak = if (emitted) pending.ifEmpty { "\n" } else ""
                run.append(text)
            }
            emitted = true
            pending = if (content.endsWith("  ") || content.endsWith("\\")) "\n" else ""
        }
    }
    if (fenceChar != ' ') emitFence()
    closeRun()
    return blocks
}

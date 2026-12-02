package dev.fediim.anysdui.compose.markdown

import dev.fediim.anysdui.validation.urlHandOffHost
import kotlin.time.Duration
import kotlin.time.TimeSource
import org.intellij.markdown.IElementType
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.findChildOfType
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.flavours.gfm.GFMTokenTypes
import org.intellij.markdown.parser.CancellationToken
import org.intellij.markdown.parser.MarkdownParser

/** Longest language word kept from a code fence's info string. */
private const val MAX_LANGUAGE_CHARS = 32

/** Most digits read from the first list number; more would overflow an Int. */
private const val MAX_LIST_NUMBER_DIGITS = 9

/** Nodes the tree walk visits between two cancellation checks. */
private const val CHECK_INTERVAL = 256

/** Columns of indentation an indented code block drops from each line. */
private const val CODE_INDENT = 4

/** Thrown inside [parseMarkdownDocument] to give up; always turned into the plain document. */
private class GiveUp : RuntimeException()

/**
 * Parses [text] as GitHub-flavoured Markdown into a [MarkdownDocument].
 *
 * [Invariant] Never throws. Input over [MAX_MARKDOWN_CHARS], a line that opens more than
 * [MAX_MARKDOWN_NESTING] quote or list levels, a tree nested deeper than that (containers plus
 * inline styles) or with more than [MAX_MARKDOWN_BLOCKS] blocks, a parse that outlasts [deadline]
 * on [timeSource] or that [isActive] ends, and any parser failure all return the whole text as one
 * plain paragraph. Table cells beyond [MAX_TABLE_CELLS] in the whole document, padding included,
 * are dropped (later rows, then later tables), not made plain. Every list item counts as a block.
 * Fenced code in a known language is marked for highlighting unless it is over
 * [MAX_HIGHLIGHT_CHARS] shown characters or past the document-wide [HIGHLIGHT_BUDGET]; it is then
 * plain.
 *
 * [Invariant] Only a destination that `urlHandOffHost` accepts becomes [MdSpan.link] or
 * [MdSpan.image]; an inline image becomes an image span only within [MAX_MARKDOWN_IMAGES] and with
 * a non-blank alt text, otherwise its alt text. Reference links and images, raw HTML, math and
 * Mermaid never become anything but text.
 *
 * Threading: pure; safe to call from any thread. The deadline is checked between the library's
 * parse steps and every 256 nodes of the tree walk, not inside one inline parser, so a single
 * hostile paragraph can overrun it.
 */
internal fun parseMarkdownDocument(
    text: String,
    deadline: Duration = PARSE_DEADLINE,
    timeSource: TimeSource = TimeSource.Monotonic,
    isActive: () -> Boolean = { true },
): MarkdownDocument {
    val plain = MarkdownDocument(listOf(MdBlock.Paragraph(listOf(MdSpan(text)))))
    if (text.length > MAX_MARKDOWN_CHARS || opensTooManyLevels(text)) return plain
    return try {
        val start = timeSource.markNow()
        val check = {
            if (!isActive() || start.elapsedNow() > deadline) throw GiveUp()
        }
        val token = CancellationToken { check() }
        // CharSequence overload: the String one is deprecated.
        val chars: CharSequence = text
        val tree =
            MarkdownParser(GFMFlavourDescriptor(), false, token).buildMarkdownTreeFromString(chars)
        AstWalker(text, check).document(tree)
    } catch (_: Throwable) {
        plain
    }
}

/**
 * True when some line starts with more than [MAX_MARKDOWN_NESTING] levels, counted as one per `>`
 * or list marker plus one per two leading spaces.
 *
 * [Invariant] Linear in the text; stops counting a line at the limit. Conservative: deep
 * indentation of legitimate text may count as plain.
 */
private fun opensTooManyLevels(text: String): Boolean {
    var i = 0
    while (i < text.length) {
        var levels = 0
        var columns = 0
        while (i < text.length && levels + columns / 2 <= MAX_MARKDOWN_NESTING) {
            val c = text[i]
            if (c == ' ') {
                columns++
                i++
            } else if (c == '\t') {
                columns += 4 - columns % 4
                i++
            } else if (c == '>') {
                levels++
                i++
                if (i < text.length && (text[i] == ' ' || text[i] == '\t')) i++
            } else {
                val markerEnd = listMarkerEnd(text, i)
                if (markerEnd < 0) break
                levels++
                i = markerEnd
            }
        }
        if (levels + columns / 2 > MAX_MARKDOWN_NESTING) return true
        val newline = text.indexOf('\n', i)
        if (newline < 0) return false
        i = newline + 1
    }
    return false
}

/**
 * The index after a list marker and its one space or tab starting at [from], or -1 when none
 * starts.
 */
private fun listMarkerEnd(text: String, from: Int): Int {
    var i = from
    val c = text[i]
    if (c == '-' || c == '*' || c == '+') {
        i++
    } else if (c in '0'..'9') {
        while (i < text.length && text[i] in '0'..'9' && i - from <= MAX_LIST_NUMBER_DIGITS) i++
        if (i >= text.length || (text[i] != '.' && text[i] != ')')) return -1
        i++
    } else {
        return -1
    }
    return if (i < text.length && (text[i] == ' ' || text[i] == '\t')) i + 1 else -1
}

private val SKIPPED_TYPES: Set<IElementType> =
    setOf(
        MarkdownTokenTypes.EOL,
        MarkdownTokenTypes.WHITE_SPACE,
        MarkdownTokenTypes.BLOCK_QUOTE,
        MarkdownTokenTypes.LIST_BULLET,
        MarkdownTokenTypes.LIST_NUMBER,
        GFMTokenTypes.CHECK_BOX,
        MarkdownElementTypes.LINK_DEFINITION,
    )

private fun ASTNode.isLeaf(): Boolean = children.isEmpty()

/**
 * Walks the library tree into [MdBlock]s; one instance per parse. [check] throws [GiveUp] when the
 * parse is cancelled or out of time; it is called every [CHECK_INTERVAL] nodes.
 */
private class AstWalker(private val src: String, private val check: () -> Unit) {
    private var blockCount = 0
    private var nodeCount = 0
    private var cellsLeft = MAX_TABLE_CELLS
    private var imagesLeft = MAX_MARKDOWN_IMAGES
    private val highlightBudget = HighlightBudget()

    private fun tick() {
        if (++nodeCount % CHECK_INTERVAL == 0) check()
    }

    fun document(root: ASTNode): MarkdownDocument = MarkdownDocument(blocksOf(root, 0))

    private fun slice(node: ASTNode): String = src.substring(node.startOffset, node.endOffset)

    private fun blocksOf(parent: ASTNode, depth: Int): List<MdBlock> {
        val out = ArrayList<MdBlock>()
        for (child in parent.children) {
            tick()
            val block = block(child, depth) ?: continue
            if (++blockCount > MAX_MARKDOWN_BLOCKS) throw GiveUp()
            out.add(block)
        }
        return out
    }

    private fun enter(depth: Int): Int {
        if (depth + 1 > MAX_MARKDOWN_NESTING) throw GiveUp()
        return depth + 1
    }

    private fun block(node: ASTNode, depth: Int): MdBlock? {
        val type = node.type
        if (type in SKIPPED_TYPES) return null
        return when (type) {
            MarkdownElementTypes.ATX_1 -> heading(node, 1, depth)
            MarkdownElementTypes.ATX_2 -> heading(node, 2, depth)
            MarkdownElementTypes.ATX_3 -> heading(node, 3, depth)
            MarkdownElementTypes.ATX_4 -> heading(node, 4, depth)
            MarkdownElementTypes.ATX_5 -> heading(node, 5, depth)
            MarkdownElementTypes.ATX_6 -> heading(node, 6, depth)
            MarkdownElementTypes.SETEXT_1 -> heading(node, 1, depth)
            MarkdownElementTypes.SETEXT_2 -> heading(node, 2, depth)
            MarkdownElementTypes.PARAGRAPH -> paragraph(node, depth)
            MarkdownElementTypes.UNORDERED_LIST -> list(node, false, depth)
            MarkdownElementTypes.ORDERED_LIST -> list(node, true, depth)
            MarkdownElementTypes.BLOCK_QUOTE,
            GFMElementTypes.ALERT -> MdBlock.Quote(blocksOf(node, enter(depth)))
            MarkdownTokenTypes.HORIZONTAL_RULE -> MdBlock.Rule
            MarkdownElementTypes.CODE_FENCE -> codeFence(node)
            MarkdownElementTypes.CODE_BLOCK -> codeBlock(node)
            GFMElementTypes.TABLE -> table(node, depth)
            else -> slice(node).trim().takeIf { it.isNotEmpty() }?.let { rawParagraph(it) }
        }
    }

    private fun rawParagraph(text: String): MdBlock = MdBlock.Paragraph(listOf(MdSpan(text)))

    private fun heading(node: ASTNode, level: Int, depth: Int): MdBlock {
        val content =
            node.findChildOfType(MarkdownTokenTypes.ATX_CONTENT)
                ?: node.findChildOfType(MarkdownTokenTypes.SETEXT_CONTENT)
        return MdBlock.Heading(level, content?.let { inlines(it.children, depth) }.orEmpty())
    }

    private fun paragraph(node: ASTNode, depth: Int): MdBlock {
        val content =
            node.children.filter {
                it.type != MarkdownTokenTypes.WHITE_SPACE && it.type != MarkdownTokenTypes.EOL
            }
        val only = content.singleOrNull()
        if (only != null && only.type == GFMElementTypes.BLOCK_MATH) {
            return MdBlock.MathBlock(delimited(only, GFMTokenTypes.DOLLAR).trim())
        }
        return MdBlock.Paragraph(inlines(node.children, depth))
    }

    private fun list(node: ASTNode, ordered: Boolean, depth: Int): MdBlock {
        val inner = enter(depth)
        val items =
            node.children
                .filter { it.type == MarkdownElementTypes.LIST_ITEM }
                .map { item ->
                    if (++blockCount > MAX_MARKDOWN_BLOCKS) throw GiveUp()
                    val box = item.findChildOfType(GFMTokenTypes.CHECK_BOX)
                    val checked = box?.let { slice(it).let { s -> s.length > 1 && s[1] != ' ' } }
                    MdListItem(checked, blocksOf(item, inner))
                }
        val start =
            node.children
                .firstOrNull { it.type == MarkdownElementTypes.LIST_ITEM }
                ?.findChildOfType(MarkdownTokenTypes.LIST_NUMBER)
                ?.let {
                    slice(it).trim().takeWhile { c -> c in '0'..'9' }.take(MAX_LIST_NUMBER_DIGITS)
                }
                ?.toIntOrNull() ?: 1
        return MdBlock.ListBlock(ordered, start, items)
    }

    private fun codeFence(node: ASTNode): MdBlock {
        val language =
            node
                .findChildOfType(MarkdownTokenTypes.FENCE_LANG)
                ?.let { slice(it).trim().split(' ', '\t').first().take(MAX_LANGUAGE_CHARS) }
                ?.takeIf { it.isNotEmpty() }
        val code = StringBuilder()
        var inBody = false
        for (child in node.children) {
            if (child.type == MarkdownTokenTypes.CODE_FENCE_END) break
            if (child.type == MarkdownTokenTypes.EOL) {
                if (inBody) code.append('\n') else inBody = true
            } else if (child.type == MarkdownTokenTypes.CODE_FENCE_CONTENT && inBody) {
                code.append(slice(child))
            }
        }
        if (code.endsWith('\n')) code.setLength(code.length - 1)
        return MdBlock.CodeBlock(
            language,
            code.toString(),
            highlightLanguage(language) != null &&
                highlightBudget.admit(language, showInvisibleCharacters(code.toString())),
        )
    }

    private fun codeBlock(node: ASTNode): MdBlock {
        val code = StringBuilder()
        for (child in node.children) {
            if (child.type == MarkdownTokenTypes.CODE_LINE) {
                code.append(dropIndent(slice(child)))
            } else if (child.type == MarkdownTokenTypes.EOL) {
                code.append('\n')
            }
        }
        return MdBlock.CodeBlock(null, code.toString())
    }

    private fun dropIndent(line: String): String {
        if (line.startsWith('\t')) return line.substring(1)
        var n = 0
        while (n < CODE_INDENT && n < line.length && line[n] == ' ') n++
        return line.substring(n)
    }

    private fun table(node: ASTNode, depth: Int): MdBlock? {
        val separator = node.findChildOfType(GFMTokenTypes.TABLE_SEPARATOR) ?: return null
        val alignments = alignments(slice(separator)).take(cellsLeft)
        if (alignments.isEmpty()) return null
        val columns = alignments.size

        fun cells(row: ASTNode): List<List<MdSpan>> {
            val found =
                row.children
                    .filter { it.type == GFMTokenTypes.CELL }
                    .take(columns)
                    .map { inlines(it.children, depth) }
            return found + List(columns - found.size) { emptyList() }
        }

        val header =
            node.findChildOfType(GFMElementTypes.HEADER)?.let { cells(it) }
                ?: List(columns) { emptyList() }
        cellsLeft -= columns
        val rows =
            node.children
                .filter { it.type == GFMElementTypes.ROW }
                .take(cellsLeft / columns)
                .map { cells(it) }
        cellsLeft -= rows.size * columns
        return MdBlock.Table(alignments, header, rows)
    }

    private fun alignments(separatorRow: String): List<CellAlign> {
        val cells = separatorRow.split('|')
        val out = ArrayList<CellAlign>()
        for ((i, cell) in cells.withIndex()) {
            if (cell.isBlank() && i !in 1 until cells.lastIndex) continue
            val trimmed = cell.trim()
            val starts = trimmed.startsWith(':')
            val ends = trimmed.endsWith(':')
            out.add(
                when {
                    starts && ends -> CellAlign.Center
                    ends -> CellAlign.End
                    else -> CellAlign.Start
                }
            )
        }
        return out
    }

    /** The source between the leading and trailing [delimiter] leaves of [node]. */
    private fun delimited(node: ASTNode, delimiter: IElementType): String {
        val inner = stripped(node.children, delimiter, delimiter)
        if (inner.isEmpty()) return ""
        return src.substring(inner.first().startOffset, inner.last().endOffset)
    }

    private fun stripped(
        children: List<ASTNode>,
        leading: IElementType,
        trailing: IElementType,
    ): List<ASTNode> {
        var from = 0
        var to = children.size
        while (from < to && children[from].type == leading) from++
        while (to > from && children[to - 1].type == trailing) to--
        return children.subList(from, to)
    }

    private fun inlines(children: List<ASTNode>, depth: Int): List<MdSpan> {
        val out = ArrayList<MdSpan>()
        inlineChildren(children, MdSpan(""), depth, out)
        return tidy(out)
    }

    private fun inlineChildren(
        children: List<ASTNode>,
        style: MdSpan,
        depth: Int,
        out: MutableList<MdSpan>,
    ) {
        var lineStart = false
        var i = 0
        while (i < children.size) {
            val child = children[i++]
            tick()
            val type = child.type
            if (type == MarkdownTokenTypes.BLOCK_QUOTE) continue
            if (type == MarkdownTokenTypes.WHITE_SPACE && lineStart) continue
            if (type == MarkdownTokenTypes.EOL) {
                out.add(style.copy(text = " "))
                lineStart = true
                continue
            }
            if (type == MarkdownTokenTypes.HARD_LINE_BREAK) {
                out.add(style.copy(text = "\n"))
                if (i < children.size && children[i].type == MarkdownTokenTypes.EOL) i++
                lineStart = true
                continue
            }
            lineStart = false
            inlineNode(child, style, depth, out)
        }
    }

    private fun inlineNode(node: ASTNode, style: MdSpan, depth: Int, out: MutableList<MdSpan>) {
        val type = node.type
        if (node.isLeaf()) {
            if (type == MarkdownTokenTypes.TEXT || type == MarkdownTokenTypes.ESCAPED_BACKTICKS) {
                out.add(style.copy(text = unescape(slice(node))))
            } else if (type == GFMTokenTypes.GFM_AUTOLINK) {
                val url = slice(node)
                out.add(style.copy(text = url, link = style.link ?: acceptedLink(url)))
            } else {
                out.add(style.copy(text = slice(node)))
            }
            return
        }
        val inner = enter(depth)
        when (type) {
            MarkdownElementTypes.EMPH ->
                inlineChildren(emphasisBody(node), style.copy(italic = true), inner, out)
            MarkdownElementTypes.STRONG ->
                inlineChildren(emphasisBody(node), style.copy(bold = true), inner, out)
            GFMElementTypes.STRIKETHROUGH ->
                inlineChildren(
                    stripped(node.children, GFMTokenTypes.TILDE, GFMTokenTypes.TILDE),
                    style.copy(strike = true),
                    inner,
                    out,
                )
            MarkdownElementTypes.CODE_SPAN ->
                out.add(
                    style.copy(
                        text = delimited(node, MarkdownTokenTypes.BACKTICK).replace('\n', ' '),
                        code = true,
                    )
                )
            GFMElementTypes.INLINE_MATH,
            GFMElementTypes.BLOCK_MATH ->
                out.add(
                    style.copy(
                        text = delimited(node, GFMTokenTypes.DOLLAR).replace('\n', ' '),
                        math = true,
                    )
                )
            MarkdownElementTypes.INLINE_LINK -> {
                val destination =
                    node.findChildOfType(MarkdownElementTypes.LINK_DESTINATION)?.let {
                        slice(it).removeSurrounding("<", ">")
                    }
                val link = destination?.let { acceptedLink(it) }
                label(node)?.let { inlineChildren(it, style.copy(link = link), inner, out) }
            }
            MarkdownElementTypes.FULL_REFERENCE_LINK,
            MarkdownElementTypes.SHORT_REFERENCE_LINK ->
                label(node)?.let { inlineChildren(it, style.copy(link = null), inner, out) }
            MarkdownElementTypes.IMAGE -> {
                val target =
                    node.children.firstOrNull { it.type != MarkdownTokenTypes.EXCLAMATION_MARK }
                val labelNodes = target?.let { label(it) } ?: return
                val before = imagesLeft
                val altSpans = ArrayList<MdSpan>()
                inlineChildren(labelNodes, style, inner, altSpans)
                val alt = altSpans.joinToString("") { it.text }
                val destination =
                    target
                        .takeIf { it.type == MarkdownElementTypes.INLINE_LINK }
                        ?.findChildOfType(MarkdownElementTypes.LINK_DESTINATION)
                        ?.let { acceptedLink(slice(it).removeSurrounding("<", ">")) }
                if (destination != null && alt.isNotBlank() && before > 0) {
                    // Images nested in the alt text took no slot: this image takes one.
                    imagesLeft = before - 1
                    out.add(style.copy(text = alt, image = destination))
                } else {
                    out.addAll(altSpans)
                }
            }
            MarkdownElementTypes.AUTOLINK -> {
                val leaf =
                    node.children.firstOrNull {
                        it.type != MarkdownTokenTypes.LT && it.type != MarkdownTokenTypes.GT
                    }
                val url = leaf?.let { slice(it) }.orEmpty()
                out.add(style.copy(text = url, link = style.link ?: acceptedLink(url)))
            }
            else -> out.add(style.copy(text = slice(node)))
        }
    }

    private fun emphasisBody(node: ASTNode): List<ASTNode> =
        stripped(node.children, MarkdownTokenTypes.EMPH, MarkdownTokenTypes.EMPH)

    /** The children of the link text (or label) of [link] without its square brackets. */
    private fun label(link: ASTNode): List<ASTNode>? {
        val text =
            link.findChildOfType(MarkdownElementTypes.LINK_TEXT)
                ?: link.findChildOfType(MarkdownElementTypes.LINK_LABEL)
                ?: return null
        return stripped(text.children, MarkdownTokenTypes.LBRACKET, MarkdownTokenTypes.RBRACKET)
    }

    private fun acceptedLink(destination: String): String? = destination.takeIf {
        urlHandOffHost(it) != null
    }

    /** Drops empty spans, merges neighbours of equal style and trims the ends. Linear. */
    private fun tidy(spans: List<MdSpan>): List<MdSpan> {
        val merged = ArrayList<MdSpan>()
        var style: MdSpan? = null
        val text = StringBuilder()
        fun flush() {
            style?.let { merged.add(it.copy(text = text.toString())) }
            text.setLength(0)
        }
        for (span in spans) {
            if (span.text.isEmpty()) continue
            if (span.image != null) {
                flush()
                style = null
                merged.add(span)
                continue
            }
            val bare = span.copy(text = "")
            if (bare != style) {
                flush()
                style = bare
            }
            text.append(span.text)
        }
        flush()
        if (merged.isNotEmpty()) merged[0] = merged[0].let { it.copy(text = it.text.trimStart()) }
        if (merged.isNotEmpty()) {
            merged[merged.lastIndex] = merged.last().let { it.copy(text = it.text.trimEnd()) }
        }
        return merged.filter { it.text.isNotEmpty() }
    }

    private fun unescape(text: String): String {
        if ('\\' !in text) return text
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\\' && i + 1 < text.length && isAsciiPunctuation(text[i + 1])) {
                out.append(text[i + 1])
                i += 2
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    private fun isAsciiPunctuation(c: Char): Boolean =
        c in '!'..'/' || c in ':'..'@' || c in '['..'`' || c in '{'..'~'
}

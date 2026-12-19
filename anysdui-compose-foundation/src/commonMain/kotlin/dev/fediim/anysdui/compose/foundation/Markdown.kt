package dev.fediim.anysdui.compose.foundation

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import dev.fediim.anysdui.validation.urlHandOffHost

/**
 * A run of text with one style; [link] is the destination of a link (inline, autolink or bare
 * address) that `openUrl` would hand off ([urlHandOffHost]).
 */
internal data class MdSpan(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
    val link: String? = null,
    val strike: Boolean = false,
)

/**
 * One block of a parsed text. [breakBefore] is the line break that precedes it in the text ("" for
 * the first block).
 *
 * [heading] is 1..6 or 0; [quote] is the number of `>` levels; [listLevel] is the 0-based nesting
 * of a list item, whose [marker] (bullet glyph, number as written, or a task box) is drawn before
 * the spans. A [fence] block holds one code span, never inline-parsed. A block with none of these
 * is a paragraph.
 */
internal data class MdBlock(
    val spans: List<MdSpan>,
    val breakBefore: String = "",
    val heading: Int = 0,
    val quote: Int = 0,
    val listLevel: Int = 0,
    val marker: String? = null,
    val fence: Boolean = false,
)

// RFC-0004 A.7.2 took both bounds from the runtime's expression limits,
// ExpressionEvaluator.MAX_OUTPUT_CHARS
// and the expression depth, 32 then. Those objects are internal to anysdui-runtime, so the
// values are repeated; the nesting bound stays 32 now that the parser's is 100 (#1205).
internal const val MAX_MARKDOWN_CHARS = 64_000
internal const val MAX_MARKDOWN_NESTING = 32

/**
 * Most spans plus styled blocks (heading, quote, item, fence) one text may produce; text that would
 * need more is shown as one plain span. A.7.2 sets no such bound: it keeps the `AnnotatedString` a
 * `Text` lays out small whatever the input.
 */
internal const val MAX_MARKDOWN_SPANS = 1024

/**
 * Parses the Markdown subset of RFC-0004 A.7.2 into blocks of styled spans.
 *
 * Supported inline: `*`/`_` emphasis, `**`/`__` strong, `~~` strikethrough, backtick code, inline
 * `[text](destination)` links, `<https://...>` autolinks and bare `http(s)://` addresses (trailing
 * `?!.,:*_~` and an unbalanced `)` are not part of the address). A blank line is a paragraph break
 * (two newlines) and two trailing spaces or a backslash end a hard line (one newline).
 *
 * Supported blocks: headings `#`..`######`, bullet, numbered and task (`[ ]`/`[x]`) list items with
 * nesting, `>` quotes and fenced code (verbatim, never inline-parsed). Rules are dropped; an image
 * renders its alt text. Tables, reference links and raw HTML stay text. An emphasis, strike or
 * other marker that is never closed stays in the text and styles nothing; emphasis does not cross a
 * heading, item, quote or fence.
 *
 * [Invariant] Linear in the input and never recursive. Input longer than 64 000 characters,
 * brackets, quotes or list nesting deeper than 32, or more than [MAX_MARKDOWN_SPANS] spans plus
 * styled blocks returns the raw text as one plain span. [Invariant] A span carries [MdSpan.link]
 * only for a destination [urlHandOffHost] accepts, the rule `openUrl` applies; any other link is
 * its label as plain text.
 */
internal fun parseMarkdown(input: String): List<MdBlock> {
    val raw = listOf(MdBlock(listOf(MdSpan(input))))
    if (input.length > MAX_MARKDOWN_CHARS) return raw
    val rawBlocks = readBlocks(input) ?: return raw
    val blocks = ArrayList<MdBlock>(rawBlocks.size)
    var total = 0
    for (block in rawBlocks) {
        val styled = block.heading > 0 || block.quote > 0 || block.marker != null || block.fence
        val spans =
            if (block.fence) listOf(MdSpan(block.text, code = true))
            else parseInline(block.text) ?: return raw
        total += spans.size + if (styled) 1 else 0
        if (total > MAX_MARKDOWN_SPANS) return raw
        blocks.add(
            MdBlock(
                spans,
                block.breakBefore,
                block.heading,
                block.quote,
                block.listLevel,
                block.marker,
                block.fence,
            )
        )
    }
    return blocks
}

private const val LIST_INDENT_EM = 1.5f
private const val QUOTE_INDENT_EM = 1f
private const val MAX_INDENT_EM = 12f

/** Estimated width of one marker character, for the continuation indent of an item. */
private const val MARKER_CHAR_EM = 0.6f

/**
 * Styles [blocks] as the basic `Text` does. A span with a link is clickable, in the theme's primary
 * color and underlined, only when [onLinkClick] is set; otherwise it keeps its emphasis and reads
 * as plain text.
 *
 * A heading is sized from [typography] (h1 titleLarge, h2 titleMedium, h3 to h6 titleSmall) and
 * bold; a quote is indented and in `onSurfaceVariant`; an item is indented by its level with a
 * hanging indent after its marker (the level indent capped at 12 em); a fence is monospace on
 * `surfaceVariant`.
 *
 * [Invariant] With more than one block, each block is a paragraph range, which starts a line of its
 * own. Any "\n" at a range boundary would lay out as an extra empty line, so the text has one "\n"
 * fewer than [MdBlock.breakBefore] there: none between two lines, one for a blank line. A link is a
 * `LinkAnnotation.Clickable`, never `LinkAnnotation.Url`: that one opens the address itself, with
 * no prompt. Linear in spans plus blocks.
 */
internal fun markdownAnnotatedString(
    blocks: List<MdBlock>,
    colors: ColorScheme,
    typography: Typography,
    onLinkClick: ((String) -> Unit)?,
): AnnotatedString = buildAnnotatedString {
    if (blocks.size == 1 && !blocks[0].isStyled()) {
        appendSpans(blocks[0], colors, onLinkClick)
        return@buildAnnotatedString
    }
    for ((index, block) in blocks.withIndex()) {
        // A paragraph range already ends its line, and any "\n" at the boundary lays out as an
        // empty line, so one "\n" of the next block's break is dropped; a blank line keeps one,
        // at the end of this range (#1639 T15, L11, operator choice 2026-11-12).
        val separator = blocks.getOrNull(index + 1)?.breakBefore.orEmpty().drop(1)
        val marker = block.marker
        if (!block.isStyled()) {
            withStyle(ParagraphStyle()) {
                appendSpans(block, colors, onLinkClick)
                append(separator)
            }
            continue
        }
        val indent =
            minOf(block.quote * QUOTE_INDENT_EM + block.listLevel * LIST_INDENT_EM, MAX_INDENT_EM)
        val restIndent =
            if (marker != null) indent + (marker.length + 1) * MARKER_CHAR_EM else indent
        val headingStyle =
            when (block.heading) {
                0 -> null
                1 -> typography.titleLarge
                2 -> typography.titleMedium
                else -> typography.titleSmall
            }
        var paragraph = headingStyle?.toParagraphStyle() ?: ParagraphStyle()
        if (restIndent > 0f) {
            paragraph = paragraph.copy(textIndent = TextIndent(indent.em, restIndent.em))
        }
        var content = SpanStyle()
        if (headingStyle != null) {
            content = headingStyle.toSpanStyle().copy(fontWeight = FontWeight.Bold)
        }
        if (block.quote > 0) content = content.copy(color = colors.onSurfaceVariant)
        withStyle(paragraph) {
            withStyle(content) {
                if (marker != null) append("$marker ")
                appendSpans(block, colors, onLinkClick)
            }
            append(separator)
        }
    }
}

private fun MdBlock.isStyled(): Boolean = heading > 0 || quote > 0 || marker != null

private fun AnnotatedString.Builder.appendSpans(
    block: MdBlock,
    colors: ColorScheme,
    onLinkClick: ((String) -> Unit)?,
) {
    for (span in block.spans) {
        val link = span.link
        val isLink = link != null && onLinkClick != null
        val decorations = buildList {
            if (isLink) add(TextDecoration.Underline)
            if (span.strike) add(TextDecoration.LineThrough)
        }
        val style =
            SpanStyle(
                fontWeight = if (span.bold) FontWeight.Bold else null,
                fontStyle = if (span.italic) FontStyle.Italic else null,
                fontFamily = if (span.code) FontFamily.Monospace else null,
                background = if (block.fence) colors.surfaceVariant else Color.Unspecified,
                color = if (isLink) colors.primary else Color.Unspecified,
                textDecoration =
                    if (decorations.isEmpty()) null else TextDecoration.combine(decorations),
            )
        if (link != null && onLinkClick != null) {
            val annotation =
                LinkAnnotation.Clickable("link", TextLinkStyles(style)) { onLinkClick(link) }
            withLink(annotation) { append(span.text) }
        } else {
            withStyle(style) { append(span.text) }
        }
    }
}

/**
 * Parses [text] as the Markdown subset of RFC-0004 A.7.2 and returns it styled for a `Text`:
 * emphasis, strong, strikethrough, inline code, inline links, `<https://...>` autolinks and bare
 * `http(s)://` addresses, headings, bullet, numbered and task lists, quotes, fenced code,
 * paragraphs and hard breaks. An image shows its alt text; tables, reference links and raw HTML
 * stay text.
 *
 * [Invariant] Input over 64 000 characters, brackets, quotes or list nesting over 32, or more than
 * 1024 spans plus styled blocks return the raw text as one plain span.
 *
 * [Invariant] A link is clickable only when [onLinkClick] is set and only for a destination
 * `urlHandOffHost` accepts; any other link is its label as plain text. It never opens anything
 * itself: the callback decides, and gets the destination. That destination comes from the untrusted
 * text: http or https to any host, and the label may differ from it. Show the address to the user
 * and ask before opening it, as the basic `Text` does through `openUrl`.
 *
 * Colors and heading sizes come from the theme (links primary, quotes `onSurfaceVariant`, fences
 * `surfaceVariant`, headings the title styles). It reads no surface `CompositionLocal`, so it works
 * outside any `SduiSurface`.
 *
 * With more than one block, every block (heading, item, quote, fence or paragraph) is its own
 * paragraph, so the returned text has no "\n" where one block ends and the next begins (a blank
 * line keeps one): the paragraph boundary breaks the line.
 */
@Composable
fun rememberMarkdown(text: String, onLinkClick: ((String) -> Unit)? = null): AnnotatedString {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val click by rememberUpdatedState(onLinkClick)
    return remember(
        text,
        colors.primary,
        colors.onSurfaceVariant,
        colors.surfaceVariant,
        typography.titleLarge,
        typography.titleMedium,
        typography.titleSmall,
        onLinkClick != null,
    ) {
        markdownAnnotatedString(
            parseMarkdown(text),
            colors,
            typography,
            if (onLinkClick != null) { destination -> click?.invoke(destination) } else null,
        )
    }
}

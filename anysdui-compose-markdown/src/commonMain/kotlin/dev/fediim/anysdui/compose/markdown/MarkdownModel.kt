package dev.fediim.anysdui.compose.markdown

import androidx.compose.runtime.Immutable
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Longest input parsed; longer text is shown as one plain paragraph. */
internal const val MAX_MARKDOWN_CHARS = 64_000

/** Deepest nesting (containers plus inline) accepted; deeper text is shown as plain text. */
internal const val MAX_MARKDOWN_NESTING = 32

/** Most blocks, at any level, accepted; more makes the whole document plain text. */
internal const val MAX_MARKDOWN_BLOCKS = 2_000

/**
 * Most table cells in a whole document, header and padding included; further rows and tables are
 * dropped.
 */
internal const val MAX_TABLE_CELLS = 1_000

/**
 * Text up to this length is parsed synchronously during composition; longer text in the background.
 */
internal const val ASYNC_PARSE_CHARS = 8_000

/**
 * Most images in one document that are offered for loading; later images, and any image over the
 * cap, are shown as their alt text. Counted at parse, in document order.
 */
internal const val MAX_MARKDOWN_IMAGES = 20

/** Wall-clock budget of one parse; past it the document is plain text. */
internal val PARSE_DEADLINE: Duration = 2.seconds

/**
 * A run of text with one style. [link] is the destination of a link and is set only when
 * `urlHandOffHost` accepts it, so a span with a link is always safe to offer for hand-off. [image]
 * follows the same `urlHandOffHost` rule as [link] and is set only within [MAX_MARKDOWN_IMAGES];
 * [text] is then the alt text, never empty or blank.
 */
@Immutable
internal data class MdSpan(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val strike: Boolean = false,
    val code: Boolean = false,
    val math: Boolean = false,
    val link: String? = null,
    val image: String? = null,
)

/** Horizontal alignment of one table column. */
internal enum class CellAlign {
    Start,
    Center,
    End,
}

/** One item of a [MdBlock.ListBlock]; [checked] is null for an item that is not a task. */
@Immutable internal data class MdListItem(val checked: Boolean?, val blocks: List<MdBlock>)

/**
 * One block of a document. Blocks are value types: an unchanged block is equal to its previous
 * version, which lets recomposition skip it.
 */
@Immutable
internal sealed interface MdBlock {
    /** [level] is 1..6. */
    @Immutable data class Heading(val level: Int, val spans: List<MdSpan>) : MdBlock

    @Immutable data class Paragraph(val spans: List<MdSpan>) : MdBlock

    /** A paragraph whose only content is block math; shown as code, never typeset. */
    @Immutable data class MathBlock(val text: String) : MdBlock

    /**
     * [language] is the first word of the fence info, at most 32 chars, or null. [highlighted] is
     * set by the parse's document-wide highlight budget, never for an indented block.
     */
    @Immutable
    data class CodeBlock(
        val language: String?,
        val code: String,
        val highlighted: Boolean = false,
    ) : MdBlock

    @Immutable data class Quote(val blocks: List<MdBlock>) : MdBlock

    /** [start] is the number of the first item of an ordered list; unused when not [ordered]. */
    @Immutable
    data class ListBlock(val ordered: Boolean, val start: Int, val items: List<MdListItem>) :
        MdBlock

    /**
     * [alignments] has one entry per column; [header] and every row of [rows] are cut to that
     * column count.
     */
    @Immutable
    data class Table(
        val alignments: List<CellAlign>,
        val header: List<List<MdSpan>>,
        val rows: List<List<List<MdSpan>>>,
    ) : MdBlock

    data object Rule : MdBlock
}

/** A parsed document: the top-level blocks in source order. */
@Immutable internal data class MarkdownDocument(val blocks: List<MdBlock>)

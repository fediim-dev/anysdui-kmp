package dev.fediim.anysdui.compose.markdown

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private val BlockSpacing = 8.dp
private val ListIndent = 16.dp
private val QuoteBarWidth = 3.dp
private val CellPadding = 8.dp

/** U+2022, built from its code because Kotlin source must stay ASCII. */
private val BULLET = 0x2022.toChar().toString()

/**
 * Draws [document] as a column of blocks.
 *
 * [Invariant] Each top-level block is keyed by its index and drawn by [Block], whose parameters are
 * immutable values, so an unchanged block is skipped when another one changes. No block is drawn
 * lazily: a `LazyColumn` would throw inside a parent that scrolls vertically.
 */
@Composable
internal fun MarkdownContent(
    document: MarkdownDocument,
    modifier: Modifier,
    onLinkClick: ((String) -> Unit)?,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(BlockSpacing)) {
        document.blocks.forEachIndexed { index, block ->
            key(index) { Block(index, block, onLinkClick) }
        }
    }
}

/** One top-level block; reports its [index] to [LocalMarkdownBlockObserver] on each composition. */
@Composable
internal fun Block(index: Int, block: MdBlock, onLinkClick: ((String) -> Unit)?) {
    val observer = LocalMarkdownBlockObserver.current
    SideEffect { observer?.invoke(index) }
    BlockBody(block, onLinkClick)
}

@Composable
private fun BlockBody(block: MdBlock, onLinkClick: ((String) -> Unit)?) {
    when (block) {
        is MdBlock.Heading -> {
            val style =
                when (block.level) {
                    1 -> MaterialTheme.typography.headlineMedium
                    2 -> MaterialTheme.typography.headlineSmall
                    3 -> MaterialTheme.typography.titleLarge
                    4 -> MaterialTheme.typography.titleMedium
                    5 -> MaterialTheme.typography.titleSmall
                    else -> MaterialTheme.typography.labelLarge
                }
            SpanText(
                block.spans,
                onLinkClick,
                style,
                Modifier.semantics(mergeDescendants = true) { heading() },
            )
        }
        is MdBlock.Paragraph ->
            SpanText(block.spans, onLinkClick, MaterialTheme.typography.bodyMedium)
        is MdBlock.MathBlock -> CodeBox(label = null, rawCode = block.text)
        is MdBlock.CodeBlock ->
            CodeBox(
                label = codeLabel(block.language),
                rawCode = block.code,
                language = block.language,
                highlighted = block.highlighted,
            )
        is MdBlock.Quote -> QuoteBlock(block, onLinkClick)
        is MdBlock.ListBlock -> ListView(block, onLinkClick)
        is MdBlock.Table -> TableView(block, onLinkClick)
        MdBlock.Rule -> HorizontalDivider()
    }
}

private fun codeLabel(language: String?): String =
    when {
        language == null -> ""
        language.equals("mermaid", ignoreCase = true) -> "Mermaid"
        else -> language
    }

@Composable
private fun QuoteBlock(quote: MdBlock.Quote, onLinkClick: ((String) -> Unit)?) {
    Row(Modifier.height(IntrinsicSize.Min)) {
        Box(
            Modifier.width(QuoteBarWidth)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.outlineVariant)
        )
        Spacer(Modifier.width(BlockSpacing))
        Column(verticalArrangement = Arrangement.spacedBy(BlockSpacing)) {
            quote.blocks.forEach { BlockBody(it, onLinkClick) }
        }
    }
}

@Composable
private fun ListView(list: MdBlock.ListBlock, onLinkClick: ((String) -> Unit)?) {
    Column(Modifier.padding(start = ListIndent), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        list.items.forEachIndexed { index, item ->
            val checked = item.checked
            val rowModifier =
                if (checked == null) Modifier
                else
                    Modifier.semantics(mergeDescendants = true) {
                        role = Role.Checkbox
                        toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
                    }
            Row(rowModifier, verticalAlignment = Alignment.Top) {
                if (checked != null) {
                    Checkbox(checked = checked, onCheckedChange = null)
                } else {
                    val marker = if (list.ordered) "${list.start + index}." else BULLET
                    Text(
                        marker,
                        Modifier.widthIn(min = ListIndent),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item.blocks.forEach { BlockBody(it, onLinkClick) }
                }
            }
        }
    }
}

@Composable
private fun TableView(table: MdBlock.Table, onLinkClick: ((String) -> Unit)?) {
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        table.alignments.forEachIndexed { column, align ->
            val horizontal =
                when (align) {
                    CellAlign.Start -> Alignment.Start
                    CellAlign.Center -> Alignment.CenterHorizontally
                    CellAlign.End -> Alignment.End
                }
            Column(horizontalAlignment = horizontal) {
                TableCell(table.header[column], onLinkClick, header = true)
                table.rows.forEach { row -> TableCell(row[column], onLinkClick, header = false) }
            }
        }
    }
}

@Composable
private fun TableCell(spans: List<MdSpan>, onLinkClick: ((String) -> Unit)?, header: Boolean) {
    val base = MaterialTheme.typography.bodyMedium
    // One Text, never SpanText: an image in a cell is drawn as its alt text and never loads.
    Text(
        rememberBlockText(spans, onLinkClick),
        Modifier.padding(horizontal = CellPadding, vertical = 4.dp),
        style = if (header) base.copy(fontWeight = FontWeight.Bold) else base,
    )
}

/**
 * A box for code: a label row (the language; empty when none) with a Copy button when [label] is
 * set, and the monospace [code] in a horizontal scroll.
 *
 * [Invariant] Copy puts exactly one plain-text entry on the clipboard, holding the same text that
 * is drawn: [rawCode] with its invisible characters made visible by [showInvisibleCharacters]. The
 * code is never run or interpreted. Code in a known [language] that is [highlighted] is coloured
 * from the theme once analysed; Copy is still plain text.
 */
@Composable
private fun CodeBox(
    label: String?,
    rawCode: String,
    language: String? = null,
    highlighted: Boolean = false,
) {
    val code = remember(rawCode) { showInvisibleCharacters(rawCode) }
    Column(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(8.dp))
            .padding(8.dp)
    ) {
        if (label != null) {
            val clipboard = LocalClipboard.current
            val scope = rememberCoroutineScope()
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, style = MaterialTheme.typography.labelSmall)
                TextButton(
                    onClick = { scope.launch { clipboard.setClipEntry(plainTextClipEntry(code)) } }
                ) {
                    Text("Copy")
                }
            }
        }
        Text(
            rememberHighlightedCode(language, code, highlighted),
            Modifier.horizontalScroll(rememberScrollState()),
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            softWrap = false,
        )
    }
}

/**
 * [text] with each bidi control or mark (U+202A..U+202E, U+2066..U+2069, U+200E, U+200F, U+061C),
 * zero-width character (U+200B..U+200D, U+2060, U+FEFF), tag character (U+E0000..U+E007F) and bare
 * carriage return (one not followed by a line feed) written as `<U+XXXX>`, so code cannot hide or
 * reorder its own text.
 *
 * [Invariant] Linear, reading by code point; the result is what a code box draws and what Copy
 * writes. It is at most nine times as long as [text] (plan L32).
 */
internal fun showInvisibleCharacters(text: String): String {
    val out = StringBuilder(text.length)
    var i = 0
    while (i < text.length) {
        val c = text[i]
        val pair = c.isHighSurrogate() && text.getOrNull(i + 1)?.isLowSurrogate() == true
        val code =
            if (pair) 0x10000 + ((c.code - 0xD800) shl 10) + (text[i + 1].code - 0xDC00) else c.code
        val hidden =
            code in 0x202A..0x202E ||
                code in 0x2066..0x2069 ||
                code == 0x200E ||
                code == 0x200F ||
                code == 0x061C ||
                code in 0x200B..0x200D ||
                code == 0x2060 ||
                code == 0xFEFF ||
                code in 0xE0000..0xE007F ||
                (c == '\r' && text.getOrNull(i + 1) != '\n')
        if (hidden) {
            out.append("<U+").append(code.toString(16).uppercase().padStart(4, '0')).append('>')
        } else {
            out.append(c)
            if (pair) out.append(text[i + 1])
        }
        i += if (pair) 2 else 1
    }
    return out.toString()
}

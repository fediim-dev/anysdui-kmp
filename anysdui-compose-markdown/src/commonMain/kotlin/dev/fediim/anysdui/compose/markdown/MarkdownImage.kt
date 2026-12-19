package dev.fediim.anysdui.compose.markdown

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.compose.foundation.rememberMarkdownImage
import dev.fediim.anysdui.validation.AnysduiInternalApi

/** Whether the Markdown below it draws its image spans; set by `Markdown(loadImages = ...)`. */
internal val LocalLoadMarkdownImages = compositionLocalOf { false }

/** The height of the box that shows an image's alt text while it loads or when it cannot load. */
internal val IMAGE_PLACEHOLDER_HEIGHT: Dp = 48.dp

/** One piece of a block: a run of text spans, or one image span. */
private sealed interface Piece {
    data class Run(val spans: List<MdSpan>) : Piece

    data class Picture(val span: MdSpan) : Piece
}

private fun pieces(spans: List<MdSpan>): List<Piece> {
    val out = ArrayList<Piece>()
    var run = ArrayList<MdSpan>()
    for (span in spans) {
        if (span.image == null) {
            run.add(span)
            continue
        }
        if (run.isNotEmpty()) out.add(Piece.Run(run))
        run = ArrayList()
        out.add(Piece.Picture(span))
    }
    if (run.isNotEmpty()) out.add(Piece.Run(run))
    return out
}

/**
 * Draws [spans] with [style]: one `Text` as always, unless [LocalLoadMarkdownImages] is true and a
 * span has an image; then a column of `Text` runs and [MarkdownImage]s, each image on its own line.
 */
@Composable
internal fun SpanText(
    spans: List<MdSpan>,
    onLinkClick: ((String) -> Unit)?,
    style: TextStyle,
    modifier: Modifier = Modifier,
) {
    val loadImages = LocalLoadMarkdownImages.current
    if (!loadImages || spans.none { it.image != null }) {
        Text(rememberBlockText(spans, onLinkClick), modifier, style = style)
        return
    }
    val parts = remember(spans) { pieces(spans) }
    Column(modifier) {
        for (part in parts) {
            when (part) {
                is Piece.Run -> Text(rememberBlockText(part.spans, onLinkClick), style = style)
                is Piece.Picture -> MarkdownImage(part.span, onLinkClick)
            }
        }
    }
}

/**
 * Draws the image of [span]: its alt text in a box [IMAGE_PLACEHOLDER_HEIGHT] high until it is
 * loaded and whenever it is refused or fails; then the bitmap, no wider than itself in dp and no
 * wider than the layout, at its aspect ratio, with the alt text as its content description.
 *
 * [Invariant] The URL is fetched by the shared image loader under its Markdown rule, never here. It
 * is clickable only when [MdSpan.link] and [onLinkClick] are both set.
 */
@OptIn(AnysduiInternalApi::class)
@Composable
internal fun MarkdownImage(span: MdSpan, onLinkClick: ((String) -> Unit)?) {
    val alt = span.text
    val link = span.link
    val bitmap = rememberMarkdownImage(span.image.orEmpty())
    val open =
        if (link != null && onLinkClick != null) Modifier.clickable { onLinkClick(link) }
        else Modifier
    if (bitmap == null) {
        Box(Modifier.fillMaxWidth().height(IMAGE_PLACEHOLDER_HEIGHT), Alignment.CenterStart) {
            Text(
                rememberBlockText(listOf(MdSpan(alt, link = link)), onLinkClick),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        return
    }
    val natural = with(LocalDensity.current) { bitmap.width.toDp() }
    Image(
        bitmap,
        contentDescription = alt,
        modifier =
            Modifier.widthIn(max = natural)
                .fillMaxWidth()
                .aspectRatio(bitmap.width.toFloat() / bitmap.height)
                .then(open),
    )
}

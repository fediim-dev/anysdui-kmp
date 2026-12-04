package dev.fediim.anysdui.compose.markdown

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle

/**
 * The styled text of one block's [spans].
 *
 * A span with a link is a `LinkAnnotation.Clickable` (never `Url`, which would open the address
 * with no prompt) in the theme's primary color, underlined, only when [onLinkClick] is set; with no
 * callback it reads as plain text. The click reads the latest [onLinkClick], so a new callback does
 * not rebuild the text.
 *
 * [Invariant] Rebuilt only when [spans], a theme color it reads or whether a callback exists
 * changes, so an unchanged block keeps its string.
 */
@Composable
internal fun rememberBlockText(
    spans: List<MdSpan>,
    onLinkClick: ((String) -> Unit)?,
): AnnotatedString {
    val colors = MaterialTheme.colorScheme
    val click by rememberUpdatedState(onLinkClick)
    val clickable = onLinkClick != null
    return remember(spans, colors.primary, colors.surfaceContainer, clickable) {
        blockText(
            spans,
            colors.primary,
            colors.surfaceContainer,
            if (clickable) { destination -> click?.invoke(destination) } else null,
        )
    }
}

private fun blockText(
    spans: List<MdSpan>,
    linkColor: Color,
    codeBackground: Color,
    onLinkClick: ((String) -> Unit)?,
): AnnotatedString = buildAnnotatedString {
    for (span in spans) {
        val decorations = buildList { if (span.strike) add(TextDecoration.LineThrough) }
        val style =
            SpanStyle(
                fontWeight = if (span.bold) FontWeight.Bold else null,
                fontStyle = if (span.italic) FontStyle.Italic else null,
                fontFamily = if (span.code || span.math) FontFamily.Monospace else null,
                background = if (span.code) codeBackground else Color.Unspecified,
                textDecoration =
                    if (decorations.isEmpty()) null else TextDecoration.combine(decorations),
            )
        val link = span.link
        if (link != null && onLinkClick != null) {
            val annotation =
                LinkAnnotation.Clickable(
                    "link",
                    TextLinkStyles(
                        SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)
                    ),
                ) {
                    onLinkClick(link)
                }
            withLink(annotation) { withStyle(style) { append(span.text) } }
        } else {
            withStyle(style) { append(span.text) }
        }
    }
}

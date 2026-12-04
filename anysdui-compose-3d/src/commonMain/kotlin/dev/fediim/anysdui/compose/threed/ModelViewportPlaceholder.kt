package dev.fediim.anysdui.compose.threed

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Labelled stand-in drawn where a platform has no 3D renderer.
 *
 * [Invariant] Names both the platform and the reason, as CONSTRAINTS.md C1 requires — a viewport
 * that renders nothing is indistinguishable from a model that failed to load.
 */
@Composable
internal fun ModelViewportPlaceholder(
    platform: String,
    reason: String,
    alt: String,
    modifier: Modifier = Modifier,
) {
    val message = "3D model unavailable on $platform: $reason"
    Box(
        modifier =
            modifier
                .defaultMinSize(minHeight = 120.dp)
                .background(PlaceholderBackground)
                .semantics { contentDescription = alt.ifEmpty { message } },
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = message,
            modifier = Modifier.padding(16.dp),
            style =
                TextStyle(
                    color = PlaceholderForeground,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                ),
        )
    }
}

private val PlaceholderBackground = Color(0xFF1F1F1F)
private val PlaceholderForeground = Color(0xFFE3E3E3)

package dev.fediim.anysdui.compose.material3

import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.runtime.isReducedMotionRequested
import dev.fediim.anysdui.validation.AnysduiInternalApi

internal const val SHIMMER_PERIOD_MS = 1_200L

/**
 * The frame time as a position in the shimmer sweep.
 *
 * [Invariant] In `[0, 1)` and repeating every [SHIMMER_PERIOD_MS]; its only input is the frame
 * time, so placeholders drawn in the same frame are in step however late each one appeared.
 */
internal fun shimmerPhase(frameTimeMillis: Long): Float =
    (frameTimeMillis % SHIMMER_PERIOD_MS) / SHIMMER_PERIOD_MS.toFloat()

/**
 * A shimmering block for the `loadingComponent` slot of `SduiSurface`, drawn for a child id the
 * agent has not sent yet. Opt in with `loadingComponent = { id -> LoadingPlaceholder(id) }`.
 *
 * [Invariant] Placeholders on screen sweep in step, since the sweep is read from the shared frame
 * clock. [Invariant] Static, a plain block, when the host sets `MotionPolicy.REDUCED` or the
 * platform asks for reduced motion; it never starts a frame loop then. [Invariant] Exposes the
 * content description "Loading" and nothing else: [componentId] is agent text and never reaches
 * semantics. [Invariant] Colours come from the enclosing `MaterialTheme`.
 */
@OptIn(AnysduiInternalApi::class)
@Composable
fun LoadingPlaceholder(componentId: String) {
    val reduced = isReducedMotionRequested()
    var phase by remember { mutableFloatStateOf(0f) }
    if (!reduced) {
        LaunchedEffect(Unit) {
            while (true) {
                phase = withInfiniteAnimationFrameMillis { shimmerPhase(it) }
            }
        }
    }
    val base = MaterialTheme.colorScheme.surfaceContainerHighest
    val highlight = MaterialTheme.colorScheme.surfaceContainerLow
    Box(
        Modifier.fillMaxWidth()
            .height(48.dp)
            .clip(MaterialTheme.shapes.small)
            .semantics { contentDescription = "Loading" }
            .drawBehind {
                if (reduced) {
                    drawRect(base)
                } else {
                    val start = size.width * (phase * 2f - 1f)
                    drawRect(
                        Brush.linearGradient(
                            listOf(base, highlight, base),
                            start = Offset(start, 0f),
                            end = Offset(start + size.width, 0f),
                        )
                    )
                }
            }
    )
}

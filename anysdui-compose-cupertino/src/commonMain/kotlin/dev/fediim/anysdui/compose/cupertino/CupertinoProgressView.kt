package dev.fediim.anysdui.compose.cupertino

import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSchema
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.runtime.TwoWayCodec
import dev.fediim.anysdui.runtime.isReducedMotionRequested
import dev.fediim.anysdui.validation.AnysduiInternalApi
import kotlinx.serialization.json.JsonElement

private const val PROGRESS_HEIGHT_DP = 4

/** The length of one sweep of the indeterminate segment. */
private const val PROGRESS_SWEEP_MILLIS = 1_500L

/** The share of the track the indeterminate segment covers. */
private const val PROGRESS_SEGMENT = 0.3f

/**
 * An iOS-style progress bar: a thin track with a tinted fill from the start edge.
 *
 * [Invariant] 4 dp tall and as wide as its parent, mirrored in a right-to-left layout. A number
 * [value] is clamped into 0..1, drawn at once without animation, and exposed to screen readers as
 * the progress in that range. Anything else, absent or a binding that holds no JSON number, is
 * indeterminate: a segment sweeps across the track, and stands still in the middle under reduced
 * motion. The bar is not interactive and takes neither `enabled` nor a label.
 *
 * @param value The progress from 0 to 1: a number, or a `{"@path"}` binding to one; omit for an
 *   indeterminate bar.
 * @param modifier Layout and styling modifiers to apply to the bar.
 */
@SduiExample(
    name = "cupertino-progress-view-upload",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "upload_progress"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "upload_progress", "components": [
    {"id": "root", "component": "CupertinoProgressView", "value": {"@path": "/upload/progress"}}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "upload_progress", "path": "/upload", "value": {"progress": 0.4}}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.DISPLAY)
@Composable
fun CupertinoProgressView(
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicNumber","description":"The progress from 0 to 1; outside it is clamped. Omit it, or bind a path that holds no number yet, for an indeterminate bar."}"""
    )
    @SduiDefault("null")
    value: JsonElement? = null,
    modifier: Modifier = Modifier,
) {
    val number = boundValue(value, TwoWayCodec.Number).value
    val tint = CupertinoColor.Tint.resolved()
    val track =
        modifier
            .fillMaxWidth()
            .height(PROGRESS_HEIGHT_DP.dp)
            .clip(CircleShape)
            .background(CupertinoColor.Track.resolved())
    if (number != null) {
        val fraction = number.toFloat().coerceIn(0f, 1f)
        Box(track.semantics { progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f) }) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(tint))
        }
    } else {
        IndeterminateTrack(track, tint)
    }
}

@OptIn(AnysduiInternalApi::class)
@Composable
private fun IndeterminateTrack(track: Modifier, tint: androidx.compose.ui.graphics.Color) {
    val reduced = isReducedMotionRequested()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var phase by remember { mutableFloatStateOf(0f) }
    if (!reduced) {
        LaunchedEffect(Unit) {
            while (true) {
                phase =
                    withInfiniteAnimationFrameMillis { it % PROGRESS_SWEEP_MILLIS } /
                        PROGRESS_SWEEP_MILLIS.toFloat()
            }
        }
    }
    Box(
        track
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate }
            .drawBehind {
                val segment = size.width * PROGRESS_SEGMENT
                val start =
                    if (reduced) (size.width - segment) / 2f
                    else -segment + phase * (size.width + segment)
                drawRect(
                    tint,
                    Offset(if (rtl) size.width - start - segment else start, 0f),
                    Size(segment, size.height),
                )
            }
    )
}

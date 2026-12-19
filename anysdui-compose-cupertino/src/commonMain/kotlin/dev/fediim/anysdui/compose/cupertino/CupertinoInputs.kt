package dev.fediim.anysdui.compose.cupertino

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSchema
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.runtime.TwoWayCodec
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement

/**
 * An iOS-style on/off switch with a label.
 *
 * @param label The text shown next to the switch.
 * @param value Whether the switch is on. Bind it to a boolean in the data model so a tap writes
 *   back.
 * @param enabled Whether the control accepts input; a literal `value` stays disabled whatever this
 *   says.
 * @param modifier Layout and styling modifiers to apply to the switch.
 */
@SduiExample(
    name = "cupertino-switch-wifi",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "settings"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "settings", "components": [
    {"id": "root", "component": "CupertinoSwitch", "label": "Wi-Fi", "value": {"@path": "/settings/wifi"}}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "settings", "path": "/settings", "value": {"wifi": true}}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.INPUT, "two_way", "toggle_input")
@Composable
fun CupertinoSwitch(
    label: String,
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicBoolean","description":"Whether the switch is on. Bind it to a boolean in the data model so a tap writes back."}"""
    )
    value: JsonElement?,
    @SduiDefault("true") enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val input = boundValue(value, TwoWayCodec.Bool)
    val update = input.update.takeIf { enabled }
    val editable = update != null
    val labelColor = CupertinoColor.Label.resolved()
    val track = CupertinoColor.Track.resolved()
    val onTrack = CupertinoColor.Success.resolved()
    val thumbColor = CupertinoColor.Thumb.resolved()
    val position by animateFloatAsState(if (input.value) 1f else 0f)
    val travel = SWITCH_WIDTH_DP - SWITCH_THUMB_DP - 4
    Row(
        modifier
            .alpha(if (editable) 1f else DISABLED_ALPHA)
            .toggleable(
                value = input.value,
                enabled = editable,
                role = Role.Switch,
                onValueChange = { update?.invoke(it) },
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(label, style = TextStyle(color = labelColor, fontSize = 17.sp))
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier.size(SWITCH_WIDTH_DP.dp, SWITCH_HEIGHT_DP.dp)
                .background(lerp(track, onTrack, position), CircleShape)
                .padding(2.dp)
        ) {
            Box(
                Modifier.offset { IntOffset((travel.dp.toPx() * position).roundToInt(), 0) }
                    .size(SWITCH_THUMB_DP.dp)
                    .background(thumbColor, CircleShape)
            )
        }
    }
}

/**
 * An iOS-style segmented control: a row of mutually exclusive segments.
 *
 * @param options The segments, each a label and a stable value. At most 6 are drawn.
 * @param value The value of the selected segment. Bind it to a string in the data model so a tap
 *   writes back.
 * @param enabled Whether the control accepts input; a literal `value` stays disabled whatever this
 *   says.
 * @param modifier Layout and styling modifiers to apply to the control.
 */
@SduiExample(
    name = "cupertino-segments-range",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "stats"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "stats", "components": [
    {"id": "root", "component": "CupertinoSegmentedControl", "options": [{"label": "Day", "value": "day"}, {"label": "Week", "value": "week"}, {"label": "Month", "value": "month"}], "value": {"@path": "/stats/range"}}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "stats", "path": "/stats", "value": {"range": "week"}}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.INPUT, "two_way", "choice_input")
@Composable
fun CupertinoSegmentedControl(
    @SduiSchema(
        """{"type":"array","minItems":2,"maxItems":6,"description":"The segments, each a label and a stable value. At most 6 are drawn.","items":{"type":"object","properties":{"label":{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"The segment text."},"value":{"type":"string","description":"The stable value of this segment."}},"required":["label","value"],"additionalProperties":false}}"""
    )
    options: JsonArray,
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"The value of the selected segment. Bind it to a string in the data model so a tap writes back."}"""
    )
    value: JsonElement?,
    @SduiDefault("true") enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val input = boundValue(value, TwoWayCodec.Text)
    val update = input.update.takeIf { enabled }
    val editable = update != null
    SegmentCapsule(
        component = "CupertinoSegmentedControl",
        options = options,
        editable = editable,
        grouped = true,
        modifier = modifier,
        isSelected = { it.value == input.value },
        segmentInput = { segment, selected ->
            Modifier.selectable(
                selected = selected,
                enabled = editable,
                role = Role.Tab,
                onClick = { update?.invoke(segment.value) },
            )
        },
    )
}

/**
 * The capsule of segments that [CupertinoSegmentedControl] and [CupertinoMultiSegmentedControl]
 * share.
 *
 * [Invariant] Reads and cuts [options] with [segmentsOf] and reports a diagnostic naming
 * [component] once per option count when more than [MAX_SEGMENTS] were sent. Drawn at
 * [DISABLED_ALPHA] unless [editable]. A segment is selected when [isSelected] says so;
 * [segmentInput] adds its semantics and click handling. With [grouped] the capsule is one
 * selectable group.
 */
@Composable
internal fun SegmentCapsule(
    component: String,
    options: JsonArray,
    editable: Boolean,
    grouped: Boolean,
    modifier: Modifier,
    isSelected: (Segment) -> Boolean,
    segmentInput: (Segment, Boolean) -> Modifier,
) {
    val scope = LocalRenderScope.current
    // Once per option count, when the pass is applied.
    SideEffect(options.size) {
        if (options.size > MAX_SEGMENTS)
            SduiDiagnostics.report(
                "AnySDUI: $component draws the first $MAX_SEGMENTS of ${options.size} options."
            )
    }
    // Not remembered on `options`: a bound label must follow the data model.
    val segments = segmentsOf(options) { if (scope != null) scope.resolveValue(it) else it }
    val track = CupertinoColor.Track.resolved()
    val pill = CupertinoColor.SegmentPill.resolved()
    val labelColor = CupertinoColor.Label.resolved()
    Row(
        modifier
            .fillMaxWidth()
            .alpha(if (editable) 1f else DISABLED_ALPHA)
            .background(track, RoundedCornerShape(8.dp))
            .padding(2.dp)
            .then(if (grouped) Modifier.selectableGroup() else Modifier)
    ) {
        for (segment in segments) {
            val selected = isSelected(segment)
            Box(
                Modifier.weight(1f)
                    .defaultMinSize(minHeight = 28.dp)
                    .background(
                        if (selected) pill else Color.Transparent,
                        RoundedCornerShape(7.dp),
                    )
                    .then(segmentInput(segment, selected))
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    segment.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style =
                        TextStyle(
                            color = labelColor,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            textAlign = TextAlign.Center,
                        ),
                )
            }
        }
    }
}

/**
 * An iOS-style slider over a number range.
 *
 * @param value The current value. Bind it to a number in the data model so a drag writes back.
 * @param max The highest value.
 * @param min The lowest value.
 * @param enabled Whether the control accepts input; a literal `value` stays disabled whatever this
 *   says.
 * @param modifier Layout and styling modifiers to apply to the slider.
 */
@SduiExample(
    name = "cupertino-slider-volume",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "player"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "player", "components": [
    {"id": "root", "component": "CupertinoSlider", "value": {"@path": "/player/volume"}, "min": 0, "max": 100}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "player", "path": "/player", "value": {"volume": 40}}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.INPUT, "two_way", "slider_input")
@Composable
fun CupertinoSlider(
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicNumber","description":"The current value. Bind it to a number in the data model so a drag writes back."}"""
    )
    value: JsonElement?,
    @SduiSchema("""{"type":"number","description":"The highest value."}""") max: Double,
    @SduiSchema("""{"type":"number","description":"The lowest value.","default":0}""")
    @SduiDefault("0.0")
    min: Double = 0.0,
    @SduiDefault("true") enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val input = boundValue(value, TwoWayCodec.Number)
    val range = sliderRange(input.value, min, max)
    // Once per range, when the pass is applied.
    SideEffect(min, max) {
        if (range.corrected)
            SduiDiagnostics.report(
                "AnySDUI: CupertinoSlider range min=$min max=$max is not drawable; using 0.0..1.0."
            )
    }
    val update = input.update.takeIf { enabled }
    val trackColor = CupertinoColor.Track.resolved()
    val fillColor = CupertinoColor.Tint.resolved()
    val shadowColor = CupertinoColor.ThumbShadow.resolved()
    val thumbColor = CupertinoColor.Thumb.resolved()
    val currentRange by rememberUpdatedState(range)
    val currentUpdate by rememberUpdatedState(update)
    val fraction = ((range.value - range.low) / (range.high - range.low)).toFloat().coerceIn(0f, 1f)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(SLIDER_HEIGHT_DP.dp)
            .alpha(if (update != null) 1f else DISABLED_ALPHA)
            .semantics {
                progressBarRangeInfo =
                    ProgressBarRangeInfo(
                        range.value.toFloat(),
                        range.low.toFloat()..range.high.toFloat(),
                    )
                if (update == null) {
                    disabled()
                } else {
                    setProgress { target ->
                        if (!target.isFinite()) {
                            false
                        } else {
                            update(target.toDouble().coerceIn(range.low, range.high))
                            true
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                val thumb = SLIDER_HEIGHT_DP.dp.toPx()
                detectTapGestures { at ->
                    sliderValueAt(at.x - thumb / 2f, size.width - thumb, currentRange)?.let {
                        currentUpdate?.invoke(it)
                    }
                }
            }
            .pointerInput(Unit) {
                val thumb = SLIDER_HEIGHT_DP.dp.toPx()
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    sliderValueAt(change.position.x - thumb / 2f, size.width - thumb, currentRange)
                        ?.let { currentUpdate?.invoke(it) }
                }
            }
    ) {
        val thumb = size.height
        val left = thumb / 2f
        val right = size.width - thumb / 2f
        val thumbX = left + fraction * (right - left).coerceAtLeast(0f)
        val trackHeight = SLIDER_TRACK_DP.dp.toPx()
        val trackTop = (size.height - trackHeight) / 2f
        val corner = CornerRadius(trackHeight / 2f)
        if (right > left) {
            drawRoundRect(
                trackColor,
                Offset(left, trackTop),
                Size(right - left, trackHeight),
                corner,
            )
            drawRoundRect(
                fillColor,
                Offset(left, trackTop),
                Size(thumbX - left, trackHeight),
                corner,
            )
        }
        drawCircle(shadowColor, thumb / 2f, Offset(thumbX, size.height / 2f))
        drawCircle(thumbColor, thumb / 2f - 1.dp.toPx(), Offset(thumbX, size.height / 2f))
    }
}

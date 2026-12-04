package dev.fediim.anysdui.compose.charts

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.patrykandpatrick.vico.compose.common.MeasuringContext
import com.patrykandpatrick.vico.compose.common.rememberHorizontalLegend
import com.patrykandpatrick.vico.compose.common.vicoTheme
import com.patrykandpatrick.vico.compose.pie.PieChartDrawingContext
import com.patrykandpatrick.vico.compose.pie.PieChartHost
import com.patrykandpatrick.vico.compose.pie.PieChartMeasuringContext
import com.patrykandpatrick.vico.compose.pie.PieSize
import com.patrykandpatrick.vico.compose.pie.data.PieChartModel
import com.patrykandpatrick.vico.compose.pie.rememberPieChart
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiSchema
import dev.fediim.anysdui.annotations.SduiUserGesture
import kotlinx.serialization.json.JsonElement

/**
 * Draws parts of a whole as slices of a circle, largest first.
 *
 * @param slices The slices, each a label and a non-negative value. Bind it with a path, or give it
 *   inline.
 * @param label What the chart shows, announced by screen readers.
 * @param donut Whether the chart leaves a hole in the middle.
 * @param onSliceSelected Action executed when the user selects a slice.
 * @param modifier Layout and styling modifiers to apply to the chart.
 */
@SduiExample(
    name = "pie-chart-budget",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "budget"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "budget", "components": [
    {"id": "root", "component": "PieChart", "slices": {"@path": "/budget/slices"}, "label": "Budget by category", "donut": true, "modifier": [{"type": "size", "width": 220, "height": 220}]}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "budget", "path": "/budget", "value": {"slices": [{"label": "Rent", "value": 1200}, {"label": "Food", "value": 450}, {"label": "Travel", "value": 200}]}}}
]""",
)
@SduiComponent
@Composable
fun PieChart(
    @SduiSchema(
        """{"anyOf":[{"type":"array","maxItems":50,"items":{"type":"object","properties":{"label":{"type":"string","description":"The slice label shown in the legend."},"value":{"type":"number","minimum":0,"description":"The slice value; its share of the total sets the angle."}},"required":["label","value"],"additionalProperties":false}},{"${'$'}ref":"common_types.json#/${'$'}defs/DataBinding"}],"description":"The slices, each a label and a non-negative value. Bind it with a path, or give it inline."}"""
    )
    slices: JsonElement?,
    label: String,
    @SduiDefault("false") donut: Boolean = false,
    @SduiDefault("{}") @SduiUserGesture onSliceSelected: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val (kept, count) = parseSlices(resolveChartValue(slices))
    ReportCut("PieChart", "slices", count, MAX_SLICES)
    val model =
        remember(kept) { PieChartModel.build(*kept.map { it.value.toFloat() }.toTypedArray()) }
    if (kept.isEmpty() || !(model.sum > 0f)) {
        EmptyChart(label, modifier)
        return
    }
    // Vico 3.3.1 has no slice hit-testing, so every tap on the chart selects (L5).
    val currentOnSliceSelected by rememberUpdatedState(onSliceSelected)
    val colors = vicoTheme.pieChartColors
    val labelComponent = rememberLegendLabel()
    val names = kept.map { it.label }
    val legend =
        rememberHorizontalLegend<PieChartMeasuringContext, PieChartDrawingContext>(
            remember(names, colors, labelComponent) { legendItems(names, colors, labelComponent) },
            iconLabelSpacing = 4.dp,
            rowSpacing = 2.dp,
            columnSpacing = 8.dp,
        )
    val chart =
        rememberPieChart(
            innerSize = if (donut) HalfHole else PieSize.Inner.Zero,
            legend = legend,
        )
    PieChartHost(
        chart,
        model,
        modifier
            .semantics { contentDescription = label }
            .pointerInput(Unit) { detectTapGestures { currentOnSliceSelected() } },
    )
}

// ponytail: Vico's `require(outer > hole)` still throws if the circle width rounds to exactly 0f,
// which needs a legend that leaves under one Float ulp of height. Upgrade path: hide the legend
// when under 1 dp remains.
/**
 * A donut hole of half the outer radius.
 *
 * [Invariant] Vico's draw throws unless the outer radius is greater than the hole radius; Vico
 * passes the circle's own width and height here, so a quarter of the smaller one is always smaller
 * than the radius, which is half of it.
 */
internal object HalfHole : PieSize.Inner {
    override fun getRadius(
        context: MeasuringContext,
        availableWidth: Float,
        availableHeight: Float,
    ): Float = minOf(availableWidth, availableHeight) / 4
}

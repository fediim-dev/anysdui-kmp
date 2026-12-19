package dev.fediim.anysdui.compose.charts

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.CartesianDrawingContext
import com.patrykandpatrick.vico.compose.cartesian.CartesianMeasuringContext
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberAxisLabelComponent
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModel
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.ColumnCartesianLayerModel
import com.patrykandpatrick.vico.compose.cartesian.data.LineCartesianLayerModel
import com.patrykandpatrick.vico.compose.cartesian.layer.ColumnCartesianLayer.MergeMode
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarkerController
import com.patrykandpatrick.vico.compose.cartesian.marker.ColumnCartesianLayerMarkerTarget
import com.patrykandpatrick.vico.compose.cartesian.marker.DefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.marker.Interaction
import com.patrykandpatrick.vico.compose.cartesian.marker.LineCartesianLayerMarkerTarget
import com.patrykandpatrick.vico.compose.cartesian.marker.rememberDefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.common.AdditionScope
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.LegendItem
import com.patrykandpatrick.vico.compose.common.component.ShapeComponent
import com.patrykandpatrick.vico.compose.common.component.TextComponent
import com.patrykandpatrick.vico.compose.common.component.rememberTextComponent
import com.patrykandpatrick.vico.compose.common.data.ExtraStore
import com.patrykandpatrick.vico.compose.common.rememberHorizontalLegend
import com.patrykandpatrick.vico.compose.common.vicoTheme
import dev.fediim.anysdui.annotations.SduiCatalog
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSchema
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.annotations.SduiUserGesture
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlinx.serialization.json.JsonElement

/**
 * Catalog metadata for the opt-in charts catalog.
 *
 * [Invariant] The `instructions` text, in this module's `catalog-instructions.md`, states the data
 * bounds agents must keep; the components cut larger data and report it rather than refuse it.
 */
@SduiCatalog(
    catalogId = "urn:anysdui:compose-charts:1.0.0",
    title = "Charts",
    description = "Line, bar, pie and sparkline charts drawn from numbers in the data model.",
)
object ComposeChartsCatalog

/**
 * Plots one or more series of numbers as lines over shared x-axis labels.
 *
 * @param series The series to plot, each a name and its values in x order. Bind it with a path, or
 *   give it inline.
 * @param xLabels The x-axis labels, one per value position.
 * @param label What the chart shows, announced by screen readers.
 * @param onPointSelected Action executed when the user selects a point.
 * @param modifier Layout and styling modifiers to apply to the chart.
 */
@SduiExample(
    name = "line-chart-sales",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "sales"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "sales", "components": [
    {"id": "root", "component": "LineChart", "series": {"@path": "/sales/series"}, "xLabels": {"@path": "/sales/months"}, "label": "Monthly sales by region", "modifier": [{"type": "fillMaxWidth"}, {"type": "size", "height": 220}], "onPointSelected": {"event": {"name": "point_selected"}}}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "sales", "path": "/sales", "value": {"months": ["Jan", "Feb", "Mar"], "series": [{"name": "North", "values": [12, 15, 11]}, {"name": "South", "values": [8, 9, 14]}]}}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.DISPLAY, "line_chart")
@Composable
fun LineChart(
    @SduiSchema(
        """{"anyOf":[{"type":"array","maxItems":12,"items":{"type":"object","properties":{"name":{"type":"string","description":"The series name shown in the legend."},"values":{"type":"array","maxItems":500,"description":"The values in x order.","items":{"type":"number"}}},"required":["name","values"],"additionalProperties":false}},{"${'$'}ref":"common_types.json#/${'$'}defs/DataBinding"}],"description":"The series to plot, each a name and its values in x order. Bind it with a path, or give it inline."}"""
    )
    series: JsonElement?,
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicStringList","description":"The x-axis labels, one per value position."}"""
    )
    xLabels: JsonElement?,
    label: String,
    @SduiDefault("{}") @SduiUserGesture onPointSelected: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val parsed = parseSeries(resolveChartValue(series))
    ReportCut("LineChart", "series", parsed.seriesCount, MAX_SERIES)
    ReportCut("LineChart", "points", parsed.longestValueCount, MAX_POINTS)
    SeriesChart(
        parsed.series,
        resolveChartValue(xLabels),
        label,
        bars = false,
        stacked = false,
        onSelect = onPointSelected,
        modifier = modifier,
    )
}

/**
 * Draws one or more series of numbers as grouped vertical bars over shared category labels.
 *
 * @param series The series to draw, each a name and its values in category order. Bind it with a
 *   path, or give it inline.
 * @param categories The category labels, one per bar group.
 * @param label What the chart shows, announced by screen readers.
 * @param stacked Whether the series stack in one bar per category instead of standing side by side.
 * @param onBarSelected Action executed when the user selects a bar.
 * @param modifier Layout and styling modifiers to apply to the chart.
 */
@SduiExample(
    name = "bar-chart-visits",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "visits"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "visits", "components": [
    {"id": "root", "component": "BarChart", "series": {"@path": "/visits/series"}, "categories": {"@path": "/visits/days"}, "label": "Visits per day", "modifier": [{"type": "fillMaxWidth"}, {"type": "size", "height": 200}]}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "visits", "path": "/visits", "value": {"days": ["Mon", "Tue", "Wed"], "series": [{"name": "Web", "values": [120, 98, 143]}]}}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.DISPLAY, "bar_chart")
@Composable
fun BarChart(
    @SduiSchema(
        """{"anyOf":[{"type":"array","maxItems":12,"items":{"type":"object","properties":{"name":{"type":"string","description":"The series name shown in the legend."},"values":{"type":"array","maxItems":500,"description":"The values in category order.","items":{"type":"number"}}},"required":["name","values"],"additionalProperties":false}},{"${'$'}ref":"common_types.json#/${'$'}defs/DataBinding"}],"description":"The series to draw, each a name and its values in category order. Bind it with a path, or give it inline."}"""
    )
    series: JsonElement?,
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicStringList","description":"The category labels, one per bar group."}"""
    )
    categories: JsonElement?,
    label: String,
    @SduiDefault("false") stacked: Boolean = false,
    @SduiDefault("{}") @SduiUserGesture onBarSelected: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val parsed = parseSeries(resolveChartValue(series))
    ReportCut("BarChart", "series", parsed.seriesCount, MAX_SERIES)
    ReportCut("BarChart", "points", parsed.longestValueCount, MAX_POINTS)
    SeriesChart(
        parsed.series,
        resolveChartValue(categories),
        label,
        bars = true,
        stacked = stacked,
        onSelect = onBarSelected,
        modifier = modifier,
    )
}

/**
 * Draws a small line of values with no axes, for a trend next to a number or in a list row.
 *
 * @param values The values in order. Bind it with a path, or give it inline.
 * @param label What the trend shows, announced by screen readers.
 * @param modifier Layout and styling modifiers to apply to the sparkline.
 */
@SduiExample(
    name = "sparkline-price",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "price"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "price", "components": [
    {"id": "root", "component": "Sparkline", "values": {"@path": "/price/week"}, "label": "Price over the last 7 days", "modifier": [{"type": "size", "width": 96, "height": 24}]}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "price", "path": "/price", "value": {"week": [101.2, 99.8, 102.5, 103.1, 102.9, 104.4, 105.0]}}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.DISPLAY, "sparkline")
@Composable
fun Sparkline(
    @SduiSchema(
        """{"anyOf":[{"type":"array","maxItems":500,"items":{"type":"number"}},{"${'$'}ref":"common_types.json#/${'$'}defs/DataBinding"}],"description":"The values in order. Bind it with a path, or give it inline."}"""
    )
    values: JsonElement?,
    label: String,
    modifier: Modifier = Modifier,
) {
    val (numbers, count) = parseValues(resolveChartValue(values))
    ReportCut("Sparkline", "values", count, MAX_POINTS)
    if (numbers.all { it == null }) {
        EmptyChart(label, modifier)
        return
    }
    val model = remember(numbers) { CartesianChartModel(lineModel(listOf(numbers))) }
    CartesianChartHost(
        rememberCartesianChart(rememberLineCartesianLayer()),
        model,
        modifier.semantics { contentDescription = label },
        rememberVicoScrollState(scrollEnabled = false),
    )
}

/**
 * The value [raw] holds after the surface resolved a `{"@path"}` binding or a call, or [raw] itself
 * where no surface renders it.
 */
@Composable
internal fun resolveChartValue(raw: JsonElement?): JsonElement? {
    val scope = LocalRenderScope.current
    return if (scope != null) scope.resolveValue(raw) else raw
}

/**
 * The legend's label: one line, with no margin or padding, so a legend of many names stays short
 * enough to leave room for the chart.
 */
@Composable
internal fun rememberLegendLabel(): TextComponent =
    rememberTextComponent(
        style = TextStyle(color = vicoTheme.textColor, fontSize = 11.sp),
        lineCount = 1,
    )

/** Draws nothing but keeps the size and the screen-reader [label] of a chart with no data. */
@Composable
internal fun EmptyChart(label: String, modifier: Modifier) {
    Box(modifier.semantics { contentDescription = label })
}

/**
 * Reports once per [count] that [chart] draws the first [max] of [count] [noun].
 *
 * [Invariant] The message names counts only, never the data.
 */
@Composable
internal fun ReportCut(chart: String, noun: String, count: Int, max: Int) {
    SideEffect(count) {
        if (count > max) {
            SduiDiagnostics.report("AnySDUI: $chart draws the first $max of $count $noun.")
        }
    }
}

/**
 * Selects on a tap, as Vico's toggle-on-tap controller does, and calls [onSelect] only when the tap
 * shows the marker.
 *
 * [Invariant] `lock` stays [CartesianMarkerController.Lock.X], so a data update neither replays the
 * last tap nor calls [onSelect]. [Anti-Pattern] Do not call [onSelect] from the marker visibility
 * listener: it runs in draw and after data updates.
 */
internal class SelectOnTapMarkerController(private val onSelect: () -> Unit) :
    CartesianMarkerController {
    private var lastTargets: List<CartesianMarker.Target>? = null

    override val acceptsLongPress: Boolean
        get() = false

    override fun shouldAcceptInteraction(
        interaction: Interaction,
        targets: List<CartesianMarker.Target>,
    ): Boolean = interaction is Interaction.Tap && targets.isNotEmpty()

    override fun shouldShowMarker(
        interaction: Interaction,
        targets: List<CartesianMarker.Target>,
    ): Boolean {
        val show = targets != lastTargets
        lastTargets = if (show) targets else null
        if (show) onSelect()
        return show
    }
}

private fun lineModel(series: List<List<Double?>>): LineCartesianLayerModel =
    LineCartesianLayerModel(
        series.map { values ->
            values.mapIndexedNotNull { x, y -> y?.let { LineCartesianLayerModel.Entry(x, it) } }
        }
    )

private fun columnModel(series: List<List<Double?>>): ColumnCartesianLayerModel =
    ColumnCartesianLayerModel(
        series.map { values ->
            values.mapIndexedNotNull { x, y -> y?.let { ColumnCartesianLayerModel.Entry(x, it) } }
        }
    )

private val AxisValueFormatter = CartesianValueFormatter { _, y, _ -> axisValueLabel(y) }

/**
 * The marker label for [targets]: the y value of each line point and column, in [axisValueLabel]
 * form, joined with ", ".
 *
 * [Invariant] Replaces Vico's default marker formatter, which trims zeros from `Double.toString`
 * and shows 10 as `1` and 0 as an empty label on Kotlin/JS.
 */
internal fun markerLabel(targets: List<CartesianMarker.Target>): CharSequence =
    targets
        .flatMap { target ->
            when (target) {
                is LineCartesianLayerMarkerTarget -> target.points.map { it.entry.y }
                is ColumnCartesianLayerMarkerTarget -> target.columns.map { it.entry.y }
                else -> emptyList()
            }
        }
        .joinToString(", ") { axisValueLabel(it) }

private val MarkerValueFormatter = DefaultCartesianMarker.ValueFormatter { _, targets ->
    markerLabel(targets)
}

/** One legend entry per name, coloured by position in [colors], which repeats past its end. */
internal fun legendItems(
    names: List<String>,
    colors: List<Color>,
    labelComponent: TextComponent,
): AdditionScope<LegendItem>.(ExtraStore) -> Unit = {
    names.forEachIndexed { k, name ->
        // A host theme with no colours gets one grey, not a division by zero.
        val color = if (colors.isEmpty()) Color.Gray else colors[k % colors.size]
        add(LegendItem(ShapeComponent(Fill(color)), labelComponent, name))
    }
}

@Composable
private fun SeriesChart(
    series: List<ChartSeries>,
    xLabels: JsonElement?,
    label: String,
    bars: Boolean,
    stacked: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier,
) {
    if (series.isEmpty()) {
        EmptyChart(label, modifier)
        return
    }
    val labels = parseLabels(xLabels, series.maxOf { it.values.size })
    val currentOnSelect by rememberUpdatedState(onSelect)
    val controller = remember { SelectOnTapMarkerController { currentOnSelect() } }
    val model =
        remember(series, bars) {
            val values = series.map { it.values }
            CartesianChartModel(if (bars) columnModel(values) else lineModel(values))
        }
    val colors =
        if (bars) vicoTheme.columnCartesianLayerColors else vicoTheme.lineCartesianLayerColors
    val labelComponent = rememberAxisLabelComponent()
    val legendLabel = rememberLegendLabel()
    val names = series.map { it.name }
    val legend =
        rememberHorizontalLegend<CartesianMeasuringContext, CartesianDrawingContext>(
            remember(names, colors, legendLabel) { legendItems(names, colors, legendLabel) },
            iconLabelSpacing = 4.dp,
            rowSpacing = 2.dp,
            columnSpacing = 8.dp,
        )
    val layer =
        if (bars) {
            val mergeMode =
                remember(stacked) {
                    { _: ExtraStore -> if (stacked) MergeMode.Stacked else MergeMode.Grouped() }
                }
            rememberColumnCartesianLayer(mergeMode = mergeMode)
        } else {
            rememberLineCartesianLayer()
        }
    val chart =
        rememberCartesianChart(
            layer,
            startAxis = VerticalAxis.rememberStart(valueFormatter = AxisValueFormatter),
            bottomAxis =
                HorizontalAxis.rememberBottom(
                    valueFormatter =
                        remember(labels) {
                            CartesianValueFormatter { _, x, _ -> axisLabel(labels, x) }
                        }
                ),
            marker =
                rememberDefaultCartesianMarker(
                    label = labelComponent,
                    valueFormatter = MarkerValueFormatter,
                ),
            legend = legend,
            markerController = controller,
        )
    CartesianChartHost(
        chart,
        model,
        modifier.semantics { contentDescription = label },
        rememberVicoScrollState(scrollEnabled = false),
    )
}

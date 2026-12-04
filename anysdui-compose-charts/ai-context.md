# Module Context: anysdui-compose-charts
Opt-in Vico charts catalog.

> Compiled automatically — do not edit. (SAKL-JSON schema v2 / AI-First Documentation spec v1.0)

## L1 — Symbol Index
fun dev.fediim.anysdui.compose.charts.BarChart — Draws one or more series of numbers as grouped vertical bars over shared category labels. (anysdui-compose-charts/src/commonMain/kotlin/dev/fediim/anysdui/compose/charts/CartesianCharts.kt:144-146)
object dev.fediim.anysdui.compose.charts.ComposeChartsCatalog — Catalog metadata for the opt-in charts catalog. (anysdui-compose-charts/src/commonMain/kotlin/dev/fediim/anysdui/compose/charts/CartesianCharts.kt:68)
fun dev.fediim.anysdui.compose.charts.LineChart — Plots one or more series of numbers as lines over shared x-axis labels. (anysdui-compose-charts/src/commonMain/kotlin/dev/fediim/anysdui/compose/charts/CartesianCharts.kt:93-95)
fun dev.fediim.anysdui.compose.charts.PieChart — Draws parts of a whole as slices of a circle, largest first. (anysdui-compose-charts/src/commonMain/kotlin/dev/fediim/anysdui/compose/charts/PieChart.kt:52-54)
fun dev.fediim.anysdui.compose.charts.Sparkline — Draws a small line of values with no axes, for a trend next to a number or in a list row. (anysdui-compose-charts/src/commonMain/kotlin/dev/fediim/anysdui/compose/charts/CartesianCharts.kt:192-194)

## L2 — Signatures & Contracts
```kotlin
package dev.fediim.anysdui.compose.charts

import androidx.compose.ui.Modifier
import kotlinx.serialization.json.JsonElement

/**
 * @param series The series to draw, each a name and its values in category order. Bind it with a
 *    path, or give it inline.
 *  @param categories The category labels, one per bar group.
 *  @param label What the chart shows, announced by screen readers.
 *  @param stacked Whether the series stack in one bar per category instead of standing side by side.
 *  @param onBarSelected Action executed when the user selects a bar.
 *  @param modifier Layout and styling modifiers to apply to the chart.
 */
fun BarChart(series: JsonElement?, categories: JsonElement?, label: String, stacked: Boolean, onBarSelected: Function0<Unit>, modifier: Modifier): Unit

/**
 * bounds agents must keep; the components cut larger data and report it rather than refuse it.
 */
// [Invariant] The `instructions` text, in this module's `catalog-instructions.md`, states the data
object ComposeChartsCatalog {
    // [Invariant] The `instructions` text, in this module's `catalog-instructions.md`, states the data
    constructor()
}

/**
 * @param series The series to plot, each a name and its values in x order. Bind it with a path, or
 *    give it inline.
 *  @param xLabels The x-axis labels, one per value position.
 *  @param label What the chart shows, announced by screen readers.
 *  @param onPointSelected Action executed when the user selects a point.
 *  @param modifier Layout and styling modifiers to apply to the chart.
 */
fun LineChart(series: JsonElement?, xLabels: JsonElement?, label: String, onPointSelected: Function0<Unit>, modifier: Modifier): Unit

/**
 * @param slices The slices, each a label and a non-negative value. Bind it with a path, or give it
 *    inline.
 *  @param label What the chart shows, announced by screen readers.
 *  @param donut Whether the chart leaves a hole in the middle.
 *  @param onSliceSelected Action executed when the user selects a slice.
 *  @param modifier Layout and styling modifiers to apply to the chart.
 */
fun PieChart(slices: JsonElement?, label: String, donut: Boolean, onSliceSelected: Function0<Unit>, modifier: Modifier): Unit

/**
 * @param values The values in order. Bind it with a path, or give it inline.
 *  @param label What the trend shows, announced by screen readers.
 *  @param modifier Layout and styling modifiers to apply to the sparkline.
 */
fun Sparkline(values: JsonElement?, label: String, modifier: Modifier): Unit

```

## L3 — Guardrails
None.

## L3 — Design Tokens
None.

## L3 — Recipes
None.

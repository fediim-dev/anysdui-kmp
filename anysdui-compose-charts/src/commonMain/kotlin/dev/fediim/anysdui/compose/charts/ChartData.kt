package dev.fediim.anysdui.compose.charts

import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.decimalOrNull
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Most series a LineChart or BarChart draws; the rest are cut with one diagnostic. */
internal const val MAX_SERIES: Int = 12

/** Most points a series, or Sparkline, draws. */
internal const val MAX_POINTS: Int = 500

/** Most slices a PieChart draws. */
internal const val MAX_SLICES: Int = 50

/** Most characters a series name, slice label or axis label keeps. */
internal const val MAX_LABEL_CHARS: Int = 64

/**
 * Largest absolute value a chart draws. [Invariant] Twelve stacked values stay at most 1.2e16, a
 * finite sum, and fifty pie slices stay at most 5e16, inside `Float`.
 */
internal const val MAX_ABS_VALUE: Double = 1e15

/**
 * One drawn series. [values] index is the x position; a null is a gap that keeps its x, and Vico
 * bridges it, so a gap never breaks the line.
 */
internal data class ChartSeries(val name: String, val values: List<Double?>)

/**
 * The series of a LineChart or BarChart.
 *
 * @property series Only the series with at least one value, from the first [MAX_SERIES] read.
 * @property seriesCount How many series the data holds, for the diagnostic.
 * @property longestValueCount The longest `values` array among the series read, for the diagnostic.
 */
internal data class ParsedSeries(
    val series: List<ChartSeries>,
    val seriesCount: Int,
    val longestValueCount: Int,
)

/** One drawn pie slice; [value] is above 0 and as a `Float` is above 0. */
internal data class ChartSlice(val label: String, val value: Double)

/**
 * Reads the series of [e], a JSON array of `{name, values}`; anything else gives no series.
 *
 * [Invariant] Reads at most [MAX_SERIES] series and [MAX_POINTS] values of each (`take` happens
 * before any walk), so the cost does not depend on the size of the data. A value that is not a
 * non-string primitive written as a finite JSON number of at most [MAX_ABS_VALUE] is a gap. A
 * non-object series, one without a `values` array and one with no value are dropped. Names are cut
 * to [MAX_LABEL_CHARS].
 */
internal fun parseSeries(e: JsonElement?): ParsedSeries {
    val array = e as? JsonArray ?: return ParsedSeries(emptyList(), 0, 0)
    var longest = 0
    val kept = mutableListOf<ChartSeries>()
    for (item in array.take(MAX_SERIES)) {
        val obj = item as? JsonObject ?: continue
        val values = obj["values"] as? JsonArray ?: continue
        longest = maxOf(longest, values.size)
        val numbers = values.take(MAX_POINTS).map(::numberOrNull)
        if (numbers.all { it == null }) continue
        val name = (obj["name"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
        kept += ChartSeries(name.take(MAX_LABEL_CHARS), numbers)
    }
    return ParsedSeries(kept, array.size, longest)
}

/**
 * Reads the slices of [e], a JSON array of `{label, value}`, and the count the data holds.
 *
 * [Invariant] Reads at most [MAX_SLICES] slices. A slice whose value is not a valid number, is
 * negative, is 0 or is 0 as a `Float` is dropped. The first [MAX_SLICES] in data order are kept,
 * then sorted largest first, equal values in data order. Labels are cut to [MAX_LABEL_CHARS].
 */
internal fun parseSlices(e: JsonElement?): Pair<List<ChartSlice>, Int> {
    val array = e as? JsonArray ?: return emptyList<ChartSlice>() to 0
    val slices =
        array.take(MAX_SLICES).mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val value = numberOrNull(obj["value"] ?: return@mapNotNull null)
            if (value == null || value <= 0.0 || value.toFloat() <= 0f) return@mapNotNull null
            val label = (obj["label"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
            ChartSlice(label.take(MAX_LABEL_CHARS), value)
        }
    return slices.sortedByDescending { it.value } to array.size
}

/**
 * Reads the values of a Sparkline as [parseSeries] reads one series, and the count the data holds.
 */
internal fun parseValues(e: JsonElement?): Pair<List<Double?>, Int> {
    val array = e as? JsonArray ?: return emptyList<Double?>() to 0
    return array.take(MAX_POINTS).map(::numberOrNull) to array.size
}

/**
 * Reads the axis labels of [e], a JSON array of strings, for [count] positions.
 *
 * [Invariant] Reads at most [count] entries. A null or non-primitive entry is an empty label, and
 * labels are cut to [MAX_LABEL_CHARS].
 */
internal fun parseLabels(e: JsonElement?, count: Int): List<String> {
    val array = e as? JsonArray ?: return emptyList()
    return array.take(count).map { item ->
        if (item is JsonPrimitive && item !is JsonNull) item.content.take(MAX_LABEL_CHARS) else ""
    }
}

/**
 * The text of the axis label at [x]: the label at that position, else the 1-based position.
 *
 * [Invariant] Never blank, because Vico's axis formatter throws on a blank result.
 */
internal fun axisLabel(labels: List<String>, x: Double): String {
    val index = x.roundToInt()
    return labels.getOrNull(index)?.takeIf { it.isNotBlank() } ?: (index + 1).toString()
}

/**
 * The text of the value-axis and marker label at [y]: [y] rounded to two decimals, without trailing
 * zeros, for example `0`, `10`, `1.5` and `-2.25`. From 1e13 up it is the rounded whole number with
 * no decimals, because the hundredths of such a value are noise beyond 2^53.
 *
 * [Invariant] Never blank, and built from integers, not from `Double.toString`, whose text differs
 * by platform (`0.0` is `"0"` on Kotlin/JS, and Vico's own trimming of it leaves a blank label,
 * which Vico's axis refuses). A value that rounds to 0, `-0.0` included, is `0`; a value beyond
 * 9e16 or not a number is cut to fit a `Long`.
 */
internal fun axisValueLabel(y: Double): String {
    if (y.isNaN()) return "0"
    val magnitude = abs(y).coerceAtMost(AXIS_LABEL_CEILING)
    if (magnitude >= AXIS_LABEL_WHOLE_FROM) {
        return (if (y < 0) "-" else "") + magnitude.roundToLong()
    }
    val hundredths = (magnitude * 100).roundToLong()
    val whole = hundredths / 100
    val fraction = hundredths % 100
    val sign = if (y < 0 && hundredths > 0) "-" else ""
    val decimals =
        when {
            fraction == 0L -> ""
            fraction % 10 == 0L -> ".${fraction / 10}"
            fraction < 10 -> ".0$fraction"
            else -> ".$fraction"
        }
    return "$sign$whole$decimals"
}

private const val AXIS_LABEL_WHOLE_FROM: Double = 1e13

private const val AXIS_LABEL_CEILING: Double = 9e16

/** Below this, a nonzero magnitude is read as 0.0 (subnormals can turn Vico's range into NaN). */
private const val MIN_NONZERO_ABS: Double = 1e-300

@OptIn(AnysduiInternalApi::class)
private fun numberOrNull(e: JsonElement): Double? =
    (e as? JsonPrimitive)
        ?.takeIf { !it.isString }
        ?.decimalOrNull()
        ?.takeIf { it.isFinite() && abs(it) <= MAX_ABS_VALUE }
        ?.let { if (abs(it) < MIN_NONZERO_ABS) 0.0 else it }

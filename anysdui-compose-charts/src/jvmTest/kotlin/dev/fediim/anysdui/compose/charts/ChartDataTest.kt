package dev.fediim.anysdui.compose.charts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonUnquotedLiteral
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** #1153: what the charts read from agent data stays bounded, and bad values never throw. */
class ChartDataTest {

    private fun number(v: Double): JsonPrimitive = JsonPrimitive(v)

    private fun seriesJson(name: String, values: List<JsonElement>): JsonObject = buildJsonObject {
        put("name", name)
        put("values", JsonArray(values))
    }

    private fun sliceJson(label: String, value: JsonElement): JsonObject = buildJsonObject {
        put("label", label)
        put("value", value)
    }

    private fun values(count: Int): List<JsonElement> = List(count) { number(it.toDouble()) }

    /** A list that counts every element it hands out. */
    private class CountingList(
        override val size: Int,
        private val make: (Int) -> JsonElement,
    ) : AbstractList<JsonElement>() {
        var reads = 0

        override fun get(index: Int): JsonElement {
            reads++
            return make(index)
        }
    }

    @Test
    fun twelveSeriesAreKeptAndThirteenAreCutToTwelve() {
        val twelve = parseSeries(JsonArray(List(12) { seriesJson("s$it", values(3)) }))
        assertEquals(12, twelve.series.size)
        assertEquals(12, twelve.seriesCount)

        val thirteen = parseSeries(JsonArray(List(13) { seriesJson("s$it", values(3)) }))
        assertEquals(12, thirteen.series.size)
        assertEquals(13, thirteen.seriesCount)
        assertEquals("s11", thirteen.series.last().name)
    }

    @Test
    fun fiveHundredPointsAreKeptAndFiveHundredOneAreCutToFiveHundred() {
        val at = parseSeries(JsonArray(listOf(seriesJson("a", values(500)))))
        assertEquals(500, at.series.single().values.size)
        assertEquals(500, at.longestValueCount)

        val over = parseSeries(JsonArray(listOf(seriesJson("a", values(501)))))
        assertEquals(500, over.series.single().values.size)
        assertEquals(501, over.longestValueCount)
    }

    @Test
    fun fiftySlicesAreKeptAndFiftyOneAreCutToFifty() {
        val (at, atCount) = parseSlices(JsonArray(List(50) { sliceJson("s$it", number(1.0 + it)) }))
        assertEquals(50, at.size)
        assertEquals(50, atCount)

        val (over, overCount) =
            parseSlices(JsonArray(List(51) { sliceJson("s$it", number(1.0 + it)) }))
        assertEquals(50, over.size)
        assertEquals(51, overCount)
        // The 51st, the largest, is cut before sorting: the largest kept is the 50th.
        assertEquals("s49", over.first().label)
    }

    @Test
    fun namesAndLabelsAreCutToSixtyFourCharacters() {
        val series = parseSeries(JsonArray(listOf(seriesJson("n".repeat(65), values(2)))))
        assertEquals(64, series.series.single().name.length)
        val exact = parseSeries(JsonArray(listOf(seriesJson("n".repeat(64), values(2)))))
        assertEquals(64, exact.series.single().name.length)

        val (slices, _) = parseSlices(JsonArray(listOf(sliceJson("l".repeat(65), number(1.0)))))
        assertEquals(64, slices.single().label.length)
        assertEquals(64, parseLabels(JsonArray(listOf(JsonPrimitive("x".repeat(65)))), 1)[0].length)
    }

    @Test
    fun valuesThatAreNoPlainNumberAreGapsThatKeepTheirPosition() {
        val input =
            listOf(
                JsonPrimitive(1.0),
                JsonPrimitive("2"),
                JsonUnquotedLiteral("NaN"),
                JsonUnquotedLiteral("8f"),
                JsonUnquotedLiteral("0x10"),
                JsonUnquotedLiteral("1e999"),
                JsonPrimitive(1e15 + 1),
                JsonPrimitive(1e15),
                JsonPrimitive(1.5),
                JsonNull,
                JsonPrimitive(true),
            )
        val parsed = parseSeries(JsonArray(listOf(seriesJson("a", input))))
        assertEquals(
            listOf(1.0, null, null, null, null, null, null, 1e15, 1.5, null, null),
            parsed.series.single().values,
        )
        assertEquals(
            listOf(1.0, null, 3.0),
            parseValues(Json.parseToJsonElement("""[1,"x",3]""")).first,
        )
    }

    @Test
    fun seriesWithNoValueAreDropped() {
        val parsed =
            parseSeries(
                JsonArray(
                    listOf(
                        seriesJson("empty", emptyList()),
                        seriesJson("gaps", listOf(JsonPrimitive("a"), JsonUnquotedLiteral("NaN"))),
                        JsonPrimitive("not an object"),
                        buildJsonObject { put("name", "no values") },
                        seriesJson("kept", values(2)),
                    )
                )
            )
        assertEquals(listOf("kept"), parsed.series.map { it.name })
        assertEquals(5, parsed.seriesCount)

        assertTrue(parseSeries(null).series.isEmpty())
        assertTrue(parseSeries(JsonPrimitive("x")).series.isEmpty())
    }

    @Test
    fun slicesThatAreNegativeZeroOrInvalidAreDropped() {
        val (kept, count) =
            parseSlices(
                JsonArray(
                    listOf(
                        sliceJson("neg", number(-1.0)),
                        sliceJson("zero", number(0.0)),
                        sliceJson("nan", JsonUnquotedLiteral("NaN")),
                        sliceJson("huge", number(1e15 + 1)),
                        sliceJson("tiny", JsonUnquotedLiteral("1e-50")),
                        sliceJson("text", JsonPrimitive("5")),
                        JsonPrimitive("not an object"),
                        sliceJson("ok", number(2.0)),
                    )
                )
            )
        assertEquals(listOf("ok"), kept.map { it.label })
        assertEquals(8, count)
    }

    @Test
    fun slicesAreSortedLargestFirstAndEqualOnesKeepTheirOrder() {
        val (kept, _) =
            parseSlices(
                JsonArray(
                    listOf(
                        sliceJson("a", number(1.0)),
                        sliceJson("b", number(3.0)),
                        sliceJson("c", number(1.0)),
                        sliceJson("d", number(3.0)),
                    )
                )
            )
        assertEquals(listOf("b", "d", "a", "c"), kept.map { it.label })
    }

    @Test
    fun aSeriesOfMillionValuesIsReadOnlyUpToFiveHundred() {
        val values = CountingList(1_000_000) { number(it.toDouble()) }
        val series = buildJsonObject {
            put("name", "a")
            put("values", JsonArray(values))
        }
        val parsed = parseSeries(JsonArray(listOf(series)))
        assertTrue(values.reads <= MAX_POINTS, "reads: ${values.reads}")
        assertEquals(1_000_000, parsed.longestValueCount)
        assertEquals(500, parsed.series.single().values.size)
    }

    @Test
    fun aMillionSeriesAreReadOnlyUpToTwelve() {
        val outer = CountingList(1_000_000) { seriesJson("s$it", values(2)) }
        val parsed = parseSeries(JsonArray(outer))
        assertTrue(outer.reads <= MAX_SERIES, "reads: ${outer.reads}")
        assertEquals(12, parsed.series.size)
        assertEquals(1_000_000, parsed.seriesCount)
    }

    @Test
    fun aMillionSlicesAreReadOnlyUpToFifty() {
        val outer = CountingList(1_000_000) { sliceJson("s$it", number(1.0)) }
        val (kept, count) = parseSlices(JsonArray(outer))
        assertTrue(outer.reads <= MAX_SLICES, "reads: ${outer.reads}")
        assertEquals(50, kept.size)
        assertEquals(1_000_000, count)
    }

    @Test
    fun aMillionSparklineValuesAreReadOnlyUpToFiveHundred() {
        val values = CountingList(1_000_000) { number(it.toDouble()) }
        val (kept, count) = parseValues(JsonArray(values))
        assertTrue(values.reads <= MAX_POINTS, "reads: ${values.reads}")
        assertEquals(500, kept.size)
        assertEquals(1_000_000, count)
    }

    @Test
    fun labelsAreReadOnlyUpToTheValueCount() {
        val labels = CountingList(100_000) { JsonPrimitive("l$it") }
        val parsed = parseLabels(JsonArray(labels), 7)
        assertTrue(labels.reads <= 7, "reads: ${labels.reads}")
        assertEquals(7, parsed.size)
        assertEquals(emptyList(), parseLabels(null, 7))
        assertEquals(listOf("", "a"), parseLabels(Json.parseToJsonElement("""[null,"a",{}]"""), 2))
    }

    @Test
    fun theAxisLabelIsNeverBlank() {
        assertEquals("1", axisLabel(emptyList(), 0.0))
        assertEquals("2", axisLabel(listOf("", " "), 1.0))
        assertEquals("8", axisLabel(listOf("", " "), 7.0))
        assertEquals("Feb", axisLabel(listOf("Jan", "Feb"), 1.0))
        assertNull(axisLabel(listOf("Jan"), 0.0).takeIf { it.isBlank() })
    }

    @Test
    fun theValueAxisLabelIsNeverBlankAndDoesNotUseDoubleToString() {
        val expected =
            listOf(
                0.0 to "0",
                -0.0 to "0",
                10.0 to "10",
                1.5 to "1.5",
                -2.25 to "-2.25",
                0.05 to "0.05",
                1e15 to "1000000000000000",
                1e-300 to "0",
                1.2e16 to "12000000000000000",
                -1e-300 to "0",
                Double.NaN to "0",
                999999999999999.9 to "1000000000000000",
                -1e13 to "-10000000000000",
                9.99999999999e12 to "9999999999990",
            )
        for ((value, text) in expected) {
            assertEquals(text, axisValueLabel(value), "for $value")
            assertTrue(axisValueLabel(value).isNotBlank())
        }
        assertTrue(axisValueLabel(Double.POSITIVE_INFINITY).isNotBlank())
        assertTrue(axisValueLabel(Double.NEGATIVE_INFINITY).startsWith("-"))
    }

    @Test
    fun aSubnormalValueIsReadAsZeroAndASmallNormalOneIsKept() {
        val parsed =
            parseSeries(
                JsonArray(
                    listOf(
                        seriesJson(
                            "a",
                            listOf(
                                JsonUnquotedLiteral("5e-324"),
                                JsonUnquotedLiteral("-5e-324"),
                                JsonUnquotedLiteral("1e-300"),
                                JsonPrimitive(1.0),
                            ),
                        )
                    )
                )
            )
        assertEquals(listOf(0.0, 0.0, 1e-300, 1.0), parsed.series.single().values)
    }
}

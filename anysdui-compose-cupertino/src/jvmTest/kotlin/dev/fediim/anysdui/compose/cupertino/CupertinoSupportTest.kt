package dev.fediim.anysdui.compose.cupertino

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** #1154: what the Cupertino components read from agent data stays bounded and never throws. */
class CupertinoSupportTest {

    private fun option(label: String, value: String): JsonObject = buildJsonObject {
        put("label", label)
        put("value", value)
    }

    private fun options(count: Int): JsonArray = JsonArray(List(count) { option("L$it", "v$it") })

    private val noResolve: (JsonElement?) -> JsonElement? = { it }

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

    // --- segments ------------------------------------------------------------------------------

    @Test
    fun sixSegmentsAreKeptAndSevenAreCutToSix() {
        assertEquals(6, segmentsOf(options(6), noResolve).size)
        val seven = segmentsOf(options(7), noResolve)
        assertEquals(6, seven.size)
        assertEquals("v5", seven.last().value)
    }

    @Test
    fun aMillionOptionsAreReadOnlyUpToSix() {
        val counting = CountingList(1_000_000) { option("L$it", "v$it") }
        val segments = segmentsOf(JsonArray(counting), noResolve)
        assertTrue(counting.reads <= MAX_SEGMENTS, "reads: ${counting.reads}")
        assertEquals(6, segments.size)
        println("T1 read count: ${counting.reads} of 1000000 options")
    }

    @Test
    fun labelsOfSixtyFourCharactersStayAndSixtyFiveAreCut() {
        val at = segmentsOf(JsonArray(listOf(option("a".repeat(64), "x"))), noResolve)
        assertEquals(64, at.single().label.length)
        val over = segmentsOf(JsonArray(listOf(option("a".repeat(65), "x"))), noResolve)
        assertEquals(64, over.single().label.length)
    }

    @Test
    fun aBlankLabelBecomesTheValueCutTheSameWay() {
        val blank = segmentsOf(JsonArray(listOf(option("  ", "day"))), noResolve)
        assertEquals("day", blank.single().label)
        val long = segmentsOf(JsonArray(listOf(option("", "v".repeat(100)))), noResolve)
        assertEquals(64, long.single().label.length)
        assertEquals(100, long.single().value.length)
        val missing =
            segmentsOf(JsonArray(listOf(buildJsonObject { put("value", "day") })), noResolve)
        assertEquals("day", missing.single().label)
    }

    @Test
    fun optionsWithoutAStringValueAreSkipped() {
        val array =
            JsonArray(
                listOf(
                    JsonPrimitive("not an object"),
                    buildJsonObject {
                        put("label", "n")
                        put("value", 3)
                    },
                    buildJsonObject { put("label", "missing") },
                    option("Kept", "k"),
                )
            )
        assertEquals(listOf(Segment("Kept", "k")), segmentsOf(array, noResolve))
    }

    @Test
    fun aBoundLabelIsResolved() {
        val bound = buildJsonObject {
            put("label", buildJsonObject { put("@path", "/l") })
            put("value", "v")
        }
        val resolved =
            segmentsOf(JsonArray(listOf(bound))) { e ->
                if (e is JsonObject && "@path" in e) JsonPrimitive("Resolved") else e
            }
        assertEquals("Resolved", resolved.single().label)
    }

    // --- slider range --------------------------------------------------------------------------

    @Test
    fun aDrawableRangeKeepsItsValue() {
        val range = sliderRange(40.0, 0.0, 100.0)
        assertEquals(SliderRange(0.0, 100.0, 40.0, corrected = false), range)
    }

    @Test
    fun aMissingNanOrInfiniteValueIsTheLowEnd() {
        for (value in
            listOf(null, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertEquals(0.0, sliderRange(value, 0.0, 100.0).value, "value $value")
        }
    }

    @Test
    fun anOutOfRangeValueIsClamped() {
        assertEquals(100.0, sliderRange(1e9, 0.0, 100.0).value)
        assertEquals(0.0, sliderRange(-5.0, 0.0, 100.0).value)
    }

    @Test
    fun anUndrawableRangeBecomesZeroToOneWithoutThrowing() {
        val inf = Double.POSITIVE_INFINITY
        for ((min, max) in
            listOf(
                5.0 to 5.0,
                10.0 to 0.0,
                0.0 to inf,
                -inf to 0.0,
                0.0 to Double.NaN,
                -1e308 to 1e308,
                0.0 to 4e38,
            )) {
            val range = sliderRange(0.5, min, max)
            assertTrue(range.corrected, "($min, $max) is drawable")
            assertEquals(0.0, range.low)
            assertEquals(1.0, range.high)
            assertEquals(0.5, range.value)
        }
    }

    @Test
    fun aRangeAtTheFloatLimitsIsDrawable() {
        val range = sliderRange(0.0, -3e38, 3e38)
        assertFalse(range.corrected)
        assertEquals(-3e38, range.low)
        assertEquals(3e38, range.high)
    }

    // --- value at x ----------------------------------------------------------------------------

    private val volume = SliderRange(0.0, 100.0, 40.0, corrected = false)

    @Test
    fun noWidthOrNoPositionMapsToNoValue() {
        assertNull(sliderValueAt(10f, 0f, volume))
        assertNull(sliderValueAt(10f, -5f, volume))
        assertNull(sliderValueAt(Float.NaN, 100f, volume))
        assertNull(sliderValueAt(Float.POSITIVE_INFINITY, 100f, volume))
        assertNull(sliderValueAt(10f, Float.NaN, volume))
    }

    @Test
    fun aPositionIsClampedToTheTrack() {
        assertEquals(0.0, sliderValueAt(-20f, 200f, volume))
        assertEquals(100.0, sliderValueAt(250f, 200f, volume))
        assertEquals(50.0, sliderValueAt(100f, 200f, volume))
    }

    @Test
    fun theHighEndIsExactForAnUnevenRange() {
        val range = SliderRange(-0.1, 0.3, 0.0, corrected = false)
        assertEquals(0.3, sliderValueAt(999f, 100f, range))
        assertEquals(-0.1, sliderValueAt(0f, 100f, range))
    }

    // --- #1471: the colour table ----------------------------------------------------------------

    private data class Row(
        val role: CupertinoColor,
        val token: String?,
        val light: Long,
        val dark: Long,
    )

    @Test
    fun everyColourRolePinsItsTokenAndBothModes() {
        val rows =
            listOf(
                Row(CupertinoColor.Tint, "primary", 0xFF007AFF, 0xFF0A84FF),
                Row(CupertinoColor.OnTint, "onPrimary", 0xFFFFFFFF, 0xFFFFFFFF),
                Row(CupertinoColor.Success, "success", 0xFF34C759, 0xFF30D158),
                Row(CupertinoColor.Destructive, "error", 0xFFFF3B30, 0xFFFF453A),
                Row(CupertinoColor.OnDestructive, "onError", 0xFFFFFFFF, 0xFFFFFFFF),
                Row(CupertinoColor.Label, "onSurface", 0xFF000000, 0xFFFFFFFF),
                Row(CupertinoColor.SecondaryLabel, "onSurfaceVariant", 0xFF8E8E93, 0xFFEBEBF5),
                Row(CupertinoColor.Track, "surfaceVariant", 0xFFE9E9EA, 0xFF3A3A3C),
                Row(CupertinoColor.Separator, "outlineVariant", 0xFFC6C6C8, 0xFF38383A),
                Row(CupertinoColor.AlertSurface, "surface", 0xFFFFFFFF, 0xFF2C2C2E),
                Row(CupertinoColor.SegmentPill, "surface", 0xFFFFFFFF, 0xFF636366),
                Row(CupertinoColor.BarSurface, "surface", 0xFFF2F2F7, 0xFF1C1C1E),
                Row(CupertinoColor.PageBackground, "background", 0xFFFFFFFF, 0xFF000000),
                Row(CupertinoColor.Thumb, null, 0xFFFFFFFF, 0xFFFFFFFF),
                Row(CupertinoColor.Scrim, "scrim", 0xFF000000, 0xFF000000),
            )
        assertEquals(rows.size + 1, CupertinoColor.entries.size)
        for (row in rows) {
            assertEquals(row.token, row.role.token, row.role.name)
            assertEquals(
                androidx.compose.ui.graphics.Color(row.light),
                row.role.light,
                row.role.name,
            )
            assertEquals(androidx.compose.ui.graphics.Color(row.dark), row.role.dark, row.role.name)
        }
        val shadow = CupertinoColor.ThumbShadow
        assertNull(shadow.token)
        assertEquals(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.15f), shadow.light)
        assertEquals(shadow.light, shadow.dark)
    }
}

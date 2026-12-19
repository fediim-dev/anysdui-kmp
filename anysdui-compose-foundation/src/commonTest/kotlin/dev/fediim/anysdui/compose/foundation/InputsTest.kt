package dev.fediim.anysdui.compose.foundation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #341: what each basic-catalog input decides — where it writes, the JSON type, and how it reads
 * untrusted values.
 */
class InputsTest {

    // #577: an input binds through RenderScope.bindValue, and commonTest cannot construct a scope.
    // The typed write
    // is pinned by ChildSlotTest.writeScopedWritesWhereTheScopeReads in anysdui-runtime, the paths
    // that store nothing
    // (root, `/`, `@index`) by BindingIsolationTest.aTwoWayUpdateOnTheRootOrIndexStoresNothing
    // there, the wiring by
    // BasicFixtureRenderTest.aBasicRowInputReadsAndWritesItsOwnItem in shared, and the read-only
    // state of a value
    // that is no path by InputReadOnlyTest in this module's jvmTest.

    /**
     * A `CheckBox.value` that resolves to a ValidationResult reads its `valid`; a `valid` that is
     * not a JSON boolean is unchecked.
     *
     * A2UI v1.0 `a2ui_protocol.md` §Renderer-side logic & validation › Component Validation & Check
     * Rules › `DynamicBoolean` and `CheckRule` Coercion, rule 1 (ba4c47ba)
     */
    @Test
    fun aValidationResultIsCheckedByItsValid() {
        assertTrue(checkedOf(buildJsonObject { put("valid", true) }))
        assertFalse(checkedOf(buildJsonObject { put("valid", false) }))
        assertFalse(checkedOf(buildJsonObject { put("valid", "true") }))
        assertTrue(checkedOf(JsonPrimitive(true)))
        assertFalse(checkedOf(JsonPrimitive(false)))
    }

    @Test
    fun valuesAreDecodedLeniently() {
        assertEquals("", textOf(null))
        assertEquals("", textOf(JsonNull))
        assertEquals("a", textOf(JsonPrimitive("a")))
        assertEquals("7", textOf(JsonPrimitive(7)))
        assertEquals("", textOf(JsonArray(emptyList())))

        for (checked in listOf(JsonPrimitive(true), JsonPrimitive("true"), JsonPrimitive(1))) {
            assertTrue(checkedOf(checked), "$checked")
        }
        for (unchecked in
            listOf(
                null,
                JsonNull,
                JsonPrimitive(false),
                JsonPrimitive("FALSE"),
                JsonPrimitive("hello"),
                JsonPrimitive(0),
                buildJsonObject {},
            )) {
            assertFalse(checkedOf(unchecked), "$unchecked")
        }

        assertEquals(2.5f, numberOf(JsonPrimitive(2.5)))
        for (notANumber in
            listOf(
                null,
                JsonNull,
                JsonPrimitive("2.5"),
                JsonPrimitive(true),
                JsonPrimitive(Double.NaN),
                JsonPrimitive(Double.POSITIVE_INFINITY),
            )) {
            assertNull(numberOf(notANumber), "$notANumber")
        }

        assertEquals(
            listOf("a", "b"),
            selectedChoices(
                buildJsonArray {
                    add(JsonPrimitive("a"))
                    add(JsonPrimitive(3))
                    add(JsonPrimitive("b"))
                }
            ),
        )
        assertEquals(listOf("solo"), selectedChoices(JsonPrimitive("solo")))
        assertEquals(emptyList(), selectedChoices(JsonPrimitive("")))
        assertEquals(emptyList(), selectedChoices(null))
    }

    @Test
    fun aSliderRangeIsMadeDrawable() {
        assertEquals(SliderSpec(3f, 0f, 10f, 0, corrected = false), sliderSpec(3f, 0f, 10f, null))
        assertEquals(0f, sliderSpec(null, 0f, 10f, null).value)
        assertEquals(2f, sliderSpec(Float.NaN, 2f, 10f, null).value)
        assertEquals(10f, sliderSpec(99f, 0f, 10f, null).value)
        for (badMax in listOf(Float.POSITIVE_INFINITY, Float.NaN, -5f, 0f)) {
            assertEquals(
                SliderSpec(0f, 0f, 1f, 0, corrected = true),
                sliderSpec(0f, 0f, badMax, null),
                "max=$badMax",
            )
        }
        assertEquals(
            SliderSpec(0f, 0f, 1f, 0, corrected = true),
            sliderSpec(0f, Float.NEGATIVE_INFINITY, 1f, null),
        )
        assertEquals(
            SliderSpec(0f, 0f, 1f, 0, corrected = true),
            sliderSpec(7f, 5f, 2f, null).copy(value = 0f),
            "an undrawable range is 0..1",
        )
        assertEquals(1f, sliderSpec(7f, 5f, 2f, null).value, "and the value is clamped into it")
    }

    /**
     * PR #540 reviews: numbers a schema allows that made the range empty, the stride zero, or the
     * width infinite.
     */
    /**
     * #1067: parsed at run time, because on Kotlin/JS `toFloat()` does not narrow and `1e39` stays
     * finite there.
     */
    @Test
    fun aNumberOutsideTheFloatRangeIsNotANumberOnAnyTarget() {
        val huge = "1e39".toDouble().toFloat()
        assertEquals(null, numberOf(kotlinx.serialization.json.Json.parseToJsonElement("1e39")))
        assertEquals(null, numberOf(kotlinx.serialization.json.Json.parseToJsonElement("-1e39")))
        assertEquals(2.5f, numberOf(kotlinx.serialization.json.Json.parseToJsonElement("2.5")))
        assertEquals(
            SliderSpec(0f, 0f, 1f, 0, corrected = true),
            sliderSpec(0f, 0f, huge, null),
            "max 1e39",
        )
        assertEquals(
            SliderSpec(0f, 0f, 1f, 0, corrected = true),
            sliderSpec(0f, -huge, 0f, null),
            "min -1e39",
        )
    }

    @Test
    fun aHostileSliderRangeNeverYieldsNaNOrThrows() {
        val hostile =
            listOf(
                Triple(1e30f, 0f, 2),
                Triple(16_777_216f, Float.NaN, 3),
                Triple(0f, Float.MIN_VALUE, 100),
                Triple(0f, 1e-40f, Int.MAX_VALUE),
                Triple(-3e38f, 3e38f, 1),
                Triple(-3e38f, 3e38f, null),
                Triple(1e9f, 0f, 1),
            )
        for ((min, max, steps) in hostile) {
            for (value in listOf(0f, 3e38f, -3e38f, Float.NaN, null)) {
                val spec = sliderSpec(value, min, max, steps)
                val where = "min=$min max=$max steps=$steps value=$value"
                assertTrue(spec.min < spec.max && (spec.max - spec.min).isFinite(), where)
                assertTrue(spec.value.isFinite() && spec.value in spec.min..spec.max, where)
                for (dragged in
                    listOf(
                        spec.min,
                        spec.max,
                        (spec.min + spec.max) / 2,
                        Float.NaN,
                        Float.POSITIVE_INFINITY,
                    )) {
                    assertTrue(
                        snapSlider(dragged, spec, steps) in spec.min..spec.max,
                        "$where dragged=$dragged",
                    )
                }
            }
        }
        assertTrue(sliderSpec(0f, 1e30f, 0f, 2).corrected)
        assertTrue(sliderSpec(0f, -3e38f, 3e38f, null).corrected, "a width a Float cannot hold")
        assertFalse(
            sliderSpec(0f, 0f, Float.MIN_VALUE, 100).corrected,
            "a tiny range is drawable; only snapping is skipped",
        )
    }

    @Test
    fun aSteppedSliderSnapsAndCapsItsTicks() {
        assertEquals(0f, sliderSpec(0.4f, 0f, 1f, 1).value)
        assertEquals(1f, sliderSpec(0.6f, 0f, 1f, 1).value)
        val quarters = sliderSpec(0.3f, 0f, 1f, 4)
        assertEquals(0.25f, quarters.value)
        assertEquals(3, quarters.ticks)
        assertEquals(0.75f, snapSlider(0.8f, quarters, 4))
        assertEquals(1f, snapSlider(7f, quarters, 4))
        assertEquals(0, sliderSpec(0f, 0f, 1f, 1_000_000).ticks)
        assertEquals(0, sliderSpec(0f, 0f, 1f, 0).ticks)
        assertEquals(0.5f, sliderSpec(0.5f, 0f, 1f, -3).value)
    }

    @Test
    fun aChoiceReplacesOrTogglesTheSelection() {
        assertEquals(listOf("b"), toggleChoice(listOf("a"), "b", ChoiceVariant.MutuallyExclusive))
        assertEquals(listOf("a"), toggleChoice(listOf("a"), "a", ChoiceVariant.MutuallyExclusive))
        assertEquals(
            listOf("a", "b"),
            toggleChoice(listOf("a"), "b", ChoiceVariant.MultipleSelection),
        )
        assertEquals(
            listOf("b"),
            toggleChoice(listOf("a", "b"), "a", ChoiceVariant.MultipleSelection),
        )
        assertEquals(
            listOf("b"),
            toggleChoice(listOf("a", "b", "a"), "a", ChoiceVariant.MultipleSelection),
            "every duplicate is removed",
        )
    }

    @Test
    fun theFilterMatchesLabelsIgnoringCase() {
        val options = listOf("Free plan" to "free", "Team" to "team")
        assertEquals(options, filterChoices(options, "  "))
        assertEquals(listOf("Free plan" to "free"), filterChoices(options, "PLAN"))
        assertEquals(emptyList(), filterChoices(options, "team-plus"))
    }

    @Test
    fun civilDatesRoundTrip() {
        assertEquals(0L, epochDayOf(1970, 1, 1))
        assertEquals(-1L, epochDayOf(1969, 12, 31))
        assertEquals(11_016L, epochDayOf(2000, 2, 29))
        for (date in
            listOf(
                Triple(1970, 1, 1),
                Triple(2000, 2, 29),
                Triple(1900, 3, 1),
                Triple(2100, 12, 31),
                Triple(1969, 12, 31),
                Triple(2026, 10, 5),
            )) {
            assertEquals(date, civilDate(epochDayOf(date.first, date.second, date.third)))
        }
    }

    @Test
    fun pickerMillisAndBoundsMapToDays() {
        assertEquals(0L, epochDayOfMillis(0))
        assertEquals(0L, epochDayOfMillis(MILLIS_PER_DAY - 1))
        assertEquals(1L, epochDayOfMillis(MILLIS_PER_DAY))
        assertEquals(-1L, epochDayOfMillis(-1), "a millisecond before 1970 is the day before")
        assertTrue(isSelectableDay(5, null, null))
        assertTrue(isSelectableDay(5, 5, 5))
        assertFalse(isSelectableDay(4, 5, null))
        assertFalse(isSelectableDay(6, null, 5))
    }

    @Test
    fun isoTextParses() {
        val day = epochDayOf(2026, 10, 5)
        assertEquals(DateTimeParts(day), parseIsoDateTime("2026-10-05"))
        assertEquals(DateTimeParts(minuteOfDay = 545), parseIsoDateTime("09:05"))
        assertEquals(DateTimeParts(minuteOfDay = 545), parseIsoDateTime("09:05:30.250"))
        assertEquals(DateTimeParts(day, 545), parseIsoDateTime("2026-10-05T09:05:00Z"))
        assertEquals(DateTimeParts(day, 545), parseIsoDateTime("2026-10-05T09:05:00+02:00"))
        assertEquals(DateTimeParts(epochDayOf(2024, 2, 29)), parseIsoDateTime("2024-02-29"))
    }

    @Test
    fun impossibleOrMalformedIsoTextIsRejected() {
        val rejected =
            listOf(
                "",
                "garbage",
                "2023-02-29",
                "1900-02-29",
                "2026-13-01",
                "2026-00-10",
                "0000-01-01",
                "2026-10-32",
                "24:00",
                "23:60",
                "23:59:60",
                "09:05:",
                "09:05:30.",
                "2026-10-05T",
                "2026-10-05t09:05",
                "2026-10-05 09:05",
                "12026-10-05",
                "2026-10-05T09:05:00+0200",
                "2026-1-5",
                "٢٠٢٦-١٠-٠٥",
                "2026-10-05T09:05:00Z" + " ".repeat(30),
            )
        for (text in rejected) assertNull(parseIsoDateTime(text), "'$text'")
        assertNull(parseIsoDateTime("1".repeat(MAX_DATE_TIME_CHARS + 1)))
    }

    @Test
    fun isoTextIsWrittenInThreeShapesAndReparses() {
        val day = epochDayOf(2026, 1, 9)
        val shapes =
            mapOf(
                DateTimeParts(day) to "2026-01-09",
                DateTimeParts(minuteOfDay = 65) to "01:05:00",
                DateTimeParts(day, 65) to "2026-01-09T01:05:00",
            )
        for ((parts, text) in shapes) {
            assertEquals(text, formatIsoDateTime(parts))
            assertEquals(parts, parseIsoDateTime(text))
        }
    }

    /**
     * #1075: an unquoted token that is no JSON number is no number on any target; before, `+2` and
     * `.5` were read on all three.
     */
    @Test
    fun anUnquotedTokenThatIsNoJsonNumberIsNoNumber() {
        fun token(text: String) =
            (kotlinx.serialization.json.Json.parseToJsonElement("[$text]")
                as kotlinx.serialization.json.JsonArray)[0]
        assertEquals(100f, numberOf(token("1e2")))
        for (text in listOf("+2", ".5", "2.", "02", "2f", "0x2", "NaN", "Infinity")) assertNull(
            numberOf(token(text)),
            text,
        )
    }
}

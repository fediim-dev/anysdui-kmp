package dev.fediim.anysdui.validation

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * FN-02 goldens for en-US, de-DE, pl and ar on the JVM path (java.text + the bundled plural
 * table).
 *
 * Every golden was observed on JBR 21.0.9 (the JDK's bundled CLDR locale data) and cross-checked
 * against CLDR; non-ASCII characters are written as escapes (NBSP is `\u00A0`). A different JDK
 * major may change them. Two JDK-versus-CLDR divergences are pinned deliberately and documented in
 * docs/reference/a2ui-conformance.md: Polish groups four-digit numbers ("1 234"; CLDR's minimum
 * grouping digits of 2 gives "1234"), and halves that are inexact in binary round by their binary
 * value (1.005 → "1.00").
 */
class LocaleFormattersTest {

    private val diagnostics = mutableListOf<String>()
    private lateinit var previousHandler: (String) -> Unit

    @BeforeTest
    fun captureDiagnostics() {
        previousHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics += it }
    }

    @AfterTest
    fun restoreDiagnostics() {
        SduiDiagnostics.handler = previousHandler
    }

    private fun number(value: Double, decimals: Int?, tag: String, grouping: Boolean = true) =
        LocaleFormatters.number(value, decimals, grouping, tag)

    private fun currency(
        value: Double,
        code: String,
        tag: String,
        decimals: Int? = null,
        grouping: Boolean = true,
    ) = LocaleFormatters.currency(value, code, decimals, grouping, tag)

    private fun date(value: String, pattern: String, tag: String) =
        LocaleFormatters.date(value, pattern, tag)

    @Test
    fun testNumberGoldens() {
        assertEquals("1,234,567.891", number(1234567.891, null, "en-US"))
        assertEquals("1.234.567,891", number(1234567.891, null, "de-DE"))
        assertEquals("1\u00A0234\u00A0567,891", number(1234567.891, null, "pl"))
        assertEquals(
            "\u0661\u066C\u0662\u0663\u0664\u066C\u0665\u0666\u0667\u066B\u0668\u0669\u0661",
            number(1234567.891, null, "ar"),
        )

        assertEquals("1,234.50", number(1234.5, 2, "en-US"))
        assertEquals("1.234,50", number(1234.5, 2, "de-DE"))
        assertEquals("1234567.891", number(1234567.891, null, "en-US", grouping = false))
        assertEquals("1234567,891", number(1234567.891, null, "de-DE", grouping = false))
        // JDK divergence from CLDR (minimum grouping digits), documented.
        assertEquals("1\u00A0234", number(1234.0, null, "pl"))
    }

    @Test
    fun testNumberRoundsHalfAwayFromZero() {
        assertEquals("0.13", number(0.125, 2, "en-US"))
        assertEquals("3", number(2.5, 0, "en-US"))
        assertEquals("-3", number(-2.5, 0, "en-US"))
        assertEquals("\u061C-\u0663", number(-2.5, 0, "ar"))
        // JDK divergence: 1.005 is 1.00499999… in binary, so it rounds down (ICU and Intl give
        // "1.01").
        assertEquals("1.00", number(1.005, 2, "en-US"))
    }

    @Test
    fun testNegativeZeroHasNoSign() {
        assertEquals("0.00", number(-0.001, 2, "en-US"))
        assertEquals("0,00", number(-0.001, 2, "de-DE"))
        assertEquals("\u0660\u066B\u0660\u0660", number(-0.001, 2, "ar"))
        assertEquals("0", number(-0.0, 0, "en-US"))
    }

    @Test
    fun testLargeNumberFormats() {
        assertEquals("100,000,000,000,000,000,000", number(1e20, 0, "en-US"))
        assertTrue(diagnostics.isEmpty(), "unexpected diagnostics: $diagnostics")
    }

    @Test
    fun testCurrencyGoldens() {
        assertEquals("$1,234.50", currency(1234.5, "USD", "en-US"))
        assertEquals("1.234,50\u00A0$", currency(1234.5, "USD", "de-DE"))
        assertEquals("1\u00A0234,50\u00A0USD", currency(1234.5, "USD", "pl"))
        assertEquals(
            "\u200F\u0661\u066C\u0662\u0663\u0664\u066B\u0665\u0660\u00A0US$",
            currency(1234.5, "USD", "ar"),
        )

        assertEquals("\u20AC1,234.50", currency(1234.5, "EUR", "en-US"))
        assertEquals("1.234,50\u00A0\u20AC", currency(1234.5, "EUR", "de-DE"))
        assertEquals("1\u00A0234,50\u00A0z\u0142", currency(1234.5, "PLN", "pl"))
        // No decimals argument: the ISO 4217 minor units (JPY has none).
        assertEquals("\u00A51,235", currency(1234.5, "JPY", "en-US"))

        assertEquals("$1,235", currency(1234.5, "USD", "en-US", decimals = 0))
        assertEquals("$1234.50", currency(1234.5, "USD", "en-US", grouping = false))
        assertEquals("-$1,234.50", currency(-1234.5, "USD", "en-US"))
        assertEquals("$1,234.50", currency(1234.5, "usd", "en-US"))
        assertTrue(diagnostics.isEmpty(), "unexpected diagnostics: $diagnostics")
    }

    @Test
    fun testCurrencyCodeValidation() {
        assertNull(currency(1234.5, "US", "en-US"))
        assertNull(currency(1234.5, "U\$D", "en-US"))
        assertEquals(2, diagnostics.size)
        assertTrue(diagnostics.all { "ISO 4217" in it })
        diagnostics.clear()

        // Well-formed but unknown to the JDK: shown as a code, with one diagnostic that does not
        // echo it.
        assertEquals("XYZ\u00A01,234.50", currency(1234.5, "XYZ", "en-US"))
        assertEquals(1, diagnostics.size)
        assertTrue("XYZ" !in diagnostics.single())
    }

    @Test
    fun testDateUpstreamExamples() {
        val value = "2026-01-16T14:30:00Z"
        assertEquals("Jan 16, 2026", date(value, "MMM dd, yyyy", "en-US"))
        assertEquals("14:30", date(value, "HH:mm", "en-US"))
        assertEquals("2:30 PM", date(value, "h:mm a", "en-US"))
        assertEquals("Friday, 16 January", date(value, "EEEE, d MMMM", "en-US"))
    }

    @Test
    fun testDateLocaleGoldens() {
        val value = "2026-01-16T14:30:00Z"
        assertEquals("Freitag, 16 Januar", date(value, "EEEE, d MMMM", "de-DE"))
        assertEquals("Jan. 16, 2026", date(value, "MMM dd, yyyy", "de-DE"))
        assertEquals("2:30 PM", date(value, "h:mm a", "de-DE"))
        // Polish uses the genitive (format-context) month name after a day.
        assertEquals("pi\u0105tek, 16 stycznia", date(value, "EEEE, d MMMM", "pl"))
        assertEquals("sty 16, 2026", date(value, "MMM dd, yyyy", "pl"))
        assertEquals(
            "\u0627\u0644\u062C\u0645\u0639\u0629, 16 \u064A\u0646\u0627\u064A\u0631",
            date(value, "EEEE, d MMMM", "ar"),
        )
        assertEquals("\u064A\u0646\u0627\u064A\u0631 16, 2026", date(value, "MMM dd, yyyy", "ar"))
        assertEquals("2:30 \u0645", date(value, "h:mm a", "ar"))

        val september = "2026-09-04T14:30:05Z"
        assertEquals("Fri, 4 Sep 26 14:30:05", date(september, "E, d MMM yy HH:mm:ss", "en-US"))
        assertEquals("Fr., 4 Sept. 26 14:30:05", date(september, "E, d MMM yy HH:mm:ss", "de-DE"))
        assertEquals("pt., 4 wrz 26 14:30:05", date(september, "E, d MMM yy HH:mm:ss", "pl"))
    }

    @Test
    fun testDateFieldTokens() {
        val value = "2026-01-05T00:05:00Z"
        assertEquals("1/5/26", date(value, "M/d/yy", "en-US"))
        assertEquals("12:05:00 AM", date(value, "hh:mm:ss a", "en-US"))
        assertEquals("Day 5", date(value, "'Day' d", "en-US"))
        assertEquals("'", date(value, "''", "en-US"))
        assertEquals("12 o'clock AM", date(value, "h 'o''clock' a", "en-US"))
        assertEquals("it's 5", date(value, "'it''s' d", "en-US"))
        // An unterminated quote runs to the end of the pattern.
        assertEquals("open d", date(value, "'open d", "en-US"))
        assertEquals("Monday", date(value, "EEEE", "en-US"))
        assertEquals("2026-09-04", date("2026-09-04", "yyyy-MM-dd", "en-US"))
        assertEquals("2024-02-29", date("2024-02-29T23:59:59+00:00", "yyyy-MM-dd", "en-US"))
        assertEquals("2026-08-26T12:00:00.000Z", date("2026-08-26T12:00:00Z", "ISO", "en-US"))
        assertEquals("2026-08-26T12:00:00.123Z", date("2026-08-26 12:00:00.1234", "ISO", "en-US"))
    }

    @Test
    fun testDateRejects() {
        val value = "2026-01-16T14:30:00Z"
        assertNull(date(value, "Q", "en-US"))
        assertTrue("not supported" in diagnostics.last())
        assertNull(date(value, "EEE", "en-US"))
        assertNull(date(value, "d".repeat(LocaleFormatters.MAX_DATE_PATTERN_LENGTH + 1), "en-US"))
        // A date that is written as one and does not exist is empty text, not null.
        assertEquals("", date("2026-02-30", "yyyy", "en-US"))
        assertEquals("", date("2026-13-01", "yyyy", "en-US"))
        assertEquals("2026", date("2026-09-04T12:00:00+02:00", "yyyy", "en-US"))
        assertEquals(5, diagnostics.size)
    }

    @Test
    fun testDateKeepsTheWrittenWallClockAndIsoIsTheUtcInstant() {
        val value = "2026-09-04T23:30:00-05:00"
        assertEquals("2026-09-04 23:30", date(value, "yyyy-MM-dd HH:mm", "en-US"))
        assertEquals(
            "2026-09-04 23:30",
            date("2026-09-04T23:30:00+05:30", "yyyy-MM-dd HH:mm", "en-US"),
        )
        assertEquals(
            "2026-09-04 23:30",
            date("2026-09-04T23:30:00+0530", "yyyy-MM-dd HH:mm", "en-US"),
        )
        assertEquals("2026-09-04 23:30", date("2026-09-04T23:30:00", "yyyy-MM-dd HH:mm", "en-US"))
        assertEquals("Friday", date(value, "EEEE", "en-US"))
        assertEquals("2026-09-05T04:30:00.000Z", date(value, "ISO", "en-US"))
        assertEquals(
            "2025-12-31T15:00:00.000Z",
            date("2026-01-01T05:00:00+14:00", "ISO", "en-US"),
        )
    }

    @Test
    fun testDateRefusesAnOffsetOutOfRangeAndAYearOutOfRange() {
        assertEquals("", date("2026-01-01T05:00:00+24:00", "yyyy", "en-US"))
        assertEquals("", date("2026-01-01T05:00:00+05:60", "yyyy", "en-US"))
        assertEquals("", date("0000-01-01T00:00:00+01:00", "ISO", "en-US"))
    }

    @Test
    fun testDateLooksUpEachNameAtMostOncePerCall() {
        val calls = mutableListOf<String>()
        val counting =
            object : DateNameSource {
                override fun month(month: Int, wide: Boolean) =
                    "M".also { calls += if (wide) "MMMM" else "MMM" }

                override fun weekday(isoDayOfWeek: Int, wide: Boolean) =
                    "W".also { calls += if (wide) "EEEE" else "E" }

                override fun dayPeriod(pm: Boolean) = "P".also { calls += "a" }
            }
        val pattern = "MMM MMMM E EEEE a ".repeat(14)
        assertTrue(pattern.length <= LocaleFormatters.MAX_DATE_PATTERN_LENGTH)
        val formatted = LocaleFormatters.date("2026-01-16T14:30:00Z", pattern, "en-US", counting)
        assertEquals("M M W W P ".repeat(14), formatted)
        assertEquals(listOf("MMM", "MMMM", "E", "EEEE", "a"), calls)
    }

    @Test
    fun testPluralGoldens() {
        fun categories(tag: String, vararg values: Double) = values.map {
            CldrPlurals.category(it, tag)
        }

        assertEquals(
            listOf("other", "one", "other", "other", "one"),
            categories("en-US", 0.0, 1.0, 1.5, 2.0, -1.0),
        )
        assertEquals(
            listOf("other", "one", "other", "other", "one"),
            categories("de-DE", 0.0, 1.0, 1.5, 2.0, -1.0),
        )
        assertEquals(
            listOf(
                "many",
                "one",
                "few",
                "few",
                "many",
                "many",
                "many",
                "many",
                "few",
                "few",
                "many",
                "other",
            ),
            categories("pl", 0.0, 1.0, 2.0, 4.0, 5.0, 12.0, 14.0, 21.0, 22.0, 102.0, 112.0, 1.5),
        )
        assertEquals(
            listOf(
                "zero",
                "zero",
                "one",
                "two",
                "few",
                "few",
                "many",
                "many",
                "other",
                "other",
                "few",
                "many",
                "other",
            ),
            categories(
                "ar",
                0.0,
                -0.0,
                1.0,
                2.0,
                3.0,
                10.0,
                11.0,
                99.0,
                100.0,
                101.0,
                103.0,
                111.0,
                1.5,
            ),
        )
        assertEquals(listOf("one", "other"), categories("ja", 1.0, 2.0))
        assertEquals(listOf("few", "few"), categories("pl_PL", 2.0) + categories("pl-PL@x", 3.0))
        // The JVM has no plural API, so the public entry point uses the same table.
        assertEquals("many", LocaleFormatters.pluralCategory(5.0, "pl"))
    }

    @Test
    fun testPluralizeThroughEvaluator() {
        fun pluralize(tag: String, value: Int, vararg forms: Pair<String, String>): JsonElement {
            val call = buildJsonObject {
                put("@call", "pluralize")
                put(
                    "args",
                    buildJsonObject {
                        put("value", value)
                        forms.forEach { (category, text) -> put(category, text) }
                    },
                )
            }
            return ExpressionEvaluator.evaluate(
                call,
                EvalContext(
                    resolvePath = { JsonNull },
                    functions = ExpressionFunctions.forLocale(tag),
                ),
            )
        }
        val polish =
            arrayOf("one" to "plik", "few" to "pliki", "many" to "plik\u00F3w", "other" to "pliku")
        assertEquals(JsonPrimitive("plik\u00F3w"), pluralize("pl", 5, *polish))
        assertEquals(JsonPrimitive("pliki"), pluralize("pl", 22, *polish))
        assertEquals(
            JsonPrimitive("pliku"),
            pluralize("pl", 5, "one" to "plik", "other" to "pliku"),
        )
        // An explicit `zero` beats the locale's category even where it has none (D27).
        assertEquals(
            JsonPrimitive("none"),
            pluralize("en-US", 0, "zero" to "none", "one" to "item", "other" to "items"),
        )
        assertEquals(
            JsonPrimitive("items"),
            pluralize("en-US", 0, "one" to "item", "other" to "items"),
        )
    }

    @Test
    fun testDefaultUsesDeviceLocale() {
        // Proves the jvmTest locale pin in anysdui-validation/build.gradle.kts.
        assertEquals("en-US", platformDefaultLocaleTag())
        val call = buildJsonObject {
            put("@call", "formatNumber")
            put(
                "args",
                buildJsonObject {
                    put("value", 1234.5)
                    put("decimals", 2)
                },
            )
        }
        assertEquals(
            JsonPrimitive("1,234.50"),
            ExpressionEvaluator.evaluate(call, EvalContext(resolvePath = { JsonNull })),
        )
    }
}

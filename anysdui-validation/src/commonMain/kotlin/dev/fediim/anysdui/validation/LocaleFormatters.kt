package dev.fediim.anysdui.validation

import kotlin.math.abs
import kotlin.math.floor

// Platform formatting hooks for the locale-aware basic-catalog functions (FN-02, RD-4). Each actual
// returns null when the platform cannot format the input; callers turn that into a diagnostic and a
// null
// value. Locale tags are BCP 47 (or a platform locale identifier such as `pl_PL`).

/**
 * The device's formatting locale, read on every call so a locale change applies to the next render.
 * iOS returns an NSLocale identifier (`en_US`); JS and Wasm fall back to `en-US` where Intl is
 * unavailable.
 */
internal expect fun platformDefaultLocaleTag(): String

/** Formats [value] with the locale's decimal pattern, half away from zero, or null on failure. */
internal expect fun platformFormatNumber(
    value: Double,
    minFractionDigits: Int,
    maxFractionDigits: Int,
    grouping: Boolean,
    localeTag: String,
): String?

/**
 * Formats [value] as [currencyCode] (validated `^[A-Z]{3}$`) in the locale's currency pattern, or
 * null when the platform does not know the code. [fractionDigits] -1 means the currency's ISO 4217
 * minor units.
 */
internal expect fun platformFormatCurrency(
    value: Double,
    currencyCode: String,
    fractionDigits: Int,
    grouping: Boolean,
    localeTag: String,
): String?

/** Month name in the TR35 format context ([month] 1–12): abbreviated, or [wide]. */
internal expect fun platformMonthName(month: Int, wide: Boolean, localeTag: String): String?

/** Weekday name for ISO [isoDayOfWeek] (1 = Monday … 7 = Sunday): abbreviated, or [wide]. */
internal expect fun platformWeekdayName(
    isoDayOfWeek: Int,
    wide: Boolean,
    localeTag: String,
): String?

internal expect fun platformDayPeriod(pm: Boolean, localeTag: String): String?

/**
 * CLDR plural category of [value], or null when the platform has no plural API (use [CldrPlurals]).
 */
internal expect fun platformPluralCategory(value: Double, localeTag: String): String?

/** Most number and currency formatters a platform actual keeps per thread. */
internal const val MAX_CACHED_FORMATTERS = 64

/**
 * Most month, weekday and AM/PM names a platform actual keeps per thread; one locale has at
 * most 40.
 */
internal const val MAX_CACHED_NAMES = 256

/**
 * Least-recently-used cache of platform formatters (or of the names they produce) behind the
 * platform actuals.
 *
 * [Invariant] Holds at most [maxEntries] values; storing one more drops the least recently used.
 * [Invariant] Not thread-safe: an instance belongs to one thread. The JVM, Android and iOS actuals
 * keep one per thread, because `DecimalFormat` and `NSNumberFormatter` must not be shared between
 * threads either.
 */
internal class FormatterCache<V : Any>(private val maxEntries: Int) {
    private val entries = LinkedHashMap<String, V>()

    /**
     * How many values [getOrCreate] has had to create; a repeated key adds nothing while it stays
     * cached.
     */
    var creations: Int = 0
        private set

    val size: Int
        get() = entries.size

    /**
     * The value cached for [key], else the result of [create], which is cached unless it is null (a
     * platform failure is retried on the next call). [create] must not use this cache.
     */
    fun getOrCreate(key: String, create: () -> V?): V? {
        // Common LinkedHashMap keeps insertion order only, so a hit is re-inserted to become the
        // newest.
        val cached = entries.remove(key)
        val value = cached ?: create() ?: return null
        if (cached == null) {
            creations++
            if (entries.size >= maxEntries) entries.remove(entries.keys.first())
        }
        entries[key] = value
        return value
    }
}

/**
 * Where [LocaleFormatters.date] gets month, weekday and AM/PM names; tests substitute a counting
 * source.
 */
internal interface DateNameSource {
    fun month(month: Int, wide: Boolean): String?

    fun weekday(isoDayOfWeek: Int, wide: Boolean): String?

    fun dayPeriod(pm: Boolean): String?
}

/** Names from the platform formatters for [localeTag]. */
internal class PlatformDateNames(private val localeTag: String) : DateNameSource {
    override fun month(month: Int, wide: Boolean): String? =
        platformMonthName(month, wide, localeTag)

    override fun weekday(isoDayOfWeek: Int, wide: Boolean): String? =
        platformWeekdayName(isoDayOfWeek, wide, localeTag)

    override fun dayPeriod(pm: Boolean): String? = platformDayPeriod(pm, localeTag)
}

/**
 * Locale-aware formatting behind `formatNumber`, `formatCurrency`, `formatDate` and `pluralize`.
 *
 * [Invariant] On failure a function returns null with a diagnostic instead of throwing. A
 * diagnostic never contains a formatted value; an unsupported formatDate token is echoed sanitized,
 * at most 8 characters. [Invariant] Dates are ISO-8601 (`Z`, an offset `±hh:mm` or `±hhmm` with
 * hours 0..23 and minutes 0..59, date-only, or a date-time without an offset, which is read as
 * UTC); the tokens show the date and time as written, in the written offset, and only the `ISO`
 * format converts to the UTC instant. Numeric date fields use ASCII digits on every platform, and
 * only month, weekday and AM/PM names come from the platform. [Invariant] A negative value that
 * rounds to zero is formatted without a sign.
 */
internal object LocaleFormatters {

    /** Longest `formatDate` pattern accepted; bounds platform calls per evaluation (C6). */
    const val MAX_DATE_PATTERN_LENGTH = 256

    private val CURRENCY_CODE = Regex("^[A-Z]{3}$")
    private val ISO_DATE =
        Regex(
            """^(\d{4})-(\d{2})-(\d{2})(?:[T ](\d{2}):(\d{2})(?::(\d{2})(?:\.(\d+))?)?)?(Z|([+-])(\d{2}):?(\d{2}))?$"""
        )

    /** The TR35 tokens upstream's `formatDate` description lists. */
    private val DATE_TOKENS =
        setOf(
            "yy",
            "yyyy",
            "M",
            "MM",
            "MMM",
            "MMMM",
            "d",
            "dd",
            "E",
            "EEEE",
            "h",
            "hh",
            "H",
            "HH",
            "mm",
            "ss",
            "a",
        )

    /**
     * [decimals] null keeps 0–3 fraction digits (the CLDR decimal pattern); otherwise exactly that
     * many, 0–10.
     */
    fun number(value: Double, decimals: Int?, grouping: Boolean, localeTag: String): String? {
        val (min, max) = if (decimals == null) 0 to 3 else decimals.coerceIn(0, 10).let { it to it }
        return platformCall {
            unsignedZero(value) { platformFormatNumber(it, min, max, grouping, localeTag) }
        } ?: unavailable("formatNumber")
    }

    /**
     * [decimals] null uses the currency's ISO 4217 minor units. [code] is matched
     * case-insensitively; a code the platform does not know is written as `CODE number` (no-break
     * space) with a diagnostic.
     */
    fun currency(
        value: Double,
        code: String,
        decimals: Int?,
        grouping: Boolean,
        localeTag: String,
    ): String? {
        val upper = code.uppercase()
        if (!CURRENCY_CODE.matches(upper)) {
            SduiDiagnostics.report(
                "AnySDUI: formatCurrency needs an ISO 4217 currency code; it evaluates to null."
            )
            return null
        }
        val digits = decimals?.coerceIn(0, 10) ?: -1
        val formatted = platformCall {
            unsignedZero(value) { platformFormatCurrency(it, upper, digits, grouping, localeTag) }
        }
        if (formatted != null) return formatted
        SduiDiagnostics.report(
            "AnySDUI: formatCurrency does not know this currency code on this platform; it is shown as a code."
        )
        val amount = number(value, decimals ?: 2, grouping, localeTag) ?: return null
        return "$upper\u00A0$amount"
    }

    /**
     * Formats an ISO-8601 value with upstream's TR35 tokens and `'quoted'` literals; the format
     * `ISO` gives its UTC instant as text `YYYY-MM-DDTHH:mm:ss.sssZ`.
     *
     * [Invariant] A value that is written as a date but does not exist (`2026-02-30`), has an
     * offset outside ±23:59, or whose UTC instant falls outside years 0000..9999 gives `""`; one
     * that is not ISO-8601 gives null.
     *
     * [Invariant] Each name token (`MMM`, `MMMM`, `E`, `EEEE`, `a`) is looked up through [names] at
     * most once per call, so a pattern makes at most five platform calls however often it repeats
     * them (C6).
     */
    fun date(
        value: String,
        format: String,
        localeTag: String,
        names: DateNameSource = PlatformDateNames(localeTag),
    ): String? {
        if (format.length > MAX_DATE_PATTERN_LENGTH) {
            SduiDiagnostics.report(
                "AnySDUI: formatDate pattern longer than $MAX_DATE_PATTERN_LENGTH characters; it evaluates to null."
            )
            return null
        }
        val date =
            parseIsoDate(value)
                ?: run {
                    // The value may be user data from the data model, so only its length is
                    // reported.
                    SduiDiagnostics.report(
                        "AnySDUI: formatDate cannot parse a value of ${value.length} characters as an ISO-8601 date."
                    )
                    // A date that is written as one but does not exist is empty text, not null.
                    return if (ISO_DATE.matches(value.trim())) "" else null
                }
        if (format == ISO_FORMAT) return isoText(date) ?: ""
        val resolvedNames = HashMap<String, String?>()
        val out = StringBuilder()
        var i = 0
        while (i < format.length) {
            val c = format[i]
            when {
                c == '\'' && i + 1 < format.length && format[i + 1] == '\'' -> {
                    out.append('\'')
                    i += 2
                }
                c == '\'' -> {
                    // A quoted literal runs to the next single quote; `''` inside it is an
                    // apostrophe (TR35).
                    i++
                    while (i < format.length) {
                        if (format[i] != '\'') {
                            out.append(format[i])
                            i++
                        } else if (i + 1 < format.length && format[i + 1] == '\'') {
                            out.append('\'')
                            i += 2
                        } else {
                            i++
                            break
                        }
                    }
                }
                c.isLetter() -> {
                    var end = i
                    while (end < format.length && format[end] == c) end++
                    val token = format.substring(i, end)
                    if (token !in DATE_TOKENS) {
                        SduiDiagnostics.report(
                            "AnySDUI: formatDate token '${ExpressionEvaluator.sanitize(token, 8)}' is not supported."
                        )
                        return null
                    }
                    val field =
                        dateField(token, date, resolvedNames, names)
                            ?: return unavailable("formatDate")
                    out.append(field)
                    i = end
                }
                else -> {
                    out.append(c)
                    i++
                }
            }
        }
        return out.toString()
    }

    /**
     * The CLDR plural category (`zero`, `one`, `two`, `few`, `many` or `other`) of [value] in
     * [localeTag].
     */
    fun pluralCategory(value: Double, localeTag: String): String =
        platformCall { platformPluralCategory(value, localeTag) }
            ?: CldrPlurals.category(value, localeTag)

    private const val ISO_FORMAT = "ISO"

    /** `YYYY-MM-DDTHH:mm:ss.sssZ`, the UTC instant of [d]; null when its year is not 0000..9999. */
    private fun isoText(d: IsoDate): String? {
        val seconds =
            epochDay(d.year, d.month, d.day) * 86400L + d.hour * 3600L + d.minute * 60L + d.second -
                d.offsetMinutes * 60L
        val (year, month, day) = civilFromEpochDay(seconds.floorDiv(86400L))
        if (year !in 0..9999) return null
        val secondOfDay = seconds.mod(86400L).toInt()
        return "${year.toString().padStart(4, '0')}-${month.toString().padStart(2, '0')}-" +
            "${day.toString().padStart(2, '0')}T" +
            "${(secondOfDay / 3600).toString().padStart(2, '0')}:" +
            "${(secondOfDay / 60 % 60).toString().padStart(2, '0')}:" +
            "${(secondOfDay % 60).toString().padStart(2, '0')}.${d.millis}Z"
    }

    /** Days since 1970-01-01 of a proleptic Gregorian date. */
    private fun epochDay(year: Int, month: Int, day: Int): Long {
        val y = if (month <= 2) year - 1 else year
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val mp = (month + 9) % 12
        val doy = (153 * mp + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era.toLong() * 146097 + doe - 719468
    }

    /** The proleptic Gregorian (year, month, day) of a day count since 1970-01-01. */
    private fun civilFromEpochDay(epochDay: Long): Triple<Int, Int, Int> {
        val z = epochDay + 719468
        val era = z.floorDiv(146097L)
        val doe = (z - era * 146097).toInt()
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val day = doy - (153 * mp + 2) / 5 + 1
        val month = if (mp < 10) mp + 3 else mp - 9
        val year = (yoe + era * 400).toInt() + if (month <= 2) 1 else 0
        return Triple(year, month, day)
    }

    private class IsoDate(
        val year: Int,
        val month: Int,
        val day: Int,
        val hour: Int,
        val minute: Int,
        val second: Int,
        /** The first three digits of the fraction of a second, padded to three. */
        val millis: String,
        /** The written offset from UTC in minutes; 0 for `Z` or none. */
        val offsetMinutes: Int,
    )

    private fun parseIsoDate(value: String): IsoDate? {
        val m = ISO_DATE.matchEntire(value.trim()) ?: return null
        val g = m.groupValues
        val date =
            IsoDate(
                year = g[1].toInt(),
                month = g[2].toInt(),
                day = g[3].toInt(),
                hour = g[4].ifEmpty { "0" }.toInt(),
                minute = g[5].ifEmpty { "0" }.toInt(),
                second = g[6].ifEmpty { "0" }.toInt(),
                millis = g[7].take(3).padEnd(3, '0'),
                offsetMinutes = offsetMinutes(g),
            )
        val valid =
            date.month in 1..12 &&
                date.day in 1..daysInMonth(date.year, date.month) &&
                date.hour in 0..23 &&
                date.minute in 0..59 &&
                date.second in 0..59 &&
                (g[8].isEmpty() ||
                    g[8] == "Z" ||
                    (g[10].toInt() in 0..23 && g[11].toInt() in 0..59))
        return date.takeIf { valid }
    }

    private fun offsetMinutes(g: List<String>): Int {
        if (g[9].isEmpty()) return 0
        val minutes = g[10].toInt() * 60 + g[11].toInt()
        return if (g[9] == "-") -minutes else minutes
    }

    private fun daysInMonth(year: Int, month: Int): Int =
        when (month) {
            2 -> if ((year % 4 == 0 && year % 100 != 0) || year % 400 == 0) 29 else 28
            4,
            6,
            9,
            11 -> 30
            else -> 31
        }

    /**
     * ISO weekday (1 = Monday … 7 = Sunday) of a proleptic Gregorian date, from its day count since
     * 1970-01-01.
     */
    private fun isoDayOfWeek(year: Int, month: Int, day: Int): Int {
        val epochDay = epochDay(year, month, day)
        // 1970-01-01 was a Thursday (ISO 4).
        return (((epochDay + 3) % 7 + 7) % 7 + 1).toInt()
    }

    private fun dateField(
        token: String,
        date: IsoDate,
        resolved: MutableMap<String, String?>,
        names: DateNameSource,
    ): String? =
        when (token) {
            "yy" -> (date.year % 100).toString().padStart(2, '0')
            "yyyy" -> date.year.toString().padStart(4, '0')
            "M" -> date.month.toString()
            "MM" -> date.month.toString().padStart(2, '0')
            "MMM",
            "MMMM" ->
                resolved.lookupOnce(token) {
                    platformCall { names.month(date.month, token == "MMMM") }
                }
            "d" -> date.day.toString()
            "dd" -> date.day.toString().padStart(2, '0')
            "E",
            "EEEE" ->
                resolved.lookupOnce(token) {
                    platformCall {
                        names.weekday(
                            isoDayOfWeek(date.year, date.month, date.day),
                            token == "EEEE",
                        )
                    }
                }
            "h" -> hour12(date.hour).toString()
            "hh" -> hour12(date.hour).toString().padStart(2, '0')
            "H" -> date.hour.toString()
            "HH" -> date.hour.toString().padStart(2, '0')
            "mm" -> date.minute.toString().padStart(2, '0')
            "ss" -> date.second.toString().padStart(2, '0')
            "a" -> resolved.lookupOnce(token) { platformCall { names.dayPeriod(date.hour >= 12) } }
            else -> null
        }

    private inline fun MutableMap<String, String?>.lookupOnce(
        token: String,
        lookup: () -> String?,
    ): String? {
        if (!containsKey(token)) put(token, lookup())
        return get(token)
    }

    private fun hour12(hour: Int): Int = (hour % 12).let { if (it == 0) 12 else it }

    /**
     * Formats [value]; when a negative value (or `-0.0`) renders with no non-zero digit, formats
     * `0.0` instead.
     */
    private inline fun unsignedZero(value: Double, format: (Double) -> String?): String? {
        val formatted = format(value) ?: return null
        val hasNonZeroDigit = formatted.any { (it.digitToIntOrNull() ?: 0) != 0 }
        val negative = value < 0 || 1.0 / value < 0
        return if (negative && !hasNonZeroDigit) format(0.0) else formatted
    }

    /** Reports that the platform returned no result for [function], and returns null. */
    private fun unavailable(function: String): String? {
        SduiDiagnostics.report(
            "AnySDUI: $function could not format this value on this platform; it evaluates to null."
        )
        return null
    }

    /**
     * Runs a platform call, turning a platform exception into null; the caller reports the null
     * once.
     */
    private inline fun platformCall(call: () -> String?): String? =
        try {
            call()
        } catch (e: Exception) {
            null
        }
}

/**
 * CLDR plural rules for `en`, `de`, `pl` and `ar` (CLDR `plurals.xml`), used on platforms without a
 * plural API (JVM, iOS) and as the fallback when a platform plural API fails. Any other language
 * uses the English rule.
 *
 * [Invariant] Operands come from the Double: an integral value has no visible fraction digits (`v =
 * 0`), so `1.0` is `one` in English, as Intl and ICU treat it.
 */
internal object CldrPlurals {

    fun category(value: Double, localeTag: String): String {
        val n = abs(value)
        val integral = n == floor(n)
        val i = floor(n)
        return when (language(localeTag)) {
            "pl" -> polish(i, integral)
            "ar" -> arabic(n, integral)
            else -> if (integral && i == 1.0) "one" else "other"
        }
    }

    private fun language(localeTag: String): String =
        localeTag.substringBefore('-').substringBefore('_').substringBefore('@').lowercase()

    private fun polish(i: Double, integral: Boolean): String {
        if (!integral) return "other"
        val mod10 = i % 10
        val mod100 = i % 100
        return when {
            i == 1.0 -> "one"
            mod10 in 2.0..4.0 && mod100 !in 12.0..14.0 -> "few"
            else -> "many"
        }
    }

    private fun arabic(n: Double, integral: Boolean): String {
        val mod100 = n % 100
        return when {
            n == 0.0 -> "zero"
            n == 1.0 -> "one"
            n == 2.0 -> "two"
            integral && mod100 in 3.0..10.0 -> "few"
            integral && mod100 in 11.0..99.0 -> "many"
            else -> "other"
        }
    }
}

@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package dev.fediim.anysdui.validation

// Wasm formatting hooks for FN-02: the same Intl logic as the JS actuals, as @JsFun externals
// taking only
// primitives and strings. Every body catches its own exception and returns null. Names come from
// formatToParts on fixed UTC reference dates in the Gregorian calendar (a device locale may carry
// another
// calendar, e.g. -u-ca-islamic): a month is read together with a day so Intl returns the TR35
// format form,
// and 2026-01-04 is a Sunday, so ISO weekday d maps to 2026-01-(4 + d % 7).

@JsFun(
    "() => { try { return Intl.DateTimeFormat().resolvedOptions().locale; } catch (e) { return null; } }"
)
private external fun intlDefaultLocale(): String?

@JsFun(
    """(minFractionDigits, maxFractionDigits, grouping, localeTag) => { try {
    return new Intl.NumberFormat(localeTag, { minimumFractionDigits: minFractionDigits,
        maximumFractionDigits: maxFractionDigits, useGrouping: grouping ? 'auto' : false,
        roundingMode: 'halfExpand' });
} catch (e) { return null; } }"""
)
private external fun intlNumberFormat(
    minFractionDigits: Int,
    maxFractionDigits: Int,
    grouping: Boolean,
    localeTag: String,
): JsAny?

@JsFun(
    """(currencyCode, fractionDigits, grouping, localeTag) => { try {
    const options = { style: 'currency', currency: currencyCode, useGrouping: grouping ? 'auto' : false,
        roundingMode: 'halfExpand' };
    if (fractionDigits >= 0) { options.minimumFractionDigits = fractionDigits; options.maximumFractionDigits = fractionDigits; }
    return new Intl.NumberFormat(localeTag, options);
} catch (e) { return null; } }"""
)
private external fun intlCurrencyFormat(
    currencyCode: String,
    fractionDigits: Int,
    grouping: Boolean,
    localeTag: String,
): JsAny?

@JsFun("(format, value) => { try { return format.format(value); } catch (e) { return null; } }")
private external fun intlFormat(format: JsAny, value: Double): String?

@JsFun(
    """(month, wide, localeTag) => { try {
    const parts = new Intl.DateTimeFormat(localeTag, { timeZone: 'UTC', calendar: 'gregory', day: 'numeric', month: wide ? 'long' : 'short' })
        .formatToParts(new Date(Date.UTC(2026, month - 1, 15)));
    const part = parts.find((p) => p.type === 'month');
    return part ? part.value : null;
} catch (e) { return null; } }"""
)
private external fun intlMonthName(month: Int, wide: Boolean, localeTag: String): String?

@JsFun(
    """(isoDayOfWeek, wide, localeTag) => { try {
    const parts = new Intl.DateTimeFormat(localeTag, { timeZone: 'UTC', calendar: 'gregory', weekday: wide ? 'long' : 'short' })
        .formatToParts(new Date(Date.UTC(2026, 0, 4 + (isoDayOfWeek % 7))));
    const part = parts.find((p) => p.type === 'weekday');
    return part ? part.value : null;
} catch (e) { return null; } }"""
)
private external fun intlWeekdayName(isoDayOfWeek: Int, wide: Boolean, localeTag: String): String?

@JsFun(
    """(pm, localeTag) => { try {
    const parts = new Intl.DateTimeFormat(localeTag, { timeZone: 'UTC', calendar: 'gregory', hour: 'numeric', hour12: true })
        .formatToParts(new Date(Date.UTC(2026, 0, 1, pm ? 15 : 3)));
    const part = parts.find((p) => p.type === 'dayPeriod');
    return part ? part.value : null;
} catch (e) { return null; } }"""
)
private external fun intlDayPeriod(pm: Boolean, localeTag: String): String?

@JsFun(
    "(value, localeTag) => { try { return new Intl.PluralRules(localeTag).select(value); } catch (e) { return null; } }"
)
private external fun intlPluralCategory(value: Double, localeTag: String): String?

internal actual fun platformDefaultLocaleTag(): String = intlDefaultLocale() ?: "en-US"

// Caches (#417). Wasm in the browser is single-threaded, so one of each serves the module. The
// first holds
// Intl.NumberFormat objects.
private val numberFormatCache = FormatterCache<JsAny>(MAX_CACHED_FORMATTERS)
private val dateNameCache = FormatterCache<String>(MAX_CACHED_NAMES)

internal actual fun platformFormatNumber(
    value: Double,
    minFractionDigits: Int,
    maxFractionDigits: Int,
    grouping: Boolean,
    localeTag: String,
): String? =
    numberFormatCache
        .getOrCreate("n|$minFractionDigits|$maxFractionDigits|$grouping|$localeTag") {
            intlNumberFormat(minFractionDigits, maxFractionDigits, grouping, localeTag)
        }
        ?.let { intlFormat(it, value) }

internal actual fun platformFormatCurrency(
    value: Double,
    currencyCode: String,
    fractionDigits: Int,
    grouping: Boolean,
    localeTag: String,
): String? =
    numberFormatCache
        .getOrCreate("c|$currencyCode|$fractionDigits|$grouping|$localeTag") {
            intlCurrencyFormat(currencyCode, fractionDigits, grouping, localeTag)
        }
        ?.let { intlFormat(it, value) }

internal actual fun platformMonthName(month: Int, wide: Boolean, localeTag: String): String? =
    dateNameCache.getOrCreate("M|$month|$wide|$localeTag") { intlMonthName(month, wide, localeTag) }

internal actual fun platformWeekdayName(
    isoDayOfWeek: Int,
    wide: Boolean,
    localeTag: String,
): String? =
    dateNameCache.getOrCreate("E|$isoDayOfWeek|$wide|$localeTag") {
        intlWeekdayName(isoDayOfWeek, wide, localeTag)
    }

internal actual fun platformDayPeriod(pm: Boolean, localeTag: String): String? =
    dateNameCache.getOrCreate("a|$pm|$localeTag") { intlDayPeriod(pm, localeTag) }

internal actual fun platformPluralCategory(value: Double, localeTag: String): String? =
    intlPluralCategory(value, localeTag)

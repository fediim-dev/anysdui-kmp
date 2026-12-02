package dev.fediim.anysdui.validation

// JS formatting hooks for FN-02: Intl with the browser's CLDR data. Every js() body catches its own
// exception
// and returns null. Names come from formatToParts on fixed UTC reference dates in the Gregorian
// calendar (a
// device locale may carry another calendar, e.g. -u-ca-islamic): a month is read together with a
// day so Intl
// returns the TR35 format form (Polish "stycznia", not "styczeń"), and 2026-01-04 is a Sunday, so
// ISO weekday
// d maps to 2026-01-(4 + d % 7).

internal actual fun platformDefaultLocaleTag(): String =
    (js(
        "(function () { try { return Intl.DateTimeFormat().resolvedOptions().locale; } catch (e) { return null; } })()"
    )
        as String?) ?: "en-US"

// Caches (#417). JS is single-threaded, so one of each serves the module. The first holds
// Intl.NumberFormat objects.
private val numberFormatCache = FormatterCache<Any>(MAX_CACHED_FORMATTERS)
private val dateNameCache = FormatterCache<String>(MAX_CACHED_NAMES)

private fun newNumberFormat(
    minFractionDigits: Int,
    maxFractionDigits: Int,
    grouping: Boolean,
    localeTag: String,
): Any? =
    js(
        """(function () { try {
        return new Intl.NumberFormat(localeTag, { minimumFractionDigits: minFractionDigits,
            maximumFractionDigits: maxFractionDigits, useGrouping: grouping ? 'auto' : false,
            roundingMode: 'halfExpand' });
    } catch (e) { return null; } })()"""
    )

private fun newCurrencyFormat(
    currencyCode: String,
    fractionDigits: Int,
    grouping: Boolean,
    localeTag: String,
): Any? =
    js(
        """(function () { try {
        var options = { style: 'currency', currency: currencyCode, useGrouping: grouping ? 'auto' : false,
            roundingMode: 'halfExpand' };
        if (fractionDigits >= 0) { options.minimumFractionDigits = fractionDigits; options.maximumFractionDigits = fractionDigits; }
        return new Intl.NumberFormat(localeTag, options);
    } catch (e) { return null; } })()"""
    )

private fun formatWith(format: Any, value: Double): String? =
    js("(function () { try { return format.format(value); } catch (e) { return null; } })()")
        as String?

internal actual fun platformFormatNumber(
    value: Double,
    minFractionDigits: Int,
    maxFractionDigits: Int,
    grouping: Boolean,
    localeTag: String,
): String? =
    numberFormatCache
        .getOrCreate("n|$minFractionDigits|$maxFractionDigits|$grouping|$localeTag") {
            newNumberFormat(minFractionDigits, maxFractionDigits, grouping, localeTag)
        }
        ?.let { formatWith(it, value) }

internal actual fun platformFormatCurrency(
    value: Double,
    currencyCode: String,
    fractionDigits: Int,
    grouping: Boolean,
    localeTag: String,
): String? =
    numberFormatCache
        .getOrCreate("c|$currencyCode|$fractionDigits|$grouping|$localeTag") {
            newCurrencyFormat(currencyCode, fractionDigits, grouping, localeTag)
        }
        ?.let { formatWith(it, value) }

private fun intlMonthName(month: Int, wide: Boolean, localeTag: String): String? =
    js(
        """(function () { try {
        var parts = new Intl.DateTimeFormat(localeTag, { timeZone: 'UTC', calendar: 'gregory', day: 'numeric', month: wide ? 'long' : 'short' })
            .formatToParts(new Date(Date.UTC(2026, month - 1, 15)));
        for (var i = 0; i < parts.length; i++) { if (parts[i].type === 'month') return parts[i].value; }
        return null;
    } catch (e) { return null; } })()"""
    )
        as String?

private fun intlWeekdayName(isoDayOfWeek: Int, wide: Boolean, localeTag: String): String? =
    js(
        """(function () { try {
        var parts = new Intl.DateTimeFormat(localeTag, { timeZone: 'UTC', calendar: 'gregory', weekday: wide ? 'long' : 'short' })
            .formatToParts(new Date(Date.UTC(2026, 0, 4 + (isoDayOfWeek % 7))));
        for (var i = 0; i < parts.length; i++) { if (parts[i].type === 'weekday') return parts[i].value; }
        return null;
    } catch (e) { return null; } })()"""
    )
        as String?

private fun intlDayPeriod(pm: Boolean, localeTag: String): String? =
    js(
        """(function () { try {
        var parts = new Intl.DateTimeFormat(localeTag, { timeZone: 'UTC', calendar: 'gregory', hour: 'numeric', hour12: true })
            .formatToParts(new Date(Date.UTC(2026, 0, 1, pm ? 15 : 3)));
        for (var i = 0; i < parts.length; i++) { if (parts[i].type === 'dayPeriod') return parts[i].value; }
        return null;
    } catch (e) { return null; } })()"""
    )
        as String?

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
    js(
        "(function () { try { return new Intl.PluralRules(localeTag).select(value); } catch (e) { return null; } })()"
    )
        as String?

package dev.fediim.anysdui.validation

import kotlin.native.concurrent.ThreadLocal
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarIdentifierGregorian
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSNumber
import platform.Foundation.NSNumberFormatter
import platform.Foundation.NSNumberFormatterCurrencyStyle
import platform.Foundation.NSNumberFormatterDecimalStyle
import platform.Foundation.NSNumberFormatterRoundHalfUp
import platform.Foundation.currentLocale
import platform.Foundation.localeIdentifier

// iOS formatting hooks for FN-02: Foundation formatters with the OS's CLDR data. Kotlin cannot
// catch an
// NSException, so every input is validated in common code before it reaches Foundation (digits
// clamped,
// currency code `^[A-Z]{3}$`, month 1–12, ISO weekday 1–7). Foundation has no plural API outside
// .stringsdict, so plurals use the bundled CldrPlurals table.

internal actual fun platformDefaultLocaleTag(): String = NSLocale.currentLocale.localeIdentifier

// Per-thread caches (#417): an NSNumberFormatter must not be shared between threads.
@ThreadLocal
private val numberFormatterCache = FormatterCache<NSNumberFormatter>(MAX_CACHED_FORMATTERS)

@ThreadLocal private val dateNameCache = FormatterCache<String>(MAX_CACHED_NAMES)

private fun numberFormatter(style: ULong, grouping: Boolean, localeTag: String): NSNumberFormatter =
    NSNumberFormatter().apply {
        locale = NSLocale(localeIdentifier = localeTag)
        numberStyle = style
        usesGroupingSeparator = grouping
        roundingMode = NSNumberFormatterRoundHalfUp
    }

internal actual fun platformFormatNumber(
    value: Double,
    minFractionDigits: Int,
    maxFractionDigits: Int,
    grouping: Boolean,
    localeTag: String,
): String? =
    numberFormatterCache
        .getOrCreate("n|$minFractionDigits|$maxFractionDigits|$grouping|$localeTag") {
            numberFormatter(NSNumberFormatterDecimalStyle, grouping, localeTag).apply {
                minimumFractionDigits = minFractionDigits.toULong()
                maximumFractionDigits = maxFractionDigits.toULong()
            }
        }
        ?.stringFromNumber(NSNumber(double = value))

internal actual fun platformFormatCurrency(
    value: Double,
    currencyCode: String,
    fractionDigits: Int,
    grouping: Boolean,
    localeTag: String,
): String? =
    numberFormatterCache
        .getOrCreate("c|$currencyCode|$fractionDigits|$grouping|$localeTag") {
            numberFormatter(NSNumberFormatterCurrencyStyle, grouping, localeTag).apply {
                this.currencyCode = currencyCode
                if (fractionDigits >= 0) {
                    minimumFractionDigits = fractionDigits.toULong()
                    maximumFractionDigits = fractionDigits.toULong()
                }
            }
        }
        ?.stringFromNumber(NSNumber(double = value))

// Gregorian names even when the device locale carries another calendar (e.g. @calendar=islamic).
private fun dateSymbols(localeTag: String): NSDateFormatter =
    NSDateFormatter().apply {
        locale = NSLocale(localeIdentifier = localeTag)
        calendar = NSCalendar(calendarIdentifier = NSCalendarIdentifierGregorian)
    }

// NSDateFormatter symbol arrays are 0-based: months January = 0 (format context), weekdays Sunday =
// 0.
internal actual fun platformMonthName(month: Int, wide: Boolean, localeTag: String): String? =
    dateNameCache.getOrCreate("M|$month|$wide|$localeTag") {
        val symbols = dateSymbols(localeTag)
        (if (wide) symbols.monthSymbols else symbols.shortMonthSymbols).getOrNull(month - 1)
            as? String
    }

internal actual fun platformWeekdayName(
    isoDayOfWeek: Int,
    wide: Boolean,
    localeTag: String,
): String? =
    dateNameCache.getOrCreate("E|$isoDayOfWeek|$wide|$localeTag") {
        val symbols = dateSymbols(localeTag)
        (if (wide) symbols.weekdaySymbols else symbols.shortWeekdaySymbols).getOrNull(
            isoDayOfWeek % 7
        ) as? String
    }

internal actual fun platformDayPeriod(pm: Boolean, localeTag: String): String? =
    dateNameCache.getOrCreate("a|$pm|$localeTag") {
        val symbols = dateSymbols(localeTag)
        if (pm) symbols.PMSymbol else symbols.AMSymbol
    }

internal actual fun platformPluralCategory(value: Double, localeTag: String): String? = null

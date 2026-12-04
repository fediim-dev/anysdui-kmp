package dev.fediim.anysdui.validation

import android.icu.text.PluralRules
import android.icu.util.ULocale
import java.math.RoundingMode
import java.text.DateFormatSymbols
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

// Android formatting hooks for FN-02: java.text (kept from before minSdk 28, #147) and android.icu
// PluralRules for full CLDR plural coverage.

internal actual fun platformDefaultLocaleTag(): String =
    Locale.getDefault(Locale.Category.FORMAT).toLanguageTag()

private fun <V : Any> threadLocalCache(maxEntries: Int): ThreadLocal<FormatterCache<V>> =
    ThreadLocal.withInitial {
        FormatterCache(maxEntries)
    }

/**
 * This thread's configured number and currency formats: a `DecimalFormat` must not be shared
 * between threads.
 */
internal val numberFormatCache: ThreadLocal<FormatterCache<NumberFormat>> =
    threadLocalCache(MAX_CACHED_FORMATTERS)

/** This thread's looked-up month, weekday and AM/PM names. */
internal val dateNameCache: ThreadLocal<FormatterCache<String>> = threadLocalCache(MAX_CACHED_NAMES)

internal actual fun platformFormatNumber(
    value: Double,
    minFractionDigits: Int,
    maxFractionDigits: Int,
    grouping: Boolean,
    localeTag: String,
): String? =
    numberFormatCache
        .get()!!
        .getOrCreate("n|$minFractionDigits|$maxFractionDigits|$grouping|$localeTag") {
            NumberFormat.getNumberInstance(Locale.forLanguageTag(localeTag)).apply {
                minimumFractionDigits = minFractionDigits
                maximumFractionDigits = maxFractionDigits
                isGroupingUsed = grouping
                roundingMode = RoundingMode.HALF_UP
            }
        }
        ?.format(value)

internal actual fun platformFormatCurrency(
    value: Double,
    currencyCode: String,
    fractionDigits: Int,
    grouping: Boolean,
    localeTag: String,
): String? {
    val currency =
        try {
            Currency.getInstance(currencyCode)
        } catch (e: IllegalArgumentException) {
            return null
        }
    return numberFormatCache
        .get()!!
        .getOrCreate("c|$currencyCode|$fractionDigits|$grouping|$localeTag") {
            val digits =
                fractionDigits.takeIf { it >= 0 }
                    ?: currency.defaultFractionDigits.takeIf { it >= 0 }
                    ?: 2
            NumberFormat.getCurrencyInstance(Locale.forLanguageTag(localeTag)).apply {
                this.currency = currency
                minimumFractionDigits = digits
                maximumFractionDigits = digits
                isGroupingUsed = grouping
                roundingMode = RoundingMode.HALF_UP
            }
        }
        ?.format(value)
}

// DateFormatSymbols months are 0-based in the format context; weekdays are 1-based with Sunday = 1.
internal actual fun platformMonthName(month: Int, wide: Boolean, localeTag: String): String? =
    dateNameCache.get()!!.getOrCreate("M|$month|$wide|$localeTag") {
        val symbols = DateFormatSymbols.getInstance(Locale.forLanguageTag(localeTag))
        (if (wide) symbols.months else symbols.shortMonths).getOrNull(month - 1)?.takeIf {
            it.isNotEmpty()
        }
    }

internal actual fun platformWeekdayName(
    isoDayOfWeek: Int,
    wide: Boolean,
    localeTag: String,
): String? =
    dateNameCache.get()!!.getOrCreate("E|$isoDayOfWeek|$wide|$localeTag") {
        val symbols = DateFormatSymbols.getInstance(Locale.forLanguageTag(localeTag))
        (if (wide) symbols.weekdays else symbols.shortWeekdays)
            .getOrNull(isoDayOfWeek % 7 + 1)
            ?.takeIf { it.isNotEmpty() }
    }

internal actual fun platformDayPeriod(pm: Boolean, localeTag: String): String? =
    dateNameCache.get()!!.getOrCreate("a|$pm|$localeTag") {
        DateFormatSymbols.getInstance(Locale.forLanguageTag(localeTag))
            .amPmStrings
            .getOrNull(if (pm) 1 else 0)
    }

internal actual fun platformPluralCategory(value: Double, localeTag: String): String? =
    PluralRules.forLocale(ULocale.forLanguageTag(localeTag)).select(value)

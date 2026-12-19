package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.layout.Column as ComposeColumn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon as M3Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text as M3Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.fediim.anysdui.annotations.SduiCheckable
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiPreferred
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSchema
import dev.fediim.anysdui.annotations.SduiSemanticRole
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

// ISO 8601 text for DateTimeInput, without a date library: the pickers give a UTC-midnight day and
// a
// wall-clock hour and minute, so integer arithmetic on the proleptic Gregorian calendar is all it
// takes.

internal const val MILLIS_PER_DAY = 86_400_000L

/** Longest date-time text parsed; anything longer is not a date. */
internal const val MAX_DATE_TIME_CHARS = 40

/** A date as days since 1970-01-01, a time as minutes since midnight; either may be absent. */
internal data class DateTimeParts(val epochDay: Long? = null, val minuteOfDay: Int? = null)

private fun isLeapYear(year: Int): Boolean = year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)

private fun daysInMonth(year: Int, month: Int): Int =
    when (month) {
        2 -> if (isLeapYear(year)) 29 else 28
        4,
        6,
        9,
        11 -> 30
        else -> 31
    }

/** Days from 1970-01-01 to the given civil date (Howard Hinnant's `days_from_civil`). */
internal fun epochDayOf(year: Int, month: Int, day: Int): Long {
    val y = (if (month <= 2) year - 1 else year).toLong()
    val era = y.floorDiv(400L)
    val yearOfEra = y - era * 400
    val dayOfYear = (153 * (if (month > 2) month - 3 else month + 9) + 2) / 5 + day - 1
    val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
    return era * 146_097 + dayOfEra - 719_468
}

/** The (year, month, day) of a day count from 1970-01-01; the inverse of [epochDayOf]. */
internal fun civilDate(epochDay: Long): Triple<Int, Int, Int> {
    val z = epochDay + 719_468
    val era = z.floorDiv(146_097L)
    val dayOfEra = z - era * 146_097
    val yearOfEra = (dayOfEra - dayOfEra / 1_460 + dayOfEra / 36_524 - dayOfEra / 146_096) / 365
    val dayOfYear = dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
    val monthIndex = (5 * dayOfYear + 2) / 153
    val day = (dayOfYear - (153 * monthIndex + 2) / 5 + 1).toInt()
    val month = (if (monthIndex < 10) monthIndex + 3 else monthIndex - 9).toInt()
    val year = (yearOfEra + era * 400 + (if (month <= 2) 1 else 0)).toInt()
    return Triple(year, month, day)
}

/** The day a picker's UTC millisecond value falls on; floors, so it is right before 1970 too. */
internal fun epochDayOfMillis(utcMillis: Long): Long = utcMillis.floorDiv(MILLIS_PER_DAY)

/** Whether a day is inside the optional inclusive bounds. */
internal fun isSelectableDay(epochDay: Long, minDay: Long?, maxDay: Long?): Boolean =
    (minDay == null || epochDay >= minDay) && (maxDay == null || epochDay <= maxDay)

private fun digits(text: String, from: Int, to: Int): Int? {
    if (to > text.length) return null
    var number = 0
    for (index in from until to) {
        val c = text[index]
        if (c !in '0'..'9') return null
        number = number * 10 + (c - '0')
    }
    return number
}

private fun parseDate(text: String): Long? {
    if (text.length != 10 || text[4] != '-' || text[7] != '-') return null
    val year = digits(text, 0, 4) ?: return null
    val month = digits(text, 5, 7) ?: return null
    val day = digits(text, 8, 10) ?: return null
    if (year < 1 || month !in 1..12 || day !in 1..daysInMonth(year, month)) return null
    return epochDayOf(year, month, day)
}

/** `HH:MM[:SS[.fraction]]` with an optional `Z` or `±HH:MM`, which is ignored. */
private fun parseTime(text: String): Int? {
    if (text.length < 5 || text[2] != ':') return null
    val hour = digits(text, 0, 2) ?: return null
    val minute = digits(text, 3, 5) ?: return null
    if (hour > 23 || minute > 59) return null
    var index = 5
    if (index < text.length && text[index] == ':') {
        val second = digits(text, index + 1, index + 3) ?: return null
        if (second > 59) return null
        index += 3
        if (index < text.length && text[index] == '.') {
            val fractionStart = ++index
            while (index < text.length && text[index] in '0'..'9') index++
            if (index == fractionStart) return null
        }
    }
    val zone = text.substring(index)
    val zoneOk =
        zone.isEmpty() ||
            zone == "Z" ||
            (zone.length == 6 &&
                (zone[0] == '+' || zone[0] == '-') &&
                zone[3] == ':' &&
                digits(zone, 1, 3) != null &&
                digits(zone, 4, 6) != null)
    return if (zoneOk) hour * 60 + minute else null
}

/**
 * Parses `YYYY-MM-DD`, a time, or both joined by `T`; null for anything else.
 *
 * [Invariant] Reads fixed positions of at most [MAX_DATE_TIME_CHARS] characters, checked first;
 * rejects an impossible date (30 February, month 13, year 0000) and time (hour 24, second 60).
 */
internal fun parseIsoDateTime(text: String): DateTimeParts? {
    if (text.length > MAX_DATE_TIME_CHARS) return null
    val separator = text.indexOf('T')
    val datePart =
        when {
            separator >= 0 -> text.substring(0, separator)
            text.length == 10 && text[4] == '-' -> text
            else -> null
        }
    val timePart =
        when {
            separator >= 0 -> text.substring(separator + 1)
            datePart == null -> text
            else -> null
        }
    val epochDay = if (datePart != null) parseDate(datePart) ?: return null else null
    val minuteOfDay = if (timePart != null) parseTime(timePart) ?: return null else null
    return DateTimeParts(epochDay, minuteOfDay)
}

/** `YYYY-MM-DD`, `HH:MM:00`, or both joined by `T`; wall-clock text with no zone or offset. */
internal fun formatIsoDateTime(parts: DateTimeParts): String {
    fun two(number: Int) = number.toString().padStart(2, '0')
    val date =
        parts.epochDay
            ?.let { civilDate(it) }
            ?.let { (year, month, day) ->
                "${year.toString().padStart(4, '0')}-${two(month)}-${two(day)}"
            }
    val time = parts.minuteOfDay?.let { "${two(it / 60)}:${two(it % 60)}:00" }
    return listOfNotNull(date, time).joinToString("T")
}

/**
 * A field that shows a date, a time or both, with a button that opens a picker for what is enabled.
 * With neither enabled (the default), or with a `value` that is not bound to a path, it is
 * read-only. The value is written as ISO 8601 wall-clock text with no zone: `2026-10-05`,
 * `09:05:00` or `2026-10-05T09:05:00`. Bind `value` to a path to store it; in a list template a
 * relative path stores each row's own value; an absolute path (including `/global/...`) is shared
 * by all rows.
 *
 * @param value The date and/or time as ISO 8601 text; bind it to a data-model path, starting empty.
 * @param enableDate Whether the user can pick a date.
 * @param enableTime Whether the user can pick a time.
 * @param min Earliest selectable date, as ISO 8601; a time of day is not enforced.
 * @param max Latest selectable date, as ISO 8601; a time of day is not enforced.
 * @param label Label of the field.
 */
@OptIn(ExperimentalMaterial3Api::class)
@SduiPreferred
@SduiComponent
@SduiCheckable
@SduiRole(SduiSemanticRole.INPUT, "two_way", "date_input")
@Composable
fun DateTimeInput(
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"The selected date and/or time value in ISO 8601 format. If not yet set, initialize with an empty string."}"""
    )
    value: JsonElement?,
    @SduiSchema(
        """{"type":"boolean","description":"If true, allows the user to select a date.","default":false}"""
    )
    @SduiDefault("false")
    enableDate: Boolean = false,
    @SduiSchema(
        """{"type":"boolean","description":"If true, allows the user to select a time.","default":false}"""
    )
    @SduiDefault("false")
    enableTime: Boolean = false,
    @SduiSchema(
        """{"allOf":[{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString"},{"if":{"type":"string"},"then":{"oneOf":[{"format":"date"},{"format":"time"},{"format":"date-time"}]}}],"description":"The minimum allowed date/time in ISO 8601 format."}"""
    )
    @SduiDefault("null")
    min: String? = null,
    @SduiSchema(
        """{"allOf":[{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString"},{"if":{"type":"string"},"then":{"oneOf":[{"format":"date"},{"format":"time"},{"format":"date-time"}]}}],"description":"The maximum allowed date/time in ISO 8601 format."}"""
    )
    @SduiDefault("null")
    max: String? = null,
    @SduiDefault("null") label: String? = null,
) {
    val input = rememberInputValue(value, ::textOf) { JsonPrimitive(it) }
    val parsed = remember(input.value) { parseIsoDateTime(input.value) }
    // 0: no dialog, 1: date, 2: time. With both enabled the date dialog leads to the time dialog
    // and
    // the value is written once, when the time is confirmed; dismissing either writes nothing.
    var step by remember { mutableStateOf(0) }
    var pickedDay by remember { mutableStateOf<Long?>(null) }

    val fill = if (stretchAxis() == StretchAxis.Width) Modifier.fillMaxWidth() else Modifier
    ComposeColumn(nodeModifier()) {
        OutlinedTextField(
            value = input.value,
            onValueChange = {},
            modifier = fill,
            readOnly = true,
            label = label?.let { { M3Text(it) } },
            trailingIcon =
                basicIcon("calendarToday")
                    ?.takeIf { (enableDate || enableTime) && input.update != null }
                    ?.let { icon ->
                        {
                            IconButton(
                                onClick = {
                                    pickedDay = null
                                    step = if (enableDate) 1 else 2
                                }
                            ) {
                                M3Icon(icon, contentDescription = "Pick")
                            }
                        }
                    },
            supportingText = { CheckMessage() },
            isError = hasError(),
            singleLine = true,
        )
    }
    if (step == 1) {
        val minDay = remember(min) { min?.let(::parseIsoDateTime)?.epochDay }
        val maxDay = remember(max) { max?.let(::parseIsoDateTime)?.epochDay }
        val state =
            rememberDatePickerState(
                // A year the picker cannot show would throw, so such a value does not seed it.
                initialSelectedDateMillis =
                    parsed
                        ?.epochDay
                        ?.takeIf { civilDate(it).first in DatePickerDefaults.YearRange }
                        ?.let { it * MILLIS_PER_DAY },
                selectableDates =
                    object : SelectableDates {
                        override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                            isSelectableDay(epochDayOfMillis(utcTimeMillis), minDay, maxDay)
                    },
            )
        DatePickerDialog(
            onDismissRequest = { step = 0 },
            confirmButton = {
                TextButton(
                    onClick = {
                        val day = state.selectedDateMillis?.let(::epochDayOfMillis)
                        when {
                            day == null -> step = 0
                            enableTime -> {
                                pickedDay = day
                                step = 2
                            }
                            else -> {
                                input.update?.invoke(formatIsoDateTime(DateTimeParts(day)))
                                step = 0
                            }
                        }
                    }
                ) {
                    M3Text("OK")
                }
            },
        ) {
            DatePicker(state)
        }
    }
    if (step == 2) {
        val start = parsed?.minuteOfDay ?: 0
        val state = rememberTimePickerState(initialHour = start / 60, initialMinute = start % 60)
        AlertDialog(
            onDismissRequest = { step = 0 },
            text = { TimePicker(state) },
            confirmButton = {
                TextButton(
                    onClick = {
                        input.update?.invoke(
                            formatIsoDateTime(
                                DateTimeParts(pickedDay, state.hour * 60 + state.minute)
                            )
                        )
                        step = 0
                    }
                ) {
                    M3Text("OK")
                }
            },
        )
    }
}

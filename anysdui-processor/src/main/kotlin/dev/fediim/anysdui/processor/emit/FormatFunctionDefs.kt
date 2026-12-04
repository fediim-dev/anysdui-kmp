package dev.fediim.anysdui.processor.emit

import kotlinx.serialization.json.*

// Upstream basic-catalog formatting functions: formatString, formatNumber, formatCurrency,
// formatDate, pluralize. Copied from contract/a2ui/basic_catalog.json (v1.0 pin), including
// `required` order; `formatString.value` gains a description for the catalog-docs gate, and the
// `formatString` description one sentence of ours after upstream's (#385).

private const val DECIMALS_DESCRIPTION =
    "Optional. The number of decimal places to show. Defaults to 0 or 2 depending on locale."
private const val GROUPING_DESCRIPTION =
    "Optional. If true, uses locale-specific grouping separators (e.g. '1,000'). If false, returns raw digits (e.g. '1000'). Defaults to true."

// Ours, after upstream's text: the literals the renderer's template parser also accepts
// (docs/reference/protocol/data-binding.md, "Template grammar").
private const val FORMAT_STRING_LITERALS =
    "An expression can also be a literal: a quoted string (`'text'` or `\"text\"`), a number (e.g., `-3.14`), `true` or `false`."

private const val FORMAT_STRING_DESCRIPTION =
    "Performs string interpolation of data model values and other functions in the catalog functions list and returns the resulting string. " +
        "The value string can contain interpolated expressions in the `\${expression}` format. " +
        "Supported expression types include: JSON Pointer paths to the data model (e.g., `\${/absolute/path}` or `\${relative/path}`), " +
        "and renderer-side function calls (e.g., `\${now()}`). " +
        "Function arguments must be named (e.g., `\${formatDate(value:\${/currentDate}, format:'MM-dd')}`). " +
        "To include a literal `\${` sequence, escape it as `\\\${`. " +
        FORMAT_STRING_LITERALS

private const val FORMAT_STRING_VALUE_DESCRIPTION =
    "The template: text with embedded `\${expression}` parts, where an expression is a JSON Pointer path, a literal " +
        "(quoted string, number, `true` or `false`) or a function call with named arguments. Expressions nest, and `\\\${` is a literal `\${`."

private const val DATE_PATTERN_DESCRIPTION =
    "A Unicode TR35 date pattern string.\n\n" +
        "Token Reference:\n" +
        "- Year: 'yy' (26), 'yyyy' (2026)\n" +
        "- Month: 'M' (1), 'MM' (01), 'MMM' (Jan), 'MMMM' (January)\n" +
        "- Day: 'd' (1), 'dd' (01), 'E' (Tue), 'EEEE' (Tuesday)\n" +
        "- Hour (12h): 'h' (1-12), 'hh' (01-12) - requires 'a' for AM/PM\n" +
        "- Hour (24h): 'H' (0-23), 'HH' (00-23) - Military Time\n" +
        "- Minute: 'mm' (00-59)\n" +
        "- Second: 'ss' (00-59)\n" +
        "- Period: 'a' (AM/PM)\n\n" +
        "Examples:\n" +
        "- 'MMM dd, yyyy' -> 'Jan 16, 2026'\n" +
        "- 'HH:mm' -> '14:30' (Military)\n" +
        "- 'h:mm a' -> '2:30 PM'\n" +
        "- 'EEEE, d MMMM' -> 'Friday, 16 January'"

internal fun JsonObjectBuilder.putBasicFormatFunctions() {
    putFunction(
        name = "formatString",
        description = FORMAT_STRING_DESCRIPTION,
        returnType = "string",
        args =
            argsSchema(required = listOf("value")) {
                put("value", commonTypeRef("DynamicString", FORMAT_STRING_VALUE_DESCRIPTION))
            },
    )
    putFunction(
        name = "formatNumber",
        description = "Formats a number with the specified grouping and decimal precision.",
        returnType = "string",
        args =
            argsSchema(required = listOf("value")) {
                put("value", commonTypeRef("DynamicNumber", "The number to format."))
                put("decimals", commonTypeRef("DynamicNumber", DECIMALS_DESCRIPTION))
                put("grouping", commonTypeRef("DynamicBoolean", GROUPING_DESCRIPTION))
            },
    )
    putFunction(
        name = "formatCurrency",
        description = "Formats a number as a currency string.",
        returnType = "string",
        args =
            argsSchema(required = listOf("currency", "value")) {
                put("value", commonTypeRef("DynamicNumber", "The monetary amount."))
                put(
                    "currency",
                    commonTypeRef(
                        "DynamicString",
                        "The ISO 4217 currency code (e.g., 'USD', 'EUR').",
                    ),
                )
                put("decimals", commonTypeRef("DynamicNumber", DECIMALS_DESCRIPTION))
                put("grouping", commonTypeRef("DynamicBoolean", GROUPING_DESCRIPTION))
            },
    )
    putFunction(
        name = "formatDate",
        description = "Formats a timestamp into a string using a pattern.",
        returnType = "string",
        args =
            argsSchema(required = listOf("format", "value")) {
                put("value", commonTypeRef("DynamicValue", "The date to format."))
                put("format", commonTypeRef("DynamicString", DATE_PATTERN_DESCRIPTION))
            },
    )
    putFunction(
        name = "pluralize",
        description =
            "Returns a localized string based on the Common Locale Data Repository (CLDR) plural category of the count " +
                "(zero, one, two, few, many, other). Requires an 'other' fallback. For English, just use 'one' and 'other'.",
        returnType = "string",
        args =
            argsSchema(required = listOf("value", "other")) {
                put(
                    "value",
                    commonTypeRef(
                        "DynamicNumber",
                        "The numeric value used to determine the plural category.",
                    ),
                )
                put(
                    "zero",
                    commonTypeRef(
                        "DynamicString",
                        "String for the 'zero' category (e.g., 0 items).",
                    ),
                )
                put(
                    "one",
                    commonTypeRef("DynamicString", "String for the 'one' category (e.g., 1 item)."),
                )
                put(
                    "two",
                    commonTypeRef(
                        "DynamicString",
                        "String for the 'two' category (used in Arabic, Welsh, etc.).",
                    ),
                )
                put(
                    "few",
                    commonTypeRef(
                        "DynamicString",
                        "String for the 'few' category (e.g., small groups in Slavic languages).",
                    ),
                )
                put(
                    "many",
                    commonTypeRef(
                        "DynamicString",
                        "String for the 'many' category (e.g., large groups in various languages).",
                    ),
                )
                put(
                    "other",
                    commonTypeRef(
                        "DynamicString",
                        "The default/fallback string (used for general plural cases).",
                    ),
                )
            },
    )
}

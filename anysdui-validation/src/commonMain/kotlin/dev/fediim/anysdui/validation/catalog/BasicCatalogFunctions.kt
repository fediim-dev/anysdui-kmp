package dev.fediim.anysdui.validation.catalog

import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.catalog.SchemaType.AnyValue
import dev.fediim.anysdui.validation.catalog.SchemaType.ArrayOf
import dev.fediim.anysdui.validation.catalog.SchemaType.OneOf
import dev.fediim.anysdui.validation.catalog.SchemaType.Primitive
import dev.fediim.anysdui.validation.catalog.SchemaType.Ref

// Arguments that several functions declare identically.

private val valueArgument =
    Property("value", Ref(dynamicStringType, inheritsDescription = true), required = true)

private val decimalsArgument =
    Property(
        "decimals",
        Ref(dynamicNumberType),
        "Optional. The number of decimal places to show. Defaults to 0 or 2 depending on locale.",
    )

private val groupingArgument =
    Property(
        "grouping",
        Ref(dynamicBooleanType),
        "Optional. If true, uses locale-specific grouping separators (e.g. '1,000'). If false, returns raw digits (e.g. '1000'). Defaults to true.",
    )

private val valuesArgument =
    Property(
        "values",
        ArrayOf(Ref(dynamicBooleanType, inheritsDescription = true), minItems = 2),
        "The list of boolean values to evaluate.",
        required = true,
    )

/** What each function entry carries besides its arguments, keyed by function name. */
internal val BASIC_FUNCTION_INFO =
    mapOf(
        "required" to
            FunctionInfo(
                "Checks that the value is not null, undefined, or empty.",
                "validationResult",
            ),
        "regex" to
            FunctionInfo(
                "Checks that the value matches a regular expression string.",
                "validationResult",
            ),
        "length" to
            FunctionInfo(
                "Checks string length constraints.",
                "validationResult",
                atLeastOneOf = listOf("min", "max"),
            ),
        "numeric" to
            FunctionInfo(
                "Checks numeric range constraints.",
                "validationResult",
                atLeastOneOf = listOf("min", "max"),
            ),
        "email" to
            FunctionInfo(
                "Checks that the value is a valid email address.",
                "validationResult",
            ),
        "formatString" to
            FunctionInfo(
                "Performs string interpolation of data model values and other functions in the catalog functions list and returns the resulting string. The value string can contain interpolated expressions in the `\${expression}` format. Supported expression types include: JSON Pointer paths to the data model (e.g., `\${/absolute/path}` or `\${relative/path}`), and renderer-side function calls (e.g., `\${now()}`). Function arguments must be named (e.g., `\${formatDate(value:\${/currentDate}, format:'MM-dd')}`). To include a literal `\${` sequence, escape it as `\\\${`.",
                "string",
            ),
        "formatNumber" to
            FunctionInfo(
                "Formats a number with the specified grouping and decimal precision.",
                "string",
            ),
        "formatCurrency" to
            FunctionInfo(
                "Formats a number as a currency string.",
                "string",
            ),
        "formatDate" to
            FunctionInfo(
                "Formats a timestamp into a string using a pattern.",
                "string",
            ),
        "pluralize" to
            FunctionInfo(
                "Returns a localized string based on the Common Locale Data Repository (CLDR) plural category of the count (zero, one, two, few, many, other). Requires an 'other' fallback. For English, just use 'one' and 'other'.",
                "string",
            ),
        "openUrl" to
            FunctionInfo(
                "Opens the specified URL in a browser or handler (requires user activation). This function has no return value.",
                "void",
                requiresUserActivation = true,
            ),
        "and" to
            FunctionInfo(
                "Performs a logical AND operation on a list of boolean values.",
                "boolean",
            ),
        "or" to
            FunctionInfo(
                "Performs a logical OR operation on a list of boolean values.",
                "boolean",
            ),
        "not" to
            FunctionInfo(
                "Performs a logical NOT operation on a boolean value.",
                "boolean",
            ),
    )

/** The 14 functions in upstream's order, which is the order of `anyFunction`. */
@AnysduiInternalApi
val BASIC_FUNCTIONS: List<FunctionDecl> =
    listOf(
        FunctionDecl(
            "required",
            listOf(Property("value", AnyValue, "The value to check.", required = true)),
        ),
        FunctionDecl(
            "regex",
            listOf(
                valueArgument,
                Property(
                    "pattern",
                    Primitive("string"),
                    "The regular expression to search for in the value. Uses the A2UI regex dialect: a portable subset of ECMAScript pattern syntax in Unicode mode with no flags. Matching is case-sensitive, '.' excludes line terminators, and '^' and '\$' match only at the ends of the value. Backreferences, lookbehind, named groups and '\\p{...}' are not allowed. Patterns longer than 256 code points or that could backtrack catastrophically are rejected.",
                    required = true,
                ),
            ),
        ),
        FunctionDecl(
            "length",
            listOf(
                valueArgument,
                Property("min", Primitive("integer", minimum = 0), "The minimum allowed length."),
                Property("max", Primitive("integer", minimum = 0), "The maximum allowed length."),
            ),
        ),
        FunctionDecl(
            "numeric",
            listOf(
                Property(
                    "value",
                    Ref(dynamicNumberType, inheritsDescription = true),
                    required = true,
                ),
                Property("min", Primitive("number"), "The minimum allowed value."),
                Property("max", Primitive("number"), "The maximum allowed value."),
            ),
        ),
        FunctionDecl("email", listOf(valueArgument)),
        FunctionDecl("formatString", listOf(valueArgument)),
        FunctionDecl(
            "formatNumber",
            listOf(
                Property("value", Ref(dynamicNumberType), "The number to format.", required = true),
                decimalsArgument,
                groupingArgument,
            ),
        ),
        FunctionDecl(
            "formatCurrency",
            listOf(
                Property(
                    "currency",
                    Ref(dynamicStringType),
                    "The ISO 4217 currency code (e.g., 'USD', 'EUR').",
                    required = true,
                ),
                Property("value", Ref(dynamicNumberType), "The monetary amount.", required = true),
                decimalsArgument,
                groupingArgument,
            ),
        ),
        FunctionDecl(
            "formatDate",
            listOf(
                Property(
                    "format",
                    Ref(dynamicStringType),
                    "A Unicode TR35 date pattern string.\n\nToken Reference:\n- Year: 'yy' (26), 'yyyy' (2026)\n- Month: 'M' (1), 'MM' (01), 'MMM' (Jan), 'MMMM' (January)\n- Day: 'd' (1), 'dd' (01), 'E' (Tue), 'EEEE' (Tuesday)\n- Hour (12h): 'h' (1-12), 'hh' (01-12) - requires 'a' for AM/PM\n- Hour (24h): 'H' (0-23), 'HH' (00-23) - Military Time\n- Minute: 'mm' (00-59)\n- Second: 'ss' (00-59)\n- Period: 'a' (AM/PM)\n\nExamples:\n- 'MMM dd, yyyy' -> 'Jan 16, 2026'\n- 'HH:mm' -> '14:30' (Military)\n- 'h:mm a' -> '2:30 PM'\n- 'EEEE, d MMMM' -> 'Friday, 16 January'",
                    required = true,
                ),
                Property("value", Ref(dynamicValueType), "The date to format.", required = true),
            ),
        ),
        FunctionDecl(
            "pluralize",
            listOf(
                Property(
                    "value",
                    Ref(dynamicNumberType),
                    "The numeric value used to determine the plural category.",
                    required = true,
                ),
                Property(
                    "zero",
                    Ref(dynamicStringType),
                    "String for the 'zero' category (e.g., 0 items).",
                ),
                Property(
                    "one",
                    Ref(dynamicStringType),
                    "String for the 'one' category (e.g., 1 item).",
                ),
                Property(
                    "two",
                    Ref(dynamicStringType),
                    "String for the 'two' category (used in Arabic, Welsh, etc.).",
                ),
                Property(
                    "few",
                    Ref(dynamicStringType),
                    "String for the 'few' category (e.g., small groups in Slavic languages).",
                ),
                Property(
                    "many",
                    Ref(dynamicStringType),
                    "String for the 'many' category (e.g., large groups in various languages).",
                ),
                Property(
                    "other",
                    Ref(dynamicStringType),
                    "The default/fallback string (used for general plural cases).",
                    required = true,
                ),
            ),
        ),
        FunctionDecl(
            "openUrl",
            listOf(
                Property(
                    "url",
                    OneOf(
                        listOf(
                            Primitive("string", format = "uri"),
                            Ref(dataBindingType),
                            Ref(functionCallType, inheritsDescription = true),
                        )
                    ),
                    "The URL to open.",
                    required = true,
                )
            ),
        ),
        FunctionDecl("and", listOf(valuesArgument)),
        FunctionDecl("or", listOf(valuesArgument)),
        FunctionDecl(
            "not",
            listOf(
                Property(
                    "value",
                    Ref(dynamicBooleanType),
                    "The boolean value to negate.",
                    required = true,
                )
            ),
        ),
    )

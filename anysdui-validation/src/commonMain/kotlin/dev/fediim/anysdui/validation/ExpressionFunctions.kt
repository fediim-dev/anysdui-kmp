package dev.fediim.anysdui.validation

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A synchronous function callable from a dynamic value; [args] are already evaluated. */
@AnysduiInternalApi
fun interface ExpressionFunction {
    fun invoke(args: Map<String, JsonElement>, ctx: EvalContext): JsonElement
}

/**
 * Marks [function] as taking [templateArgs]: arguments whose sent value is a string literal are
 * interpolated by [ExpressionEvaluator] at the raw call site before [function] runs. [Invariant]
 * The wrap interpolates nothing itself and delegates [invoke] unchanged.
 */
@AnysduiInternalApi
class TemplatedExpression(private val function: ExpressionFunction, val templateArgs: Set<String>) :
    ExpressionFunction {
    override fun invoke(args: Map<String, JsonElement>, ctx: EvalContext): JsonElement =
        function.invoke(args, ctx)
}

/**
 * The renderer-side functions [ExpressionEvaluator] can call: the check functions `required`,
 * `regex`, `length`, `numeric` and `email`, `and`, `or`, `not`, `openUrl`, the `@index` system
 * function, and the four formatting functions. `formatString` is handled by the evaluator itself,
 * because only a literal template may be interpolated.
 *
 * [Invariant] `and`, `or`, `not` and `grouping` read their operands by
 * [ExpressionEvaluator.coerceDynamicBoolean]; an absent `grouping` is true. [Invariant] All five
 * check functions return the ValidationResult `{"valid": <bool>}` as a value; a check rule's
 * condition reads code, message and severity through [ChecksEvaluator]. [Invariant] A function that
 * refuses its arguments throws an [EvaluationFailure] of kind [EvaluationFailureKind.EXPRESSION]:
 * `regex` with a pattern [SafeRegex] rejects (the message names the token), `and` and `or` with
 * fewer than two values, `openUrl` with anything but an `http` or `https` URL with a plain host.
 * `openUrl` here only validates and returns null; the registered function runs the hand-off from a
 * user-activated action.
 *
 * `formatNumber`, `formatCurrency`, `formatDate` and `pluralize` are locale-aware (FN-02,
 * [LocaleFormatters]): they format for the device locale, and upstream's schemas allow no `locale`
 * argument. Dates are ISO-8601; see [LocaleFormatters].
 */
@AnysduiInternalApi
object ExpressionFunctions {

    private const val INDEX_OUTSIDE_LOOP =
        "@index function can only be evaluated inside a collection template iteration scope."

    private fun validationResult(valid: Boolean): JsonObject = buildJsonObject {
        put("valid", valid)
    }

    /** The functions for the device locale, resolved on every call. */
    val DEFAULT: Map<String, ExpressionFunction> = forLocale(null)

    /**
     * The functions formatting for [localeTag] (BCP 47), or for the device locale when it is null.
     */
    fun forLocale(localeTag: String?): Map<String, ExpressionFunction> {
        fun tag(): String = localeTag ?: platformDefaultLocaleTag()
        return mapOf(
            "required" to
                ExpressionFunction { args, _ ->
                    validationResult(ChecksEvaluator.evaluateRequired(args["value"]))
                },
            "regex" to
                ExpressionFunction { args, ctx ->
                    val outcome =
                        ChecksEvaluator.evaluateRegex(args["value"], ctx.regexBudget) {
                            (args["pattern"] as? JsonPrimitive)?.content
                        }
                    when (outcome) {
                        is RegexOutcome.Evaluated -> validationResult(outcome.matches)
                        // Not valid:false, which `not(regex(...))` would turn into a pass.
                        RegexOutcome.Failed ->
                            throw expressionError(
                                "regex could not be evaluated: step budget spent or run failed"
                            )
                        is RegexOutcome.Rejected ->
                            throw expressionError(
                                "regex pattern is rejected: ${outcome.rejection.name}"
                            )
                    }
                },
            "length" to
                ExpressionFunction { args, _ ->
                    validationResult(
                        ChecksEvaluator.evaluateLength(args["value"]) { key ->
                            bound(args[key], whole = true)
                        }
                    )
                },
            "numeric" to
                ExpressionFunction { args, _ ->
                    validationResult(
                        ChecksEvaluator.evaluateNumeric(args["value"]) { key ->
                            bound(args[key], whole = false)
                        }
                    )
                },
            "email" to
                ExpressionFunction { args, _ ->
                    validationResult(ChecksEvaluator.evaluateEmail(args["value"]))
                },
            "and" to
                ExpressionFunction { args, _ ->
                    JsonPrimitive(
                        operands(args).all { ExpressionEvaluator.coerceDynamicBoolean(it) }
                    )
                },
            "or" to
                ExpressionFunction { args, _ ->
                    JsonPrimitive(
                        operands(args).any { ExpressionEvaluator.coerceDynamicBoolean(it) }
                    )
                },
            "not" to
                ExpressionFunction { args, _ ->
                    JsonPrimitive(!ExpressionEvaluator.coerceDynamicBoolean(args["value"]))
                },
            "openUrl" to
                ExpressionFunction { args, _ ->
                    val url = (args["url"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    if (url == null || urlHandOffHost(url) == null) {
                        throw expressionError(
                            "openUrl accepts only an http or https URL with a plain host"
                        )
                    }
                    JsonNull
                },
            "@index" to
                ExpressionFunction { args, ctx ->
                    val index = ctx.index
                    if (index == null) {
                        throw expressionError(INDEX_OUTSIDE_LOOP)
                    } else {
                        JsonPrimitive(index + (number(args["offset"])?.toInt() ?: 0))
                    }
                },
            "formatNumber" to
                ExpressionFunction { args, _ ->
                    val value = formatValue(args["value"]) ?: return@ExpressionFunction EMPTY
                    val decimals = decimals(args["decimals"])
                    val grouping =
                        args["grouping"]?.let(ExpressionEvaluator::coerceDynamicBoolean) ?: true
                    LocaleFormatters.number(value, decimals, grouping, tag())?.let(::JsonPrimitive)
                        ?: JsonNull
                },
            "formatCurrency" to
                ExpressionFunction { args, _ ->
                    val value = formatValue(args["value"]) ?: return@ExpressionFunction EMPTY
                    val currency =
                        (args["currency"] as? JsonPrimitive)?.content
                            ?: return@ExpressionFunction JsonNull
                    val decimals = decimals(args["decimals"])
                    val grouping =
                        args["grouping"]?.let(ExpressionEvaluator::coerceDynamicBoolean) ?: true
                    LocaleFormatters.currency(value, currency, decimals, grouping, tag())
                        ?.let(::JsonPrimitive) ?: JsonNull
                },
            "formatDate" to
                ExpressionFunction { args, _ ->
                    val value =
                        (args["value"] as? JsonPrimitive)?.content
                            ?: return@ExpressionFunction JsonNull
                    val format =
                        (args["format"] as? JsonPrimitive)?.content
                            ?: return@ExpressionFunction JsonNull
                    LocaleFormatters.date(value, format, tag())?.let(::JsonPrimitive) ?: JsonNull
                },
            "pluralize" to
                ExpressionFunction { args, _ ->
                    val value = formatValue(args["value"])
                    // An explicit zero, one or two beats the locale's category, and an empty string
                    // is a choice, not an absence (D27).
                    fun chosen(key: String?): JsonElement? =
                        key?.let { args[it] }?.takeIf { it !is JsonNull }
                    val explicit =
                        when (value) {
                            0.0 -> "zero"
                            1.0 -> "one"
                            2.0 -> "two"
                            else -> null
                        }
                    chosen(explicit)
                        ?: chosen(value?.let { LocaleFormatters.pluralCategory(it, tag()) })
                        ?: chosen("other")
                        ?: JsonNull
                },
        )
    }

    private fun number(value: JsonElement?): Double? =
        (value as? JsonPrimitive)
            ?.takeIf { !it.isString }
            ?.decimalOrNull()
            ?.takeIf { it.isFinite() }

    private val EMPTY = JsonPrimitive("")

    /**
     * The `value` of `formatNumber`, `formatCurrency` and `pluralize`: a JSON number or a string
     * written as one (a TextField's number variant writes a string), read as `numeric` reads its
     * value; null for anything else, so formatting gives `""` and `pluralize` picks `other`.
     */
    private fun formatValue(value: JsonElement?): Double? =
        (value as? JsonPrimitive)?.let { checkBoundOrNull(it, whole = false) }

    /** `decimals` stays a number: a string there is an error, not a numeric-string binding. */
    private fun decimals(value: JsonElement?): Int? {
        if ((value as? JsonPrimitive)?.isString == true)
            throw expressionError("decimals must be a number")
        return number(value)?.toInt()
    }

    private fun expressionError(message: String) =
        EvaluationFailure(EvaluationFailureKind.EXPRESSION, message)

    private fun bound(resolved: JsonElement?, whole: Boolean): Double? =
        if (resolved == null || resolved is JsonNull) null
        else ChecksEvaluator.boundOfResolved(resolved, whole)

    /** The `values` of `and` and `or`; fewer than two is an error, as the catalog's `minItems`. */
    private fun operands(args: Map<String, JsonElement>): List<JsonElement> {
        val values = (args["values"] as? JsonArray)?.takeIf { it.size >= 2 }
        return values ?: throw expressionError("and and or need at least two values")
    }
}

package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * #1948 (upstream #4577): `formatNumber`, `formatCurrency` and `pluralize` read a numeric string
 * value, as a TextField's number variant writes one; any other value formats as `""` and pluralizes
 * as `other`.
 */
class ExpressionFunctionsNumericStringTest {

    private val functions = ExpressionFunctions.forLocale("en-US")

    private fun call(name: String, vararg args: Pair<String, JsonElement>): JsonElement =
        functions.getValue(name).invoke(mapOf(*args), EvalContext(resolvePath = { JsonNull }))

    @Test
    fun aNumericStringIsFormatted() {
        val value = "value" to JsonPrimitive("1234.5")
        val decimals = "decimals" to JsonPrimitive(2)
        assertEquals(JsonPrimitive("1,234.50"), call("formatNumber", value, decimals))
        assertEquals(
            JsonPrimitive("$1,234.50"),
            call("formatCurrency", value, "currency" to JsonPrimitive("USD"), decimals),
        )
    }

    @Test
    fun aValueThatIsNoNumberFormatsAsEmpty() {
        for (text in listOf("", "abc", "0x10", "1_000", "Infinity")) {
            assertEquals(
                JsonPrimitive(""),
                call("formatNumber", "value" to JsonPrimitive(text)),
                text,
            )
        }
        assertEquals(JsonPrimitive(""), call("formatNumber", "value" to JsonNull))
        assertEquals(JsonPrimitive(""), call("formatNumber"))
    }

    @Test
    fun aStringDecimalsIsAnExpressionError() {
        val failure =
            assertFailsWith<EvaluationFailure> {
                call("formatNumber", "value" to JsonPrimitive(1), "decimals" to JsonPrimitive("2"))
            }
        assertEquals(EvaluationFailureKind.EXPRESSION, failure.kind)
    }

    @Test
    fun pluralizeReadsANumericStringAndFallsBackToOther() {
        val forms =
            arrayOf("one" to JsonPrimitive("traveler"), "other" to JsonPrimitive("travelers"))
        assertEquals(
            JsonPrimitive("traveler"),
            call("pluralize", "value" to JsonPrimitive("1"), *forms),
        )
        assertEquals(
            JsonPrimitive("travelers"),
            call("pluralize", "value" to JsonPrimitive(""), *forms),
        )
    }
}

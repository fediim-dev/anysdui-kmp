package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The check functions `required`, `length`, `numeric` and `email` as a value. */
class CheckFunctionValueTest {

    private val functions = ExpressionFunctions.forLocale("en-US")

    private fun call(name: String, vararg args: Pair<String, JsonElement>): JsonElement =
        functions.getValue(name).invoke(args.toMap(), EvalContext(resolvePath = { null }))

    private fun valid(valid: Boolean): JsonObject = buildJsonObject { put("valid", valid) }

    @Test
    fun testEachReturnsAValidationResultWithOnlyTheValidKey() {
        assertEquals(valid(true), call("required", "value" to JsonPrimitive("a")))
        assertEquals(valid(false), call("required", "value" to JsonPrimitive("")))
        assertEquals(
            valid(true),
            call("length", "value" to JsonPrimitive("abc"), "min" to JsonPrimitive(2)),
        )
        assertEquals(
            valid(false),
            call("length", "value" to JsonPrimitive("abc"), "min" to JsonPrimitive(5)),
        )
        assertEquals(
            valid(true),
            call("numeric", "value" to JsonPrimitive(5), "max" to JsonPrimitive(9)),
        )
        assertEquals(
            valid(false),
            call("numeric", "value" to JsonPrimitive(50), "max" to JsonPrimitive(9)),
        )
        assertEquals(valid(true), call("email", "value" to JsonPrimitive("a@b.co")))
        assertEquals(valid(false), call("email", "value" to JsonPrimitive("nope")))
    }

    @Test
    fun testRequiredEdges() {
        assertEquals(valid(false), call("required"))
        assertEquals(valid(false), call("required", "value" to JsonNull))
        assertEquals(valid(false), call("required", "value" to JsonArray(emptyList())))
        assertEquals(valid(true), call("required", "value" to JsonObject(emptyMap())))
    }

    @Test
    fun testLengthCountsAnArrayAndFailsClosedOnAnUnreadableBound() {
        val two = JsonArray(listOf(JsonPrimitive(1), JsonPrimitive(2)))
        assertEquals(valid(true), call("length", "value" to two, "min" to JsonPrimitive(2)))
        assertEquals(valid(false), call("length", "value" to two, "min" to JsonPrimitive(3)))
        assertEquals(
            valid(false),
            call("length", "value" to JsonPrimitive("abc"), "min" to JsonPrimitive("x")),
        )
    }

    @Test
    fun testNumericParsesAStringNumber() {
        assertEquals(valid(true), call("numeric", "value" to JsonPrimitive("42.5")))
        assertEquals(valid(false), call("numeric", "value" to JsonPrimitive("not_a_number")))
    }

    @Test
    fun testEmailEdges() {
        assertEquals(valid(false), call("email", "value" to JsonPrimitive("test@test.c")))
        assertEquals(
            valid(false),
            call("email", "value" to JsonPrimitive("a".repeat(1025) + "@b.co")),
        )
    }

    @Test
    fun testReadersCoerceTheValidationResult() {
        fun required(value: String) = call("required", "value" to JsonPrimitive(value))
        assertEquals(JsonPrimitive(true), call("not", "value" to required("")))
        assertEquals(
            JsonPrimitive(false),
            call(
                "and",
                "values" to
                    JsonArray(listOf(required("a"), call("email", "value" to JsonPrimitive("x")))),
            ),
        )
        fun grouped(grouping: JsonElement) =
            call(
                "formatNumber",
                "value" to JsonPrimitive(1234),
                "decimals" to JsonPrimitive(0),
                "grouping" to grouping,
            )
        assertEquals(JsonPrimitive("1234"), grouped(required("")))
        assertEquals(JsonPrimitive("1,234"), grouped(required("x")))
    }
}

package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonUnquotedLiteral
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The rule-3 table of [ExpressionEvaluator.coerceDynamicBoolean]. */
@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
class DynamicBooleanCoercionTest {

    private fun check(expected: Boolean, value: JsonElement?) =
        assertEquals(expected, ExpressionEvaluator.coerceDynamicBoolean(value), "for $value")

    @Test
    fun testBooleans() {
        check(true, JsonPrimitive(true))
        check(false, JsonPrimitive(false))
        check(false, JsonUnquotedLiteral("TRUE"))
    }

    @Test
    fun testObjects() {
        check(true, buildJsonObject { put("valid", true) })
        check(false, buildJsonObject { put("valid", false) })
        check(false, buildJsonObject { put("valid", "true") })
        check(false, buildJsonObject {})
        check(false, buildJsonObject { put("other", 1) })
    }

    @Test
    fun testArrays() {
        check(false, JsonArray(emptyList()))
        check(false, JsonArray(listOf(JsonPrimitive(true))))
    }

    @Test
    fun testStrings() {
        for (s in listOf("true", "TRUE", "True")) check(true, JsonPrimitive(s))
        for (s in listOf("FALSE", "", "hello", "yes", " true", "1", "0")) {
            check(false, JsonPrimitive(s))
        }
        check(false, JsonPrimitive("true" + "x".repeat(63_996)))
    }

    @Test
    fun testNumbers() {
        for (n in listOf("0", "-0", "0.0", "0e5", "1e-400")) check(false, JsonUnquotedLiteral(n))
        for (n in listOf("1", "-3", "0.5", "1e999")) check(true, JsonUnquotedLiteral(n))
    }

    @Test
    fun testNoValue() {
        check(false, null)
        check(false, JsonNull)
    }
}

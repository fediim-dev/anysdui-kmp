package dev.fediim.anysdui.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** [parseDeclaredArgs]: the strict parse of the arguments of a call routed to the agent. */
class RoutedArgsTest {

    private fun schema(text: String): JsonObject = Json.parseToJsonElement(text) as JsonObject

    private val quote =
        schema(
            """{"type":"object","properties":{"symbol":{"type":"string"},
              "currency":{"type":"string","default":"USD"},
              "options":{"type":"object","properties":{"extendedHours":{"type":"boolean","default":false}},
                "additionalProperties":false}},
              "required":["symbol"],"additionalProperties":false}"""
        )

    private fun invalid(args: JsonObject, schema: JsonObject = quote, call: String = "quote") =
        assertIs<ParsedArgs.Invalid>(parseDeclaredArgs(schema, args, call)).message

    @Test
    fun aNumberIsNotAString() {
        val message = invalid(buildJsonObject { put("symbol", 42) })

        assertTrue(message.startsWith("Validation failed for function 'quote'"), message)
        assertTrue("42" !in message, "repeats no agent value: $message")
    }

    @Test
    fun nestedDefaultsRequiredAndAdditionalPropertiesAreEnforced() {
        val parsed =
            parseDeclaredArgs(
                quote,
                buildJsonObject {
                    put("symbol", "GOOG")
                    put("options", buildJsonObject {})
                },
                "quote",
            )
        assertEquals(
            buildJsonObject {
                put("symbol", "GOOG")
                put("currency", "USD")
                put("options", buildJsonObject { put("extendedHours", false) })
            },
            assertIs<ParsedArgs.Valid>(parsed).args,
        )

        assertTrue("required" in invalid(buildJsonObject { put("currency", "EUR") }))
        assertTrue(
            "undeclared" in
                invalid(
                    buildJsonObject {
                        put("symbol", "A")
                        put("x", 1)
                    }
                )
        )
        assertTrue(
            "undeclared" in
                invalid(
                    buildJsonObject {
                        put("symbol", "A")
                        put("options", buildJsonObject { put("surprise", true) })
                    }
                )
        )
    }

    @Test
    fun nonFiniteNumbersAndOversizeArgumentsAreRefusedWithAnySchema() {
        val empty = JsonObject(emptyMap())
        for (bad in listOf("NaN", "Infinity", "-Infinity")) {
            val args = buildJsonObject { put("amount", JsonPrimitive(bad.toDouble())) }
            assertTrue("no JSON form" in invalid(args, empty, "convert"), bad)
        }
        val nested = buildJsonObject { put("list", JsonArray(listOf(JsonPrimitive(Double.NaN)))) }
        assertTrue("no JSON form" in invalid(nested, empty, "convert"))

        val big = buildJsonObject { put("blob", "x".repeat((MAX_CALL_ARGS_BYTES + 1).toInt())) }
        assertTrue("larger" in invalid(big, empty, "convert"))
    }

    @Test
    fun anUndeclaredKeyIsNotEchoedInTheMessage() {
        val message =
            invalid(
                buildJsonObject {
                    put("symbol", "A")
                    put("k".repeat(100_000), 1)
                }
            )

        assertTrue(message.length < 300, "${message.length} characters")
        assertTrue("kkkk" !in message, message)
    }

    @Test
    fun anEmptySchemaConstrainsNothingElseAndNullIsNotAString() {
        val empty = JsonObject(emptyMap())
        val args = buildJsonObject {
            put("a", JsonNull)
            put("b", buildJsonObject { put("c", 1) })
        }
        assertEquals(args, assertIs<ParsedArgs.Valid>(parseDeclaredArgs(empty, args, "f")).args)

        assertTrue("string" in invalid(buildJsonObject { put("symbol", JsonNull) }))
    }
}

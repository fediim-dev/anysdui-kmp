package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import kotlin.math.nextDown
import kotlin.math.nextUp
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #542: a weight Compose would throw on is rejected in STRICT, dropped in LENIENT, and never
 * applied.
 */
class WeightValidationTest {

    // `weight` and `count` are declared inline, as upstream's basic catalog declares them.
    private val validator =
        CatalogValidator.fromJsonString(
            """
            {
              "catalogId": "urn:test:weight:1.0.0",
              "components": {
                "Cell": {
                  "type": "object",
                  "properties": {
                    "component": { "const": "Cell" },
                    "weight": { "type": "number" },
                    "count": { "type": "integer" },
                    "modifier": { "${'$'}ref": "anysdui_types.test.json#/${'$'}defs/ModifierOps" }
                  },
                  "required": ["component"]
                }
              }
            }
            """
                .trimIndent()
        )

    private fun cell(vararg props: Pair<String, JsonElement>): JsonObject = buildJsonObject {
        put("id", "root")
        put("component", "Cell")
        props.forEach { (key, value) -> put(key, value) }
    }

    private fun weightOp(weight: JsonElement): JsonElement = buildJsonArray {
        add(
            buildJsonObject {
                put("type", "weight")
                put("weight", weight)
            }
        )
    }

    private fun strict(node: JsonObject) =
        validator.validateTree(listOf(node), "s", ValidationMode.STRICT, validator.catalogId)

    // 1e400 parses to infinity; 1e39 is a finite Double that narrows to an infinite Float.
    private val unusable =
        listOf(
            JsonPrimitive(-1),
            JsonPrimitive("NaN"),
            JsonPrimitive("1"),
            JsonPrimitive(true),
            JsonNull,
            Json.parseToJsonElement("1e400"),
            Json.parseToJsonElement("1e39"),
            Json.parseToJsonElement("-1e-40"),
        )

    // A top-level weight that is a zero 32-bit float is legal and means no weight. Parsed
    // from text: -0 must stay a negative zero, and 1e-50 and -1e-50 narrow to a zero Float only
    // once judged as 32 bits (Kotlin/JS does not narrow toFloat()).
    private val zeroes =
        listOf("0", "-0", "0.0", "1e-50", "-1e-50").map { Json.parseToJsonElement(it) }
    private val usable = listOf(JsonPrimitive(1), JsonPrimitive(2.5), JsonPrimitive(0.5))

    @Test
    fun isUsableWeightAcceptsOnlyFinitePositiveNumbers() {
        listOf(1f, 0.5f, Float.MIN_VALUE).forEach { assertTrue(isUsableWeight(it), "$it") }
        listOf(0f, -0f, -1f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY).forEach {
            assertFalse(isUsableWeight(it), "$it")
        }
        // Parsed at run time: on Kotlin/JS a Float is a JS number and toFloat() does not narrow
        //.
        listOf("1e39", "1e-50").forEach { assertFalse(isUsableWeight(it.toDouble().toFloat()), it) }
        listOf("3.4028235e38", "1.4e-45").forEach {
            assertTrue(isUsableWeight(it.toDouble().toFloat()), it)
        }
    }

    /**
     * #1036: the two ties of the IEEE rounding to a 32-bit float, read from text so no compiler
     * folds the conversion.
     */
    @Test
    fun isUsableWeightRoundsAtTheFloatBoundaries() {
        val overflowTie = "3.4028235677973366e38".toDouble()
        assertEquals(
            2.0.pow(128) - 2.0.pow(103),
            overflowTie,
            "halfway between Float.MAX_VALUE and 2^128",
        )
        assertTrue(
            overflowTie.nextDown() > Float.MAX_VALUE.toDouble(),
            "the double below the tie is still above Float.MAX_VALUE",
        )
        assertFalse(isUsableWeight(overflowTie.toFloat()), "the tie rounds to infinity")
        assertTrue(
            isUsableWeight(overflowTie.nextDown().toFloat()),
            "just below the tie rounds down to Float.MAX_VALUE",
        )

        val underflowTie = "7.006492321624085e-46".toDouble()
        assertEquals(2.0.pow(-150), underflowTie, "halfway between zero and Float.MIN_VALUE")
        assertFalse(isUsableWeight(underflowTie.toFloat()), "the tie rounds to zero")
        assertTrue(
            isUsableWeight(underflowTie.nextUp().toFloat()),
            "just above the tie rounds up to Float.MIN_VALUE",
        )
    }

    @Test
    fun strictRejectsAnUnusableTopLevelWeight() {
        for (weight in unusable) {
            val result = strict(cell("weight" to weight))
            assertFalse(result.isValid, "weight=$weight")
            assertTrue(
                result.errors.single().path.endsWith("/weight"),
                "weight=$weight path=${result.errors.single().path}",
            )
        }
        for (weight in usable + zeroes) assertTrue(
            strict(cell("weight" to weight)).isValid,
            "weight=$weight",
        )
        assertEquals(
            A2uiError.TYPE_MISMATCH,
            strict(cell("weight" to JsonPrimitive("1"))).errors.single().detailCode,
        )
        assertEquals(
            A2uiError.INVALID_VALUE,
            strict(cell("weight" to JsonPrimitive(-1))).errors.single().detailCode,
        )
    }

    @Test
    fun strictRejectsAnUnusableWeightModifierOp() {
        // The op keeps refusing zero: only the top-level property is flex-grow.
        for (weight in unusable + zeroes) assertFalse(
            strict(cell("modifier" to weightOp(weight))).isValid,
            "op weight=$weight",
        )
        for (weight in usable) assertTrue(
            strict(cell("modifier" to weightOp(weight))).isValid,
            "op weight=$weight",
        )
    }

    @Test
    fun strictTypeChecksAnInlineIntegerProperty() {
        assertTrue(strict(cell("count" to JsonPrimitive(2))).isValid)
        assertTrue(
            strict(cell("count" to JsonPrimitive(0))).isValid,
            "only weight is held to zero or above",
        )
        for (count in listOf(JsonPrimitive(1.5), JsonPrimitive("2"), JsonPrimitive(false))) {
            val result = strict(cell("count" to count))
            assertFalse(result.isValid, "count=$count")
            assertEquals(A2uiError.TYPE_MISMATCH, result.errors.single().detailCode, "count=$count")
        }
    }

    @Test
    fun lenientDropsAnUnusableWeightAndKeepsTheNode() {
        val result =
            validator.validateTree(
                listOf(cell("weight" to JsonPrimitive(-1), "count" to JsonPrimitive(3))),
                "s",
                ValidationMode.LENIENT,
                validator.catalogId,
            )
        val kept = result.validComponents.single()
        assertEquals("Cell", (kept["component"] as JsonPrimitive).content)
        assertFalse(kept.containsKey("weight"), "the weight is dropped")
        assertEquals(JsonPrimitive(3), kept["count"], "the rest of the node is kept")
        assertEquals(1, result.errors.size, "the recovery is reported once")

        val opResult =
            validator.validateTree(
                listOf(cell("modifier" to weightOp(JsonPrimitive(-1)))),
                "s",
                ValidationMode.LENIENT,
                validator.catalogId,
            )
        assertEquals(
            "Cell",
            (opResult.validComponents.single()["component"] as JsonPrimitive).content,
        )
        assertFalse(
            opResult.validComponents.single().toString().contains("\"weight\""),
            "the op is dropped",
        )
    }

    @Test
    fun lenientKeepsAZeroWeightWithNoError() {
        val result =
            validator.validateTree(
                listOf(cell("weight" to JsonPrimitive(0))),
                "s",
                ValidationMode.LENIENT,
                validator.catalogId,
            )
        assertTrue(result.errors.isEmpty(), "errors: ${result.errors}")
        assertEquals(JsonPrimitive(0), result.validComponents.single()["weight"])
    }

    @Test
    fun isZeroWeightJudgesTheNarrowedFloat() {
        listOf(0f, -0f).forEach { assertTrue(isZeroWeight(it), "$it") }
        // Parsed at run time, so Kotlin/JS sees the unnarrowed Double.
        listOf("1e-50", "-1e-50").forEach {
            assertTrue(isZeroWeight(it.toDouble().toFloat()), it)
        }
        listOf(Float.MIN_VALUE, -Float.MIN_VALUE, 1f, -1f, Float.NaN).forEach {
            assertFalse(isZeroWeight(it), "$it")
        }
    }

    /**
     * A wrong type for another inline number may be a required property, so the node is not
     * drawable.
     */
    @Test
    fun lenientDoesNotRecoverAnotherInlineNumberError() {
        val result =
            validator.validateTree(
                listOf(cell("count" to JsonPrimitive("2"))),
                "s",
                ValidationMode.LENIENT,
                validator.catalogId,
            )
        val replaced = result.validComponents.single()
        assertEquals(JsonPrimitive("root"), replaced["id"], "the placeholder keeps the node's id")
        assertFalse(
            replaced.containsKey("count"),
            "the invalid node is replaced, not passed through",
        )
        assertFalse((replaced["component"] as JsonPrimitive).content == "Cell")
    }
}

package dev.fediim.anysdui.validation

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #1567: the vendored basic catalog declares `weight` as `$ref: #/$defs/Weight`; STRICT still
 * checks it.
 */
class BasicCatalogWeightStrictTest {

    private val validator =
        CatalogValidator.fromJsonString(
            listOf("contract/a2ui", "../contract/a2ui")
                .map { File(it, "basic_catalog.json") }
                .first { it.exists() }
                .readText()
        )

    private fun row(weight: JsonElement) =
        listOf(
            buildJsonObject {
                put("id", "root")
                put("component", "Row")
                put("children", buildJsonArray { add(JsonPrimitive("t")) })
            },
            buildJsonObject {
                put("id", "t")
                put("component", "Text")
                put("text", "hi")
                put("weight", weight)
            },
        )

    private fun validate(weight: JsonElement, mode: ValidationMode) =
        validator.validateTree(row(weight), "s", mode, validator.catalogId)

    @Test
    fun strictRefusesABadWeightAndAcceptsAGoodOne() {
        for (bad in listOf(JsonPrimitive(-1), JsonPrimitive("abc"))) {
            val result = validate(bad, ValidationMode.STRICT)
            assertFalse(result.isValid, "weight=$bad")
            assertTrue(
                result.errors.any {
                    it.message.startsWith("Invalid weight for component property '")
                },
                "${result.errors}",
            )
        }
        assertTrue(validate(JsonPrimitive(2), ValidationMode.STRICT).isValid)
    }

    @Test
    fun lenientDropsABadWeight() {
        val result = validate(JsonPrimitive(-1), ValidationMode.LENIENT)
        assertFalse(
            result.validComponents.first { it["id"] == JsonPrimitive("t") }.containsKey("weight")
        )
    }
}

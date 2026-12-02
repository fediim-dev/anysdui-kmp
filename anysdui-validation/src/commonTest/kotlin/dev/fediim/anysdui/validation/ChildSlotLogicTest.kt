package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #339: `Child` slot validation and the render-time cycle guard in
 * `RenderScope.RenderChildren`; #375: its depth cap; #429: the render budget.
 */
class ChildSlotLogicTest {

    // --- Child slot validation ---

    private val childRef = "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/Child"

    private val validator =
        CatalogValidator.fromJsonString(
            """{ "catalogId": "urn:test:slots", "components": {
            "Card": { "type": "object", "properties": { "child": { "${'$'}ref": "$childRef" } } },
            "Text": { "type": "object" }
        } }"""
        )

    private fun cardWithChild(child: JsonElement) = buildJsonObject {
        put("id", "root")
        put("component", "Card")
        put("child", child)
    }

    private fun strictErrors(vararg nodes: JsonObject) =
        validator.validateTree(nodes.toList(), "s1", ValidationMode.STRICT).errors

    @Test
    fun childSlotHoldingAStringIdIsValid() {
        val text = buildJsonObject {
            put("id", "t")
            put("component", "Text")
        }
        assertEquals(
            emptyList(),
            strictErrors(cardWithChild(JsonPrimitive("t")), text).map { it.message },
        )
    }

    @Test
    fun childSlotErrorNamesTheKindWithoutEchoingTheValue() {
        val big = buildJsonObject { put("payload", "z".repeat(10_000)) }
        val error = strictErrors(cardWithChild(big)).single { "Expected Child" in it.message }
        assertTrue("an object" in error.message && "zzz" !in error.message, error.message)
    }

    @Test
    fun childSlotHoldingANumberOrObjectIsReportedAtItsPath() {
        for (bad in
            listOf<JsonElement>(JsonPrimitive(5), buildJsonObject { put("componentId", "t") })) {
            val error = strictErrors(cardWithChild(bad)).single { "Expected Child" in it.message }
            assertEquals("/components/0/child", error.path, "for $bad")
        }
    }
}

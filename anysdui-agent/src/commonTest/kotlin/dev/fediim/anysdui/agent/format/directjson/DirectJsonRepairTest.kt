package dev.fediim.anysdui.agent.format.directjson

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class DirectJsonRepairTest {

    private fun joined(json: String): JsonObject =
        joinBrokenIdentifiers(Json.parseToJsonElement(json).jsonObject)

    private fun components(envelope: JsonObject): JsonArray =
        envelope["updateComponents"]!!.jsonObject["components"]!!.jsonArray

    @Test
    fun aLineFeedInsideAnAtCatalogIdIsJoined() {
        val out =
            joined(
                """{"updateComponents": {"surfaceId": "s", "components": [
                  {"id": "a", "component": "Text", "@catalogId": "urn:x:\n1.0.0", "text": "t"}]}}"""
            )
        assertEquals(
            "urn:x:1.0.0",
            components(out)[0].jsonObject["@catalogId"]!!.jsonPrimitive.content,
        )
    }

    @Test
    fun aBodysCatalogIdJoinsAndAComponentsValueStaysUntouched() {
        val out = joined("""{"createSurface": {"surfaceId": "s", "catalogId": "urn:x:\n1.0.0"}}""")
        assertEquals(
            "urn:x:1.0.0",
            out["createSurface"]!!.jsonObject["catalogId"]!!.jsonPrimitive.content,
        )
        val value =
            joined(
                """{"updateComponents": {"surfaceId": "s", "components": [
                  {"id": "a", "component": "Text", "text": "two\nlines"}]}}"""
            )
        assertEquals(
            "two\nlines",
            components(value)[0].jsonObject["text"]!!.jsonPrimitive.content,
        )
    }
}

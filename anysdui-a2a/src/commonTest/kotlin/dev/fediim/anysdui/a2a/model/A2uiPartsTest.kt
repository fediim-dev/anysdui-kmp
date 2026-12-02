package dev.fediim.anysdui.a2a.model

import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.protocol.DeleteSurface
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class A2uiPartsTest {

    private val action = Action("submit", "s1", "btn", "2026-09-28T12:00:00Z")
    private val delete = DeleteSurface("s1")

    private fun mime(type: String) = buildJsonObject { put("mimeType", type) }

    private fun encoded(message: dev.fediim.anysdui.protocol.A2uiMessage) =
        A2uiJson.encodeToJsonElement(A2uiMessageSerializer, message)

    @Test
    fun a2uiPartsAreRecognisedByEitherMediaTypeOnBothVersions() {
        // test_is_a2ui_part, plus the deprecated type upstream's SDK still stamps.
        for (type in listOf("application/a2ui+json", "application/json+a2ui")) {
            assertTrue(PartV03.Data(JsonObject(emptyMap()), mime(type)).isA2uiPart(), type)
            assertTrue(PartV10(data = JsonObject(emptyMap()), mediaType = type).isA2uiPart(), type)
            assertTrue(
                PartV10(data = JsonObject(emptyMap()), metadata = mime(type)).isA2uiPart(),
                type,
            )
        }
        assertFalse(PartV03.Data(JsonObject(emptyMap()), mime("application/json")).isA2uiPart())
        assertFalse(PartV03.Text("x", mime("application/a2ui+json")).isA2uiPart())
        assertFalse(PartV10(text = "x", mediaType = "application/a2ui+json").isA2uiPart())
        assertFalse(
            PartV10(
                    data = JsonObject(emptyMap()),
                    mediaType = "application/json",
                    metadata = mime("application/a2ui+json"),
                )
                .isA2uiPart(),
            "mediaType is read first",
        )
    }

    @Test
    fun payloadDecodesOneObjectOrAnArray() {
        assertEquals(listOf(action), decodeA2uiPayload(encoded(action)).map { it.getOrThrow() })
        val array = JsonArray(listOf(encoded(action), encoded(delete)))
        assertEquals(listOf(action, delete), decodeA2uiPayload(array).map { it.getOrThrow() })
    }

    @Test
    fun aBadMessageFailsAloneAtItsIndex() {
        val array = buildJsonArray {
            add(encoded(action))
            add(
                buildJsonObject {
                    put("version", "1.0")
                    put("notAMessage", 1)
                }
            )
            add(encoded(delete))
        }
        val results = decodeA2uiPayload(array)
        assertEquals(3, results.size)
        assertTrue(results[0].isSuccess && results[2].isSuccess)
        assertTrue(results[1].isFailure)
        assertTrue(decodeA2uiPayload(JsonPrimitive("x")).single().isFailure)
    }

    @Test
    fun partsV03SendOneObjectPerMessage() {
        // test_create_a2ui_part: stamped with the current media type.
        val parts = a2uiPartsV03(listOf(action, delete))
        assertEquals(2, parts.size)
        for (part in parts) {
            assertIs<JsonObject>(part.data, "the 0.3 schema types DataPart.data as an object")
            assertTrue(part.isA2uiPart())
            assertEquals(
                "application/a2ui+json",
                part.metadata?.get("mimeType")?.jsonPrimitive?.content,
            )
        }
        val wire = A2aJson.encodeToJsonElement(PartV03.serializer(), parts[0]).jsonObject
        assertEquals("data", wire["kind"]?.jsonPrimitive?.content)
        assertEquals(listOf(action), decodeA2uiPayload(parts[0].data).map { it.getOrThrow() })
    }

    @Test
    fun partV10SendsAnArrayWithBothMediaTypePlaces() {
        val part = a2uiPartV10(listOf(action, delete))
        assertEquals(2, (part.data as JsonArray).size)
        assertEquals("application/a2ui+json", part.mediaType)
        assertEquals(
            "application/a2ui+json",
            part.metadata?.get("mimeType")?.jsonPrimitive?.content,
        )
        assertEquals(listOf(action, delete), decodeA2uiPayload(part.data).map { it.getOrThrow() })
    }
}

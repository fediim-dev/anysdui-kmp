package dev.fediim.anysdui.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

class AnysduiPlatformTest {

    @Test
    fun eachWireValueGivesItsPlatform() {
        assertEquals(AnysduiPlatform.ANDROID, AnysduiPlatform.fromJson(JsonPrimitive("android")))
        assertEquals(AnysduiPlatform.IOS, AnysduiPlatform.fromJson(JsonPrimitive("ios")))
        assertEquals(AnysduiPlatform.DESKTOP, AnysduiPlatform.fromJson(JsonPrimitive("desktop")))
        assertEquals(AnysduiPlatform.WEB, AnysduiPlatform.fromJson(JsonPrimitive("web")))
    }

    @Test
    fun anythingElseGivesNull() {
        val others =
            listOf(
                null,
                JsonNull,
                JsonPrimitive(1),
                JsonPrimitive(true),
                JsonPrimitive(1.5),
                JsonObject(emptyMap()),
                JsonArray(emptyList()),
                JsonPrimitive("tvos"),
                JsonPrimitive("IOS"),
                JsonPrimitive("Android"),
                JsonPrimitive(" ios"),
                JsonPrimitive("x".repeat(10_000)),
            )
        for (element in others) assertNull(
            AnysduiPlatform.fromJson(element),
            element.toString().take(40),
        )
    }

    @Test
    fun keyIsTheWireName() {
        assertEquals("anysduiPlatform", AnysduiPlatform.KEY)
    }
}

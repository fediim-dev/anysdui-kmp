package com.acme.chat.wire

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class ChatFramesTest {
    private val capabilities = buildJsonObject { put("1.0", buildJsonObject { put("x", "y") }) }

    @Test
    fun everyClientFrameRoundTrips() {
        listOf(
                ClientFrame.Hello(capabilities),
                ClientFrame.User("hi"),
                ClientFrame.ActionTaken(buildJsonObject { put("name", "buy") }),
            )
            .forEach { assertEquals(it, decodeClientFrame(encodeFrame(it))) }
    }

    @Test
    fun everyServerFrameRoundTrips() {
        listOf(
                ServerFrame.Bot(
                    listOf(
                        BotPart.Text("hello"),
                        BotPart.A2ui(JsonArray(listOf(JsonObject(emptyMap())))),
                    )
                ),
                ServerFrame.Error("no"),
            )
            .forEach { assertEquals(it, decodeServerFrame(encodeFrame(it))) }
    }

    @Test
    fun unknownTypeAndMalformedJsonDecodeToNull() {
        val unknown = """{"type":"nope","text":"x"}"""
        assertNull(decodeClientFrame(unknown))
        assertNull(decodeServerFrame(unknown))
        assertNull(decodeClientFrame("{not json"))
        assertNull(decodeServerFrame("[1,2]"))
        assertNull(decodeClientFrame(JsonPrimitive("x").toString()))
    }
}

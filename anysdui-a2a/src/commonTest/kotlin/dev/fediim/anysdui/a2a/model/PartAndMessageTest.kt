package dev.fediim.anysdui.a2a.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class PartAndMessageTest {

    @Test
    fun unknownPartKindIsEchoedBoundedAndWithoutControlCharacters() {
        val kind = "evil\nforged log line " + "x".repeat(500)
        val error =
            assertFailsWith<SerializationException> {
                A2aJson.decodeFromString(
                    PartV03.serializer(),
                    """{"kind": "${kind.replace("\n", "\\n")}"}""",
                )
            }
        val message = error.message.orEmpty()
        assertEquals(false, '\n' in message)
        assertEquals(true, message.length < 150, message)
    }

    @Test
    fun partsV03DecodeByKindAndAlwaysEncodeIt() {
        val json =
            """{"kind": "message", "messageId": "m1", "role": "agent", "parts": [
            {"kind": "text", "text": "hi"},
            {"kind": "data", "data": {"a": 1}, "metadata": {"mimeType": "application/json"}},
            {"kind": "file", "file": {"uri": "https://f.example/x.png", "mimeType": "image/png"}},
            {"kind": "file", "file": {"bytes": "aGk=", "name": "hi.txt"}}
        ], "futureField": true}"""
        val message = A2aJson.decodeFromString(MessageV03.serializer(), json)
        assertEquals(RoleV03.AGENT, message.role)
        assertEquals("hi", assertIs<PartV03.Text>(message.parts[0]).text)
        assertIs<PartV03.Data>(message.parts[1])
        assertEquals("https://f.example/x.png", assertIs<PartV03.File>(message.parts[2]).file.uri)
        assertEquals("aGk=", assertIs<PartV03.File>(message.parts[3]).file.bytes)

        val encoded = A2aJson.encodeToJsonElement(MessageV03.serializer(), message).jsonObject
        assertEquals("message", encoded["kind"]?.jsonPrimitive?.content)
        assertEquals(
            listOf("text", "data", "file", "file"),
            (encoded["parts"] as JsonArray).map { it.jsonObject["kind"]?.jsonPrimitive?.content },
        )
    }

    @Test
    fun unknownPartKindV03IsRejected() {
        assertFailsWith<SerializationException> {
            A2aJson.decodeFromString(PartV03.serializer(), """{"kind": "video", "url": "x"}""")
        }
    }

    @Test
    fun partsV10DecodeByMemberPresenceIncludingArrayData() {
        val json =
            """{"messageId": "m1", "role": "ROLE_USER", "parts": [
            {"text": "hi"},
            {"data": [{"a": 1}, {"b": 2}], "mediaType": "application/a2ui+json"},
            {"url": "https://f.example/x.png", "mediaType": "image/png", "filename": "x.png"},
            {"raw": "aGk="}
        ]}"""
        val message = A2aJson.decodeFromString(MessageV10.serializer(), json)
        assertEquals(RoleV10.ROLE_USER, message.role)
        assertEquals("hi", message.parts[0].text)
        assertEquals(2, (message.parts[1].data as JsonArray).size)
        assertEquals("x.png", message.parts[2].filename)
        assertEquals("aGk=", message.parts[3].raw)
        assertEquals(
            A2aJson.parseToJsonElement(json),
            A2aJson.encodeToJsonElement(MessageV10.serializer(), message),
        )
    }

    @Test
    fun taskStatesRoundTripInBothSpellings() {
        for (state in TaskStateV03.entries) {
            val status = TaskStatusV03(state)
            assertEquals(
                status,
                A2aJson.decodeFromString(
                    TaskStatusV03.serializer(),
                    A2aJson.encodeToString(TaskStatusV03.serializer(), status),
                ),
            )
        }
        assertEquals(
            TaskStateV03.INPUT_REQUIRED,
            A2aJson.decodeFromString(TaskStatusV03.serializer(), """{"state": "input-required"}""")
                .state,
        )
        assertEquals(
            TaskStateV03.AUTH_REQUIRED,
            A2aJson.decodeFromString(TaskStatusV03.serializer(), """{"state": "auth-required"}""")
                .state,
        )
        assertEquals(
            TaskStateV10.TASK_STATE_AUTH_REQUIRED,
            A2aJson.decodeFromString(
                    TaskStatusV10.serializer(),
                    """{"state": "TASK_STATE_AUTH_REQUIRED"}""",
                )
                .state,
        )
    }

    @Test
    fun unknownTaskStateFailsThePayload() {
        assertFailsWith<SerializationException> {
            A2aJson.decodeFromString(
                TaskStatusV10.serializer(),
                """{"state": "TASK_STATE_PAUSED"}""",
            )
        }
    }
}

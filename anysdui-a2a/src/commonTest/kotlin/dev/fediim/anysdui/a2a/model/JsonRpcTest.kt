package dev.fediim.anysdui.a2a.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class JsonRpcTest {

    @Test
    fun specSendRequestV03Decodes() {
        val request = A2aJson.decodeFromString(JsonRpcRequest.serializer(), SPEC_SEND_REQUEST_V03)
        assertEquals(A2aMethodsV03.SEND_MESSAGE, request.method)
        assertEquals(JsonPrimitive(1), request.id)
        val params =
            A2aJson.decodeFromJsonElement(
                MessageSendParamsV03.serializer(),
                assertNotNull(request.params),
            )
        assertEquals("tell me a joke", assertIs<PartV03.Text>(params.message.parts.single()).text)
        assertEquals("message", params.message.kind, "an omitted kind defaults")
    }

    @Test
    fun specStreamEventsV03DecodeByKind() {
        val artifact = decodeResultV03(SPEC_STREAM_ARTIFACT_V03)
        val chunk = assertIs<TaskArtifactUpdateEventV03>(artifact)
        assertEquals(true, chunk.lastChunk)
        assertEquals("<section 3...>", assertIs<PartV03.Text>(chunk.artifact.parts.single()).text)

        val status = assertIs<TaskStatusUpdateEventV03>(decodeResultV03(SPEC_STREAM_STATUS_V03))
        assertEquals(TaskStateV03.COMPLETED, status.status.state)
        assertEquals(true, status.final)
    }

    @Test
    fun specStreamResponsesV10SetExactlyOneMember() {
        val (task, artifact, status) =
            SPEC_STREAM_RESPONSES_V10.map {
                A2aJson.decodeFromString(StreamResponseV10.serializer(), it)
            }
        assertEquals(TaskStateV10.TASK_STATE_WORKING, task.task?.status?.state)
        assertEquals(
            "# Climate Change Report\n\n",
            artifact.artifactUpdate?.artifact?.parts?.single()?.text,
        )
        assertEquals(
            "",
            artifact.artifactUpdate?.artifact?.artifactId,
            "ProtoJSON omits a default id",
        )
        assertEquals(TaskStateV10.TASK_STATE_COMPLETED, status.statusUpdate?.status?.state)
        for (response in listOf(task, artifact, status)) {
            assertEquals(
                1,
                listOfNotNull(
                        response.task,
                        response.message,
                        response.statusUpdate,
                        response.artifactUpdate,
                    )
                    .size,
            )
        }
    }

    @Test
    fun specSendMessageResponsesV10Decode() {
        val (completed, inputRequired) =
            SPEC_SEND_RESPONSES_V10.map {
                A2aJson.decodeFromString(SendMessageResponseV10.serializer(), it)
            }
        assertNull(completed.message)
        assertEquals(TaskStateV10.TASK_STATE_COMPLETED, completed.task?.status?.state)
        assertEquals("Weather Report", completed.task?.artifacts?.single()?.name)
        val prompt = assertNotNull(inputRequired.task?.status?.message)
        assertEquals(TaskStateV10.TASK_STATE_INPUT_REQUIRED, inputRequired.task.status.state)
        assertEquals(RoleV10.ROLE_AGENT, prompt.role)
        assertEquals("", prompt.messageId, "ProtoJSON omits a default id")
    }

    @Test
    fun specErrorV10CarriesTheTypedDataArray() {
        val response = A2aJson.decodeFromString(JsonRpcResponse.serializer(), SPEC_ERROR_V10)
        assertNull(response.result)
        val error = assertNotNull(response.error)
        assertEquals(A2aErrorCodes.TASK_NOT_FOUND, error.code)
        val detail = (error.data as JsonArray).single().jsonObject
        assertEquals(
            "type.googleapis.com/google.rpc.ErrorInfo",
            detail["@type"]?.jsonPrimitive?.content,
        )
    }

    @Test
    fun requestEncodesTheJsonRpcVersion() {
        val request = JsonRpcRequest(JsonPrimitive("r1"), A2aMethodsV10.SEND_STREAMING_MESSAGE)
        assertEquals(
            A2aJson.parseToJsonElement(
                """{"id": "r1", "method": "SendStreamingMessage", "jsonrpc": "2.0"}"""
            ),
            A2aJson.encodeToJsonElement(JsonRpcRequest.serializer(), request),
        )
    }

    private fun decodeResultV03(json: String): ResultV03 {
        val response = A2aJson.decodeFromString(JsonRpcResponse.serializer(), json)
        return A2aJson.decodeFromJsonElement(ResultV03.serializer(), assertNotNull(response.result))
    }
}

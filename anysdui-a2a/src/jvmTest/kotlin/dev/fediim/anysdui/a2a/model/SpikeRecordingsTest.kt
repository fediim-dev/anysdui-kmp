package dev.fediim.anysdui.a2a.model

import dev.fediim.anysdui.a2a.adkSdk010Dir
import dev.fediim.anysdui.contract.A2uiSchemas
import dev.fediim.anysdui.protocol.Action
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Replays SPIKE-00's A2A 0.3 recordings (`contract/fixtures/a2a/adk-0.3-a2ui-1.0/`) through
 * the model.
 *
 * The stream-parser files (`03-`…`05b-`) record the agent SDK's parser, not A2A traffic, so they
 * are skipped.
 */
class SpikeRecordingsTest {

    private val dir = File(A2uiSchemas.fixturesDir, "a2a/adk-0.3-a2ui-1.0")

    private val verdicts =
        A2aJson.parseToJsonElement(File(dir, "validation.json").readText())
            .jsonObject
            .getValue("files")
            .jsonObject
            .mapValues { (_, v) -> v.jsonObject["verdict"]?.jsonPrimitive?.content }

    private fun files(suffix: String) =
        dir.listFiles { f -> f.name.endsWith(suffix) }
            .orEmpty()
            .sortedBy { it.name }
            .also { assertTrue(it.isNotEmpty(), "no $suffix recordings in ${dir.absolutePath}") }

    @Test
    fun everyStreamedEventDecodesAndValidA2uiPartsDecodeCleanly() {
        for (file in files(".sse.jsonl")) {
            val lines = file.readLines().filter { it.isNotBlank() }
            assertTrue(
                lines.first().contains("\"_headers\""),
                "${file.name}: first line records the response headers",
            )
            var a2uiMessages = 0
            for ((index, line) in lines.drop(1).withIndex()) {
                val response = A2aJson.decodeFromString(JsonRpcResponse.serializer(), line)
                val result =
                    A2aJson.decodeFromJsonElement(
                        ResultV03.serializer(),
                        assertNotNull(response.result, "${file.name}:${index + 2}"),
                    )
                for (part in partsOf(result).filter { it.isA2uiPart() }) {
                    val decoded = decodeA2uiPayload((part as PartV03.Data).data)
                    a2uiMessages += decoded.size
                    if (verdicts[file.name] == "valid") {
                        decoded.forEachIndexed { i, r ->
                            // The 0.6.0 recordings stay verbatim at "v1.0", which the hard switch
                            // of
                            // #1567 refuses (L5).
                            assertRefusedAsV10(r, "${file.name}:${index + 2} message $i")
                        }
                    }
                }
            }
            if (verdicts[file.name] == "valid")
                assertTrue(
                    a2uiMessages > 0,
                    "${file.name}: a valid recording carries A2UI messages",
                )
        }
    }

    @Test
    fun recordedRequestsDecodeAndActionPartsRoundTrip() {
        for (file in files(".request.json")) {
            val request = A2aJson.decodeFromString(JsonRpcRequest.serializer(), file.readText())
            assertEquals(A2aMethodsV03.STREAM_MESSAGE, request.method, file.name)
            val params =
                A2aJson.decodeFromJsonElement(
                    MessageSendParamsV03.serializer(),
                    assertNotNull(request.params),
                )
            val a2uiParts = params.message.parts.filter { it.isA2uiPart() }
            if (!file.name.startsWith("02-action")) continue
            val recorded = assertIs<PartV03.Data>(a2uiParts.single(), file.name)
            // The 0.6.0 recording is a historical record at "v1.0" and stays refused (L5).
            assertRefusedAsV10(decodeA2uiPayload(recorded.data).single(), file.name)
        }
    }

    @Test
    fun theSdk010ActionRequestsDecodeAndRoundTripVerbatim() {
        for (name in listOf("02-action.request.json", "02-action.session-state.request.json")) {
            val request =
                A2aJson.decodeFromString(
                    JsonRpcRequest.serializer(),
                    File(adkSdk010Dir, name).readText(),
                )
            val params =
                A2aJson.decodeFromJsonElement(
                    MessageSendParamsV03.serializer(),
                    assertNotNull(request.params),
                )
            val recorded = assertIs<PartV03.Data>(params.message.parts.single(), name)
            assertTrue(recorded.isA2uiPart(), name)
            val action =
                assertIs<Action>(decodeA2uiPayload(recorded.data).single().getOrThrow(), name)
            assertEquals(
                recorded,
                a2uiPartsV03(listOf(action)).single(),
                "$name: the renderer sends the recorded part",
            )
        }
    }

    private fun assertRefusedAsV10(result: Result<*>, where: String) {
        val message = result.exceptionOrNull()?.message.orEmpty()
        assertTrue("Unsupported protocol version 'v1.0'" in message, "$where: $message")
    }

    private fun partsOf(result: ResultV03): List<PartV03> =
        when (result) {
            is MessageV03 -> result.parts
            is TaskV03 ->
                result.status.message?.parts.orEmpty() +
                    result.artifacts.orEmpty().flatMap { it.parts } +
                    result.history.orEmpty().flatMap { it.parts }
            is TaskStatusUpdateEventV03 -> result.status.message?.parts.orEmpty()
            is TaskArtifactUpdateEventV03 -> result.artifact.parts
        }
}

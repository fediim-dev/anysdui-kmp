package dev.fediim.anysdui.a2a.replay

import dev.fediim.anysdui.a2a.FakeA2aAgent
import dev.fediim.anysdui.a2a.connectTo
import dev.fediim.anysdui.a2a.model.A2aJson
import dev.fediim.anysdui.a2a.model.AgentCardV10
import dev.fediim.anysdui.a2a.model.JsonRpcRequest
import dev.fediim.anysdui.a2a.model.JsonRpcResponse
import dev.fediim.anysdui.a2a.model.SendMessageRequestV10
import dev.fediim.anysdui.a2a.model.StreamResponseV10
import dev.fediim.anysdui.a2a.specCardV10
import dev.fediim.anysdui.a2a.spikeDir
import dev.fediim.anysdui.contract.A2uiSchemas
import io.ktor.http.ContentType
import io.ktor.server.response.respondText
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * The replay loader's selection and file grammar, and the spec-derived 1.0 fixtures' fidelity to
 * the model.
 */
class ReplayFixturesTest {

    @Test
    fun spikeRecordingsSelectOnlyTheFullyValidConversation() {
        val selection = loadReplay(spikeDir)
        assertEquals(
            listOf(""),
            selection.included.map { it.variant },
            "stream-parser, validation.json and README files are ignored",
        )
        assertEquals(
            listOf("01-user-text", "02-action"),
            selection.included.single().exchanges.map { it.fileStem },
        )
        assertEquals(setOf("no-experiment", "session-state"), selection.excluded.keys)
        for ((variant, reason) in selection.excluded) {
            assertTrue(reason.startsWith("01-user-text.$variant.sse.jsonl: n/a"), reason)
        }
    }

    @Test
    fun jsonResponsesLoadAndOrphansThrow() {
        val dir = Files.createTempDirectory("replay").toFile()
        try {
            File(dir, "00-agent-card.json").writeText("{}")
            File(dir, "01-get-task.request.json")
                .writeText("""{"jsonrpc":"2.0","id":1,"method":"GetTask","params":{"id":"t"}}""")
            File(dir, "01-get-task.response.json")
                .writeText("""{"jsonrpc":"2.0","id":1,"result":{"id":"t"}}""")
            assertIs<ReplayResponse.Json>(
                loadReplay(dir).included.single().exchanges.single().response
            )

            File(dir, "02-orphan.request.json").writeText("{}")
            assertFailsWith<IllegalStateException> { loadReplay(dir) }
            File(dir, "02-orphan.request.json").delete()
            File(dir, "03-orphan.sse.jsonl").writeText("""{"_headers":{}}""")
            assertFailsWith<IllegalStateException> { loadReplay(dir) }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun specDerived10FixturesRoundTripThroughTheModel() {
        val conversation = loadReplay(specDerived10Dir).included.single()
        assertRoundTrips(AgentCardV10.serializer(), conversation.card)
        for (exchange in conversation.exchanges) {
            val request =
                A2aJson.decodeFromJsonElement(JsonRpcRequest.serializer(), exchange.request)
            assertRoundTrips(JsonRpcRequest.serializer(), exchange.request)
            assertRoundTrips(SendMessageRequestV10.serializer(), request.params!!)
            for (event in (exchange.response as ReplayResponse.Sse).events) {
                assertRoundTrips(JsonRpcResponse.serializer(), event)
                assertRoundTrips(StreamResponseV10.serializer(), event.getValue("result"))
            }
        }
    }

    @Test
    fun specDerived10A2uiMessagesValidate() {
        val conversation = loadReplay(specDerived10Dir).included.single()
        val parts =
            conversation.exchanges.flatMap { exchange ->
                val results =
                    (exchange.response as ReplayResponse.Sse).events.map {
                        it.getValue("result").jsonObject
                    }
                val agentParts = results.flatMap { r ->
                    r["artifactUpdate"]
                        ?.jsonObject
                        ?.getValue("artifact")
                        ?.jsonObject
                        ?.getValue("parts") as? JsonArray ?: JsonArray(emptyList())
                }
                val sentParts =
                    exchange.request
                        .getValue("params")
                        .jsonObject
                        .getValue("message")
                        .jsonObject
                        .getValue("parts") as JsonArray
                agentParts + sentParts
            }
        val messages = parts.mapNotNull { it.jsonObject["data"] }.flatMap { it as JsonArray }
        assertEquals(
            5,
            messages.size,
            "createSurface, updateComponents, updateDataModel, action, updateComponents",
        )
        messages.forEach {
            assertEquals(emptyList(), A2uiSchemas.validateEnvelope(it.toString()), "$it")
        }
    }

    private fun <T> assertRoundTrips(
        serializer: kotlinx.serialization.KSerializer<T>,
        json: JsonElement,
    ) {
        val decoded = A2aJson.decodeFromJsonElement(serializer, json)
        assertEquals(
            json,
            A2aJson.encodeToJsonElement(serializer, decoded),
            "a field the model does not know, or a misspelled one",
        )
    }

    /**
     * AC2: a recorded step the driver cannot issue fails the replay; it is never skipped.
     */
    @Test
    fun unsupportedReplayStepFails() {
        val getTask =
            A2aJson.parseToJsonElement(
                    """{"jsonrpc":"2.0","id":3,"method":"GetTask","params":{"id":"task-uuid"}}"""
                )
                .jsonObject
        val exchange =
            ReplayExchange("03-get-task", getTask, ReplayResponse.Json(JsonObject(emptyMap())))
        FakeA2aAgent().use { agent ->
            agent.card = { origin ->
                respondText(specCardV10("$origin/rpc"), ContentType.Application.Json)
            }
            val session = connectTo(agent)
            try {
                val failure = assertFailsWith<IllegalStateException> { exchange.drive(session) }
                assertEquals("unsupported replay step: 03-get-task", failure.message)
            } finally {
                session.close()
            }
            assertEquals(0, agent.requests.size, "nothing is sent for an unsupported step")
        }
    }
}

package dev.fediim.anysdui.a2a

import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.runtime.SurfaceHost
import io.ktor.http.ContentType
import io.ktor.server.response.respondText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Replays SPIKE-00's recorded ADK turns (A2A 0.3) through a session against the fake agent. */
class A2aSessionV03Test {

    private val uuid = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

    private fun spikeAgent() =
        FakeA2aAgent().apply {
            card = { origin ->
                respondText(spikeCardV03("$origin/rpc"), ContentType.Application.Json)
            }
            rpc = { request ->
                val file =
                    if (requests.size == 1) "01-user-text.sse.jsonl" else "02-action.sse.jsonl"
                respondSse(spikeEvents(file, request.id))
            }
        }

    private fun JsonObject.message() = getValue("message").jsonObject

    @Test
    fun twoRecordedTurnsApplyEachPartOnceInOrder() {
        spikeAgent().use { agent ->
            val session = connectTo(agent)
            session.sendText("Show me the sign-up form")
            val turn1 = session.eventsUntil { it.endsTurn() }

            assertEquals(
                listOf(A2aTaskState.SUBMITTED, A2aTaskState.WORKING, A2aTaskState.COMPLETED),
                turn1.filterIsInstance<A2aSessionEvent.TaskState>().map { it.state },
            )
            assertEquals(
                listOf("Here is the sign-up form."),
                turn1.filterIsInstance<A2aSessionEvent.Text>().map { it.text },
            )
            val applied = turn1.filterIsInstance<A2aSessionEvent.A2ui>().flatMap { it.messages }
            assertEquals(
                listOf(CreateSurface::class, UpdateComponents::class, UpdateDataModel::class),
                applied.map { it::class },
            )

            val action =
                Action(
                    "submit",
                    "spike_form",
                    "submit",
                    "2026-09-28T12:00:00Z",
                    JsonObject(mapOf("email" to JsonPrimitive("ada@example.com"))),
                )
            session.sendA2ui(listOf(action))
            val turn2 = session.eventsUntil { it.endsTurn() }
            assertEquals(
                listOf("Thanks, you are on the list."),
                turn2.filterIsInstance<A2aSessionEvent.Text>().map { it.text },
            )
            assertEquals(
                1,
                turn2
                    .filterIsInstance<A2aSessionEvent.A2ui>()
                    .flatMap { it.messages }
                    .filterIsInstance<UpdateComponents>()
                    .size,
            )
            assertTrue(
                turn2.none { it is A2aSessionEvent.A2ui && it.messages.any { m -> m is Action } },
                "the user-role echo is ignored",
            )
            session.close()

            val (first, second) = agent.requests
            assertEquals(
                "https://a2ui.org/a2a-extension/a2ui/v1.0",
                first.headers["x-a2a-extensions"],
            )
            assertNull(first.headers["a2a-version"])
            assertEquals("message/stream", first.method)
            assertNull(
                first.params.message()["contextId"],
                "the client never generates a contextId",
            )
            assertEquals(
                spikeResult("01-user-text.sse.jsonl").getValue("contextId").jsonPrimitive.content,
                second.params.message().getValue("contextId").jsonPrimitive.content,
            )
            assertNull(second.params.message()["taskId"], "the task is not input-required")
            val ids =
                listOf(first, second).map {
                    it.params.message().getValue("messageId").jsonPrimitive.content
                }
            assertTrue(ids.all(uuid::matches), "$ids")
            assertNotEquals(ids[0], ids[1])
            for (request in listOf(first, second)) {
                val metadata = request.params.message().getValue("metadata").jsonObject
                assertEquals(
                    listOf(BASIC_CATALOG),
                    metadata
                        .getValue("a2uiRendererCapabilities")
                        .jsonObject
                        .getValue("1.0")
                        .jsonObject
                        .getValue("supportedCatalogIds")
                        .jsonArray
                        .map { it.jsonPrimitive.content },
                )
                assertFalse(
                    "a2uiRendererDataModel" in metadata,
                    "no data model without sendDataModel surfaces",
                )
            }
            val sentAction = second.params.message().getValue("parts").jsonArray.single().jsonObject
            assertEquals(
                "application/a2ui+json",
                sentAction
                    .getValue("metadata")
                    .jsonObject
                    .getValue("mimeType")
                    .jsonPrimitive
                    .content,
            )
            assertEquals(
                "submit",
                sentAction
                    .getValue("data")
                    .jsonObject
                    .getValue("action")
                    .jsonObject
                    .getValue("name")
                    .jsonPrimitive
                    .content,
            )
        }
    }

    @Test
    fun dataModelOfSendDataModelSurfacesOnlyIsSent() {
        spikeAgent().use { agent ->
            val host = SurfaceHost()
            host.apply(
                CreateSurface(
                    "shared",
                    BASIC_CATALOG,
                    sendDataModel = true,
                    dataModel = JsonObject(mapOf("email" to JsonPrimitive("a@b.c"))),
                )
            )
            host.apply(
                CreateSurface(
                    "private",
                    BASIC_CATALOG,
                    dataModel = JsonObject(mapOf("secret" to JsonPrimitive("x"))),
                )
            )
            val provider = {
                host.surfaces
                    .filterValues { it.sendDataModel }
                    .mapValues { it.value.dataModel.root }
            }

            val session = connectTo(agent)
            session.sendText("hi", provider())
            session.eventsUntil { it.endsTurn() }
            session.close()

            val model =
                agent.requests
                    .single()
                    .params
                    .message()
                    .getValue("metadata")
                    .jsonObject
                    .getValue("a2uiRendererDataModel")
                    .jsonObject
            assertEquals("1.0", model.getValue("version").jsonPrimitive.content)
            assertEquals(setOf("shared"), model.getValue("surfaces").jsonObject.keys)
            assertEquals(
                "a@b.c",
                model
                    .getValue("surfaces")
                    .jsonObject
                    .getValue("shared")
                    .jsonObject
                    .getValue("email")
                    .jsonPrimitive
                    .content,
            )
        }
    }
}

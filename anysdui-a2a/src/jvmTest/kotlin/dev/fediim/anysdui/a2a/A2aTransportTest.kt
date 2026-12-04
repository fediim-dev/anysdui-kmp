package dev.fediim.anysdui.a2a

import dev.fediim.anysdui.a2a.model.A2aJson
import dev.fediim.anysdui.a2a.model.PartV10
import dev.fediim.anysdui.a2a.model.a2uiPartV10
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.FunctionResult
import dev.fediim.anysdui.protocol.RendererFunctionResponse
import dev.fediim.anysdui.runtime.SurfaceHost
import io.ktor.http.ContentType
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.response.respondText
import io.ktor.utils.io.writeStringUtf8
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** [A2aTransport] between a real `SurfaceHost` and the fake A2A 1.0 agent. */
class A2aTransportTest {

    private val surface =
        A2aJson.encodeToString(
            PartV10.serializer(),
            a2uiPartV10(listOf(CreateSurface("s", BASIC_CATALOG))),
        )

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out waiting for $what" }
            Thread.sleep(10)
        }
    }

    private fun parts(request: FakeA2aAgent.Recorded) =
        request.params.getValue("message").jsonObject.getValue("parts").jsonArray

    @Test
    fun rendererMessagesGoBackInTheSameContextAndLocalErrorsStayLocal() {
        FakeA2aAgent().use { agent ->
            agent.card = { origin ->
                respondText(specCardV10("$origin/rpc"), ContentType.Application.Json)
            }
            agent.rpc = { request ->
                if (agent.requests.size == 1) {
                    respondBytesWriter(ContentType.Text.EventStream) {
                        writeStringUtf8(
                            "data: ${rpcResult(request.id, """{"statusUpdate":{"taskId":"task-uuid","contextId":"ctx-1","status":{"state":"TASK_STATE_WORKING","message":{"role":"ROLE_AGENT","parts":[$surface]}}}}""")}\n\n"
                        )
                        flush()
                        delay(800) // the renderer sends while this turn is still streaming
                        writeStringUtf8(
                            "data: ${rpcResult(request.id, """{"statusUpdate":{"taskId":"task-uuid","contextId":"ctx-1","status":{"state":"TASK_STATE_INPUT_REQUIRED"}}}""")}\n\n"
                        )
                        flush()
                    }
                } else {
                    respondSse(
                        listOf(
                            rpcResult(
                                request.id,
                                """{"statusUpdate":{"taskId":"task-uuid","contextId":"ctx-1","status":{"state":"TASK_STATE_COMPLETED"}}}""",
                            )
                        )
                    )
                }
            }
            val events = CopyOnWriteArrayList<A2aSessionEvent>()
            val transport = A2aTransport(connectTo(agent), onEvent = { events += it })
            val host = SurfaceHost(transport = transport)
            val scope = CoroutineScope(Dispatchers.Default)
            scope.launch { transport.incoming.collect { host.apply(it) } }

            transport.sendText("show the form")
            waitUntil("the agent's surface") { host.surfaces.containsKey("s") }
            val submit = Action("submit", "s", "button", "2026-09-30T00:00:00Z")
            val cancel = Action("cancel", "s", "button", "2026-09-30T00:00:01Z")
            transport.send(submit)
            transport.send(cancel)
            waitUntil("the batched turn") {
                events.any { it is A2aSessionEvent.TaskState && it.state == A2aTaskState.COMPLETED }
            }

            val second = agent.requests[1]
            val message = second.params.getValue("message").jsonObject
            assertEquals("ctx-1", message.getValue("contextId").jsonPrimitive.content)
            assertEquals(
                "task-uuid",
                message.getValue("taskId").jsonPrimitive.content,
                "the task was input-required",
            )
            val batch = parts(second).single().jsonObject.getValue("data").jsonArray
            assertEquals(
                listOf("submit", "cancel"),
                batch.map {
                    it.jsonObject
                        .getValue("action")
                        .jsonObject
                        .getValue("name")
                        .jsonPrimitive
                        .content
                },
            )

            host.callAgentFunction(
                "s",
                "lookup",
                JsonObject(mapOf("q" to JsonPrimitive("x"))),
                catalogId = null,
                timeoutMs = 0,
            )
            transport.send(RendererFunctionResponse("fc-1", FunctionResult.Value(JsonPrimitive(1))))
            waitUntil("the function turns") {
                agent.requests.size >= 3 &&
                    events.count {
                        it is A2aSessionEvent.TaskState && it.state == A2aTaskState.COMPLETED
                    } >= 1
            }
            waitUntil("both function messages sent") {
                agent.requests
                    .drop(2)
                    .flatMap { parts(it) }
                    .flatMap { it.jsonObject.getValue("data").jsonArray }
                    .map { it.jsonObject.keys - "version" }
                    .flatten()
                    .toSet()
                    .containsAll(listOf("callAgentFunction", "rendererFunctionResponse"))
            }
            for (later in agent.requests.drop(2)) {
                assertNull(
                    later.params.getValue("message").jsonObject["taskId"],
                    "the task completed, so no taskId",
                )
            }

            val sentBefore = agent.requests.size
            host.apply(
                CreateSurface("s", BASIC_CATALOG)
            ) // duplicate id: the host emits a local A2uiError
            waitUntil("the local error") {
                events.any { it is A2aSessionEvent.A2ui && it.messages.single() is A2uiError }
            }
            Thread.sleep(200)
            assertEquals(sentBefore, agent.requests.size, "an A2uiError is never sent to the agent")
            assertFalse(agent.requests.flatMap { parts(it) }.toString().contains("\"error\""))

            scope.cancel()
            transport.close()
        }
    }

    @Test
    fun sendsBeyondTheQueueFailWithQueueFull() {
        FakeA2aAgent().use { agent ->
            agent.card = { origin ->
                respondText(specCardV10("$origin/rpc"), ContentType.Application.Json)
            }
            agent.rpc = { request ->
                respondBytesWriter(ContentType.Text.EventStream) {
                    writeStringUtf8(
                        "data: ${rpcResult(request.id, """{"task":{"id":"t","status":{"state":"TASK_STATE_WORKING"}}}""")}\n\n"
                    )
                    flush()
                    delay(2_000)
                }
            }
            val session = connectTo(agent, A2aLimits(maxQueuedOutbound = 1))
            session.sendText("first")
            session.eventsUntil { it is A2aSessionEvent.TaskState } // the first turn is streaming
            session.sendText("queued")
            session.sendText("overflow")
            val failed =
                assertIs<A2aSessionEvent.Failed>(
                    session.eventsUntil { it is A2aSessionEvent.Failed }.last()
                )
            assertEquals(A2aErrorKind.QUEUE_FULL, failed.error.kind)
            assertTrue(agent.requests.size == 1)
            session.close()
        }
    }

    private val openTurnValidator =
        dev.fediim.anysdui.validation.CatalogValidator.fromJsonString(
            """{ "catalogId": "$BASIC_CATALOG", "components": {
            "Column": { "type": "object", "properties": { "children": { "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/ChildList" } } },
            "Text": { "type": "object", "properties": { "text": { "type": "string" } } }
        } }"""
        )

    private fun component(id: String, component: String, extra: String) =
        A2aJson.parseToJsonElement("""{"id":"$id","component":"$component"$extra}""").jsonObject

    private fun partOf(vararg messages: dev.fediim.anysdui.protocol.A2uiMessage) =
        A2aJson.encodeToString(PartV10.serializer(), a2uiPartV10(messages.toList()))

    private fun working(part: String) =
        """{"statusUpdate":{"taskId":"t","status":{"state":"TASK_STATE_WORKING","message":{"role":"ROLE_AGENT","parts":[$part]}}}}"""

    private val completed =
        """{"statusUpdate":{"taskId":"t","status":{"state":"TASK_STATE_COMPLETED"}}}"""

    /** Runs one turn of [updates] into a STRICT host; [signal] wires the turn callbacks. */
    private fun openTurn(
        updates: List<String>,
        signal: Boolean,
        check: (SurfaceHost, List<A2aSessionEvent>) -> Unit,
    ) {
        FakeA2aAgent().use { agent ->
            agent.card = { origin ->
                respondText(specCardV10("$origin/rpc"), ContentType.Application.Json)
            }
            agent.rpc = { request -> respondSse(updates.map { rpcResult(request.id, it) }) }
            val events = CopyOnWriteArrayList<A2aSessionEvent>()
            lateinit var host: SurfaceHost
            val transport =
                if (signal)
                    A2aTransport(
                        connectTo(agent),
                        onEvent = { events += it },
                        onTurnStart = { host.beginTurn() },
                        onTurnEnd = { host.endTurn() },
                    )
                else A2aTransport(connectTo(agent), onEvent = { events += it })
            host =
                SurfaceHost(
                    transport = transport,
                    validator = openTurnValidator,
                    validationMode = dev.fediim.anysdui.validation.ValidationMode.STRICT,
                )
            val scope = CoroutineScope(Dispatchers.Default)
            scope.launch { transport.incoming.collect { host.apply(it) } }
            transport.sendText("go")
            waitUntil("the turn to end") { events.any { it is A2aSessionEvent.TurnEnded } }
            check(host, events.toList())
            scope.cancel()
            transport.close()
        }
    }

    private val parent =
        CreateSurface(
            "s",
            BASIC_CATALOG,
            components = listOf(component("root", "Column", ""","children":["kid"]""")),
        )

    private val child =
        dev.fediim.anysdui.protocol.UpdateComponents(
            "s",
            listOf(component("kid", "Text", ""","text":"hi"""")),
        )

    @Test
    fun aChildInALaterUpdateOfTheSameTurnIsAcceptedWithATurnSignal() {
        openTurn(
            listOf(working(partOf(parent)), working(partOf(child)), completed),
            signal = true,
        ) { host, _ ->
            assertEquals(setOf("root", "kid"), host.surfaces.getValue("s").components.keys.toSet())
            assertEquals(emptyList(), host.emittedErrors.toList())
        }
    }

    @Test
    fun aChildThatIsNeverSentIsReportedWhenTheTurnEnds() {
        openTurn(listOf(working(partOf(parent)), completed), signal = true) { host, _ ->
            assertEquals(listOf(A2uiError.DANGLING_REFERENCE), host.emittedErrors.map { it.code })
            assertTrue("root" in host.surfaces.getValue("s").components.keys)
        }
    }

    @Test
    fun aLaterEventOfTheSameTurnDoesNotForgetAnEarlierDanglingSurface() {
        val unrelated = dev.fediim.anysdui.protocol.UpdateDataModel("s", "/a", JsonPrimitive(1))
        openTurn(
            listOf(working(partOf(parent)), working(partOf(unrelated)), completed),
            signal = true,
        ) { host, _ ->
            assertEquals(listOf(A2uiError.DANGLING_REFERENCE), host.emittedErrors.map { it.code })
        }
    }

    @Test
    fun withoutATurnSignalADanglingChildIsRejectedAtOnce() {
        openTurn(
            listOf(working(partOf(parent)), working(partOf(child)), completed),
            signal = false,
        ) { host, _ ->
            waitUntil("the rejection") { host.emittedErrors.isNotEmpty() }
            assertEquals(A2uiError.DANGLING_REFERENCE, host.emittedErrors.first().code)
            assertFalse("root" in (host.surfaces["s"]?.components?.keys ?: emptySet()))
        }
    }
}

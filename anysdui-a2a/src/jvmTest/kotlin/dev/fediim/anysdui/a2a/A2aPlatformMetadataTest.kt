package dev.fediim.anysdui.a2a

import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.protocol.AnysduiPlatform
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.http.ContentType
import io.ktor.server.response.respondText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * #1892: every message's `metadata` carries the `anysduiPlatform` hint beside an unchanged
 * `a2uiRendererCapabilities`; `platform = null` sends none.
 */
class A2aPlatformMetadataTest {

    /** What `a2uiRendererCapabilities` serialised to before #1892, for `listOf(BASIC_CATALOG)`. */
    private val capabilitiesBefore =
        """{"1.0":{"supportedCatalogIds":["https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json"]}}"""

    private fun agentV10() =
        FakeA2aAgent().apply {
            card = { origin ->
                respondText(specCardV10("$origin/rpc"), ContentType.Application.Json)
            }
            rpc = { request ->
                respondSse(
                    listOf(
                        rpcResult(
                            request.id,
                            // A task per turn: the session reports a repeated (task, state) once.
                            """{"statusUpdate":{"taskId":"task-${requests.size}","status":{"state":"TASK_STATE_COMPLETED"}}}""",
                        )
                    )
                )
            }
        }

    private fun agentV03() =
        FakeA2aAgent().apply {
            card = { origin ->
                respondText(spikeCardV03("$origin/rpc"), ContentType.Application.Json)
            }
            rpc = { request -> respondSse(spikeEvents("01-user-text.sse.jsonl", request.id)) }
        }

    /** Connects like [connectTo], with [platform] given only when [setPlatform] is true. */
    private fun connect(
        agent: FakeA2aAgent,
        setPlatform: Boolean = false,
        platform: AnysduiPlatform? = null,
    ): A2aSession = runBlocking {
        val connection =
            if (setPlatform)
                A2aAgentConnection(
                    agent.origin,
                    listOf(BASIC_CATALOG),
                    OkHttp.create(),
                    allowInsecureLoopback = true,
                    platform = platform,
                )
            else
                A2aAgentConnection(
                    agent.origin,
                    listOf(BASIC_CATALOG),
                    OkHttp.create(),
                    allowInsecureLoopback = true,
                )
        connection.apply { retryBaseDelayMs = 10 }.connect()
    }

    private fun FakeA2aAgent.metadata(index: Int = 0): JsonObject =
        requests[index].params.getValue("message").jsonObject.getValue("metadata").jsonObject

    private fun A2aSession.textTurn() {
        sendText("go")
        eventsUntil { it.endsTurn() }
    }

    @Test
    fun defaultSendsDesktopOnTextAndA2uiTurnsBesideUnchangedCapabilities() {
        agentV10().use { agent ->
            val session = connect(agent)
            session.textTurn()
            val action =
                Action(
                    "submit",
                    "form",
                    "submit",
                    "2026-09-28T12:00:00Z",
                    JsonObject(mapOf("email" to JsonPrimitive("ada@example.com"))),
                )
            session.sendA2ui(
                listOf(action),
                mapOf("form" to JsonObject(mapOf("email" to JsonPrimitive("ada@example.com")))),
            )
            session.eventsUntil { it.endsTurn() }
            session.close()

            val text = agent.metadata(0)
            assertEquals("desktop", text.getValue(AnysduiPlatform.KEY).jsonPrimitive.content)
            assertEquals(capabilitiesBefore, text.getValue("a2uiRendererCapabilities").toString())
            assertEquals(setOf("a2uiRendererCapabilities", AnysduiPlatform.KEY), text.keys)

            val a2ui = agent.metadata(1)
            assertEquals("desktop", a2ui.getValue(AnysduiPlatform.KEY).jsonPrimitive.content)
            assertEquals(capabilitiesBefore, a2ui.getValue("a2uiRendererCapabilities").toString())
            assertEquals(
                listOf("a2uiRendererCapabilities", AnysduiPlatform.KEY, "a2uiRendererDataModel"),
                a2ui.keys.toList(),
            )
        }
    }

    @Test
    fun overrideSendsTheGivenPlatform() {
        agentV10().use { agent ->
            val session = connect(agent, setPlatform = true, platform = AnysduiPlatform.IOS)
            session.textTurn()
            session.close()

            val metadata = agent.metadata()
            assertEquals("ios", metadata.getValue(AnysduiPlatform.KEY).jsonPrimitive.content)
            assertEquals(
                capabilitiesBefore,
                metadata.getValue("a2uiRendererCapabilities").toString(),
            )
        }
    }

    @Test
    fun nullPlatformOmitsTheKey() {
        agentV10().use { agent ->
            val session = connect(agent, setPlatform = true, platform = null)
            session.textTurn()
            session.close()

            val metadata = agent.metadata()
            assertEquals(setOf("a2uiRendererCapabilities"), metadata.keys)
            assertEquals(
                capabilitiesBefore,
                metadata.getValue("a2uiRendererCapabilities").toString(),
            )
        }
    }

    @Test
    fun a03CardCarriesTheKeyToo() {
        agentV03().use { agent ->
            val session = connect(agent)
            session.textTurn()
            session.close()

            assertEquals("message/stream", agent.requests.single().method)
            val metadata = agent.metadata()
            assertEquals("desktop", metadata.getValue(AnysduiPlatform.KEY).jsonPrimitive.content)
            assertEquals(
                capabilitiesBefore,
                metadata.getValue("a2uiRendererCapabilities").toString(),
            )
        }
    }
}

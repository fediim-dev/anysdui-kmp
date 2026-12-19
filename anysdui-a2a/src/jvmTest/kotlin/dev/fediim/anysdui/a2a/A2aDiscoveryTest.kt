package dev.fediim.anysdui.a2a

import dev.fediim.anysdui.a2a.model.A2aJson
import dev.fediim.anysdui.contract.A2uiSchemas
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

class A2aDiscoveryTest {

    private fun agentServing(card: (rpcUrl: String) -> String) =
        FakeA2aAgent().apply {
            this.card = { origin -> respondText(card("$origin/rpc"), ContentType.Application.Json) }
        }

    private fun failure(agent: FakeA2aAgent, limits: A2aLimits = A2aLimits()): A2aErrorKind =
        assertFailsWith<A2aException> { connectTo(agent, limits) }.error.kind

    @Test
    fun spikeCardNegotiatesA2a03() {
        agentServing(::spikeCardV03).use { agent ->
            val session = connectTo(agent)
            assertEquals(A2aVersion.V0_3, session.negotiatedVersion)
            session.close()
        }
    }

    @Test
    fun specCardPicksTheFirstJsonRpcEntryAndIgnoresUnusedInterfacesOnOtherHosts() {
        agentServing { specCardV10(it) }
            .use { agent ->
                val session = connectTo(agent)
                assertEquals(A2aVersion.V1_0, session.negotiatedVersion)
                session.close()
            }
    }

    @Test
    fun cardCapIsExactAndEnforcedWhileReading() {
        agentServing(::spikeCardV03).use { agent ->
            val size = spikeCardV03(agent.rpcUrl).encodeToByteArray().size
            connectTo(agent, A2aLimits(maxCardBytes = size)).close()
            assertEquals(A2aErrorKind.TOO_LARGE, failure(agent, A2aLimits(maxCardBytes = size - 1)))
        }
    }

    @Test
    fun redirectOnTheCardFetchFailsAndTheTargetIsNeverRequested() {
        FakeA2aAgent().use { agent ->
            agent.card = { origin ->
                response.header(HttpHeaders.Location, "$origin/elsewhere")
                respondText("", status = HttpStatusCode.Found)
            }
            assertEquals(A2aErrorKind.REDIRECT, failure(agent))
            assertEquals(0, agent.redirectHits.get())
        }
    }

    @Test
    fun cardThatNeverArrivesIsUnreachableAfterThreeAttempts() {
        val hits = java.util.concurrent.atomic.AtomicInteger()
        FakeA2aAgent().use { agent ->
            agent.card = { origin ->
                hits.incrementAndGet()
                kotlinx.coroutines.delay(1_000)
                respondText(spikeCardV03("$origin/rpc"), ContentType.Application.Json)
            }
            assertEquals(A2aErrorKind.UNREACHABLE, failure(agent, A2aLimits(readTimeoutMs = 200)))
            assertEquals(3, hits.get())
        }
    }

    @Test
    fun nonStreamingAgentIsUnsupported() {
        agentServing { specCardV10(it, streaming = false) }
            .use { agent ->
                assertEquals(A2aErrorKind.UNSUPPORTED_AGENT, failure(agent))
            }
    }

    @Test
    fun selectedInterfaceOnAnotherOriginIsRefused() {
        agentServing { rpcUrl -> specCardV10(rpcUrl.replace("127.0.0.1", "localhost")) }
            .use { agent ->
                assertEquals(A2aErrorKind.INVALID_ORIGIN, failure(agent))
            }
    }

    @Test
    fun originWithAPathIsRefused() {
        val error =
            assertFailsWith<A2aException> {
                kotlinx.coroutines.runBlocking {
                    A2aAgentConnection(
                            "https://agent.example.com/a2a",
                            emptyList(),
                            io.ktor.client.engine.okhttp.OkHttp.create(),
                        )
                        .connect()
                }
            }
        assertEquals(A2aErrorKind.INVALID_ORIGIN, error.error.kind)
    }

    private val a2uiV10 = "https://a2ui.org/a2a-extension/a2ui/v1.0"

    /** The spec card with its A2UI extension entries replaced by [extensions] (JSON array text). */
    private fun cardWithExtensions(rpcUrl: String, extensions: String): String {
        val card = A2aJson.parseToJsonElement(specCardV10(rpcUrl)).jsonObject
        val capabilities =
            JsonObject(
                card.getValue("capabilities").jsonObject +
                    ("extensions" to A2aJson.parseToJsonElement(extensions))
            )
        return JsonObject(card + ("capabilities" to capabilities)).toString()
    }

    @Test
    fun recordedServerCardGivesTheExtensionAndItsEightCatalogIds() {
        val recorded =
            A2aJson.parseToJsonElement(
                    java.io
                        .File(
                            A2uiSchemas.fixturesDir,
                            "a2a/anysdui-server-1.0/00-agent-card.json",
                        )
                        .readText()
                )
                .jsonObject
        val expected =
            recorded
                .getValue("capabilities")
                .jsonObject
                .getValue("extensions")
                .let { it as JsonArray }
                .single()
                .jsonObject
                .getValue("params")
                .jsonObject
                .getValue("supportedCatalogIds")
                .let { it as JsonArray }
                .map { it.toString().trim('"') }
        assertEquals(8, expected.size)
        agentServing { rpcUrl ->
            val interfaces =
                JsonArray(
                    listOf(
                        JsonObject(
                            recorded
                                .getValue("supportedInterfaces")
                                .let { it as JsonArray }[0]
                                .jsonObject +
                                ("url" to kotlinx.serialization.json.JsonPrimitive(rpcUrl))
                        )
                    )
                )
            JsonObject(recorded + ("supportedInterfaces" to interfaces)).toString()
        }
            .use { agent ->
                val session = connectTo(agent)
                assertEquals(a2uiV10, session.a2uiExtensionUri)
                assertEquals(expected, session.agentCatalogIds)
                session.close()
            }
    }

    @Test
    fun cardWithoutAnA2uiExtensionGivesNullAndNoIds() {
        agentServing { cardWithExtensions(it, "[]") }
            .use { agent ->
                val session = connectTo(agent)
                assertNull(session.a2uiExtensionUri)
                assertEquals(emptyList(), session.agentCatalogIds)
                session.close()
            }
    }

    @Test
    fun flatUpstreamParamsAreRead() {
        val extensions =
            """[{"uri":"$a2uiV10","params":{"supportedCatalogIds":["urn:a:1","urn:b:1"]}}]"""
        agentServing { cardWithExtensions(it, extensions) }
            .use { agent ->
                val session = connectTo(agent)
                assertEquals(a2uiV10, session.a2uiExtensionUri)
                assertEquals(listOf("urn:a:1", "urn:b:1"), session.agentCatalogIds)
                session.close()
            }
    }

    @Test
    fun cardAdvertisingOnlyAnUnrequestedVersionGivesNullAndNoIds() {
        val extensions =
            """[{"uri":"https://a2ui.org/a2a-extension/a2ui/v2.0","params":{"supportedCatalogIds":["urn:a:1"]}}]"""
        agentServing { cardWithExtensions(it, extensions) }
            .use { agent ->
                val session = connectTo(agent)
                assertNull(session.a2uiExtensionUri)
                assertEquals(emptyList(), session.agentCatalogIds)
                session.close()
            }
    }
}

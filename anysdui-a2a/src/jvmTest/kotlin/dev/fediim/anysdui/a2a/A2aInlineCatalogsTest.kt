package dev.fediim.anysdui.a2a

import dev.fediim.anysdui.a2a.model.A2aJson
import dev.fediim.anysdui.a2a.model.AgentExtension
import dev.fediim.anysdui.a2a.model.a2uiAgentExtension
import dev.fediim.anysdui.a2a.model.a2uiExtensionUri
import io.ktor.http.ContentType
import io.ktor.server.response.respondText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** #433: the client sends `inlineCatalogs` only when the agent's card accepts them. */
class A2aInlineCatalogsTest {

    /** A fresh task id per turn: the session reports one `(task, state)` pair only once. */
    private fun completed(taskId: String) =
        """{"statusUpdate":{"taskId":"$taskId","status":{"state":"TASK_STATE_COMPLETED"}}}"""

    private fun completed03(taskId: String) =
        """{"kind":"status-update","taskId":"$taskId","contextId":"c","status":{"state":"completed"},"final":true}"""

    private val idA = "urn:test:a"
    private val idB = "urn:test:b"
    private val idC = "urn:test:c"
    private val idD = "urn:test:d"
    private val idX = "urn:test:x"

    private val limitBytes = 256 * 1024

    private fun catalog(id: String, pad: String = "") = buildJsonObject {
        put("catalogId", id)
        put("pad", pad)
    }

    private fun extension(ids: List<String> = emptyList(), accepts: Boolean = false): JsonElement =
        A2aJson.encodeToJsonElement(AgentExtension.serializer(), a2uiAgentExtension(ids, accepts))

    /** The flat form upstream's agent SDK writes: the fields directly under `params`. */
    private fun flatExtension(ids: List<String>, accepts: Boolean): JsonElement = buildJsonObject {
        put("uri", a2uiExtensionUri("1.0"))
        put(
            "params",
            buildJsonObject {
                put("supportedCatalogIds", JsonArray(ids.map(::JsonPrimitive)))
                put("acceptsInlineCatalogs", accepts)
            },
        )
    }

    private fun withExtensions(card: String, extensions: List<JsonElement>): String {
        val parsed = A2aJson.parseToJsonElement(card).jsonObject
        val capabilities =
            JsonObject(
                parsed.getValue("capabilities").jsonObject + ("extensions" to JsonArray(extensions))
            )
        return JsonObject(parsed + ("capabilities" to capabilities)).toString()
    }

    private fun card10(rpcUrl: String, extensions: List<JsonElement>) =
        withExtensions(specCardV10(rpcUrl), extensions)

    private fun agent(
        cardFor: (String) -> String,
        extended: ((String) -> String)? = null,
    ): FakeA2aAgent =
        FakeA2aAgent().apply {
            card = { origin -> respondText(cardFor("$origin/rpc"), ContentType.Application.Json) }
            rpc = { request ->
                if (extended != null && request.method == "GetExtendedAgentCard") {
                    respondText(
                        rpcResult(request.id, extended("$origin/rpc")),
                        ContentType.Application.Json,
                    )
                } else {
                    val taskId = "t${requests.size}"
                    val result =
                        if (request.method == "message/stream") completed03(taskId)
                        else completed(taskId)
                    respondSse(listOf(rpcResult(request.id, result)))
                }
            }
        }

    private fun v10(request: FakeA2aAgent.Recorded): JsonObject =
        request.params
            .getValue("message")
            .jsonObject
            .getValue("metadata")
            .jsonObject
            .getValue("a2uiRendererCapabilities")
            .jsonObject
            .getValue("1.0")
            .jsonObject

    private fun sent(request: FakeA2aAgent.Recorded): List<JsonElement>? =
        v10(request)["inlineCatalogs"]?.jsonArray

    /** Runs [turns] turns over a fresh session and returns the requests the agent recorded. */
    private fun turns(
        agent: FakeA2aAgent,
        catalogIds: List<String>,
        inlineCatalogs: Map<String, JsonObject>,
        turns: Int = 1,
        credentials: A2aCredentials? = null,
    ): List<FakeA2aAgent.Recorded> {
        val session =
            connectTo(
                agent,
                catalogIds = catalogIds,
                credentials = credentials,
                inlineCatalogs = inlineCatalogs,
            )
        repeat(turns) {
            session.sendText("go")
            session.eventsUntil { it.endsTurn() }
        }
        session.close()
        return agent.requests.filter { it.method != "GetExtendedAgentCard" }
    }

    @Test
    fun nothingIsSentWhenTheCardDoesNotAccept() {
        val map = mapOf(idA to catalog(idA))
        val cards =
            listOf(
                "no params" to { url: String -> specCardV10(url) },
                "ids without the flag" to
                    { url: String ->
                        card10(url, listOf(extension(listOf(idB))))
                    },
                "no A2UI extension" to { url: String -> card10(url, emptyList()) },
            )
        for ((name, cardFor) in cards) {
            agent(cardFor).use { agent ->
                val request = turns(agent, listOf(idA), map).single()
                assertNull(sent(request), name)
                assertEquals(
                    listOf<JsonElement>(JsonPrimitive(idA)),
                    v10(request).getValue("supportedCatalogIds").jsonArray.toList(),
                    name,
                )
            }
        }
        // Control: the same map against an accepting card is sent.
        agent(cardFor = { url -> card10(url, listOf(extension(emptyList(), accepts = true))) })
            .use { agent ->
                assertEquals(
                    listOf<JsonElement>(catalog(idA)),
                    sent(turns(agent, listOf(idA), map).single()),
                )
            }
    }

    @Test
    fun aFlatCardWithoutSupportedCatalogIdsStillSendsInlineCatalogs() {
        // The agent's supportedCatalogIds is optional (A2UI extension spec); the flat params are
        // what a card written by upstream's agent SDK and by this server carries.
        val flat = buildJsonObject {
            put("uri", a2uiExtensionUri("1.0"))
            put("params", buildJsonObject { put("acceptsInlineCatalogs", true) })
        }
        agent(cardFor = { url -> card10(url, listOf(flat)) }).use { agent ->
            assertEquals(
                listOf<JsonElement>(catalog(idA)),
                sent(turns(agent, listOf(idA), mapOf(idA to catalog(idA))).single()),
            )
        }
    }

    @Test
    fun theExtendedCardDecidesWhenItReplacesThePublicCard() {
        agent(
                cardFor = { url ->
                    withExtensions(
                        bearerCardV10(
                            url,
                            extendedAgentCard = true,
                            tenant = "tenant-1",
                        ),
                        listOf(extension(emptyList(), accepts = true)),
                    )
                },
                extended = { url ->
                    withExtensions(
                        bearerCardV10(url, tenant = "tenant-1"),
                        listOf(extension(emptyList(), accepts = false)),
                    )
                },
            )
            .use { agent ->
                val requests =
                    turns(
                        agent,
                        listOf(idA),
                        mapOf(idA to catalog(idA)),
                        credentials = A2aCredentials { "not-real-1" },
                    )
                assertEquals(1, agent.requests.count { it.method == "GetExtendedAgentCard" })
                assertNull(sent(requests.single()))
            }
    }

    @Test
    fun onlyTheNegotiatedExtensionEntryDecides() {
        val v09 = extension(emptyList(), accepts = true).jsonObject
        val other =
            JsonObject(v09 + ("uri" to JsonPrimitive("https://a2ui.org/a2a-extension/a2ui/v0.9")))
        agent(cardFor = { url -> card10(url, listOf(other, extension())) }).use { agent ->
            assertNull(sent(turns(agent, listOf(idA), mapOf(idA to catalog(idA))).single()))
        }
    }

    @Test
    fun onlyTheIdsTheAgentLacksAreSentOnEveryMessage() {
        val map = mapOf(idA to catalog(idA), idB to catalog(idB), idC to catalog(idC))
        val all = map + (idX to catalog(idX))
        val expected = listOf<JsonElement>(catalog(idA), catalog(idC))
        agent(cardFor = { url -> card10(url, listOf(extension(listOf(idB), accepts = true))) })
            .use { agent ->
                val requests = turns(agent, listOf(idA, idA, idB, idC, idD), all, turns = 2)
                assertEquals(2, requests.size)
                requests.forEach { assertEquals(expected, sent(it)) }
            }
        agent({ url ->
                withExtensions(
                    spikeCardV03(url),
                    listOf(flatExtension(listOf(idB), accepts = true)),
                )
            })
            .use { agent ->
                val request = turns(agent, listOf(idA, idA, idB, idC, idD), all).single()
                assertEquals("message/stream", request.method)
                assertEquals(expected, sent(request))
            }
    }

    private fun ids(count: Int) = List(count) { "urn:test:n$it" }

    private fun accepting(listed: List<String> = emptyList()) = { url: String ->
        card10(url, listOf(extension(listed, accepts = true)))
    }

    @Test
    fun atMostEightCatalogsAreSent() {
        val nine = ids(9)
        val map = nine.associateWith { catalog(it) }
        agent(accepting()).use { agent ->
            assertEquals(8, sent(turns(agent, nine.take(8), map).single())?.size)
        }
        agent(accepting()).use { agent ->
            val error =
                assertFailsWith<A2aException> {
                    connectTo(agent, catalogIds = nine, inlineCatalogs = map)
                }
            assertEquals(A2aErrorKind.OUTBOUND_TOO_LARGE, error.error.kind)
            assertTrue(agent.requests.isEmpty())
        }
        // The cap counts what is sent: nine in the map, one listed by the card.
        agent(accepting(listOf(nine[0]))).use { agent ->
            assertEquals(8, sent(turns(agent, nine, map).single())?.size)
        }
    }

    /** Two catalogs whose compact `JsonArray` is exactly [total] UTF-8 bytes, padded with `é`. */
    private fun catalogsOfBytes(total: Int): List<JsonObject> {
        val e = Char(0xE9).toString()
        val base = JsonArray(listOf(catalog(idA), catalog(idB))).toString().encodeToByteArray().size
        val room = total - base
        val first = e.repeat(room / 4)
        val second = e.repeat((room - 2 * (room / 4)) / 2) + "x".repeat(room % 2)
        return listOf(catalog(idA, first), catalog(idB, second))
    }

    private fun bytes(catalogs: List<JsonObject>) =
        JsonArray(catalogs).toString().encodeToByteArray().size

    private fun connectWith(agent: FakeA2aAgent, catalogs: List<JsonObject>) =
        connectTo(
            agent,
            catalogIds = listOf(idA, idB),
            inlineCatalogs = mapOf(idA to catalogs[0], idB to catalogs[1]),
        )

    @Test
    fun theByteCapIsMeasuredOnTheEncodedArray() {
        val atLimit = catalogsOfBytes(limitBytes)
        assertEquals(limitBytes, bytes(atLimit))
        assertTrue(JsonArray(atLimit).toString().length < limitBytes)
        agent(accepting()).use { agent ->
            val session = connectWith(agent, atLimit)
            session.sendText("go")
            session.eventsUntil { it.endsTurn() }
            session.close()
            assertEquals(atLimit, sent(agent.requests.single()))
        }
        val over =
            listOf(atLimit[0], catalog(idB, atLimit[1].getValue("pad").jsonPrimitive.content + "x"))
        assertEquals(limitBytes + 1, bytes(over))
        agent(accepting()).use { agent ->
            val error = assertFailsWith<A2aException> { connectWith(agent, over) }
            assertEquals(A2aErrorKind.OUTBOUND_TOO_LARGE, error.error.kind)
            assertTrue(agent.requests.isEmpty())
        }
    }

    @Test
    fun theOutboundBoundStillAppliesToTheWholeMessage() {
        val atLimit = catalogsOfBytes(limitBytes)
        agent(accepting()).use { agent ->
            fun turn(limits: A2aLimits): A2aSessionEvent {
                val session =
                    connectTo(
                        agent,
                        limits,
                        listOf(idA, idB),
                        inlineCatalogs = mapOf(idA to atLimit[0], idB to atLimit[1]),
                    )
                session.sendText("go")
                return session.eventsUntil { it.endsTurn() }.last().also { session.close() }
            }
            turn(A2aLimits())
            val raw = agent.requests.single().rawBytes
            assertTrue(raw > limitBytes)
            val before = agent.requests.size
            turn(A2aLimits(maxOutboundBytes = raw))
            assertEquals(before + 1, agent.requests.size)
            val failed = turn(A2aLimits(maxOutboundBytes = raw - 1))
            assertEquals(
                A2aErrorKind.OUTBOUND_TOO_LARGE,
                (failed as A2aSessionEvent.Failed).error.kind,
            )
            assertEquals(before + 1, agent.requests.size)
        }
    }
}

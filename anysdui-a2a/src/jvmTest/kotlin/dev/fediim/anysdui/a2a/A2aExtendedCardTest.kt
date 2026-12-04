package dev.fediim.anysdui.a2a

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respondText
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.jsonPrimitive

/** T6 of #347: the extended agent card, fetched once when the request is authenticated. */
class A2aExtendedCardTest {

    private val fakeSecret = "not-real-1"
    private val completed =
        """{"statusUpdate":{"taskId":"t","status":{"state":"TASK_STATE_COMPLETED"}}}"""
    private val completed03 =
        """{"kind":"status-update","taskId":"t","contextId":"c","status":{"state":"completed"},"final":true}"""

    private val provider = A2aCredentials { fakeSecret }

    /**
     * A 1.0 agent whose public card says `extendedAgentCard: true` and carries no A2UI extension;
     * [extended] builds the card answered to `GetExtendedAgentCard`.
     */
    private fun agent(
        publicCard: (String) -> String = {
            bearerCardV10(it, a2uiExtension = false, extendedAgentCard = true, tenant = "tenant-1")
        },
        extended: (String) -> String = { bearerCardV10(it, tenant = "tenant-1") },
        extendedStatus: HttpStatusCode = HttpStatusCode.OK,
        extendedBody: ((String, FakeA2aAgent.Recorded) -> String)? = null,
    ) =
        FakeA2aAgent().apply {
            card = { origin ->
                respondText(publicCard("$origin/rpc"), ContentType.Application.Json)
            }
            rpc = { request -> answer(origin, request, extended, extendedStatus, extendedBody) }
        }

    private suspend fun ApplicationCall.answer(
        origin: String,
        request: FakeA2aAgent.Recorded,
        extended: (String) -> String,
        status: HttpStatusCode,
        body: ((String, FakeA2aAgent.Recorded) -> String)?,
    ) {
        if (request.method == "GetExtendedAgentCard" || request.method.startsWith("agent/")) {
            respondText(
                body?.invoke("$origin/rpc", request)
                    ?: rpcResult(request.id, extended("$origin/rpc")),
                ContentType.Application.Json,
                status,
            )
        } else {
            val result = if (request.method == "message/stream") completed03 else completed
            respondSse(listOf(rpcResult(request.id, result)))
        }
    }

    private fun connectFailure(agent: FakeA2aAgent, credentials: A2aCredentials?): A2aError =
        assertFailsWith<A2aException> { connectTo(agent, credentials = credentials) }.error

    @Test
    fun extendedCardReplacesThePublicCardAndGivesTheExtension() {
        agent().use { agent ->
            val session = connectTo(agent, credentials = provider)
            session.sendText("go")
            session.eventsUntil { it.endsTurn() }
            session.close()
            val (cardRequest, stream) = agent.requests
            assertEquals("GetExtendedAgentCard", cardRequest.method)
            assertEquals("Bearer $fakeSecret", cardRequest.headers["authorization"])
            assertEquals("1.0", cardRequest.headers["a2a-version"])
            assertEquals("tenant-1", cardRequest.params.getValue("tenant").jsonPrimitive.content)
            assertEquals("SendStreamingMessage", stream.method)
            assertEquals(
                "https://a2ui.org/a2a-extension/a2ui/v1.0",
                stream.headers["a2a-extensions"],
            )
        }
    }

    @Test
    fun a03SendsTheMethodWithoutParams() {
        val schemes = """{"b":{"type":"http","scheme":"bearer"}}"""
        agent(
                publicCard = { securedCardV03(it, schemes, """[{"b":[]}]""", extendedCard = true) },
                extended = { securedCardV03(it, schemes, """[{"b":[]}]""") },
            )
            .use { agent ->
                val session = connectTo(agent, credentials = provider)
                session.close()
                val request = agent.requests.single()
                assertEquals("agent/getAuthenticatedExtendedCard", request.method)
                assertFalse("params" in request.body)
                assertEquals("Bearer $fakeSecret", request.headers["authorization"])
            }
    }

    @Test
    fun noExtendedRequestWithoutCredentialsFlagOrAnEmptyRequirement() {
        agent().use { agent ->
            connectTo(agent).close()
            assertTrue(agent.requests.isEmpty())
        }
        agent(publicCard = { bearerCardV10(it, extendedAgentCard = false) }).use { agent ->
            connectTo(agent, credentials = provider).close()
            assertTrue(agent.requests.isEmpty())
        }
        val calls = AtomicInteger()
        agent(
                publicCard = {
                    bearerCardV10(
                        it,
                        extendedAgentCard = true,
                        schemes = """{"b":{"httpAuthSecurityScheme":{"scheme":"bearer"}}}""",
                        requirements = """[{},{"schemes":{"b":{}}}]""",
                    )
                }
            )
            .use { agent ->
                connectTo(
                        agent,
                        credentials = {
                            calls.incrementAndGet()
                            fakeSecret
                        },
                    )
                    .close()
                assertTrue(agent.requests.isEmpty())
                assertEquals(0, calls.get())
            }
    }

    @Test
    fun extendedInterfaceOnAnotherOriginIsRefused() {
        agent(extended = { bearerCardV10("http://127.0.0.1:1/rpc", tenant = "tenant-1") }).use {
            agent ->
            assertEquals(A2aErrorKind.INVALID_ORIGIN, connectFailure(agent, provider).kind)
        }
    }

    @Test
    fun failuresOfTheExtendedCallFailConnect() {
        agent(extendedStatus = HttpStatusCode.Unauthorized).use { agent ->
            assertEquals(A2aErrorKind.HTTP_STATUS, connectFailure(agent, provider).kind)
        }
        agent().use { agent ->
            val size = bearerCardV10(agent.rpcUrl, tenant = "tenant-1").encodeToByteArray().size
            val tight = A2aLimits(maxCardBytes = size)
            assertFailsWith<A2aException> { connectTo(agent, tight, credentials = provider) }
                .also { assertEquals(A2aErrorKind.TOO_LARGE, it.error.kind) }
        }
        agent(
                extendedBody = { _, request ->
                    rpcError(request.id, -32007, "not configured")
                }
            )
            .use { agent ->
                assertEquals(A2aErrorKind.RPC_ERROR, connectFailure(agent, provider).kind)
            }
        agent(extendedBody = { _, request -> rpcResult(request.id, "[1]") }).use { agent ->
            assertEquals(A2aErrorKind.MALFORMED, connectFailure(agent, provider).kind)
        }
    }

    @Test
    fun failureMessageNamesNoSecret() {
        agent(extendedBody = { _, request -> rpcError(request.id, -32007, fakeSecret) }).use { agent
            ->
            val error = connectFailure(agent, provider)
            assertFalse(fakeSecret in error.message, error.message)
        }
    }
}

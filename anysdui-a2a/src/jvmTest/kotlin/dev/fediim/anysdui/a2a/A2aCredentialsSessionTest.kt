package dev.fediim.anysdui.a2a

import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.header
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.response.respondText
import io.ktor.utils.io.writeStringUtf8
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** T3 to T5 and T7 of #347: credentials over a real connection to the fake agent. */
class A2aCredentialsSessionTest {

    private val fakeSecret = "not-real-1"
    private val tasks = AtomicInteger()
    private val completed =
        """{"statusUpdate":{"taskId":"t","status":{"state":"TASK_STATE_COMPLETED"}}}"""
    private val completed03 =
        """{"kind":"status-update","taskId":"t","contextId":"c","status":{"state":"completed"},"final":true}"""

    /** A provider that counts its calls and answers [answer]. */
    private class Counting(val answer: suspend (Int) -> String?) : A2aCredentials {
        val calls = AtomicInteger()

        override suspend fun secretFor(scheme: A2aAuthScheme): String? =
            answer(calls.incrementAndGet())
    }

    private fun bearerAgent(
        card: (String) -> String = { bearerCardV10(it) },
        script: suspend ApplicationCall.(FakeA2aAgent.Recorded) -> Unit = { request ->
            // A new task id per turn, because a repeated state of one task is reported once.
            val task = tasks.incrementAndGet()
            respondSse(listOf(rpcResult(request.id, completed.replace("\"t\"", "\"t$task\""))))
        },
    ) =
        FakeA2aAgent().apply {
            this.card = { origin ->
                respondText(card("$origin/rpc"), ContentType.Application.Json)
            }
            rpc = script
        }

    private fun turn(session: A2aSession, text: String = "go"): List<A2aSessionEvent> {
        session.sendText(text)
        return session.eventsUntil { it.endsTurn() }
    }

    private fun connectFailure(agent: FakeA2aAgent, credentials: A2aCredentials?): A2aErrorKind =
        assertFailsWith<A2aException> { connectTo(agent, credentials = credentials) }.error.kind

    // ---- T3 ----

    @Test
    fun bearerIsAskedPerRequestAndNeverOnTheCardFetch() {
        val cardAuthorization = AtomicReference<String?>("unset")
        bearerAgent().use { agent ->
            val original = agent.card
            agent.card = { origin ->
                cardAuthorization.set(request.headers[HttpHeaders.Authorization])
                original(origin)
            }
            val provider = Counting { "not-real-$it" }
            val session = connectTo(agent, credentials = provider)
            turn(session)
            turn(session)
            session.close()
            assertNull(cardAuthorization.get())
            assertEquals("SendStreamingMessage", agent.requests[0].method)
            assertEquals("Bearer not-real-1", agent.requests[0].headers["authorization"])
            assertEquals("Bearer not-real-2", agent.requests[1].headers["authorization"])
        }
    }

    @Test
    fun cancelRequestCarriesTheHeader() {
        val working = """{"statusUpdate":{"taskId":"t","status":{"state":"TASK_STATE_WORKING"}}}"""
        bearerAgent(
                script = { request ->
                    if (request.method == "SendStreamingMessage") {
                        respondBytesWriter(ContentType.Text.EventStream) {
                            writeStringUtf8("data: ${rpcResult(request.id, working)}\n\n")
                            flush()
                            delay(3_000)
                        }
                    } else {
                        respondText(
                            rpcResult(
                                request.id,
                                """{"id":"t","status":{"state":"TASK_STATE_CANCELED"}}""",
                            ),
                            ContentType.Application.Json,
                        )
                    }
                }
            )
            .use { agent ->
                val session = connectTo(agent, credentials = Counting { fakeSecret })
                session.sendText("go")
                session.eventsUntil {
                    it is A2aSessionEvent.TaskState && it.state == A2aTaskState.WORKING
                }
                runBlocking { session.cancel() }
                session.eventsUntil {
                    it is A2aSessionEvent.TaskState && it.state == A2aTaskState.CANCELED
                }
                session.close()
                assertEquals(
                    "Bearer $fakeSecret",
                    agent.requests.single { it.method == "CancelTask" }.headers["authorization"],
                )
            }
    }

    @Test
    fun apiKeyOnlyCardSendsTheKeyHeader() {
        bearerAgent(
                card = {
                    bearerCardV10(
                        it,
                        schemes = API_KEY_SCHEMES_V10,
                        requirements = API_KEY_REQUIREMENTS_V10,
                    )
                }
            )
            .use { agent ->
                val session = connectTo(agent, credentials = Counting { fakeSecret })
                turn(session)
                session.close()
                val headers = agent.requests.single().headers
                assertEquals(fakeSecret, headers["x-api-key"])
                assertNull(headers["authorization"])
            }
    }

    @Test
    fun a03CardSendsBearerOnMessageStream() {
        bearerAgent(
                card = {
                    securedCardV03(
                        it,
                        """{"b":{"type":"http","scheme":"bearer"}}""",
                        """[{"b":[]}]""",
                    )
                },
                script = { request -> respondSse(listOf(rpcResult(request.id, completed03))) },
            )
            .use { agent ->
                val session = connectTo(agent, credentials = Counting { fakeSecret })
                turn(session)
                session.close()
                val request = agent.requests.single()
                assertEquals("message/stream", request.method)
                assertEquals("Bearer $fakeSecret", request.headers["authorization"])
            }
    }

    @Test
    fun providerTimeoutEndsOnlyThatTurn() {
        bearerAgent().use { agent ->
            val provider = Counting {
                if (it == 1) withTimeout(1) { awaitCancellation() } else fakeSecret
            }
            val session = connectTo(agent, credentials = provider)
            val first = assertIs<A2aSessionEvent.Failed>(turn(session).last())
            assertEquals(A2aErrorKind.CREDENTIALS, first.error.kind)
            assertEquals(0, agent.requests.size)
            val second = turn(session)
            session.close()
            assertIs<A2aSessionEvent.TaskState>(second.last())
            assertEquals("Bearer $fakeSecret", agent.requests.single().headers["authorization"])
        }
    }

    // ---- T4 ----

    @Test
    fun withoutCredentialsNoHeaderIsSent() {
        bearerAgent().use { agent ->
            val session = connectTo(agent)
            turn(session)
            session.close()
            assertFalse("authorization" in agent.requests.single().headers)
        }
    }

    @Test
    fun onlyMutualTlsRequirementIsUnsupported() {
        val provider = Counting { fakeSecret }
        bearerAgent(
                card = {
                    bearerCardV10(
                        it,
                        schemes = """{"m":{"mtlsSecurityScheme":{}}}""",
                        requirements = """[{"schemes":{"m":{}}}]""",
                    )
                }
            )
            .use { agent ->
                assertEquals(A2aErrorKind.UNSUPPORTED_AGENT, connectFailure(agent, provider))
                assertEquals(0, provider.calls.get())
            }
    }

    @Test
    fun cardWithoutRequirementsAsksNothingAndSendsNoHeader() {
        val provider = Counting { fakeSecret }
        bearerAgent(card = { specCardV10(it) }).use { agent ->
            val session = connectTo(agent, credentials = provider)
            turn(session)
            session.close()
            assertEquals(0, provider.calls.get())
            assertFalse("authorization" in agent.requests.single().headers)
        }
    }

    // ---- T5 ----

    @Test
    fun insecureOrForeignTargetsNeverReachTheProvider() {
        val provider = Counting { fakeSecret }
        val kind = { origin: String, allow: Boolean ->
            runBlocking {
                assertFailsWith<A2aException> {
                        A2aAgentConnection(
                                origin,
                                listOf(BASIC_CATALOG),
                                OkHttp.create(),
                                allowInsecureLoopback = allow,
                                credentials = provider,
                            )
                            .connect()
                    }
                    .error
                    .kind
            }
        }
        assertEquals(A2aErrorKind.INSECURE_TRANSPORT, kind("http://agent.example.com", true))
        bearerAgent().use { agent ->
            assertEquals(A2aErrorKind.INSECURE_TRANSPORT, kind(agent.origin, false))
        }
        bearerAgent(card = { bearerCardV10("http://127.0.0.1:1/rpc") }).use { agent ->
            assertEquals(A2aErrorKind.INVALID_ORIGIN, connectFailure(agent, provider))
        }
        assertEquals(0, provider.calls.get())
    }

    @Test
    fun redirectOnTheAuthenticatedSendIsNotFollowed() {
        bearerAgent().use { agent ->
            agent.rpc = {
                response.header(HttpHeaders.Location, "${agent.origin}/elsewhere")
                respondText("", status = HttpStatusCode.TemporaryRedirect)
            }
            val session = connectTo(agent, credentials = Counting { fakeSecret })
            val failed = assertIs<A2aSessionEvent.Failed>(turn(session).last())
            session.close()
            assertEquals(A2aErrorKind.REDIRECT, failed.error.kind)
            assertEquals(0, agent.redirectHits.get())
        }
    }

    // ---- T7 ----

    private fun failureOf(agent: FakeA2aAgent): Pair<List<A2aSessionEvent>, A2aError> {
        val session = connectTo(agent, credentials = Counting { fakeSecret })
        val events = turn(session)
        session.close()
        assertTrue(events.none { fakeSecret in it.toString() }, events.toString())
        return events to assertIs<A2aSessionEvent.Failed>(events.last()).error
    }

    @Test
    fun agentEchoOfTheSecretIsRedactedEvenWhenSplitByAFormatCharacter() {
        val split = "not-r${Char(0x200B)}eal-1"
        // A tag-block pair (U+E0041), which the shared echo rule replaces. Lone
        // surrogates: A2aLimitsTest.echoedRedactedFindsASecretSplitByALoneSurrogate.
        val tagSplit = "not-r${Char(0xDB40)}${Char(0xDC41)}eal-1"
        for (echo in
            listOf(
                "bad token $fakeSecret here",
                "bad token $split here",
                "bad token $tagSplit here",
            )) {
            bearerAgent(
                    script = { request ->
                        respondSse(listOf(rpcError(request.id, -32603, echo)))
                    }
                )
                .use { agent ->
                    val error = failureOf(agent).second
                    assertEquals(A2aErrorKind.RPC_ERROR, error.kind)
                    assertFalse(fakeSecret in error.message, error.message)
                    assertTrue("[redacted]" in error.message, error.message)
                }
        }
    }

    @Test
    fun errorWithoutTheSecretIsStillEchoed() {
        bearerAgent(
                script = { request ->
                    respondSse(listOf(rpcError(request.id, -32001, "Task not found")))
                }
            )
            .use { agent ->
                val error = failureOf(agent).second
                assertTrue("Task not found" in error.message, error.message)
            }
    }

    @Test
    fun unauthorizedBodyNeverReachesTheMessage() {
        bearerAgent(
                script = {
                    respondText("denied $fakeSecret", status = HttpStatusCode.Unauthorized)
                }
            )
            .use { agent ->
                val error = failureOf(agent).second
                assertEquals(A2aErrorKind.HTTP_STATUS, error.kind)
                assertEquals("agent answered HTTP 401", error.message)
            }
    }
}

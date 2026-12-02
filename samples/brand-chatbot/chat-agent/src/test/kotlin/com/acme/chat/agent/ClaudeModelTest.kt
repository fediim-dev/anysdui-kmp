package com.acme.chat.agent

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class ClaudeModelTest {
    private val json = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    @Test
    fun theRequestIsTheDocumentedMessagesCallAndTheAnswerIsTheTextBlocks() =
        runBlocking<Unit> {
            var request: HttpRequestData? = null
            val engine = MockEngine {
                request = it
                respond(
                    """{"content":[{"type":"text","text":"Hello"},{"type":"text","text":" there"}]}""",
                    HttpStatusCode.OK,
                    json,
                )
            }
            val model = claudeModel("test-key", "claude-haiku-5-5", HttpClient(engine))

            val answer =
                model(
                    "be brief",
                    listOf(
                        ChatTurn(Role.User, "hi"),
                        ChatTurn(Role.Assistant, "hello"),
                        ChatTurn(Role.User, "shoes?"),
                    ),
                )

            assertEquals("Hello there", answer)
            val sent = request!!
            assertEquals(HttpMethod.Post, sent.method)
            assertEquals("api.anthropic.com", sent.url.host)
            assertEquals("/v1/messages", sent.url.encodedPath)
            assertEquals("test-key", sent.headers["x-api-key"])
            assertEquals("2026-10-21", sent.headers["anthropic-version"])
            val body = Json.parseToJsonElement((sent.body as TextContent).text).jsonObject
            assertEquals("claude-haiku-5-5", body["model"]!!.jsonPrimitive.content)
            assertEquals("be brief", body["system"]!!.jsonPrimitive.content)
            assertTrue(body["max_tokens"]!!.jsonPrimitive.content.toInt() > 0)
            val roles =
                body["messages"]!!.jsonArray.map { it.jsonObject["role"]!!.jsonPrimitive.content }
            assertEquals(listOf("user", "assistant", "user"), roles)
            assertEquals(
                "shoes?",
                body["messages"]!!.jsonArray.last().jsonObject["content"]!!.jsonPrimitive.content,
            )
        }

    @Test
    fun aRefusedCallThrowsWithoutEchoingTheKey() =
        runBlocking<Unit> {
            var calls = 0
            val engine = MockEngine {
                calls++
                respond("""{"error":"bad key test-key"}""", HttpStatusCode.Unauthorized, json)
            }
            val model = claudeModel("test-key", "claude-haiku-5-5", HttpClient(engine))

            val failure =
                assertFailsWith<ClaudeException> {
                    model("system", listOf(ChatTurn(Role.User, "hi")))
                }

            assertFalse("test-key" in failure.message.orEmpty())
            assertTrue("401" in failure.message.orEmpty())
            assertEquals(1, calls)
        }

    @Test
    fun aRateLimitIsRetriedAndThenSucceeds() =
        runBlocking<Unit> {
            var calls = 0
            val engine = MockEngine {
                calls++
                if (calls == 1) respond("{}", HttpStatusCode.TooManyRequests, json)
                else
                    respond(
                        """{"content":[{"type":"text","text":"ok"}]}""",
                        HttpStatusCode.OK,
                        json,
                    )
            }
            val model = claudeModel("test-key", "claude-haiku-5-5", HttpClient(engine))

            assertEquals("ok", model("system", listOf(ChatTurn(Role.User, "hi"))))
            assertEquals(2, calls)
        }

    @Test
    fun aServerFaultOnEveryCallStopsAfterThreeTries() =
        runBlocking<Unit> {
            var calls = 0
            val engine = MockEngine {
                calls++
                respond("{}", HttpStatusCode.InternalServerError, json)
            }
            val model = claudeModel("test-key", "claude-haiku-5-5", HttpClient(engine))

            assertFailsWith<ClaudeException> { model("system", listOf(ChatTurn(Role.User, "hi"))) }
            assertEquals(3, calls)
        }

    private fun idleClient() = HttpClient(MockEngine { error("no call expected") })

    @Test
    fun noKeyOrABlankKeyMeansTheScriptedModel() {
        assertEquals("scripted model", selectModel(emptyMap()).description)
        assertEquals("scripted model", selectModel(mapOf("ANTHROPIC_API_KEY" to "  ")).description)
    }

    @Test
    fun aKeyMeansClaudeWithTheDefaultOrTheOverriddenModel() {
        val env = mapOf("ANTHROPIC_API_KEY" to "test-key")
        assertEquals("Claude model claude-haiku-5-5", selectModel(env, ::idleClient).description)
        assertEquals(
            "Claude model claude-other",
            selectModel(env + ("AI_CLAUDE_MODEL" to "claude-other"), ::idleClient).description,
        )
    }
}

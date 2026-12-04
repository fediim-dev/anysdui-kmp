package com.acme.chat.agent

import com.acme.chat.wire.BotPart
import com.acme.chat.wire.ClientFrame
import com.acme.chat.wire.ServerFrame
import com.acme.chat.wire.decodeServerFrame
import com.acme.chat.wire.encodeFrame
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.agent.processor.A2uiRendererCapabilities
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.server.testing.testApplication
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

class ScriptedConversationTest {
    private suspend fun DefaultClientWebSocketSession.send(frame: ClientFrame) =
        send(Frame.Text(encodeFrame(frame)))

    private suspend fun DefaultClientWebSocketSession.receiveFrame(): ServerFrame =
        checkNotNull(decodeServerFrame((incoming.receive() as Frame.Text).readText()))

    private suspend fun DefaultClientWebSocketSession.receiveBot(): ServerFrame.Bot =
        assertIs<ServerFrame.Bot>(receiveFrame())

    private fun ServerFrame.Bot.messages() =
        decodeMessages(parts.filterIsInstance<BotPart.A2ui>().single().messages)

    @Test
    fun questionToProductCardToBuyToOrderStatus() = testApplication {
        val turnsSeen = mutableListOf<List<ChatTurn>>()
        val scripted = scriptedModel()
        application {
            chatModule { system, turns ->
                turnsSeen.add(turns)
                scripted(system, turns)
            }
        }
        val client = createClient { install(WebSockets) }

        client.webSocket("/chat") {
            send(ClientFrame.Hello(capabilitiesObject()))

            send(ClientFrame.User("Hi"))
            val greeting = receiveBot()
            assertIs<BotPart.Text>(greeting.parts.first())
            assertTrue(
                componentsOf(greeting.messages()).any {
                    it["component"]!!.jsonPrimitive.content == "AcmeQuickReplies"
                }
            )

            send(ClientFrame.User("Do you have running shoes?"))
            val product = receiveBot()
            assertIs<BotPart.Text>(product.parts.first())
            val productMessages = product.messages()
            val (name, context) = buyEventOf(productMessages)
            assertEquals("buy", name)

            send(ClientFrame.ActionTaken(actionJson(name, context, surfaceIdOf(productMessages))))
            val order = receiveBot()
            val status =
                componentsOf(order.messages()).single {
                    it["component"]!!.jsonPrimitive.content == "AcmeOrderStatus"
                }
            assertTrue(
                context["sku"]!!.jsonPrimitive.content in status["orderId"]!!.jsonPrimitive.content
            )
        }

        val lastTurn = turnsSeen.last().last()
        assertEquals(Role.User, lastTurn.role)
        assertTrue(lastTurn.text.startsWith("User tapped \"buy\""), lastTurn.text)
        assertTrue("trail-runner" in lastTurn.text, lastTurn.text)
    }

    @Test
    fun actionBeforeHelloGetsAnErrorFrameAndTheSocketCloses() = testApplication {
        application { chatModule(scriptedModel()) }
        val client = createClient { install(WebSockets) }

        client.webSocket("/chat") {
            send(ClientFrame.ActionTaken(JsonObject(emptyMap())))
            assertIs<ServerFrame.Error>(receiveFrame())
            assertEquals(CloseReason.Codes.VIOLATED_POLICY.code, closeReason.await()?.code)
        }
    }

    @Test
    fun malformedCapabilitiesGetAnErrorFrame() = testApplication {
        application { chatModule(scriptedModel()) }
        val client = createClient { install(WebSockets) }

        client.webSocket("/chat") {
            send(ClientFrame.Hello(JsonObject(emptyMap())))
            assertIs<ServerFrame.Error>(receiveFrame())
        }
    }

    @Test
    fun everyScriptedReplyIsAcceptedByAFreshProcessor() =
        runBlocking<Unit> {
            val model = scriptedModel()
            val turns =
                listOf(
                    listOf(ChatTurn(Role.User, "Hi")),
                    listOf(ChatTurn(Role.User, "Do you have running shoes?")),
                    listOf(
                        ChatTurn(Role.User, "Do you have running shoes?"),
                        ChatTurn(Role.Assistant, "..."),
                        ChatTurn(Role.User, "User tapped \"buy\" {\"sku\":\"trail-runner\"}"),
                    ),
                )
            for (conversation in turns) {
                val processor =
                    loadBrandGenerator()
                        .createProcessor(A2uiRendererCapabilities.fromJson(CAPABILITIES))
                val parts = processor.parseResponse(model("system", conversation))
                assertTrue(parts.any { it is TextPart })
                assertTrue(parts.filterIsInstance<A2uiPart>().isNotEmpty())
            }
        }

    @Test
    fun streamedChunksYieldTheSamePartsAsWholeResponse() =
        runBlocking<Unit> {
            val reply =
                scriptedModel()("system", listOf(ChatTurn(Role.User, "Do you have running shoes?")))
            val session =
                ChatSession(
                    loadBrandGenerator(),
                    scriptedModel(),
                    CAPABILITIES,
                    dev.fediim.anysdui.agent.AgentLimits(),
                )
            val chunks = reply.chunked(24)
            val streamed = session.parseStreamedReply(chunks)
            assertTrue(streamed.any { it is TextPart })
            // Each message comes in the call where it closes, so the A2UI parts are not one per
            // block.
            val messages = streamed.filterIsInstance<A2uiPart>().flatMap { it.a2ui }
            val whole =
                loadBrandGenerator()
                    .createProcessor(A2uiRendererCapabilities.fromJson(CAPABILITIES))
                    .parseResponse(reply)
                    .filterIsInstance<A2uiPart>()
                    .flatMap { it.a2ui }
            assertEquals(whole, messages)
            assertTrue(messages.isNotEmpty())
            assertTrue(
                messages.all {
                    when (it) {
                        is CreateSurface -> it.surfaceId
                        is UpdateComponents -> it.surfaceId
                        is UpdateDataModel -> it.surfaceId
                        else -> null
                    } == "m1"
                }
            )
        }
}

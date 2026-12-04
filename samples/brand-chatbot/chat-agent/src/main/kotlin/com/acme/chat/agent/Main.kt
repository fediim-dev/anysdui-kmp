package com.acme.chat.agent

import com.acme.chat.wire.BotPart
import com.acme.chat.wire.ClientFrame
import com.acme.chat.wire.ServerFrame
import com.acme.chat.wire.decodeClientFrame
import com.acme.chat.wire.encodeFrame
import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.InMemoryCatalogProvider
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.ResponsePart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.agent.processor.A2uiGenerator
import dev.fediim.anysdui.agent.processor.CatalogConfig
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.routing.routing
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

private const val PORT = 8090

/**
 * The chat endpoint `/chat`: the first frame is `hello`; every later `user` or `action` frame gets
 * one `bot` frame. A frame that breaks the order, or an answer that fails, gets one `error` frame;
 * after a bad `hello` or a frame before it, the socket closes.
 */
fun Application.chatModule(model: ChatModel) {
    val limits = AgentLimits()
    val generator = loadBrandGenerator(limits)

    install(WebSockets) { maxFrameSize = 1024 * 1024L }
    routing {
        webSocket("/chat") {
            val hello = decodeClientFrame(incomingText())
            if (hello !is ClientFrame.Hello)
                return@webSocket refuse("The first frame must be hello")
            val session =
                try {
                    ChatSession(generator, model, hello.capabilities.toString(), limits)
                } catch (e: IllegalArgumentException) {
                    return@webSocket refuse("The hello capabilities were refused: ${e.message}")
                }
            for (frame in incoming) {
                val text = (frame as? Frame.Text)?.readText() ?: continue
                val reply =
                    try {
                        when (val received = decodeClientFrame(text)) {
                            is ClientFrame.User -> toBotFrame(session.onUserText(received.text))
                            is ClientFrame.ActionTaken ->
                                toBotFrame(session.onAction(received.action))
                            else -> ServerFrame.Error("Expected a user or action frame")
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        ServerFrame.Error("The answer failed: ${e::class.simpleName}")
                    }
                send(Frame.Text(encodeFrame(reply)))
            }
        }
    }
}

/**
 * The one generator of the agent, built from the `/catalog.bundle.json` and
 * `/compose-basic-catalog.bundle.json` that `syncAcmeCatalog` copied.
 */
internal fun loadBrandGenerator(limits: AgentLimits = AgentLimits()): A2uiGenerator {
    fun loadBundle(resource: String) =
        InMemoryCatalogProvider(
                Json.parseToJsonElement(
                    checkNotNull(ChatSession::class.java.getResourceAsStream(resource)) {
                            "$resource is not on the classpath; run the syncAcmeCatalog task"
                        }
                        .bufferedReader()
                        .use { it.readText() }
                ) as JsonObject
            )
            .load()
    return A2uiGenerator(
        listOf(
            CatalogConfig(loadBundle("/catalog.bundle.json")),
            CatalogConfig(loadBundle("/compose-basic-catalog.bundle.json")),
        ),
        limits = limits,
    )
}

private suspend fun DefaultWebSocketServerSession.incomingText(): String =
    (incoming.receive() as? Frame.Text)?.readText().orEmpty()

private suspend fun DefaultWebSocketServerSession.refuse(reason: String) {
    send(Frame.Text(encodeFrame(ServerFrame.Error(reason))))
    close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "refused"))
}

private fun toBotFrame(parts: List<ResponsePart>): ServerFrame.Bot =
    ServerFrame.Bot(
        parts.map { part ->
            when (part) {
                is TextPart -> BotPart.Text(part.text)
                is A2uiPart ->
                    BotPart.A2ui(
                        JsonArray(
                            part.a2ui.map {
                                A2uiJson.encodeToJsonElement(A2uiMessageSerializer, it)
                            }
                        )
                    )
            }
        }
    )

fun main() {
    val choice = selectModel(System.getenv())
    println("Chat agent on port $PORT using the ${choice.description}")
    embeddedServer(CIO, host = "127.0.0.1", port = PORT) { chatModule(choice.model) }
        .start(wait = true)
}

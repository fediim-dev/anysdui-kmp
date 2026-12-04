package com.acme.chat

import androidx.compose.runtime.mutableStateListOf
import com.acme.chat.wire.BotPart
import com.acme.chat.wire.ClientFrame
import com.acme.chat.wire.ServerFrame
import com.acme.chat.wire.decodeServerFrame
import com.acme.chat.wire.encodeFrame
import com.acme.sdui.anysdui.generated.BrandRenderer
import dev.fediim.anysdui.compose.basic.anysdui.generated.ComposeBasicRenderer
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.ActionInterceptor
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ValidationMode
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** The agent on the host machine, as the Android emulator sees it. */
const val AGENT_URL = "ws://10.0.2.2:8090/chat"

/** One row of the conversation. */
sealed interface ChatMessage {
    data class FromUser(val text: String) : ChatMessage

    data class FromBot(val text: String) : ChatMessage

    /** A surface the agent created; [ChatScreen] draws it inline. */
    data class BotSurface(val surfaceId: String) : ChatMessage
}

/**
 * An interceptor that turns every tapped event action into one `action` frame for [send], and
 * consumes it: the agent answers it as the next user turn.
 */
fun toUserTurn(send: (String) -> Unit): ActionInterceptor = ActionInterceptor { action ->
    val actionJson = A2uiJson.encodeToJsonElement(A2uiMessageSerializer, action).jsonObject
    send(encodeFrame(ClientFrame.ActionTaken(actionJson)))
    null
}

/**
 * One conversation: the socket to the agent, the [host] that holds every surface of the
 * conversation (STRICT), and the rows [ChatScreen] shows.
 *
 * [Invariant] Call every member from the main thread; [scope] runs on it.
 *
 * @param catalogJson the generated `catalog.json` of the selected design-system variant.
 * @param typesJson its `anysdui_types.brand.json`, which holds the brand tokens.
 * @param basicCatalogJson the `compose-basic-catalog.json` mixed in alongside the brand catalog.
 */
class ChatClient(
    catalogJson: String,
    typesJson: String,
    basicCatalogJson: String,
    private val scope: CoroutineScope,
) {
    private val registrations =
        listOf(
            CatalogRegistration(
                BrandRenderer,
                CatalogValidator.fromJsonString(catalogJson, typesJson),
            ),
            CatalogRegistration(
                ComposeBasicRenderer,
                CatalogValidator.fromJsonString(basicCatalogJson),
            ),
        )
    private val pending = Channel<String>(Channel.UNLIMITED)
    private val http = HttpClient(OkHttp) { install(WebSockets) }

    val messages = mutableStateListOf<ChatMessage>()
    val host =
        SurfaceHost(
            registrations,
            validationMode = ValidationMode.STRICT,
            actionInterceptors = listOf(toUserTurn { pending.trySend(it) }),
        )

    fun connect(url: String = AGENT_URL) {
        scope.launch {
            try {
                http.webSocket(url) {
                    send(Frame.Text(encodeFrame(ClientFrame.Hello(capabilities()))))
                    launch { for (frame in pending) send(Frame.Text(frame)) }
                    for (frame in incoming) {
                        val text = (frame as? Frame.Text)?.readText() ?: continue
                        try {
                            show(decodeServerFrame(text))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            // One bad reply must not end the conversation.
                            messages += ChatMessage.FromBot("Sorry, I could not show this reply.")
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messages += ChatMessage.FromBot("The agent at $url is not reachable: ${e.message}")
            } finally {
                http.close()
            }
        }
    }

    fun sendUserText(text: String) {
        messages += ChatMessage.FromUser(text)
        pending.trySend(encodeFrame(ClientFrame.User(text)))
    }

    private fun capabilities() = buildJsonObject {
        put(
            "1.0",
            buildJsonObject {
                putJsonArray("supportedCatalogIds") {
                    registrations.forEach { add(it.catalogId) }
                }
            },
        )
    }

    private fun show(frame: ServerFrame?) {
        when (frame) {
            is ServerFrame.Error -> messages += ChatMessage.FromBot(frame.text)
            is ServerFrame.Bot -> frame.parts.forEach { showPart(it) }
            null ->
                messages += ChatMessage.FromBot("The agent sent a frame this app does not know.")
        }
    }

    private fun showPart(part: BotPart) {
        when (part) {
            is BotPart.Text -> messages += ChatMessage.FromBot(part.text)
            is BotPart.A2ui ->
                part.messages.forEach { json ->
                    val message = A2uiJson.decodeFromJsonElement(A2uiMessageSerializer, json)
                    host.apply(message)
                    if (message is CreateSurface)
                        messages += ChatMessage.BotSurface(message.surfaceId)
                }
        }
    }
}

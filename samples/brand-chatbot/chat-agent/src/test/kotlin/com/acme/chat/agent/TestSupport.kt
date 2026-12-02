package com.acme.chat.agent

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.ResponsePart
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal const val CAPABILITIES =
    """{"1.0":{"supportedCatalogIds":["urn:acme:brand:1.0.0","https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json"]}}"""

internal fun capabilitiesObject(): JsonObject = Json.parseToJsonElement(CAPABILITIES).jsonObject

internal fun systemProperty(name: String): String =
    checkNotNull(System.getProperty(name)) {
        "System property $name is set by the chat-agent test task"
    }

internal fun readFile(path: String, hint: String): String {
    val file = File(path)
    check(file.exists()) { "$path does not exist; run $hint first" }
    return file.readText()
}

internal fun decodeMessages(messages: JsonArray): List<A2uiMessage> = messages.map {
    A2uiJson.decodeFromJsonElement(A2uiMessageSerializer, it)
}

internal fun surfaceIdOf(messages: List<A2uiMessage>): String =
    messages.filterIsInstance<CreateSurface>().single().surfaceId

internal fun componentsOf(messages: List<A2uiMessage>): List<JsonObject> = messages.flatMap {
    when (it) {
        is CreateSurface -> it.components.orEmpty()
        is UpdateComponents -> it.components
        else -> emptyList()
    }
}

/** The event of the product card's Buy button: its name and its context. */
internal fun buyEventOf(messages: List<A2uiMessage>): Pair<String, JsonObject> {
    val card =
        componentsOf(messages).single {
            it["component"]?.jsonPrimitive?.content == "AcmeProductCard"
        }
    val event = card["onBuy"]!!.jsonObject["event"]!!.jsonObject
    return event["name"]!!.jsonPrimitive.content to
        (event["context"]?.jsonObject ?: JsonObject(emptyMap()))
}

/** The A2UI `action` message a renderer sends when the button of [sourceComponentId] is tapped. */
internal fun actionJson(
    name: String,
    context: JsonObject,
    surfaceId: String,
    sourceComponentId: String = "product",
): JsonObject =
    A2uiJson.encodeToJsonElement(
            A2uiMessageSerializer,
            Action(name, surfaceId, sourceComponentId, "2026-01-01T00:00:00Z", context),
        )
        .jsonObject

/** The three answers of the scripted conversation: greeting, shoe question, Buy. */
internal fun scriptedConversation(): List<List<ResponsePart>> = runBlocking {
    val session = ChatSession(loadBrandGenerator(), scriptedModel(), CAPABILITIES, AgentLimits())
    val greeting = session.onUserText("Hi")
    val product = session.onUserText("Do you have running shoes?")
    val productMessages = product.filterIsInstance<A2uiPart>().flatMap { it.a2ui }
    val (name, context) = buyEventOf(productMessages)
    val buy = session.onAction(actionJson(name, context, surfaceIdOf(productMessages)))
    listOf(greeting, product, buy)
}

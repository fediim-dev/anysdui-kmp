package com.acme.chat.wire

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** What the app sends to the agent. The first frame of a connection is [Hello]. */
sealed interface ClientFrame {
    /**
     * [capabilities] is the A2UI renderer capabilities object
     * `{"1.0":{"supportedCatalogIds":[...]}}`.
     */
    data class Hello(val capabilities: JsonObject) : ClientFrame

    data class User(val text: String) : ClientFrame

    /** [action] is the A2UI `action` message the renderer produced, as JSON. */
    data class ActionTaken(val action: JsonObject) : ClientFrame
}

/** One piece of an agent answer, in order. */
sealed interface BotPart {
    data class Text(val text: String) : BotPart

    /** [messages] is a validated list of A2UI messages, as JSON. */
    data class A2ui(val messages: JsonArray) : BotPart
}

/** What the agent sends to the app. */
sealed interface ServerFrame {
    data class Bot(val parts: List<BotPart>) : ServerFrame

    data class Error(val text: String) : ServerFrame
}

fun encodeFrame(frame: ClientFrame): String = buildJsonObject {
    when (frame) {
        is ClientFrame.Hello -> {
            put("type", "hello")
            put("capabilities", frame.capabilities)
        }
        is ClientFrame.User -> {
            put("type", "user")
            put("text", frame.text)
        }
        is ClientFrame.ActionTaken -> {
            put("type", "action")
            put("action", frame.action)
        }
    }
}
    .toString()

fun encodeFrame(frame: ServerFrame): String = buildJsonObject {
    when (frame) {
        is ServerFrame.Bot -> {
            put("type", "bot")
            put(
                "parts",
                JsonArray(
                    frame.parts.map { part ->
                        when (part) {
                            is BotPart.Text -> buildJsonObject { put("text", part.text) }
                            is BotPart.A2ui -> buildJsonObject { put("a2ui", part.messages) }
                        }
                    }
                ),
            )
        }
        is ServerFrame.Error -> {
            put("type", "error")
            put("text", frame.text)
        }
    }
}
    .toString()

/** The frame in [text], or null when it is not JSON, has an unknown `type` or lacks a field. */
fun decodeClientFrame(text: String): ClientFrame? {
    val frame = parseObject(text) ?: return null
    return when (frame.string("type")) {
        "hello" -> (frame["capabilities"] as? JsonObject)?.let { ClientFrame.Hello(it) }
        "user" -> frame.string("text")?.let { ClientFrame.User(it) }
        "action" -> (frame["action"] as? JsonObject)?.let { ClientFrame.ActionTaken(it) }
        else -> null
    }
}

/** The frame in [text], or null when it is not JSON, has an unknown `type` or lacks a field. */
fun decodeServerFrame(text: String): ServerFrame? {
    val frame = parseObject(text) ?: return null
    return when (frame.string("type")) {
        "error" -> frame.string("text")?.let { ServerFrame.Error(it) }
        "bot" -> {
            val parts = frame["parts"] as? JsonArray ?: return null
            val decoded = parts.map { part ->
                val body = part as? JsonObject ?: return null
                when {
                    body.string("text") != null -> BotPart.Text(body.string("text")!!)
                    body["a2ui"] is JsonArray -> BotPart.A2ui(body["a2ui"] as JsonArray)
                    else -> return null
                }
            }
            ServerFrame.Bot(decoded)
        }
        else -> null
    }
}

private fun parseObject(text: String): JsonObject? =
    try {
        Json.parseToJsonElement(text) as? JsonObject
    } catch (_: IllegalArgumentException) {
        null
    }

private fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

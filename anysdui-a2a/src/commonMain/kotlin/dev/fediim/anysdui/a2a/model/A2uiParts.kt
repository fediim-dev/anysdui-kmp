package dev.fediim.anysdui.a2a.model

import dev.fediim.anysdui.protocol.A2UI_MEDIA_TYPE
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * Deprecated A2UI media type that upstream's agent SDK still stamps on v1.0 parts; accepted, never
 * sent.
 */
const val A2UI_DEPRECATED_MEDIA_TYPE: String = "application/json+a2ui"

/**
 * `metadata` key holding a part's media type: where the A2UI extension spec places it, in A2A 0.3
 * and 1.0 alike. Parts this SDK sends on 1.0 also set `mediaType`.
 */
const val A2A_METADATA_MIME_TYPE_KEY: String = "mimeType"

private val A2UI_MEDIA_TYPES = setOf(A2UI_MEDIA_TYPE, A2UI_DEPRECATED_MEDIA_TYPE)

/** Whether this 0.3 part is a data part whose `metadata.mimeType` is either A2UI media type. */
fun PartV03.isA2uiPart(): Boolean =
    this is PartV03.Data && metadata?.stringValue(A2A_METADATA_MIME_TYPE_KEY) in A2UI_MEDIA_TYPES

/**
 * Whether this 1.0 part carries `data` of either A2UI media type.
 *
 * [Invariant] The media type is read from `mediaType` first, then `metadata.mimeType`, the A2UI
 * extension spec's placement (RFC-0004 B.3); either is recognised when the other is absent.
 */
fun PartV10.isA2uiPart(): Boolean =
    data != null &&
        (mediaType ?: metadata?.stringValue(A2A_METADATA_MIME_TYPE_KEY)) in A2UI_MEDIA_TYPES

/**
 * Decodes an A2UI part's `data` into A2UI messages, one [Result] per message in order. Accepts one
 * message object or an array of messages (RFC-0004 B.3). [Invariant] Each message decodes on its
 * own with the strict `A2uiJson`, so one bad message is a failure at its index and the others still
 * decode. Any other JSON value is a single failure. [Anti-Pattern] Do not decode before enforcing
 * RFC-0004 B.8's bounds (each A2UI message ≤ 256 KB, nesting ≤ 32), and do not apply the results
 * before C6 validation: they are untrusted agent output, bound for `SurfaceHost.apply` like any
 * `/a2ui` frame.
 */
fun decodeA2uiPayload(data: JsonElement): List<Result<A2uiMessage>> =
    when (data) {
        is JsonObject -> listOf(decodeA2uiMessage(data))
        is JsonArray -> data.map(::decodeA2uiMessage)
        else ->
            listOf(
                Result.failure(
                    SerializationException(
                        "A2UI part data must be a message object or an array of them"
                    )
                )
            )
    }

/**
 * A2UI [messages] as A2A 0.3 data parts: one part per message, each `data` an object, as the 0.3
 * schema requires (RFC-0004 B.3).
 */
fun a2uiPartsV03(messages: List<A2uiMessage>): List<PartV03.Data> = messages.map {
    PartV03.Data(data = encodeA2uiMessage(it), metadata = a2uiPartMetadata())
}

/**
 * A2UI [messages] as one A2A 1.0 part whose `data` is an array of them, as the A2UI extension spec
 * requires.
 *
 * [Invariant] Sets `metadata.mimeType`, which the A2UI extension spec defines, and `mediaType`, to
 * `application/a2ui+json`, so a receiver reading either place recognises it.
 */
fun a2uiPartV10(messages: List<A2uiMessage>): PartV10 =
    PartV10(
        data = JsonArray(messages.map(::encodeA2uiMessage)),
        metadata = a2uiPartMetadata(),
        mediaType = A2UI_MEDIA_TYPE,
    )

private fun decodeA2uiMessage(element: JsonElement): Result<A2uiMessage> = runCatching {
    A2uiJson.decodeFromJsonElement(A2uiMessageSerializer, element)
}

private fun encodeA2uiMessage(message: A2uiMessage): JsonElement =
    A2uiJson.encodeToJsonElement(A2uiMessageSerializer, message)

private fun a2uiPartMetadata(): JsonObject = buildJsonObject {
    put(A2A_METADATA_MIME_TYPE_KEY, A2UI_MEDIA_TYPE)
}

/** Reads a string value, or null when absent or not a string. */
internal fun JsonObject.stringValue(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

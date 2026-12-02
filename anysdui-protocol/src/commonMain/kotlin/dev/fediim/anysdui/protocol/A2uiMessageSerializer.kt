package dev.fediim.anysdui.protocol

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.descriptors.element
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * An A2UI envelope that cannot be decoded because one field is missing or mistyped.
 *
 * [path] is a JSON Pointer into the envelope (`/version`, `/createSurface/surfaceId`); [detailCode]
 * is [A2uiError.MISSING_FIELD] or [A2uiError.TYPE_MISMATCH]. In-process only: nothing here is
 * encoded. [Invariant] Only those two envelope faults throw this type, including a missing
 * `surfaceId` in `createSurface`, `updateComponents`, `updateDataModel` and `deleteSurface`; every
 * other decode failure stays a plain [SerializationException], so catch that supertype to handle
 * them all.
 */
class A2uiDecodeException(message: String, val path: String, val detailCode: String) :
    SerializationException(message)

/**
 * Handles custom JSON serialization and deserialization for the A2UI message envelope.
 *
 * Every message wraps its payload in a single type-specific key next to `"version"`: `{"version":
 * "1.0", "<typeKey>": { ... }}`. No message has envelope-level siblings; the function-call messages
 * carry `functionCallId` inside their payload.
 *
 * [Invariant] A July-draft key (`actionResponse`, `functionResponse`, a top-level `callFunction`,
 * or the `actionId`/`wantResponse` siblings) fails decoding with an error naming it: rejected,
 * never dropped. Top-level keys are rejected regardless; keys inside a payload body only when
 * decoded with [A2uiJson].
 *
 * Envelope faults throw [SerializationException] with upstream's texts, listed in
 * `docs/reference/protocol/messages.md` ("Envelope errors").
 *
 * [Anti-Pattern] Never serialize A2uiMessage using generic polymorphic serialization, which places
 * "type" inside the payload.
 */
object A2uiMessageSerializer : KSerializer<A2uiMessage> {
    const val KEY_VERSION = "version"
    const val VALUE_VERSION = "1.0"
    const val KEY_CREATE_SURFACE = "createSurface"
    const val KEY_UPDATE_COMPONENTS = "updateComponents"
    const val KEY_UPDATE_DATA_MODEL = "updateDataModel"
    const val KEY_DELETE_SURFACE = "deleteSurface"
    const val KEY_ACTION = "action"

    /**
     * The `callFunction` object nested in `callRendererFunction` and `callAgentFunction`; never a
     * payload key.
     */
    const val KEY_CALL_FUNCTION = "callFunction"
    const val KEY_ERROR = "error"
    const val KEY_CALL_RENDERER_FUNCTION = "callRendererFunction"
    const val KEY_AGENT_FUNCTION_RESPONSE = "agentFunctionResponse"
    const val KEY_CALL_AGENT_FUNCTION = "callAgentFunction"
    const val KEY_RENDERER_FUNCTION_RESPONSE = "rendererFunctionResponse"
    const val KEY_FUNCTION_CALL_ID = "functionCallId"

    /** The binding key of a DynamicValue object, `{"@path": "/x"}`. */
    const val KEY_BINDING_PATH = "@path"

    /** The function-call key of a DynamicValue object and of a `callFunction` invocation. */
    const val KEY_CALL = "@call"
    const val KEY_CATALOG_ID = "catalogId"
    const val KEY_ARGS = "args"
    const val KEY_VALUE = "value"
    const val KEY_SURFACE_ID = "surfaceId"

    private const val KEY_CODE = "code"
    private const val KEY_MESSAGE = "message"
    private const val KEY_PATH = "path"

    /** Every key that identifies a message type. Exactly one must appear in an envelope. */
    private val PAYLOAD_KEYS =
        setOf(
            KEY_CREATE_SURFACE,
            KEY_UPDATE_COMPONENTS,
            KEY_UPDATE_DATA_MODEL,
            KEY_DELETE_SURFACE,
            KEY_ACTION,
            KEY_ERROR,
            KEY_CALL_RENDERER_FUNCTION,
            KEY_AGENT_FUNCTION_RESPONSE,
            KEY_CALL_AGENT_FUNCTION,
            KEY_RENDERER_FUNCTION_RESPONSE,
        )

    /** Surface bodies whose `surfaceId` is required. */
    private val REQUIRED_SURFACE_ID_BODIES =
        setOf(KEY_CREATE_SURFACE, KEY_UPDATE_COMPONENTS, KEY_UPDATE_DATA_MODEL, KEY_DELETE_SURFACE)

    /** Payload bodies that carry a `surfaceId`, which must be a JSON string when present. */
    private val SURFACE_ID_BODIES =
        setOf(
            KEY_CREATE_SURFACE,
            KEY_UPDATE_COMPONENTS,
            KEY_UPDATE_DATA_MODEL,
            KEY_DELETE_SURFACE,
            KEY_ACTION,
            KEY_CALL_RENDERER_FUNCTION,
            KEY_CALL_AGENT_FUNCTION,
            KEY_ERROR,
        )

    override val descriptor: SerialDescriptor =
        buildClassSerialDescriptor("A2uiMessage") {
            element<String>(KEY_VERSION)
        }

    override fun serialize(encoder: Encoder, value: A2uiMessage) {
        val jsonEncoder =
            encoder as? JsonEncoder
                ?: throw SerializationException("A2uiMessageSerializer only supports JSON encoding")
        val json = jsonEncoder.json

        val envelope = buildJsonObject {
            put(KEY_VERSION, VALUE_VERSION)
            when (value) {
                is CreateSurface ->
                    put(
                        KEY_CREATE_SURFACE,
                        json.encodeToJsonElement(CreateSurface.serializer(), value),
                    )

                is UpdateComponents ->
                    put(
                        KEY_UPDATE_COMPONENTS,
                        json.encodeToJsonElement(UpdateComponents.serializer(), value),
                    )

                is UpdateDataModel ->
                    put(
                        KEY_UPDATE_DATA_MODEL,
                        json.encodeToJsonElement(UpdateDataModel.serializer(), value),
                    )

                is DeleteSurface ->
                    put(
                        KEY_DELETE_SURFACE,
                        json.encodeToJsonElement(DeleteSurface.serializer(), value),
                    )

                is Action -> put(KEY_ACTION, json.encodeToJsonElement(Action.serializer(), value))

                is CallRendererFunction ->
                    put(
                        KEY_CALL_RENDERER_FUNCTION,
                        buildJsonObject {
                            put(KEY_FUNCTION_CALL_ID, value.functionCallId)
                            value.surfaceId?.let { put(KEY_SURFACE_ID, it) }
                            put(KEY_CALL_FUNCTION, encodeInvocation(value.callFunction))
                        },
                    )

                is AgentFunctionResponse ->
                    put(
                        KEY_AGENT_FUNCTION_RESPONSE,
                        encodeFunctionResponse(value.functionCallId, value.result),
                    )

                is CallAgentFunction ->
                    put(
                        KEY_CALL_AGENT_FUNCTION,
                        buildJsonObject {
                            put(KEY_SURFACE_ID, value.surfaceId)
                            put(KEY_FUNCTION_CALL_ID, value.functionCallId)
                            put(KEY_CALL_FUNCTION, encodeInvocation(value.callFunction))
                        },
                    )

                is RendererFunctionResponse ->
                    put(
                        KEY_RENDERER_FUNCTION_RESPONSE,
                        encodeFunctionResponse(value.functionCallId, value.result),
                    )

                is A2uiError -> put(KEY_ERROR, encodeError(value))
            }
        }
        jsonEncoder.encodeJsonElement(envelope)
    }

    private fun encodeInvocation(invocation: FunctionInvocation): JsonObject = buildJsonObject {
        put(KEY_CALL, invocation.call)
        invocation.catalogId?.let { put(KEY_CATALOG_ID, it) }
        if (invocation.args.isNotEmpty()) {
            put(KEY_ARGS, invocation.args)
        }
    }

    private fun encodeFunctionResponse(functionCallId: String, result: FunctionResult): JsonObject =
        buildJsonObject {
            put(KEY_FUNCTION_CALL_ID, functionCallId)
            when (result) {
                // An explicit null value is a legitimate result, so it is written rather than
                // omitted.
                is FunctionResult.Value -> put(KEY_VALUE, result.value)
                is FunctionResult.Failure ->
                    put(
                        KEY_ERROR,
                        buildJsonObject {
                            put(KEY_CODE, result.code)
                            put(KEY_MESSAGE, result.message)
                        },
                    )
            }
        }

    /**
     * Writes the error with the spec's wire code: the in-process fine codes are mapped here and
     * nowhere else. A [A2uiError.Validation] tagged [A2uiError.CATALOG_UNRESOLVED] goes out as
     * `CATALOG_NOT_FOUND` and one tagged [A2uiError.DATA_WRITE_REJECTED] as `DATA_ERROR`, both
     * without a `path`.
     */
    private fun encodeError(error: A2uiError): JsonObject = buildJsonObject {
        val detailWireCode =
            (error as? A2uiError.Validation)?.detailCode?.let {
                when (it) {
                    A2uiError.CATALOG_UNRESOLVED -> A2uiError.CATALOG_NOT_FOUND
                    A2uiError.DATA_WRITE_REJECTED -> A2uiError.DATA_ERROR
                    else -> null
                }
            }
        put("code", detailWireCode ?: wireCode(error.code))
        put("message", error.message)
        when (error) {
            is A2uiError.Surface -> put("surfaceId", error.surfaceId)
            is A2uiError.Validation -> {
                put("surfaceId", error.surfaceId)
                if (detailWireCode == null) put("path", error.path)
            }
            is A2uiError.FunctionCall -> put("functionCallId", error.functionCallId)
        }
    }

    private fun wireCode(code: String): String =
        when (code) {
            A2uiError.DUPLICATE_COMPONENT_ID,
            A2uiError.DANGLING_REFERENCE,
            A2uiError.ORPHANED_COMPONENT,
            A2uiError.SURFACE_NOT_FOUND -> A2uiError.INTEGRITY_ERROR
            A2uiError.CIRCULAR_REFERENCE,
            A2uiError.SELF_REFERENCE -> A2uiError.RECURSION_LIMIT_EXCEEDED
            A2uiError.CATALOG_ERROR -> A2uiError.CATALOG_NOT_FOUND
            else -> code
        }

    override fun deserialize(decoder: Decoder): A2uiMessage {
        val jsonDecoder =
            decoder as? JsonDecoder
                ?: throw SerializationException("A2uiMessageSerializer only supports JSON decoding")
        val jsonObject =
            jsonDecoder.decodeJsonElement() as? JsonObject
                ?: throw SerializationException("A2UI envelope must be a JSON object")
        val versionElement =
            jsonObject[KEY_VERSION]
                ?: throw A2uiDecodeException(
                    "Missing required version field",
                    "/$KEY_VERSION",
                    A2uiError.MISSING_FIELD,
                )
        val version =
            (versionElement as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?: throw SerializationException(
                    "Unsupported protocol version '${echoedJson(versionElement)}'"
                )
        if (version != VALUE_VERSION) {
            throw SerializationException(
                "Unsupported protocol version '${echoed(version)}'. Only '$VALUE_VERSION' is supported."
            )
        }

        val payloadKeys = jsonObject.keys.filter { it in PAYLOAD_KEYS }
        if (payloadKeys.isEmpty()) {
            val others = jsonObject.keys.filter { it != KEY_VERSION }
            // Name the key that looks like a payload (an object body) over a stray sibling such as
            // functionCallId.
            val unknown =
                others.firstOrNull { jsonObject[it] is JsonObject }
                    ?: others.firstOrNull()
                    ?: throw SerializationException("A2UI envelope has no message payload key")
            throw SerializationException(
                "action '${echoed(unknown)}' is not supported in protocol version $VALUE_VERSION"
            )
        }
        if (payloadKeys.size > 1) {
            throw SerializationException(
                "Message contains multiple conflicting update actions: $payloadKeys"
            )
        }

        val key = payloadKeys.first()
        val unexpected = jsonObject.keys.filterNot { it == KEY_VERSION || it == key }
        if (unexpected.isNotEmpty()) {
            throw SerializationException(
                "A2UI '$key' envelope carries unexpected top-level keys: ${echoedKeys(unexpected)}"
            )
        }

        val content =
            jsonObject[key] as? JsonObject
                ?: throw SerializationException("A2UI '$key' payload must be a JSON object")
        if (key in SURFACE_ID_BODIES) {
            val surfaceId = content[KEY_SURFACE_ID]
            if (surfaceId == null && key in REQUIRED_SURFACE_ID_BODIES) {
                throw A2uiDecodeException(
                    "missing required 'surfaceId'",
                    "/$key/$KEY_SURFACE_ID",
                    A2uiError.MISSING_FIELD,
                )
            }
            if (surfaceId != null && (surfaceId !is JsonPrimitive || !surfaceId.isString)) {
                throw A2uiDecodeException(
                    "surfaceId must be a string, got ${echoedJson(surfaceId)}",
                    "/$key/$KEY_SURFACE_ID",
                    A2uiError.TYPE_MISMATCH,
                )
            }
        }
        val json = jsonDecoder.json
        return when (key) {
            KEY_CREATE_SURFACE ->
                decodeBody { json.decodeFromJsonElement(CreateSurface.serializer(), content) }
            KEY_UPDATE_COMPONENTS ->
                decodeBody { json.decodeFromJsonElement(UpdateComponents.serializer(), content) }
            KEY_UPDATE_DATA_MODEL ->
                decodeBody { json.decodeFromJsonElement(UpdateDataModel.serializer(), content) }
            KEY_DELETE_SURFACE ->
                decodeBody { json.decodeFromJsonElement(DeleteSurface.serializer(), content) }
            KEY_ACTION -> decodeBody { json.decodeFromJsonElement(Action.serializer(), content) }
            KEY_ERROR -> decodeError(content)
            KEY_CALL_RENDERER_FUNCTION -> decodeCallRendererFunction(content)
            KEY_AGENT_FUNCTION_RESPONSE ->
                decodeFunctionResult(key, content).let { (id, result) ->
                    AgentFunctionResponse(id, result)
                }
            KEY_CALL_AGENT_FUNCTION -> decodeCallAgentFunction(content)
            KEY_RENDERER_FUNCTION_RESPONSE ->
                decodeFunctionResult(key, content).let { (id, result) ->
                    RendererFunctionResponse(id, result)
                }
            else -> throw SerializationException("Unknown A2UI envelope message type key: '$key'")
        }
    }

    private fun decodeCallRendererFunction(body: JsonObject): CallRendererFunction {
        rejectUnknownKeys(
            KEY_CALL_RENDERER_FUNCTION,
            body,
            setOf(KEY_FUNCTION_CALL_ID, KEY_CALL_FUNCTION, KEY_SURFACE_ID),
        )
        val functionCallId = requireString(KEY_CALL_RENDERER_FUNCTION, body, KEY_FUNCTION_CALL_ID)
        val invocation = decodeInvocation(KEY_CALL_RENDERER_FUNCTION, body)
        if (invocation.catalogId == null) {
            throw SerializationException(
                "$KEY_CALL_RENDERER_FUNCTION.$KEY_CALL_FUNCTION missing required '$KEY_CATALOG_ID'"
            )
        }
        val surfaceId =
            body[KEY_SURFACE_ID]?.let {
                requireString(KEY_CALL_RENDERER_FUNCTION, body, KEY_SURFACE_ID)
            }
        return CallRendererFunction(functionCallId, invocation, surfaceId)
    }

    private fun decodeCallAgentFunction(body: JsonObject): CallAgentFunction {
        rejectUnknownKeys(
            KEY_CALL_AGENT_FUNCTION,
            body,
            setOf(KEY_SURFACE_ID, KEY_FUNCTION_CALL_ID, KEY_CALL_FUNCTION),
        )
        return CallAgentFunction(
            surfaceId = requireString(KEY_CALL_AGENT_FUNCTION, body, KEY_SURFACE_ID),
            functionCallId = requireString(KEY_CALL_AGENT_FUNCTION, body, KEY_FUNCTION_CALL_ID),
            callFunction = decodeInvocation(KEY_CALL_AGENT_FUNCTION, body),
        )
    }

    /** Decodes the `callFunction` object nested in [owner]'s body. */
    private fun decodeInvocation(owner: String, body: JsonObject): FunctionInvocation {
        val element =
            body[KEY_CALL_FUNCTION]
                ?: throw SerializationException("$owner missing required '$KEY_CALL_FUNCTION'")
        val invocation =
            element as? JsonObject
                ?: throw SerializationException("$owner.$KEY_CALL_FUNCTION must be a JSON object")
        val where = "$owner.$KEY_CALL_FUNCTION"
        rejectUnknownKeys(where, invocation, setOf(KEY_CALL, KEY_CATALOG_ID, KEY_ARGS))
        val args =
            when (val raw = invocation[KEY_ARGS]) {
                null -> JsonObject(emptyMap())
                is JsonObject -> raw
                else -> throw SerializationException("$where.$KEY_ARGS must be a JSON object")
            }
        return FunctionInvocation(
            call = requireString(where, invocation, KEY_CALL),
            catalogId =
                if (KEY_CATALOG_ID in invocation) requireString(where, invocation, KEY_CATALOG_ID)
                else null,
            args = args,
        )
    }

    /**
     * Decodes a function-response body: `functionCallId` plus exactly one of `value` or
     * `error{code,message}`.
     */
    private fun decodeFunctionResult(
        owner: String,
        body: JsonObject,
    ): Pair<String, FunctionResult> {
        rejectUnknownKeys(owner, body, setOf(KEY_FUNCTION_CALL_ID, KEY_VALUE, KEY_ERROR))
        val functionCallId = requireString(owner, body, KEY_FUNCTION_CALL_ID)
        val hasValue = KEY_VALUE in body
        val error = body[KEY_ERROR]
        if (hasValue == (error != null)) {
            throw SerializationException(
                "$owner must carry exactly one of '$KEY_VALUE' or '$KEY_ERROR'"
            )
        }
        if (hasValue) return functionCallId to FunctionResult.Value(body.getValue(KEY_VALUE))
        val errorObject =
            error as? JsonObject
                ?: throw SerializationException("$owner.$KEY_ERROR must be a JSON object")
        val where = "$owner.$KEY_ERROR"
        rejectUnknownKeys(where, errorObject, setOf(KEY_CODE, KEY_MESSAGE))
        return functionCallId to
            FunctionResult.Failure(
                code = requireString(where, errorObject, KEY_CODE),
                message = requireString(where, errorObject, KEY_MESSAGE),
            )
    }

    /**
     * Runs [decode] of a message body. The serialization library's error repeats the sender's text
     * (an unknown key, a value, an excerpt of the input) and carries it again in its cause, so it
     * is rethrown with at most [MAX_BODY_ERROR_CHARS] characters of the message and no cause.
     */
    private inline fun <T> decodeBody(decode: () -> T): T =
        try {
            decode()
        } catch (e: SerializationException) {
            throw SerializationException(echoed(e.message.orEmpty(), MAX_BODY_ERROR_CHARS))
        }

    private fun rejectUnknownKeys(where: String, body: JsonObject, allowed: Set<String>) {
        val unknown = body.keys - allowed
        if (unknown.isNotEmpty()) {
            throw SerializationException("$where carries unexpected keys: ${echoedKeys(unknown)}")
        }
    }

    private fun requireString(where: String, body: JsonObject, key: String): String {
        val element = body[key] ?: throw SerializationException("$where missing required '$key'")
        return (element as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: throw SerializationException("$where.$key must be a string")
    }

    private fun decodeError(content: JsonElement): A2uiError {
        val body = content.jsonObject
        val code =
            body["code"]?.jsonPrimitive?.content
                ?: throw SerializationException("A2UI 'error' missing required 'code'")
        val message =
            body["message"]?.jsonPrimitive?.content
                ?: throw SerializationException("A2UI 'error' missing required 'message'")
        val surfaceId = body["surfaceId"]?.jsonPrimitive?.content
        val functionCallId = body["functionCallId"]?.jsonPrimitive?.content
        if (functionCallId != null && KEY_PATH in body) {
            throw SerializationException("A2UI 'error' must not carry 'path' with 'functionCallId'")
        }

        return when {
            code in A2uiError.VALIDATION_CODES ->
                A2uiError.Validation(
                    message = message,
                    surfaceId =
                        surfaceId ?: throw SerializationException("$code requires 'surfaceId'"),
                    path =
                        body["path"]?.jsonPrimitive?.content
                            ?: throw SerializationException("$code requires 'path'"),
                    code = code,
                )
            surfaceId != null && functionCallId != null ->
                throw SerializationException(
                    "A2UI 'error' must carry 'surfaceId' or 'functionCallId', never both"
                )
            surfaceId != null -> A2uiError.Surface(code, message, surfaceId)
            functionCallId != null -> A2uiError.FunctionCall(code, message, functionCallId)
            else ->
                throw SerializationException(
                    "A2UI 'error' must carry either 'surfaceId' or 'functionCallId'"
                )
        }
    }
}

/** Longest sender-supplied text a decode error repeats; longer text is cut and ends in `…`. */
internal const val MAX_ECHOED_CHARS = 64

/** Longest message of a body decode error the serialization library wrote; see `decodeBody`. */
private const val MAX_BODY_ERROR_CHARS = 256

/** Most sender-supplied keys a decode error lists; the rest are counted. */
internal const val MAX_ECHOED_KEYS = 8

/**
 * [text] cut to [maxChars] characters and `…`, with each of the following replaced by U+FFFD so a
 * decode error repeats a bounded part of what the sender wrote and cannot forge or hide text in a
 * log: C0 and C1 controls, U+2028 and U+2029, every BMP format character, a surrogate pair in the
 * tag block U+E0000..U+E007F, and any lone surrogate. A cut through a surrogate pair drops its
 * first half.
 *
 * [Anti-Pattern] Not shared with the runtime's `echoedId`, which this module cannot depend on; the
 * same vectors pin both.
 */
internal fun echoed(text: String, maxChars: Int = MAX_ECHOED_CHARS): String {
    val kept = minOf(text.length, maxChars)
    val out = StringBuilder(kept + 1)
    var index = 0
    while (index < kept) {
        val char = text[index]
        val isPair =
            char.isHighSurrogate() && index + 1 < text.length && text[index + 1].isLowSurrogate()
        if (isPair) {
            if (index + 1 >= kept) break
            val inTagBlock = char.code == TAG_BLOCK_HIGH && text[index + 1].code in TAG_BLOCK_LOW
            if (inTagBlock) out.append('\uFFFD') else out.append(char).append(text[index + 1])
            index += 2
        } else {
            val replaced =
                char.isSurrogate() ||
                    char.isISOControl() ||
                    char == '\u2028' ||
                    char == '\u2029' ||
                    char.category == CharCategory.FORMAT
            out.append(if (replaced) '\uFFFD' else char)
            index++
        }
    }
    return if (text.length > maxChars) out.append('\u2026').toString() else out.toString()
}

/**
 * What a decode error says it found for [element], bounded: Kotlin null and `JsonNull` give `null`,
 * a string its content through [echoed] in double quotes, any other primitive its content through
 * [echoed], and an object or array only its kind (`an object`, `an array`). Never serialises a
 * container, so the cost does not depend on its size or depth.
 */
internal fun echoedJson(element: JsonElement?): String =
    when (element) {
        null -> "null"
        is JsonPrimitive ->
            if (element.isString) "\"${echoed(element.content)}\"" else echoed(element.content)
        is JsonObject -> "an object"
        is JsonArray -> "an array"
    }

/** The high surrogate shared by U+E0000..U+E007F, and the low surrogates of that block. */
private const val TAG_BLOCK_HIGH = 0xDB40
private val TAG_BLOCK_LOW = 0xDC00..0xDC7F

/** The first [MAX_ECHOED_KEYS] of [keys], each through [echoed], and the count of the rest. */
internal fun echoedKeys(keys: Collection<String>): String {
    val shown = keys.take(MAX_ECHOED_KEYS).joinToString(", ") { echoed(it) }
    return if (keys.size > MAX_ECHOED_KEYS) "[$shown, and ${keys.size - MAX_ECHOED_KEYS} more]"
    else "[$shown]"
}

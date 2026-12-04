package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiDecodeException
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.echoedText
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private val SURFACE_BODY_KEYS =
    listOf("createSurface", "updateComponents", "updateDataModel", "deleteSurface")

/**
 * Builds the `error` that answers a frame [text] the decoder refused with [failure].
 *
 * The error is, in order:
 * 1. `INVALID_FUNCTION_CALL` for the `functionCallId` of a `callRendererFunction` body whose id is
 *    a readable string;
 * 2. `VALIDATION_FAILED` for a fault in a `createSurface`, `updateComponents`, `updateDataModel` or
 *    `deleteSurface` body: its `surfaceId` is the body's string (or `""`) and its path is relative
 *    to the body (`/surfaceId`; `""` when the decoder names no field);
 * 3. `MALFORMED_FRAME` otherwise, attributed to the `functionCallId` of a stale top-level or
 *    `agentFunctionResponse` id, else to a `surfaceId` found in the frame, else to `"global"`.
 *
 * [Invariant] The message is the decoder's, cut by [echoedText] at [MAX_DIAGNOSTIC_ERROR_CHARS]
 * characters because it can repeat the peer's text; the `functionCallId` and `surfaceId` are the
 * peer's correlation keys and go back whole, to the peer only. Never throws.
 */
@AnysduiInternalApi
public fun undecodableFrameError(text: String, failure: Throwable): A2uiError {
    val message = echoedText(failure.message ?: "Malformed frame", MAX_DIAGNOSTIC_ERROR_CHARS)
    val frame = runCatching { A2uiJson.parseToJsonElement(text) as? JsonObject }.getOrNull()

    fun string(element: Any?): String? =
        (element as? JsonPrimitive)?.takeIf { it.isString }?.content
    fun body(key: String): JsonObject? = frame?.get(key) as? JsonObject

    string(body("callRendererFunction")?.get("functionCallId"))?.let {
        return A2uiError.FunctionCall(A2uiError.INVALID_FUNCTION_CALL, message, it)
    }

    val surfaceKey = SURFACE_BODY_KEYS.firstOrNull { body(it) != null }
    if (
        frame != null &&
            surfaceKey != null &&
            frame.keys.all { it == "version" || it == surfaceKey }
    ) {
        val prefix = "/" + surfaceKey
        val path =
            when {
                failure !is A2uiDecodeException -> ""
                failure.path.startsWith(prefix + "/") -> failure.path.removePrefix(prefix)
                else -> null
            }
        if (path != null) {
            return A2uiError.Validation(
                message = message,
                surfaceId = string(body(surfaceKey)?.get("surfaceId")).orEmpty(),
                path = path,
            )
        }
    }

    val functionCallId =
        string(frame?.get("functionCallId"))
            ?: string(body("agentFunctionResponse")?.get("functionCallId"))
    if (functionCallId != null) {
        return A2uiError.FunctionCall(MALFORMED_FRAME, message, functionCallId)
    }
    val surfaceId =
        string(frame?.get("surfaceId"))
            ?: (SURFACE_BODY_KEYS + "error").firstNotNullOfOrNull {
                string(body(it)?.get("surfaceId"))
            }
    return A2uiError.Surface(MALFORMED_FRAME, message, surfaceId ?: "global")
}

private const val MALFORMED_FRAME = "MALFORMED_FRAME"

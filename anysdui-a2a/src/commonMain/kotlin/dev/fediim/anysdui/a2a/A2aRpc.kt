package dev.fediim.anysdui.a2a

import dev.fediim.anysdui.a2a.model.A2aJson
import dev.fediim.anysdui.a2a.model.JsonRpcRequest
import dev.fediim.anysdui.a2a.model.JsonRpcResponse
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.content.TextContent
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

internal const val A2A_VERSION_HEADER = "A2A-Version"
internal const val A2A_EXTENSIONS_HEADER = "A2A-Extensions"
internal const val A2A_EXTENSIONS_HEADER_V03 = "X-A2A-Extensions"

internal fun encodeRequest(request: JsonRpcRequest): String =
    A2aJson.encodeToString(JsonRpcRequest.serializer(), request)

/**
 * Makes this a JSON-RPC POST of [request]: the SDK's own headers first, then [auth] (the output of
 * `A2aAuth.headers`), each through `checkedHeader`. [Invariant] [auth] cannot overwrite an SDK
 * header, because `A2aAuth` refuses reserved names.
 */
internal fun HttpRequestBuilder.a2aRequest(
    request: JsonRpcRequest,
    streaming: Boolean,
    wire: A2aWire,
    extensionUri: String?,
    auth: Map<String, String>,
) {
    checkedHeader(HttpHeaders.Accept, if (streaming) "text/event-stream" else "application/json")
    if (wire.version == A2aVersion.V1_0) checkedHeader(A2A_VERSION_HEADER, "1.0")
    extensionUri?.let {
        checkedHeader(
            if (wire.version == A2aVersion.V1_0) A2A_EXTENSIONS_HEADER
            else A2A_EXTENSIONS_HEADER_V03,
            it,
        )
    }
    for ((name, value) in auth) checkedHeader(name, value)
    omitBrowserCredentials()
    setBody(TextContent(encodeRequest(request), ContentType.Application.Json))
}

/**
 * The `result` of one JSON-RPC response to [requestId], after the depth bound; an `error` is
 * `RPC_ERROR` with the agent's message echoed bounded and with every one of [secrets] redacted.
 */
internal fun parseRpcResult(
    text: String,
    requestId: JsonPrimitive,
    maxJsonDepth: Int,
    secrets: List<String>,
): JsonElement {
    if (jsonDepthExceeds(text, maxJsonDepth)) {
        throw A2aException(A2aErrorKind.TOO_DEEP, "payload nested deeper than $maxJsonDepth")
    }
    val response =
        try {
            A2aJson.decodeFromString(JsonRpcResponse.serializer(), text)
        } catch (_: SerializationException) {
            throw A2aException(A2aErrorKind.MALFORMED, "not a JSON-RPC response")
        } catch (_: IllegalArgumentException) {
            throw A2aException(A2aErrorKind.MALFORMED, "not a JSON-RPC response")
        }
    val result = response.result
    val error = response.error
    if ((result == null) == (error == null)) {
        throw A2aException(
            A2aErrorKind.MALFORMED,
            "a JSON-RPC response must set exactly one of result and error",
        )
    }
    if (error != null) {
        throw A2aException(
            A2aErrorKind.RPC_ERROR,
            "agent error: ${echoedRedacted(error.message, secrets)}",
            error.code,
        )
    }
    if (response.id != requestId)
        throw A2aException(A2aErrorKind.MALFORMED, "response id does not match the request")
    return result!!
}

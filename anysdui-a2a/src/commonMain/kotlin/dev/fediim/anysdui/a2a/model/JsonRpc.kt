@file:OptIn(ExperimentalSerializationApi::class)

package dev.fediim.anysdui.a2a.model

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/**
 * A JSON-RPC 2.0 request, as A2A 0.3 and 1.0 both send it; [params] is the method's params object
 * (for example [MessageSendParamsV03] or [SendMessageRequestV10], encoded with [A2aJson]).
 *
 * [Recipe] A 1.0 streaming call
 *
 * ```kotlin
 * JsonRpcRequest(JsonPrimitive("1"), A2aMethodsV10.SEND_STREAMING_MESSAGE, A2aJson.encodeToJsonElement(request))
 * ```
 */
@Serializable
data class JsonRpcRequest(
    val id: JsonPrimitive,
    val method: String,
    val params: JsonElement? = null,
    @EncodeDefault val jsonrpc: String = JSON_RPC_VERSION,
)

/**
 * A JSON-RPC 2.0 response: exactly one of [result] and [error] is set, which decoding does not
 * enforce. Each SSE event of a streaming call is one of these.
 *
 * [result] decodes per version and method: 0.3 as [ResultV03] (or [AgentCardV03] for
 * `agent/getAuthenticatedExtendedCard`); 1.0 as [SendMessageResponseV10], [StreamResponseV10],
 * [TaskV10] or [AgentCardV10]. [Invariant] [id] is null only on an error for a request whose id
 * could not be read.
 */
@Serializable
data class JsonRpcResponse(
    val id: JsonPrimitive? = null,
    val result: JsonElement? = null,
    val error: JsonRpcError? = null,
    @EncodeDefault val jsonrpc: String = JSON_RPC_VERSION,
)

/**
 * A JSON-RPC error; [code] is one of [A2aErrorCodes] or a JSON-RPC standard code.
 *
 * In 0.3 [data] is any value. In 1.0 it is an array of objects that each carry an `@type`.
 * [Invariant] [message] and [data] come from the agent and are untrusted text.
 */
@Serializable
data class JsonRpcError(val code: Int, val message: String, val data: JsonElement? = null)

/** The JSON-RPC version string both A2A versions send. */
const val JSON_RPC_VERSION: String = "2.0"

/**
 * The A2A 0.3 JSON-RPC methods this SDK calls; push-notification config methods are not modelled.
 */
object A2aMethodsV03 {
    const val SEND_MESSAGE: String = "message/send"
    const val STREAM_MESSAGE: String = "message/stream"
    const val GET_TASK: String = "tasks/get"
    const val CANCEL_TASK: String = "tasks/cancel"
    const val RESUBSCRIBE: String = "tasks/resubscribe"
    const val GET_AUTHENTICATED_EXTENDED_CARD: String = "agent/getAuthenticatedExtendedCard"
}

/**
 * The A2A 1.0 JSON-RPC methods this SDK calls (spec §9.1); `ListTasks` and push-config methods are
 * not modelled.
 */
object A2aMethodsV10 {
    const val SEND_MESSAGE: String = "SendMessage"
    const val SEND_STREAMING_MESSAGE: String = "SendStreamingMessage"
    const val GET_TASK: String = "GetTask"
    const val CANCEL_TASK: String = "CancelTask"
    const val SUBSCRIBE_TO_TASK: String = "SubscribeToTask"
    const val GET_EXTENDED_AGENT_CARD: String = "GetExtendedAgentCard"
}

/**
 * JSON-RPC error codes of A2A 0.3 and 1.0.
 *
 * [Invariant] -32007 is `AuthenticatedExtendedCardNotConfiguredError` in 0.3 and
 * `ExtendedAgentCardNotConfiguredError` in 1.0; -32008 and -32009 exist only in 1.0.
 */
object A2aErrorCodes {
    const val PARSE_ERROR: Int = -32700
    const val INVALID_REQUEST: Int = -32600
    const val METHOD_NOT_FOUND: Int = -32601
    const val INVALID_PARAMS: Int = -32602
    const val INTERNAL_ERROR: Int = -32603
    const val TASK_NOT_FOUND: Int = -32001
    const val TASK_NOT_CANCELABLE: Int = -32002
    const val PUSH_NOTIFICATION_NOT_SUPPORTED: Int = -32003
    const val UNSUPPORTED_OPERATION: Int = -32004
    const val CONTENT_TYPE_NOT_SUPPORTED: Int = -32005
    const val INVALID_AGENT_RESPONSE: Int = -32006
    const val EXTENDED_AGENT_CARD_NOT_CONFIGURED: Int = -32007
    const val EXTENSION_SUPPORT_REQUIRED: Int = -32008
    const val VERSION_NOT_SUPPORTED: Int = -32009
}

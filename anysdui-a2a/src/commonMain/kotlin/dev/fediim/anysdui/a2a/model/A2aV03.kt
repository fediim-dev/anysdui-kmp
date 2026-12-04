@file:OptIn(ExperimentalSerializationApi::class)

package dev.fediim.anysdui.a2a.model

import dev.fediim.anysdui.validation.echoedId
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonContentPolymorphicSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// A2A 0.3 wire model: the v0.3.0 JSON Schema (docs/plans/a2a-wire-reference.md). Unions are
// discriminated by an
// inline `kind` (or `type` for security schemes) that every member always encodes, so a Message or
// Task keeps its
// `kind` even when it is encoded on its own, as inside MessageSendParams.

/**
 * An A2A 0.3 agent card, served at `/.well-known/agent-card.json`.
 *
 * [url] serves [preferredTransport] (`JSONRPC`, `GRPC` or `HTTP+JSON`); [additionalInterfaces]
 * lists other transports. The A2UI extension, when offered, is one of `capabilities.extensions`.
 * [Invariant] Every URL on the card is untrusted; the client may fetch only interface URLs that
 * pass its origin check (RFC-0004 B.8).
 */
@Serializable
data class AgentCardV03(
    val name: String,
    val description: String,
    val url: String,
    val version: String,
    @EncodeDefault val protocolVersion: String = "0.3.0",
    val capabilities: AgentCapabilitiesV03,
    val defaultInputModes: List<String>,
    val defaultOutputModes: List<String>,
    val skills: List<AgentSkillV03>,
    val preferredTransport: String? = null,
    val additionalInterfaces: List<AgentInterfaceV03>? = null,
    val provider: AgentProvider? = null,
    val documentationUrl: String? = null,
    val iconUrl: String? = null,
    val securitySchemes: Map<String, SecuritySchemeV03>? = null,
    val security: List<Map<String, List<String>>>? = null,
    val signatures: List<AgentCardSignature>? = null,
    val supportsAuthenticatedExtendedCard: Boolean? = null,
)

/** `AgentCard.capabilities` in A2A 0.3. */
@Serializable
data class AgentCapabilitiesV03(
    val streaming: Boolean? = null,
    val pushNotifications: Boolean? = null,
    val stateTransitionHistory: Boolean? = null,
    val extensions: List<AgentExtension>? = null,
)

/** An additional transport of an A2A 0.3 agent: [transport] served at [url]. */
@Serializable data class AgentInterfaceV03(val url: String, val transport: String)

/** One skill an A2A 0.3 agent advertises. */
@Serializable
data class AgentSkillV03(
    val id: String,
    val name: String,
    val description: String,
    val tags: List<String>,
    val examples: List<String>? = null,
    val inputModes: List<String>? = null,
    val outputModes: List<String>? = null,
    val security: List<Map<String, List<String>>>? = null,
)

/** A security scheme on an A2A 0.3 card, discriminated by `type`. */
@Serializable(with = SecuritySchemeV03Serializer::class)
sealed interface SecuritySchemeV03 {
    val description: String?

    /**
     * `type: apiKey`: a key sent in the header, query parameter or cookie named [name]; [location]
     * is the wire `in`.
     */
    @Serializable
    data class ApiKey(
        val name: String,
        @SerialName("in") val location: String,
        override val description: String? = null,
        @EncodeDefault val type: String = "apiKey",
    ) : SecuritySchemeV03

    /** `type: http`: an HTTP authentication [scheme] such as `bearer`. */
    @Serializable
    data class Http(
        val scheme: String,
        val bearerFormat: String? = null,
        override val description: String? = null,
        @EncodeDefault val type: String = "http",
    ) : SecuritySchemeV03

    /** `type: oauth2`: any number of flows may be present at once. */
    @Serializable
    data class OAuth2(
        val flows: OAuthFlowsV03,
        val oauth2MetadataUrl: String? = null,
        override val description: String? = null,
        @EncodeDefault val type: String = "oauth2",
    ) : SecuritySchemeV03

    /** `type: openIdConnect`. */
    @Serializable
    data class OpenIdConnect(
        val openIdConnectUrl: String,
        override val description: String? = null,
        @EncodeDefault val type: String = "openIdConnect",
    ) : SecuritySchemeV03

    /** `type: mutualTLS`. */
    @Serializable
    data class MutualTls(
        override val description: String? = null,
        @EncodeDefault val type: String = "mutualTLS",
    ) : SecuritySchemeV03
}

/** The flows of an A2A 0.3 OAuth 2.0 scheme; unlike 1.0, several may be set together. */
@Serializable
data class OAuthFlowsV03(
    val authorizationCode: OAuthFlow? = null,
    val clientCredentials: OAuthFlow? = null,
    val implicit: OAuthFlow? = null,
    val password: OAuthFlow? = null,
)

/** Message author in A2A 0.3. */
@Serializable
enum class RoleV03 {
    @SerialName("user") USER,
    @SerialName("agent") AGENT,
}

/** An A2A 0.3 part, discriminated by `kind`. */
@Serializable(with = PartV03Serializer::class)
sealed interface PartV03 {
    val metadata: JsonObject?

    /** `kind: text`. */
    @Serializable
    data class Text(
        val text: String,
        override val metadata: JsonObject? = null,
        @EncodeDefault val kind: String = "text",
    ) : PartV03

    /**
     * `kind: data`. An A2UI part carries its MIME type in `metadata.mimeType` ([isA2uiPart]).
     *
     * [Invariant] The 0.3 schema types [data] as an object; it is decoded as any JSON value so that
     * an agent sending an array of A2UI messages is still read (RFC-0004 B.3).
     */
    @Serializable
    data class Data(
        val data: JsonElement,
        override val metadata: JsonObject? = null,
        @EncodeDefault val kind: String = "data",
    ) : PartV03

    /** `kind: file`: exactly one of the file's `bytes` (base64) and `uri` is set. */
    @Serializable
    data class File(
        val file: FileV03,
        override val metadata: JsonObject? = null,
        @EncodeDefault val kind: String = "file",
    ) : PartV03
}

/**
 * The file of an A2A 0.3 file part: inline [bytes] (base64) or a [uri], never both.
 *
 * [Invariant] [uri] is untrusted and never dereferenced by this SDK (RFC-0004 B.8).
 */
@Serializable
data class FileV03(
    val bytes: String? = null,
    val uri: String? = null,
    val mimeType: String? = null,
    val name: String? = null,
)

/**
 * A result that A2A 0.3 tells apart by its inline `kind`: `message/send` answers with a [TaskV03]
 * or a [MessageV03], and each `message/stream` or `tasks/resubscribe` event is any of the four.
 */
@Serializable(with = ResultV03Serializer::class) sealed interface ResultV03

/**
 * An A2A 0.3 message. [contextId] and [taskId] are the agent's opaque ids, echoed back, never
 * generated.
 */
@Serializable
data class MessageV03(
    val messageId: String,
    val role: RoleV03,
    val parts: List<PartV03>,
    val contextId: String? = null,
    val taskId: String? = null,
    val referenceTaskIds: List<String>? = null,
    val extensions: List<String>? = null,
    val metadata: JsonObject? = null,
    @EncodeDefault val kind: String = "message",
) : ResultV03

/** An A2A 0.3 task. */
@Serializable
data class TaskV03(
    val id: String,
    val contextId: String,
    val status: TaskStatusV03,
    val artifacts: List<ArtifactV03>? = null,
    val history: List<MessageV03>? = null,
    val metadata: JsonObject? = null,
    @EncodeDefault val kind: String = "task",
) : ResultV03

/** A task's state at [timestamp] (ISO 8601), with an optional agent [message]. */
@Serializable
data class TaskStatusV03(
    val state: TaskStateV03,
    val message: MessageV03? = null,
    val timestamp: String? = null,
)

/** A2A 0.3 task states, spelled as on the wire. */
@Serializable
enum class TaskStateV03 {
    @SerialName("submitted") SUBMITTED,
    @SerialName("working") WORKING,
    @SerialName("input-required") INPUT_REQUIRED,
    @SerialName("completed") COMPLETED,
    @SerialName("canceled") CANCELED,
    @SerialName("failed") FAILED,
    @SerialName("rejected") REJECTED,
    @SerialName("auth-required") AUTH_REQUIRED,
    @SerialName("unknown") UNKNOWN,
}

/** An output of an A2A 0.3 task. */
@Serializable
data class ArtifactV03(
    val artifactId: String,
    val parts: List<PartV03>,
    val name: String? = null,
    val description: String? = null,
    val metadata: JsonObject? = null,
    val extensions: List<String>? = null,
)

/** `kind: status-update`; [final] marks the last event of the stream. */
@Serializable
data class TaskStatusUpdateEventV03(
    val taskId: String,
    val contextId: String,
    val status: TaskStatusV03,
    val final: Boolean,
    val metadata: JsonObject? = null,
    @EncodeDefault val kind: String = "status-update",
) : ResultV03

/** `kind: artifact-update`; [append] adds to an artifact already sent, [lastChunk] ends it. */
@Serializable
data class TaskArtifactUpdateEventV03(
    val taskId: String,
    val contextId: String,
    val artifact: ArtifactV03,
    val append: Boolean? = null,
    val lastChunk: Boolean? = null,
    val metadata: JsonObject? = null,
    @EncodeDefault val kind: String = "artifact-update",
) : ResultV03

/** `params` of `message/send` and `message/stream`. */
@Serializable
data class MessageSendParamsV03(
    val message: MessageV03,
    val configuration: MessageSendConfigurationV03? = null,
    val metadata: JsonObject? = null,
)

/** `MessageSendParams.configuration` in A2A 0.3; push notifications are carried, never acted on. */
@Serializable
data class MessageSendConfigurationV03(
    val acceptedOutputModes: List<String>? = null,
    val blocking: Boolean? = null,
    val historyLength: Int? = null,
    val pushNotificationConfig: JsonObject? = null,
)

/** `params` of `tasks/get`. */
@Serializable
data class TaskQueryParamsV03(
    val id: String,
    val historyLength: Int? = null,
    val metadata: JsonObject? = null,
)

/** `params` of `tasks/cancel` and `tasks/resubscribe`. */
@Serializable data class TaskIdParamsV03(val id: String, val metadata: JsonObject? = null)

internal object SecuritySchemeV03Serializer :
    JsonContentPolymorphicSerializer<SecuritySchemeV03>(SecuritySchemeV03::class) {
    override fun selectDeserializer(
        element: JsonElement
    ): DeserializationStrategy<SecuritySchemeV03> =
        when (val type = element.discriminator("type")) {
            "apiKey" -> SecuritySchemeV03.ApiKey.serializer()
            "http" -> SecuritySchemeV03.Http.serializer()
            "oauth2" -> SecuritySchemeV03.OAuth2.serializer()
            "openIdConnect" -> SecuritySchemeV03.OpenIdConnect.serializer()
            "mutualTLS" -> SecuritySchemeV03.MutualTls.serializer()
            else ->
                throw SerializationException(
                    "Unknown A2A 0.3 security scheme type: ${echoed(type)}"
                )
        }
}

internal object PartV03Serializer : JsonContentPolymorphicSerializer<PartV03>(PartV03::class) {
    override fun selectDeserializer(element: JsonElement): DeserializationStrategy<PartV03> =
        when (val kind = element.discriminator("kind")) {
            "text" -> PartV03.Text.serializer()
            "data" -> PartV03.Data.serializer()
            "file" -> PartV03.File.serializer()
            else -> throw SerializationException("Unknown A2A 0.3 part kind: ${echoed(kind)}")
        }
}

internal object ResultV03Serializer :
    JsonContentPolymorphicSerializer<ResultV03>(ResultV03::class) {
    override fun selectDeserializer(element: JsonElement): DeserializationStrategy<ResultV03> =
        when (val kind = element.discriminator("kind")) {
            "message" -> MessageV03.serializer()
            "task" -> TaskV03.serializer()
            "status-update" -> TaskStatusUpdateEventV03.serializer()
            "artifact-update" -> TaskArtifactUpdateEventV03.serializer()
            else -> throw SerializationException("Unknown A2A 0.3 result kind: ${echoed(kind)}")
        }
}

/**
 * The agent's [value] as an error message may quote it: [echoedId] (64 characters plus `…`,
 * control, format and separator characters as U+FFFD), so it can neither split nor reorder a log
 * line.
 */
internal fun echoed(value: String?): String? = echoedId(value)

internal fun Char.isUnsafeInLog(): Boolean =
    isISOControl() ||
        category == CharCategory.FORMAT ||
        category == CharCategory.LINE_SEPARATOR ||
        category == CharCategory.PARAGRAPH_SEPARATOR

/** The string value of [key] in this JSON object, or null when absent or not a primitive. */
internal fun JsonElement.discriminator(key: String): String? = runCatching {
    jsonObject[key]?.jsonPrimitive?.content
}
    .getOrNull()

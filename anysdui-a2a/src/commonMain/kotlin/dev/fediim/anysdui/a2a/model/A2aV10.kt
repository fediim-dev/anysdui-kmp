package dev.fediim.anysdui.a2a.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

// A2A 1.0 wire model: ProtoJSON of the v1.0.1 `a2a.proto` (docs/plans/a2a-wire-reference.md). There
// is no `kind`;
// a proto `oneof` is a set of nullable members of which exactly one is present on the wire, and
// enums are their
// SCREAMING_SNAKE proto names. Decoding does not enforce the oneof: a consumer rejects a payload
// with zero or several
// members set. ProtoJSON omits a proto3 scalar that holds its default, so an id the spec marks
// required but its own
// examples omit (an event's `contextId`, an artifact's `artifactId`, a message's `messageId`)
// defaults to "" here.

/**
 * An A2A 1.0 agent card, served at `/.well-known/agent-card.json`.
 *
 * [supportedInterfaces] is ordered by the agent's preference; a client takes the first entry whose
 * `protocolBinding` and `protocolVersion` it supports (RFC-0004 B.1). [Invariant] Every URL on the
 * card is untrusted; the client may fetch only interface URLs that pass its origin check (RFC-0004
 * B.8).
 */
@Serializable
data class AgentCardV10(
    val name: String,
    val description: String,
    val supportedInterfaces: List<AgentInterfaceV10>,
    val version: String,
    val capabilities: AgentCapabilitiesV10,
    val defaultInputModes: List<String>,
    val defaultOutputModes: List<String>,
    val skills: List<AgentSkillV10>,
    val provider: AgentProvider? = null,
    val documentationUrl: String? = null,
    val iconUrl: String? = null,
    val securitySchemes: Map<String, SecuritySchemeV10>? = null,
    val securityRequirements: List<SecurityRequirementV10>? = null,
    val signatures: List<AgentCardSignature>? = null,
)

/**
 * One way to reach an A2A 1.0 agent: [protocolBinding] (`JSONRPC`, `GRPC`, `HTTP+JSON`, or another
 * string) at [url], speaking [protocolVersion] (`Major.Minor`, such as `1.0`).
 *
 * [Invariant] When [tenant] is set, the client sends it on every request made through this
 * interface.
 */
@Serializable
data class AgentInterfaceV10(
    val url: String,
    val protocolBinding: String,
    val protocolVersion: String,
    val tenant: String? = null,
)

/**
 * `AgentCard.capabilities` in A2A 1.0; [extendedAgentCard] replaces 0.3's
 * `supportsAuthenticatedExtendedCard`.
 */
@Serializable
data class AgentCapabilitiesV10(
    val streaming: Boolean? = null,
    val pushNotifications: Boolean? = null,
    val extensions: List<AgentExtension>? = null,
    val extendedAgentCard: Boolean? = null,
)

/** One skill an A2A 1.0 agent advertises. */
@Serializable
data class AgentSkillV10(
    val id: String,
    val name: String,
    val description: String,
    val tags: List<String>,
    val examples: List<String>? = null,
    val inputModes: List<String>? = null,
    val outputModes: List<String>? = null,
    val securityRequirements: List<SecurityRequirementV10>? = null,
)

/**
 * Security schemes that must all be satisfied, each with its required scopes. [Invariant] ProtoJSON
 * omits an empty map, so a bare `{}` decodes as the requirement that needs no scheme.
 */
@Serializable
data class SecurityRequirementV10(val schemes: Map<String, StringListV10> = emptyMap())

/** A proto `StringList`, which ProtoJSON writes as `{"list": [...]}`. */
@Serializable data class StringListV10(val list: List<String> = emptyList())

/** A security scheme on an A2A 1.0 card: a oneof, so exactly one member is set. */
@Serializable
data class SecuritySchemeV10(
    val apiKeySecurityScheme: ApiKeySecuritySchemeV10? = null,
    val httpAuthSecurityScheme: HttpAuthSecuritySchemeV10? = null,
    val oauth2SecurityScheme: OAuth2SecuritySchemeV10? = null,
    val openIdConnectSecurityScheme: OpenIdConnectSecuritySchemeV10? = null,
    val mtlsSecurityScheme: MtlsSecuritySchemeV10? = null,
)

/**
 * An API key sent in the header, query parameter or cookie named [name]; [location] is 0.3's `in`.
 */
@Serializable
data class ApiKeySecuritySchemeV10(
    val location: String,
    val name: String,
    val description: String? = null,
)

/** An HTTP authentication [scheme] such as `bearer`. */
@Serializable
data class HttpAuthSecuritySchemeV10(
    val scheme: String,
    val bearerFormat: String? = null,
    val description: String? = null,
)

/** OAuth 2.0; unlike 0.3, [flows] holds exactly one flow. */
@Serializable
data class OAuth2SecuritySchemeV10(
    val flows: OAuthFlowsV10,
    val oauth2MetadataUrl: String? = null,
    val description: String? = null,
)

/**
 * The single flow of an A2A 1.0 OAuth 2.0 scheme: a oneof. `implicit` and `password` are deprecated
 * upstream.
 */
@Serializable
data class OAuthFlowsV10(
    val authorizationCode: OAuthFlow? = null,
    val clientCredentials: OAuthFlow? = null,
    val deviceCode: OAuthFlow? = null,
    val implicit: OAuthFlow? = null,
    val password: OAuthFlow? = null,
)

/** OpenID Connect discovery at [openIdConnectUrl]. */
@Serializable
data class OpenIdConnectSecuritySchemeV10(
    val openIdConnectUrl: String,
    val description: String? = null,
)

/** Mutual TLS. */
@Serializable data class MtlsSecuritySchemeV10(val description: String? = null)

/** Message author in A2A 1.0. */
@Serializable
enum class RoleV10 {
    ROLE_UNSPECIFIED,
    ROLE_USER,
    ROLE_AGENT,
}

/**
 * An A2A 1.0 message. [contextId] and [taskId] are the agent's opaque ids, echoed back, never
 * generated.
 */
@Serializable
data class MessageV10(
    val messageId: String = "",
    val role: RoleV10,
    val parts: List<PartV10>,
    val contextId: String? = null,
    val taskId: String? = null,
    val metadata: JsonObject? = null,
    val extensions: List<String>? = null,
    val referenceTaskIds: List<String>? = null,
)

/**
 * An A2A 1.0 part: a flat object whose content is exactly one of [text], [raw] (base64 bytes),
 * [url] or [data] (any JSON value).
 *
 * [mediaType] is 0.3's `mimeType` and applies to every content member; an A2UI part is recognised
 * by [isA2uiPart]. [Invariant] [url] is untrusted and never dereferenced by this SDK (RFC-0004
 * B.8).
 */
@Serializable
data class PartV10(
    val text: String? = null,
    val raw: String? = null,
    val url: String? = null,
    val data: JsonElement? = null,
    val metadata: JsonObject? = null,
    val filename: String? = null,
    val mediaType: String? = null,
)

/** An A2A 1.0 task. */
@Serializable
data class TaskV10(
    val id: String,
    val status: TaskStatusV10,
    val contextId: String? = null,
    val artifacts: List<ArtifactV10>? = null,
    val history: List<MessageV10>? = null,
    val metadata: JsonObject? = null,
)

/** A task's state at [timestamp] (ISO 8601 UTC), with an optional agent [message]. */
@Serializable
data class TaskStatusV10(
    val state: TaskStateV10,
    val message: MessageV10? = null,
    val timestamp: String? = null,
)

/** A2A 1.0 task states, spelled as on the wire. */
@Serializable
enum class TaskStateV10 {
    TASK_STATE_UNSPECIFIED,
    TASK_STATE_SUBMITTED,
    TASK_STATE_WORKING,
    TASK_STATE_COMPLETED,
    TASK_STATE_FAILED,
    TASK_STATE_CANCELED,
    TASK_STATE_INPUT_REQUIRED,
    TASK_STATE_REJECTED,
    TASK_STATE_AUTH_REQUIRED,
}

/** An output of an A2A 1.0 task. */
@Serializable
data class ArtifactV10(
    val artifactId: String = "",
    val parts: List<PartV10>,
    val name: String? = null,
    val description: String? = null,
    val metadata: JsonObject? = null,
    val extensions: List<String>? = null,
)

/**
 * A task status change. Unlike 0.3 there is no `final`: the stream ends when the task reaches a
 * terminal state.
 */
@Serializable
data class TaskStatusUpdateEventV10(
    val taskId: String,
    val contextId: String = "",
    val status: TaskStatusV10,
    val metadata: JsonObject? = null,
)

/** An artifact chunk; [append] adds to an artifact already sent, [lastChunk] ends it. */
@Serializable
data class TaskArtifactUpdateEventV10(
    val taskId: String,
    val contextId: String = "",
    val artifact: ArtifactV10,
    val append: Boolean? = null,
    val lastChunk: Boolean? = null,
    val metadata: JsonObject? = null,
)

/**
 * `params` of `SendMessage` and `SendStreamingMessage`; [tenant] comes from the selected interface.
 */
@Serializable
data class SendMessageRequestV10(
    val message: MessageV10,
    val configuration: SendMessageConfigurationV10? = null,
    val metadata: JsonObject? = null,
    val tenant: String? = null,
)

/**
 * `SendMessageRequest.configuration`. [returnImmediately] inverts 0.3's `blocking`; push
 * notifications are carried, never acted on.
 */
@Serializable
data class SendMessageConfigurationV10(
    val acceptedOutputModes: List<String>? = null,
    val historyLength: Int? = null,
    val returnImmediately: Boolean? = null,
    val taskPushNotificationConfig: JsonObject? = null,
)

/** `result` of `SendMessage`: a oneof, exactly one of [task] and [message]. */
@Serializable
data class SendMessageResponseV10(val task: TaskV10? = null, val message: MessageV10? = null)

/**
 * One `SendStreamingMessage` or `SubscribeToTask` event's `result`: a oneof, exactly one member
 * set.
 */
@Serializable
data class StreamResponseV10(
    val task: TaskV10? = null,
    val message: MessageV10? = null,
    val statusUpdate: TaskStatusUpdateEventV10? = null,
    val artifactUpdate: TaskArtifactUpdateEventV10? = null,
)

/** `params` of `GetTask`. */
@Serializable
data class GetTaskRequestV10(
    val id: String,
    val historyLength: Int? = null,
    val tenant: String? = null,
)

/** `params` of `CancelTask`. */
@Serializable
data class CancelTaskRequestV10(
    val id: String,
    val metadata: JsonObject? = null,
    val tenant: String? = null,
)

/** `params` of `SubscribeToTask`. */
@Serializable data class SubscribeToTaskRequestV10(val id: String, val tenant: String? = null)

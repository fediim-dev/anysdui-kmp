@file:OptIn(ExperimentalSerializationApi::class)

package dev.fediim.anysdui.a2a.model

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * The one [Json] configuration for A2A payloads of both wire versions.
 *
 * [Invariant] `ignoreUnknownKeys = true`, unlike `A2uiJson`: A2A agents may add fields the pinned
 * spec does not name, and a renderer must still read the fields it knows. Enum values stay closed,
 * so an unknown `TaskState` or `Role` fails the payload that carries it. [Invariant] Encoding omits
 * nulls and defaults, except fields marked `@EncodeDefault` (0.3 `kind` and `type` discriminators,
 * `protocolVersion`, `jsonrpc`, OAuth `scopes`), which are always written. [Anti-Pattern] Do not
 * decode A2UI messages with this instance; a data part's payload goes through [decodeA2uiPayload],
 * which uses the strict `A2uiJson`.
 */
val A2aJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = false
}

/**
 * One entry of an agent card's `capabilities.extensions`, identical in A2A 0.3 and 1.0.
 *
 * [params] is extension-defined; for the A2UI extension read it with [a2uiAgentParams].
 */
@Serializable
data class AgentExtension(
    val uri: String,
    val description: String? = null,
    val required: Boolean? = null,
    val params: JsonObject? = null,
)

/** The organisation behind an agent (`AgentCard.provider`), identical in A2A 0.3 and 1.0. */
@Serializable data class AgentProvider(val organization: String, val url: String)

/**
 * A JWS signature over an agent card (`AgentCard.signatures`), identical in A2A 0.3 and 1.0.
 *
 * [Invariant] Carried only; this module never verifies it (RFC-0004 B.7 leaves signed cards out of
 * Phase 1).
 */
@Serializable
data class AgentCardSignature(
    val protected: String,
    val signature: String,
    val header: JsonObject? = null,
)

/**
 * One OAuth 2.0 flow of a security scheme, shared by every flow type in both versions.
 *
 * Each flow type sets the URLs it needs: authorization code sets [authorizationUrl] and [tokenUrl],
 * client credentials and password set [tokenUrl], implicit sets [authorizationUrl], and the 1.0
 * device code flow sets [deviceAuthorizationUrl] and [tokenUrl]. [Invariant] Every URL is an
 * untrusted string for the app to show; this module never dereferences one (RFC-0004 B.8).
 */
@Serializable
data class OAuthFlow(
    val authorizationUrl: String? = null,
    val tokenUrl: String? = null,
    val refreshUrl: String? = null,
    val deviceAuthorizationUrl: String? = null,
    @EncodeDefault val scopes: Map<String, String> = emptyMap(),
    val pkceRequired: Boolean? = null,
)

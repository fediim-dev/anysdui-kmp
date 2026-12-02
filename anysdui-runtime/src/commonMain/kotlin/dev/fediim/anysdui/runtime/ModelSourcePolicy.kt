package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.validation.componentIdOf
import dev.fediim.anysdui.validation.echoedId
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Outcome of checking one agent-supplied model URL against a [ModelSourcePolicy]. */
public sealed interface ModelSourceVerdict {

    /** The URL satisfies every control the policy configures. */
    public data object Allowed : ModelSourceVerdict

    /**
     * The URL is refused. [reason] is written for an error frame and a user-visible placeholder, so
     * it never quotes the rejected URL back.
     */
    public data class Rejected(val reason: String) : ModelSourceVerdict
}

/**
 * Origin, size and concurrency controls for agent-supplied 3D model sources.
 *
 * [Invariant] An empty [allowedOrigins] denies every URL: an allowlist is opt-in, never implicit.
 * [Invariant] [sizeManifest] is fail-closed — [validateModelSize] refuses a URL it does not list.
 * [Invariant] Enforced hop-by-hop by client-side model loaders before asset bytes reach platform
 * viewports. [Anti-Pattern] Never pass an unresolved `{@path}` binding to [validateModelSource];
 * resolve first, or refuse non-literal bindings before they reach here. Local dev over cleartext
 * passes `allowedSchemes = setOf("http", "https")`. [Recipe] Guarding a client surface
 *
 * ```
 * val policy = ModelSourcePolicy(allowedOrigins = setOf("models.example.com"))
 * SurfaceHost(
 *     transport = transport,
 *     validator = ModelSourceGuard(delegate = null, policy = policy),
 *     modelSourcePolicy = policy
 * )
 * ```
 */
public data class ModelSourcePolicy(
    val allowedOrigins: Set<String> = emptySet(),
    val allowedSchemes: Set<String> = DEFAULT_ALLOWED_SCHEMES,
    val sizeManifest: Map<String, Long> = emptyMap(),
    val maxBytes: Long = DEFAULT_MAX_BYTES,
    val maxConcurrentModels: Int = DEFAULT_MAX_CONCURRENT_MODELS,
    val componentName: String = DEFAULT_COMPONENT_NAME,
    private val explicitRequireSizeManifest: Boolean? = null,
) {
    /**
     * Whether a model source must be explicitly listed in [sizeManifest] to be admitted.
     *
     * [Invariant] Evaluates to true when [sizeManifest] is non-empty unless explicitly configured.
     * [Anti-Pattern] Do not disable in server environments that lack alternative model size
     * verification.
     */
    val requireSizeManifest: Boolean
        get() = explicitRequireSizeManifest ?: sizeManifest.isNotEmpty()

    /**
     * Checks scheme, absoluteness and origin. Byte size is [validateModelSize]'s job, because a
     * client cannot know an asset's length before its renderer downloads it.
     */
    public fun validateModelSource(src: String): ModelSourceVerdict {
        val origin =
            parseOrigin(src)
                ?: return ModelSourceVerdict.Rejected(
                    "model source must be an absolute ${allowedSchemes.sorted().joinToString(" or ")} URL"
                )
        if (origin.scheme !in allowedSchemes) {
            return ModelSourceVerdict.Rejected(
                "model source scheme '${echoedId(origin.scheme)}' is not allowed"
            )
        }
        if (allowedOrigins.isEmpty()) {
            return ModelSourceVerdict.Rejected(
                "no model origin is allowlisted, so every model source is refused"
            )
        }
        if (origin.host !in allowedOrigins) {
            return ModelSourceVerdict.Rejected(
                "model origin '${echoedId(origin.host)}' is not allowlisted"
            )
        }
        return ModelSourceVerdict.Allowed
    }

    /**
     * Checks an already origin-valid URL against its approved allowance in [sizeManifest] or
     * against [measuredBytes] when provided.
     *
     * When [measuredBytes] is provided, checks directly whether it exceeds [maxBytes]. When
     * [requireSizeManifest] is true, a URL unlisted in [sizeManifest] is refused fail-closed. When
     * [requireSizeManifest] is false, unmanifested URLs are admitted provided [measuredBytes] (if
     * known) does not exceed [maxBytes].
     */
    public fun validateModelSize(src: String, measuredBytes: Long? = null): ModelSourceVerdict {
        if (measuredBytes != null) {
            if (measuredBytes > maxBytes) {
                return ModelSourceVerdict.Rejected(
                    "model is $measuredBytes bytes, over the $maxBytes byte cap"
                )
            }
            if (!requireSizeManifest) {
                return ModelSourceVerdict.Allowed
            }
        }
        val declared = sizeManifest[src]
        if (declared != null) {
            if (declared > maxBytes) {
                return ModelSourceVerdict.Rejected(
                    "model is $declared bytes, over the $maxBytes byte cap"
                )
            }
            return ModelSourceVerdict.Allowed
        }
        if (requireSizeManifest) {
            return ModelSourceVerdict.Rejected(
                "model size is unknown for this source, so it cannot be admitted"
            )
        }
        return ModelSourceVerdict.Allowed
    }

    /**
     * Checks whether a raw byte count (e.g. from Content-Length header or streaming accumulator)
     * exceeds [maxBytes].
     *
     * [Invariant] Non-negative bytes exceeding [maxBytes] are rejected. [Anti-Pattern] Do not defer
     * calling this until after a complete asset download; check Content-Length pre-flight or abort
     * during streaming accumulation.
     */
    public fun validateByteCount(bytes: Long): ModelSourceVerdict {
        if (bytes > maxBytes) {
            return ModelSourceVerdict.Rejected("model is $bytes bytes, over the $maxBytes byte cap")
        }
        return ModelSourceVerdict.Allowed
    }

    /**
     * Ids of the nodes in [components] that render a model, for the per-surface concurrency cap.
     *
     * [Invariant] Returns ids rather than a count, so a caller merging a delta into an existing
     * tree can union the two sets instead of adding two counts and double-counting a replaced node.
     */
    public fun modelNodeIds(components: List<JsonObject>): Set<String> =
        components.mapNotNullTo(mutableSetOf()) { component ->
            val type = (component["component"] as? JsonPrimitive)?.content
            if (type == componentName) componentIdOf(component) else null
        }

    private data class Origin(val scheme: String, val host: String)

    private fun parseOrigin(src: String): Origin? {
        // A backslash delimits the authority for WHATWG parsers (browsers, OkHttp) but not for this
        // one, so `https://evil.example\@allowed.example/x` would be attributed to different hosts
        // here and by whatever performs the fetch. Refuse it rather than pick a side.
        if (
            src.isEmpty() ||
                src.any { it.isWhitespace() || it == '\\' || it.code < 0x20 || it.code == 0x7F }
        ) {
            return null
        }
        val schemeEnd = src.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = src.substring(0, schemeEnd).lowercase()
        if (
            scheme.any { it !in 'a'..'z' && it !in '0'..'9' && it != '+' && it != '-' && it != '.' }
        )
            return null

        val afterScheme = src.substring(schemeEnd + 3)
        val authorityEnd = afterScheme.indexOfFirst { it == '/' || it == '?' || it == '#' }
        val authority =
            if (authorityEnd < 0) afterScheme else afterScheme.substring(0, authorityEnd)
        // Everything before the last '@' is userinfo; the real host follows it.
        val hostPort = authority.substringAfterLast('@')
        val host =
            when {
                hostPort.startsWith("[") ->
                    hostPort.substringBefore(']', missingDelimiterValue = "") + "]"
                else -> hostPort.substringBefore(':')
            }
        if (host.isEmpty() || host == "]") return null
        return Origin(scheme = scheme, host = host.lowercase())
    }

    public companion object {
        public val DEFAULT_ALLOWED_SCHEMES: Set<String> = setOf("https")

        /**
         * 32 MiB. Below the Android renderer's own 64 MB ceiling, which no other target applies.
         */
        public const val DEFAULT_MAX_BYTES: Long = 33_554_432L

        /** Recorded in `.fediim/plans/unassigned.md` as `model3d-concurrent-viewport-cap`. */
        public const val DEFAULT_MAX_CONCURRENT_MODELS: Int = 4

        public const val DEFAULT_COMPONENT_NAME: String = "Model3D"
    }
}

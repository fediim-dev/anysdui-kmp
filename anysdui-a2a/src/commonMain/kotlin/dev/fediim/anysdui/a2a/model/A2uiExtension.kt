package dev.fediim.anysdui.a2a.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Prefix of every A2UI extension URI; the version follows as `/v<version>`. */
const val A2UI_EXTENSION_BASE_URI: String = "https://a2ui.org/a2a-extension/a2ui"

/** The A2UI protocol version this SDK speaks, and the key its capability objects are wrapped in. */
const val A2UI_VERSION: String = "1.0"

/**
 * `message.metadata` key carrying [a2uiRendererCapabilities] on every message while A2UI is in use.
 */
const val A2UI_RENDERER_CAPABILITIES_KEY: String = "a2uiRendererCapabilities"

/**
 * `message.metadata` key carrying [a2uiRendererDataModel] while any surface has `sendDataModel:
 * true`.
 */
const val A2UI_RENDERER_DATA_MODEL_KEY: String = "a2uiRendererDataModel"

/**
 * The A2UI extension URI for [version], given with or without its leading `v` (`1.0` →
 * `…/a2ui/v1.0`).
 */
fun a2uiExtensionUri(version: String): String =
    "$A2UI_EXTENSION_BASE_URI/v${version.removePrefix("v")}"

/**
 * The version in an A2UI extension [uri] without its `v` (`…/a2ui/v1.0` → `1.0`), or null for any
 * other URI.
 */
fun a2uiExtensionVersion(uri: String): String? =
    uri.removePrefix("$A2UI_EXTENSION_BASE_URI/v").takeIf { it != uri && it.isNotEmpty() }

/**
 * The newest A2UI extension URI that is both [requested] and [advertised], or null when they share
 * none.
 *
 * Mirrors upstream's `_select_newest_a2ui_extension`: versions compare as dotted numbers, missing
 * components count as zero, so `v1.10.0` beats `v1.2.0` and `v1.0` equals `v1.0.0`. [Invariant]
 * Non-A2UI URIs and versions with a non-numeric component are skipped, never an error.
 */
fun selectNewestA2uiExtension(
    requested: Collection<String>,
    advertised: Collection<String>,
): String? =
    requested
        .asSequence()
        .filter { it in advertised }
        .mapNotNull { uri -> a2uiExtensionVersion(uri)?.let(::numericVersion)?.let { uri to it } }
        .maxWithOrNull { a, b -> compareVersions(a.second, b.second) }
        ?.first

/**
 * An agent card's A2UI extension entry for this SDK's A2UI version.
 *
 * `params` is the `"1.0"` object of the pinned `agent_capabilities.json`, written flat as the A2UI
 * extension spec says it corresponds to: `supportedCatalogIds` when non-empty, and
 * `acceptsInlineCatalogs` only when true. `params` is omitted when both are absent. [Invariant]
 * Older cards wrapped these fields in `"1.0"`; [a2uiAgentParams] still reads that form.
 */
fun a2uiAgentExtension(
    supportedCatalogIds: List<String> = emptyList(),
    acceptsInlineCatalogs: Boolean = false,
    description: String? = null,
): AgentExtension {
    val params = buildJsonObject {
        if (supportedCatalogIds.isNotEmpty())
            put("supportedCatalogIds", JsonArray(supportedCatalogIds.map(::JsonPrimitive)))
        if (acceptsInlineCatalogs) put("acceptsInlineCatalogs", true)
    }
    return AgentExtension(
        uri = a2uiExtensionUri(A2UI_VERSION),
        description = description,
        params = params.takeIf { it.isNotEmpty() },
    )
}

/**
 * What an agent's A2UI extension entry declares; both fields default as upstream does when absent.
 */
data class A2uiAgentParams(
    val supportedCatalogIds: List<String> = emptyList(),
    val acceptsInlineCatalogs: Boolean = false,
)

/**
 * Reads the A2UI [extension]'s `params`, flat (what [a2uiAgentExtension] writes, as upstream's
 * agent SDK does) or wrapped in `"1.0"` (older cards).
 *
 * [Invariant] Returns null when [extension] is not an A2UI extension; malformed fields read as
 * their defaults.
 */
fun a2uiAgentParams(extension: AgentExtension): A2uiAgentParams? {
    if (a2uiExtensionVersion(extension.uri) == null) return null
    val params = extension.params ?: return A2uiAgentParams()
    val fields = params[A2UI_VERSION] as? JsonObject ?: params
    return A2uiAgentParams(
        supportedCatalogIds =
            (fields["supportedCatalogIds"] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
                .orEmpty(),
        acceptsInlineCatalogs =
            (fields["acceptsInlineCatalogs"] as? JsonPrimitive)?.booleanOrNull ?: false,
    )
}

/**
 * The renderer capabilities object for `message.metadata[`[A2UI_RENDERER_CAPABILITIES_KEY]`]`:
 * `{"1.0": {supportedCatalogIds, inlineCatalogs?}}`.
 *
 * [Invariant] Send it on every message: omitting it withdraws A2UI support for that turn. Send
 * [inlineCatalogs] only when the agent's card accepts them (RFC-0004 B.3).
 */
fun a2uiRendererCapabilities(
    supportedCatalogIds: List<String>,
    inlineCatalogs: List<JsonObject>? = null,
): JsonObject = buildJsonObject {
    put(
        A2UI_VERSION,
        buildJsonObject {
            put("supportedCatalogIds", JsonArray(supportedCatalogIds.map(::JsonPrimitive)))
            inlineCatalogs?.let { put("inlineCatalogs", JsonArray(it)) }
        },
    )
}

/**
 * The data model object for `message.metadata[`[A2UI_RENDERER_DATA_MODEL_KEY]`]`: `{version: "1.0",
 * surfaces: {surfaceId: dataModel}}`, one entry per surface with `sendDataModel: true`.
 */
fun a2uiRendererDataModel(surfaces: Map<String, JsonObject>): JsonObject = buildJsonObject {
    put("version", A2UI_VERSION)
    put("surfaces", JsonObject(surfaces))
}

/**
 * The dotted numeric components of [version], or null when any component is not a non-negative
 * integer.
 */
private fun numericVersion(version: String): List<Int>? =
    version.split('.').map { it.toIntOrNull()?.takeIf { n -> n >= 0 } ?: return null }

private fun compareVersions(a: List<Int>, b: List<Int>): Int {
    for (i in 0 until maxOf(a.size, b.size)) {
        val diff = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
        if (diff != 0) return diff
    }
    return 0
}

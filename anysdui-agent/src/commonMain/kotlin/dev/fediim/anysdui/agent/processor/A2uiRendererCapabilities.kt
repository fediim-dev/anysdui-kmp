package dev.fediim.anysdui.agent.processor

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.validation.exceedsJsonDepth
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What a renderer said it can render: the catalogs it supports by id, and catalog documents it sent
 * inline.
 *
 * The A2UI v1.0 shape only, not upstream's multi-version union. [Invariant] Everything here is
 * untrusted input from the renderer. [Anti-Pattern] Do not build an instance from text you decoded
 * yourself without a size limit; use [fromJson], which bounds the text before decoding. The
 * constructor exists for capabilities that arrive already decoded (A2A metadata); `resolveCatalogs`
 * bounds inline catalogs again for that path.
 */
class A2uiRendererCapabilities(
    val supportedCatalogIds: List<String>,
    val inlineCatalogs: List<JsonObject> = emptyList(),
) {
    companion object {
        private const val VERSION_KEY = "1.0"

        /**
         * Reads the capabilities object as it arrives on the wire: `{"1.0": {"supportedCatalogIds":
         * [...], "inlineCatalogs": [...]}}`.
         *
         * @throws A2uiCatalogException when [capabilities] is longer than `maxCapabilitiesChars`,
         *   nested deeper than `maxJsonDepth`, not strict JSON, has no `1.0` object, has no
         *   `supportedCatalogIds` array of strings, or has an `inlineCatalogs` that is not an array
         *   of objects.
         */
        fun fromJson(
            capabilities: String,
            limits: AgentLimits = AgentLimits(),
        ): A2uiRendererCapabilities {
            if (capabilities.length > limits.maxCapabilitiesChars) {
                throw A2uiCatalogException(
                    "Renderer capabilities are longer than ${limits.maxCapabilitiesChars} characters"
                )
            }
            if (exceedsJsonDepth(capabilities, limits.maxJsonDepth)) {
                throw A2uiCatalogException(
                    "Renderer capabilities are nested deeper than ${limits.maxJsonDepth} levels"
                )
            }
            // The default Json is strict (no comments, no unquoted names), which the depth guard
            // relies on.
            val root =
                try {
                    Json.parseToJsonElement(capabilities)
                } catch (_: SerializationException) {
                    throw A2uiCatalogException("Renderer capabilities are not valid JSON")
                }
            val versioned =
                (root as? JsonObject)?.get(VERSION_KEY) as? JsonObject
                    ?: throw A2uiCatalogException(
                        "Renderer capabilities have no '$VERSION_KEY' object"
                    )
            val ids =
                (versioned["supportedCatalogIds"] as? JsonArray)
                    ?: throw A2uiCatalogException(
                        "Renderer capabilities need a 'supportedCatalogIds' array"
                    )
            val supported = ids.map { id ->
                (id as? JsonPrimitive)?.takeIf { it.isString }?.content
                    ?: throw A2uiCatalogException("'supportedCatalogIds' must hold strings only")
            }
            val inline =
                when (val declared = versioned["inlineCatalogs"]) {
                    null -> emptyList()
                    is JsonArray ->
                        declared.map {
                            it as? JsonObject
                                ?: throw A2uiCatalogException(
                                    "Every entry of 'inlineCatalogs' must be an object"
                                )
                        }
                    else -> throw A2uiCatalogException("'inlineCatalogs' must be an array")
                }
            return A2uiRendererCapabilities(supported, inline)
        }
    }
}

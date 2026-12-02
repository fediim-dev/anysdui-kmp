package dev.fediim.anysdui.transport.ktor

import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.AnysduiPlatform
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The C3 `hello` frame. [assetFormats] is sent only when not empty, and the `anysduiPlatform` hint
 * only when [platform] is not null (the key is then absent, never JSON null).
 */
internal fun helloFrame(
    supportedCatalogIds: List<String>,
    assetFormats: List<String>,
    platform: AnysduiPlatform?,
): JsonObject =
    // renderer capabilities (renderer_capabilities.json); assetFormats
    // stays an AnySDUI sibling.
    buildJsonObject {
        put("type", "hello")
        put(
            "a2uiRendererCapabilities",
            buildJsonObject {
                put(
                    A2uiMessageSerializer.VALUE_VERSION,
                    buildJsonObject {
                        put(
                            "supportedCatalogIds",
                            JsonArray(supportedCatalogIds.map { JsonPrimitive(it) }),
                        )
                    },
                )
            },
        )
        if (assetFormats.isNotEmpty()) {
            put("assetFormats", JsonArray(assetFormats.map { JsonPrimitive(it) }))
        }
        platform?.let { put(AnysduiPlatform.KEY, it.wireValue) }
    }

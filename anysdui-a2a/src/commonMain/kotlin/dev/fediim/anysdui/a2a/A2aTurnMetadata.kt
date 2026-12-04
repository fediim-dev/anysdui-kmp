package dev.fediim.anysdui.a2a

import dev.fediim.anysdui.a2a.model.A2UI_RENDERER_CAPABILITIES_KEY
import dev.fediim.anysdui.a2a.model.A2UI_RENDERER_DATA_MODEL_KEY
import dev.fediim.anysdui.a2a.model.a2uiRendererDataModel
import dev.fediim.anysdui.protocol.AnysduiPlatform
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The `metadata` of one turn's message: [rendererCapabilities], then the `anysduiPlatform` hint
 * unless [platform] is null (the key is then absent, never JSON null), then the data model unless
 * [dataModel] is empty.
 */
internal fun turnMetadata(
    rendererCapabilities: JsonObject,
    platform: AnysduiPlatform?,
    dataModel: Map<String, JsonObject>,
): JsonObject = buildJsonObject {
    put(A2UI_RENDERER_CAPABILITIES_KEY, rendererCapabilities)
    platform?.let { put(AnysduiPlatform.KEY, it.wireValue) }
    if (dataModel.isNotEmpty()) put(A2UI_RENDERER_DATA_MODEL_KEY, a2uiRendererDataModel(dataModel))
}

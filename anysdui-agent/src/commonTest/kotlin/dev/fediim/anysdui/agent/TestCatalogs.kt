package dev.fediim.anysdui.agent

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

internal const val DEFS = "\$defs"
internal const val REF = "\$ref"

internal fun localRef(key: String): JsonObject = buildJsonObject { put(REF, "#/$DEFS/$key") }

internal fun componentEntry(name: String, more: JsonObjectBuilder.() -> Unit = {}): JsonObject =
    buildJsonObject {
        put("type", "object")
        putJsonObject("properties") { putJsonObject("component") { put("const", name) } }
        more()
    }

internal fun catalogDocument(
    components: Map<String, JsonElement> = mapOf("Text" to componentEntry("Text")),
    definitions: Map<String, JsonElement> = emptyMap(),
    catalogId: String? = "test/catalog",
    protocolVersion: String? = "1.0",
    more: JsonObjectBuilder.() -> Unit = {},
): JsonObject = buildJsonObject {
    catalogId?.let { put("catalogId", it) }
    protocolVersion?.let { put("protocolVersion", it) }
    put("components", JsonObject(components))
    if (definitions.isNotEmpty()) put(DEFS, JsonObject(definitions))
    more()
}

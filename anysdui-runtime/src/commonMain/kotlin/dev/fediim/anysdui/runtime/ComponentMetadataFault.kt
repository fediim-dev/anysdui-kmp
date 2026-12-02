package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.validation.validateComponentMetadata
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * The first fault of the component `metadata` [value] found at [path], or null: the shape (an
 * object whose only key is an object `extensions`), then [extensionsFault] with no theme exemption.
 */
internal fun componentMetadataFault(
    value: JsonElement,
    surfaceId: String,
    path: String,
): A2uiError.Validation? {
    val extensions = (value as? JsonObject)?.get("extensions")
    if (
        value !is JsonObject ||
            value.keys.any { it != "extensions" } ||
            (extensions != null && extensions !is JsonObject)
    ) {
        val errors = mutableListOf<A2uiError.Validation>()
        validateComponentMetadata(value, surfaceId, path, errors)
        return errors.firstOrNull()
    }
    return (extensions as JsonObject?)?.let {
        extensionsFault(it, surfaceId, "$path/extensions", null)
    }
}
